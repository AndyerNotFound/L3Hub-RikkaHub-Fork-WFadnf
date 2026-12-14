package me.rerere.rikkahub.data.db.migrations

import android.app.Application
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import com.l3hub.syncproto.copyRowsByName
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.db.AppDatabase
import me.rerere.rikkahub.data.db.AppDatabaseFactory
import me.rerere.rikkahub.data.sync.SupportSession
import me.rerere.rikkahub.utils.JsonInstant
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** 用真实 SQLite 与 Room 生成的校验器走生产迁移链，CI 不需要加载 Android 专用的分词扩展。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ConversationPreviewMigrationTest {
    @Test
    fun forkSchemas() {
        for (version in listOf(32, 33, 34, 35, 43, 44)) verifyUpgrade(version, upstream = false)
    }

    @Test
    fun upstreamBackups() {
        for (version in 33..35) verifyUpgrade(version, upstream = true)
    }

    @Test
    fun mergeMigratedUpstreamIntoFreshDatabase() {
        val context = RuntimeEnvironment.getApplication()
        val folder = "1949c43e-f061-47b7-ae52-ee778d823ab4"
        val config = """{"chatModelId":"6affe0d8-e1c3-472d-b686-0ae828b60280","unknown":true}"""
        for (version in 33..35) {
            verifyUpgrade(version, upstream = true)
            val backup = context.getDatabasePath("preview-true-$version.db")
            val room = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
            try {
                val db = room.openHelper.writableDatabase
                db.execSQL("ATTACH DATABASE ? AS backup", arrayOf(backup.absolutePath))
                db.execSQL("UPDATE backup.ConversationEntity SET folder_id = ?, config = ?", arrayOf(folder, config))
                val preview = if (version == 35) "已有摘要" else "新回复"
                fun verify() {
                    db.query(
                        "SELECT folder_id,config,preview,workspace_cwds,parent_conversation_id,sub_agent_task," +
                            "sub_agent_state,todos,is_archived FROM main.ConversationEntity"
                    ).use { row ->
                        assertTrue(row.moveToFirst())
                        assertEquals(listOf(folder, config, preview, "", "", "", "", "", "0"), (0..8).map { row.getString(it) })
                        assertFalse(row.moveToNext())
                    }
                }

                // 复现旧版的错位并验证原地修复，不仅仅是绕开 UUID 解析。
                db.execSQL("INSERT INTO main.ConversationEntity SELECT * FROM backup.ConversationEntity")
                db.query("SELECT folder_id FROM main.ConversationEntity").use { row ->
                    assertTrue(row.moveToFirst())
                    assertEquals(config, row.getString(0))
                }
                repeat(2) { Migration_45_46.migrate(db) }
                verify()
                db.execSQL("DELETE FROM main.ConversationEntity")
                val session = SupportSession(db)
                repeat(2) { session.copyRowsByName("backup", "ConversationEntity") }
                verify()
                db.execSQL("ATTACH DATABASE ':memory:' AS delta")
                db.execSQL("CREATE TABLE delta.ConversationEntity AS SELECT * FROM backup.ConversationEntity")
                db.execSQL("DELETE FROM main.ConversationEntity")
                session.copyRowsByName("delta", "ConversationEntity")
                verify()
                db.execSQL("ALTER TABLE delta.ConversationEntity RENAME COLUMN config TO unrelated")
                assertTrue(runCatching { session.copyRowsByName("delta", "ConversationEntity") }.exceptionOrNull() is IllegalStateException)
                verify()
            } finally {
                room.close()
            }
        }
    }

    private fun verifyUpgrade(version: Int, upstream: Boolean) {
        val context = RuntimeEnvironment.getApplication()
        val name = "preview-$upstream-$version.db"
        val selected = JsonInstant.encodeToString(listOf(UIMessage.user("未选中"), UIMessage.assistant("**新**回复")))
        val callback = object : SupportSQLiteOpenHelper.Callback(version) {
            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = error("unexpected upgrade")

            override fun onCreate(db: SupportSQLiteDatabase) {
                createSchema(db, version, upstream)
                db.execSQL("INSERT INTO ConversationEntity(id,title,nodes,create_at,update_at) VALUES ('c','原会话','[]',1,2)")
                db.execSQL("INSERT INTO message_node VALUES ('n','c',0,?,1)", arrayOf(selected))
                db.execSQL("INSERT INTO message_node VALUES ('broken','c',1,'[{bad json',0)")
                if (!upstream && version >= 33) db.execSQL("UPDATE ConversationEntity SET parent_conversation_id = 'parent'")
                if (!upstream && version >= 35) db.execSQL("UPDATE ConversationEntity SET todos = '[1]'")
                if (upstream && version == 35) db.execSQL("UPDATE ConversationEntity SET preview = '已有摘要'")
                if (!upstream && version == 43) db.execSQL("UPDATE ConversationEntity SET is_archived = 1")
            }
        }
        val config = SupportSQLiteOpenHelper.Configuration.builder(context).name(name).callback(callback).build()
        FrameworkSQLiteOpenHelperFactory().create(config).use { it.writableDatabase }
        repeat(2) {
            val room = AppDatabaseFactory.builder(context, name).build()
            try {
                val db = room.openHelper.writableDatabase
                assertEquals(46, db.version)
                db.query("SELECT title,preview,parent_conversation_id,todos,is_archived FROM ConversationEntity").use { row ->
                    assertTrue(row.moveToFirst())
                    assertEquals("原会话", row.getString(0))
                    assertEquals(if (upstream && version == 35) "已有摘要" else "新回复", row.getString(1))
                    assertEquals(if (!upstream && version >= 33) "parent" else "", row.getString(2))
                    assertEquals(if (!upstream && version >= 35) "[1]" else "", row.getString(3))
                    assertEquals(if (version == 43) 1 else 0, row.getInt(4))
                }
                db.query("SELECT messages FROM message_node ORDER BY node_index").use { rows ->
                    assertEquals(2, rows.count)
                    assertTrue(rows.moveToFirst())
                    assertEquals(selected, rows.getString(0))
                    assertTrue(rows.moveToNext())
                    assertEquals("[{bad json", rows.getString(0))
                }
                db.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToFirst()) }
            } finally {
                room.close()
            }
        }
    }

    private fun createSchema(db: SupportSQLiteDatabase, version: Int, upstream: Boolean) {
        // 32 是最后一个共有版本。原版后续只更改了消息索引、storage_mounts 和 preview。
        val base = if (upstream) 32 else minOf(version, 35)
        val schema = File("schemas/me.rerere.rikkahub.data.db.AppDatabase/$base.json")
        val tables = JSONObject(schema.readText()).getJSONObject("database").getJSONArray("entities")
        for (i in 0 until tables.length()) {
            val table = tables.getJSONObject(i)
            fun create(obj: JSONObject) {
                db.execSQL(obj.getString("createSql").replace("\${TABLE_NAME}", table.getString("tableName")))
            }
            create(table)
            val indices = table.optJSONArray("indices") ?: continue
            for (j in 0 until indices.length()) create(indices.getJSONObject(j))
        }
        if (upstream) {
            db.execSQL("DROP INDEX index_message_node_conversation_id")
            db.execSQL("CREATE INDEX index_message_node_conversation_id_node_index ON message_node(conversation_id,node_index)")
            if (version >= 34) db.execSQL("ALTER TABLE workspaces ADD COLUMN storage_mounts TEXT NOT NULL DEFAULT '[]'")
            if (version >= 35) db.execSQL("ALTER TABLE ConversationEntity ADD COLUMN preview TEXT NOT NULL DEFAULT ''")
        } else if (version > 35) {
            listOf(
                Migration_35_36, Migration_36_37, Migration_37_38, Migration_38_39, Migration_39_40,
                Migration_40_41, Migration_41_42, Migration_42_43, Migration_43_44,
            ).filter { it.endVersion <= version }.forEach { it.migrate(db) }
        }
    }
}
