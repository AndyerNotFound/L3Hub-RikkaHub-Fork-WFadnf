package me.rerere.rikkahub.data.db.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import me.rerere.rikkahub.data.db.DatabaseMigrationTracker

/**
 * 归档分支的 40 版缺工作区安全开关，旧 master 的 40 版缺归档标记。
 * 只补缺失的列，已有的设置原样保留。
 */
val Migration_40_41 = object : Migration(40, 41) {
    override fun migrate(db: SupportSQLiteDatabase) {
        DatabaseMigrationTracker.onMigrationStart(40, 41)
        try {
            db.ensureConversationArchiveColumn()
            db.addColumnIfMissing("workspaces", "allow_network", "INTEGER NOT NULL DEFAULT 1")
            db.addColumnIfMissing("workspaces", "path_shield_enabled", "INTEGER NOT NULL DEFAULT 0")
        } finally {
            DatabaseMigrationTracker.onMigrationEnd()
        }
    }
}
