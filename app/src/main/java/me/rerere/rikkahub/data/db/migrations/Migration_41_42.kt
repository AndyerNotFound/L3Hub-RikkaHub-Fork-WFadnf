package me.rerere.rikkahub.data.db.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import me.rerere.rikkahub.data.db.DatabaseMigrationTracker

/** workspaces 新增路径掩盖开关；默认 0，升级前后的路径行为保持一致。 */
val Migration_41_42 = object : Migration(41, 42) {
    override fun migrate(db: SupportSQLiteDatabase) {
        DatabaseMigrationTracker.onMigrationStart(41, 42)
        try {
            // 同时补齐旧分支可能缺少的列，让 41 → 42 也能直接从归档安装升级。
            db.ensureConversationArchiveColumn()
            db.ensureWorkspaceProcessSecurityColumns()
            db.addColumnIfMissing("workspaces", "path_mask_enabled", "INTEGER NOT NULL DEFAULT 0")
        } finally {
            DatabaseMigrationTracker.onMigrationEnd()
        }
    }
}
