package me.rerere.rikkahub.data.db.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import me.rerere.rikkahub.data.db.DatabaseMigrationTracker

/**
 * (38 → 39) workspaces 新增两个本地安全开关：`allow_network`（默认 1）与 `path_shield_enabled`（默认 0）。
 *
 * 只加两列、都带默认值，旧数据原样保留 —— 升级后所有已有工作区仍然是「允许联网、不屏蔽路径」，
 * 与升级前的行为一致。SSH 工作区不显示也不应用这两个开关，列里的默认值对它没有意义。
 *
 * 语句要与 WorkspaceEntity 生成的 schema 逐字对上（`INTEGER NOT NULL DEFAULT 1` /
 * `INTEGER NOT NULL DEFAULT 0`），Room 运行时校验才通得过。
 *
 * 不用 AutoMigration：这个库从 36 起就没有提交 schema（`app/schemas` 只到 35.json），
 * 没有上一版快照可供比对，只能手写。
 */
val Migration_38_39 = object : Migration(38, 39) {
    override fun migrate(db: SupportSQLiteDatabase) {
        DatabaseMigrationTracker.onMigrationStart(38, 39)
        try {
            db.execSQL("ALTER TABLE `workspaces` ADD COLUMN `allow_network` INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE `workspaces` ADD COLUMN `path_shield_enabled` INTEGER NOT NULL DEFAULT 0")
        } finally {
            DatabaseMigrationTracker.onMigrationEnd()
        }
    }
}

internal fun SupportSQLiteDatabase.ensureWorkspaceProcessSecurityColumns() {
    addColumnIfMissing("workspaces", "allow_network", "INTEGER NOT NULL DEFAULT 1")
    addColumnIfMissing("workspaces", "path_shield_enabled", "INTEGER NOT NULL DEFAULT 0")
}

internal fun SupportSQLiteDatabase.ensureConversationArchiveColumn() {
    addColumnIfMissing("conversationentity", "is_archived", "INTEGER NOT NULL DEFAULT 0")
}
