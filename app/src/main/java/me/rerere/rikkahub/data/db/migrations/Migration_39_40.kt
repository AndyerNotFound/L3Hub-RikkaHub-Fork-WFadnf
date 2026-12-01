package me.rerere.rikkahub.data.db.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import me.rerere.rikkahub.data.db.DatabaseMigrationTracker

/**
 * conversationentity 新增 is_archived 列：会话的归档标记。
 *
 * 只加一列、带默认值 0，旧数据原样保留 —— 升级后所有会话都算「未归档」。
 * 语句要与 ConversationEntity 生成的 schema 逐字对上（`INTEGER NOT NULL DEFAULT 0`），
 * Room 运行时校验才通得过。
 *
 * 不用 AutoMigration：这个库从 36 起就没有提交 schema（`app/schemas` 只到 35.json），
 * 没有上一版快照可供比对，只能手写。
 */
val Migration_39_40 = object : Migration(39, 40) {
    override fun migrate(db: SupportSQLiteDatabase) {
        DatabaseMigrationTracker.onMigrationStart(39, 40)
        try {
            db.execSQL(
                "ALTER TABLE `conversationentity` ADD COLUMN `is_archived` INTEGER NOT NULL DEFAULT 0"
            )
        } finally {
            DatabaseMigrationTracker.onMigrationEnd()
        }
    }
}
