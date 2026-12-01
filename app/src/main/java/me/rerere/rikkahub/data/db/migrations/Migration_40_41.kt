package me.rerere.rikkahub.data.db.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import me.rerere.rikkahub.data.db.DatabaseMigrationTracker

/**
 * 旧安全线与普通线的 39/40 版列集合不同。按实际列存在性补齐，避免重复 ALTER，
 * 并保留已经保存的联网与路径屏蔽设置。
 */
val Migration_40_41 = object : Migration(40, 41) {
    override fun migrate(db: SupportSQLiteDatabase) {
        DatabaseMigrationTracker.onMigrationStart(40, 41)
        try {
            db.ensureConversationArchiveColumn()
            db.ensureWorkspaceProcessSecurityColumns()
        } finally {
            DatabaseMigrationTracker.onMigrationEnd()
        }
    }
}
