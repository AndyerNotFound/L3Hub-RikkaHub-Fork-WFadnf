package me.rerere.rikkahub.data.db.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import me.rerere.rikkahub.data.db.DatabaseMigrationTracker

/**
 * 39 版有两种结构：归档分支已建指纹历史表，旧 master 则先加了工作区安全开关。
 * 确保两种库都有指纹历史表和归档标记。
 */
val Migration_39_40 = object : Migration(39, 40) {
    override fun migrate(db: SupportSQLiteDatabase) {
        DatabaseMigrationTracker.onMigrationStart(39, 40)
        try {
            db.ensureModelFingerprintHistoryTable()
            db.ensureConversationArchiveColumn()
        } finally {
            DatabaseMigrationTracker.onMigrationEnd()
        }
    }
}

internal fun SupportSQLiteDatabase.ensureConversationArchiveColumn() {
    addColumnIfMissing("conversationentity", "is_archived", "INTEGER NOT NULL DEFAULT 0")
}
