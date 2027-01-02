package me.rerere.rikkahub.data.sync

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import io.requery.android.database.sqlite.SQLiteDatabase
import io.requery.android.database.sqlite.SQLiteDatabaseConfiguration
import java.io.File
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.rerere.rikkahub.data.db.SQLiteConfiguration
import me.rerere.rikkahub.data.model.WorkspaceToolMode
import me.rerere.rikkahub.data.model.decodeWorkspaceToolModes

/** 只处理 VACUUM INTO 生成的独立快照，不经过本仓的 Room 迁移。 */
internal object UpstreamDatabase {
    // 与原版 36.json 不同的四张实体表。按列名投影，兼容新建库和迁移库不同的物理列序。
    private val targetColumns = mapOf(
        "ConversationEntity" to listOf(
            "id", "assistant_id", "title", "nodes", "create_at", "update_at", "suggestions", "is_pinned",
            "custom_system_prompt", "mode_injection_ids", "lorebook_ids", "workspace_cwd",
            "folder_id", "config", "preview",
        ),
        "conversation_folder" to listOf("id", "assistant_id", "name", "sort_index", "create_at"),
        "workspaces" to listOf(
            "id", "name", "root", "shell_status", "created_at", "updated_at", "last_access_at", "tool_approvals",
            "shell_compatibility_mode", "type", "ssh_config", "storage_mounts", "sandbox_config", "sandbox_id",
        ),
        "usage_record" to listOf(
            "id", "created_at", "source", "provider_id", "model_id", "model_name", "assistant_id", "conversation_id",
            "prompt_tokens", "completion_tokens", "cached_tokens",
        ),
    )

    fun downgradeDatabase(context: Context, snapshot: File, settings: JsonObject): UpstreamWorkspaces {
        val configuration = SQLiteConfiguration.configure(
            context,
            SQLiteDatabaseConfiguration(snapshot.absolutePath, SQLiteDatabase.OPEN_READWRITE),
        )
        val result = SQLiteDatabase.openDatabase(configuration, null) {
            error("Backup database is corrupt")
        }.use { db ->
            val workspaces = UpstreamWorkspaces(localWorkspaceIds(db))
            db.beginTransaction()
            try {
                convertConversations(db, settings, workspaces)
                convertWorkspaces(db)
                projectSchema(db)
                BackupPaths.rewriteDatabase(db, File(UpstreamCompat.TARGET_FILES_DIR), context.filesDir)
                db.execSQL("PRAGMA user_version = ${UpstreamCompat.TARGET_DB_VERSION}")
                db.execSQL(
                    "INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES(42, ?)",
                    arrayOf(UpstreamCompat.TARGET_IDENTITY_HASH),
                )
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            DatabaseBackup.checkpoint(db)
            workspaces
        }
        DatabaseBackup.removeSidecars(snapshot)
        return result
    }

    private fun projectSchema(db: SupportSQLiteDatabase) {
        for ((table, required) in targetColumns) {
            val columns = db.query("PRAGMA table_info(`$table`)").use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getString(1)) }
            }
            check(columns.containsAll(required)) { "Incomplete backup table: $table" }
            // 不删表重建：ConversationEntity 是消息节点和记忆整理表的级联删除外键目标。
            for (column in columns - required.toSet()) {
                val quoted = column.replace("`", "``")
                db.execSQL("ALTER TABLE `$table` DROP COLUMN `$quoted`")
            }
        }
        db.execSQL("DROP TABLE IF EXISTS `${SyncTombstones.TABLE}`")
    }

    private fun localWorkspaceIds(db: SupportSQLiteDatabase): Set<String> =
        db.query("SELECT id FROM workspaces WHERE type = 'LOCAL'").use { cursor ->
            buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }

    private fun convertWorkspaces(db: SupportSQLiteDatabase) {
        // 换包名后无法使用本应用的 Keystore 密文，保留连接参数和沙箱 ID，凭据由用户重新填写。
        db.execSQL(
            """
            UPDATE workspaces SET
                ssh_config = CASE WHEN json_valid(ssh_config) THEN json_remove(ssh_config,
                    '$.encryptedPassword', '$.encryptedPrivateKey', '$.encryptedPassphrase',
                    '$.jumpHost.encryptedPassword', '$.jumpHost.encryptedPrivateKey',
                    '$.jumpHost.encryptedPassphrase') END,
                sandbox_config = CASE WHEN json_valid(sandbox_config)
                    THEN json_remove(sandbox_config, '$.encryptedApiKey') END
            WHERE ssh_config IS NOT NULL OR sandbox_config IS NOT NULL
            """.trimIndent()
        )
        val query = "SELECT id, tool_approvals FROM workspaces WHERE tool_approvals <> '{}'"
        val approvals = db.query(query).use { cursor ->
            buildMap {
                while (cursor.moveToNext()) {
                    // 原版只有是否审批，没有禁用档。只有明确的 AUTO 能免确认。
                    val modes = decodeWorkspaceToolModes(cursor.getString(1))
                    val values = modes.mapValues { JsonPrimitive(it.value != WorkspaceToolMode.AUTO) }
                    put(cursor.getString(0), JsonObject(values).toString())
                }
            }
        }
        for ((id, json) in approvals) {
            db.execSQL("UPDATE workspaces SET tool_approvals = ? WHERE id = ?", arrayOf(json, id))
        }
    }

    private fun convertConversations(db: SupportSQLiteDatabase, settings: JsonObject, workspaces: UpstreamWorkspaces) {
        val assistants = (settings["assistants"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
            .associateBy { (it["id"] as? JsonPrimitive)?.content }
        // 分页只读配置，不把历史消息载入内存；关掉当前游标再改表。
        var after = Long.MIN_VALUE
        while (true) {
            val updates = mutableListOf<Array<Any>>()
            val previous = after
            db.query(
                """
                SELECT c.rowid, c.config, c.workspace_cwd, c.workspace_cwds, c.assistant_id,
                       f.workspace_id, f.workspace_ids
                FROM ConversationEntity c LEFT JOIN conversation_folder f ON f.id = c.folder_id
                WHERE c.rowid > ? ORDER BY c.rowid LIMIT 256
                """.trimIndent(),
                arrayOf(after),
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    after = cursor.getLong(0)
                    val config = cursor.getString(1)
                    val cwd = cursor.getString(2)
                    val folderIds = (listOf(cursor.getString(5).orEmpty()) + cursor.getString(6).orEmpty().split(','))
                        .map { it.trim() }.filter { it.isNotEmpty() }
                    val (converted, directory) = workspaces.conversation(
                        config, folderIds, cwd, cursor.getString(3), assistants[cursor.getString(4)],
                    )
                    if (converted != config || directory != cwd) updates.add(arrayOf(converted, directory, after))
                }
            }
            if (after == previous) return
            for (args in updates) {
                db.execSQL("UPDATE ConversationEntity SET config = ?, workspace_cwd = ? WHERE rowid = ?", args)
            }
        }
    }
}
