package me.rerere.rikkahub.data.db.migrations

import android.content.Context
import android.content.ContextWrapper
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import me.rerere.rikkahub.data.db.AppDatabase
import me.rerere.rikkahub.data.db.AppDatabaseFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class BranchedRoomMigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val appContext = instrumentation.targetContext
    private val name = "branched-migration-${UUID.randomUUID()}"
    private val fixtureFiles = File(appContext.cacheDir, name)

    // Keep the factory's legacy dictionary cleanup away from the real filesDir.
    private val context = object : ContextWrapper(appContext) {
        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = fixtureFiles
    }

    @get:Rule
    val helper = MigrationTestHelper(
        instrumentation,
        AppDatabase::class.java,
        emptyList(),
        RequerySQLiteOpenHelperFactory(),
    )

    @After
    fun tearDown() {
        appContext.deleteDatabase(name)
    }

    @Test
    fun releaseV38() = verifyOpen(38)

    @Test
    fun archiveV39() = verifyOpen(39, fingerprint = true)

    @Test
    fun masterV39() = verifyOpen(39, switches = true)

    @Test
    fun archiveV40() = verifyOpen(40, fingerprint = true, archived = true)

    @Test
    fun masterV40() = verifyOpen(40, fingerprint = true, switches = true)

    @Test
    fun archiveV41Schema() = verifyOpen(41, fingerprint = true, archived = true, switches = true)

    private fun verifyOpen(
        version: Int,
        fingerprint: Boolean = false,
        archived: Boolean = false,
        switches: Boolean = false,
    ) {
        // 35 is the last checked-in schema. Reproduce the historical branches independently
        // of the 38-to-41 migrations under test.
        helper.createDatabase(name, 35).use { db ->
            Migration_35_36.migrate(db)
            Migration_36_37.migrate(db)
            Migration_37_38.migrate(db)
            if (fingerprint) db.createFingerprintFixture()
            if (archived) {
                db.execSQL("ALTER TABLE `conversationentity` ADD COLUMN `is_archived` INTEGER NOT NULL DEFAULT 0")
            }
            if (switches) {
                db.execSQL("ALTER TABLE `workspaces` ADD COLUMN `allow_network` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `workspaces` ADD COLUMN `path_shield_enabled` INTEGER NOT NULL DEFAULT 0")
            }
            db.execSQL(
                "INSERT INTO `ConversationEntity` (`id`, `title`, `nodes`, `create_at`, `update_at`) " +
                    "VALUES ('chat', 'old chat', '[]', 1000, 2000)",
            )
            db.execSQL(
                "INSERT INTO `message_node` (`id`, `conversation_id`, `node_index`, `messages`, `select_index`) " +
                    "VALUES ('node', 'chat', 0, ?, 0)",
                arrayOf(MESSAGES),
            )
            db.execSQL(
                "INSERT INTO `workspaces` (`id`, `name`, `root`, `shell_status`, `created_at`, `updated_at`) " +
                    "VALUES ('ws', 'old workspace', '/fixture', 'DISABLED', 1000, 2000)",
            )
            if (archived) db.execSQL("UPDATE `ConversationEntity` SET `is_archived` = 1 WHERE `id` = 'chat'")
            if (switches) {
                db.execSQL("UPDATE `workspaces` SET `allow_network` = 0, `path_shield_enabled` = 1 WHERE `id` = 'ws'")
            }
            // Discard the fixture's stale v35 hash so Room validates the actual schema on open.
            db.execSQL("DROP TABLE `room_master_table`")
            db.version = version
        }

        val room = AppDatabaseFactory.create(context, name)
        try {
            val db = room.openHelper.writableDatabase
            assertEquals(41, db.version)
            db.query("SELECT `title`, `is_archived` FROM `ConversationEntity` WHERE `id` = 'chat'").use {
                assertTrue(it.moveToFirst())
                assertEquals("old chat", it.getString(0))
                assertEquals(if (archived) 1 else 0, it.getInt(1))
            }
            db.query("SELECT `messages` FROM `message_node` WHERE `id` = 'node' AND `conversation_id` = 'chat'").use {
                assertTrue(it.moveToFirst())
                assertEquals(MESSAGES, it.getString(0))
            }
            db.query("SELECT `name`, `allow_network`, `path_shield_enabled` FROM `workspaces` WHERE `id` = 'ws'").use {
                assertTrue(it.moveToFirst())
                assertEquals("old workspace", it.getString(0))
                assertEquals(if (switches) 0 else 1, it.getInt(1))
                assertEquals(if (switches) 1 else 0, it.getInt(2))
            }
            db.query("SELECT `model_label` FROM `model_fingerprint_history`").use {
                if (fingerprint) {
                    assertTrue(it.moveToFirst())
                    assertEquals("old model", it.getString(0))
                    assertFalse(it.moveToNext())
                } else {
                    assertFalse(it.moveToFirst())
                }
            }
        } finally {
            room.close()
        }
    }

    private fun SupportSQLiteDatabase.createFingerprintFixture() {
        execSQL(
            "CREATE TABLE `model_fingerprint_history` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `created_at` INTEGER NOT NULL, " +
                "`model_label` TEXT NOT NULL, `provider_label` TEXT NOT NULL, `result_label` TEXT, " +
                "`candidates_json` TEXT NOT NULL, `confidence` REAL NOT NULL, `detector_version` TEXT NOT NULL, " +
                "`status` TEXT NOT NULL, `error` TEXT)",
        )
        execSQL("CREATE INDEX `index_model_fingerprint_history_created_at` ON `model_fingerprint_history` (`created_at`)")
        execSQL("INSERT INTO `model_fingerprint_history` VALUES (1, 1000, 'old model', 'provider', NULL, '[]', 0.0, '1', 'RANKED', NULL)")
    }

    private companion object {
        const val MESSAGES = """[{"role":"user","createdAt":"2026-01-01T00:00:00"}]"""
    }
}
