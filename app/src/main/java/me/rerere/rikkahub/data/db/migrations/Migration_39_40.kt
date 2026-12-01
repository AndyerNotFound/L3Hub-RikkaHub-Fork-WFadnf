package me.rerere.rikkahub.data.db.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import me.rerere.rikkahub.data.db.DatabaseMigrationTracker

/** 兼容旧安全线已经存在的会话归档列；当前线只补结构，不带回归档入口。 */
val Migration_39_40 = object : Migration(39, 40) {
    override fun migrate(db: SupportSQLiteDatabase) {
        DatabaseMigrationTracker.onMigrationStart(39, 40)
        try {
            db.ensureConversationArchiveColumn()
        } finally {
            DatabaseMigrationTracker.onMigrationEnd()
        }
    }
}
