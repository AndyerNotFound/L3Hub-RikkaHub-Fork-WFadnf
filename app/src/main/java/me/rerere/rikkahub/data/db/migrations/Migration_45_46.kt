package me.rerere.rikkahub.data.db.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import me.rerere.rikkahub.data.db.DatabaseMigrationTracker

/**
 * 旧版按物理列序把原版备份合到新建库时，folder_id → workspace_cwds、config → folder_id。
 * 原版 33 的归档位落在任务，34/35 落在父会话；35 的摘要还落在了 config。
 * 只认这些列一起错位的行，保留原始 JSON，不重写消息、时间戳或已有的子代理数据。
 */
val Migration_45_46 = object : Migration(45, 46) {
    override fun migrate(db: SupportSQLiteDatabase) {
        DatabaseMigrationTracker.onMigrationStart(45, 46)
        try {
            // SQLite 的 SET 右侧全部读取更新前的值。json_type 只对合法 JSON 求值。
            db.execSQL(
                """
                UPDATE ConversationEntity SET
                    folder_id = workspace_cwds,
                    workspace_cwds = '',
                    config = folder_id,
                    preview = CASE WHEN config <> '' THEN config ELSE preview END,
                    parent_conversation_id = '',
                    sub_agent_task = '',
                    is_archived = 0
                WHERE sub_agent_state = '' AND todos = ''
                  AND (
                    (is_archived = '' AND parent_conversation_id = '0' AND sub_agent_task = ''
                        AND (config = '' OR preview = ''))
                    OR (is_archived = '' AND parent_conversation_id = '' AND sub_agent_task = '0' AND config = '')
                    OR (is_archived = 0 AND parent_conversation_id = '' AND sub_agent_task = ''
                        AND config = '' AND folder_id <> '')
                  )
                  AND (workspace_cwds = '' OR (
                    (length(workspace_cwds) = 32 OR workspace_cwds GLOB '????????-????-????-????-????????????')
                    AND length(replace(workspace_cwds, '-', '')) = 32
                    AND replace(workspace_cwds, '-', '') NOT GLOB '*[^0-9A-Fa-f]*'
                  ))
                  AND (folder_id = '' OR CASE WHEN json_valid(folder_id)
                        THEN json_type(folder_id, '$.chatModelId') IN ('text', 'null') ELSE 0 END)
                """.trimIndent()
            )
        } finally {
            DatabaseMigrationTracker.onMigrationEnd()
        }
    }
}
