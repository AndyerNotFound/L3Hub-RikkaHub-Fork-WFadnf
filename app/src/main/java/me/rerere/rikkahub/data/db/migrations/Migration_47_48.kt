package me.rerere.rikkahub.data.db.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import me.rerere.rikkahub.data.db.DatabaseMigrationTracker

val Migration_47_48 = object : Migration(47, 48) {
    override fun migrate(db: SupportSQLiteDatabase) {
        DatabaseMigrationTracker.onMigrationStart(47, 48)
        try {
            // 仅在首次加列时为已有工作区保留自动注入。不改变新记录默认值或用户之后的选择。
            if (db.addColumnIfMissing("workspaces", "agent_md_enabled", "INTEGER NOT NULL DEFAULT 0")) {
                db.execSQL("UPDATE `workspaces` SET `agent_md_enabled` = 1")
            }
            db.addColumnIfMissing("workspaces", "agent_md_file", "TEXT NOT NULL DEFAULT 'AUTO'")
            db.addColumnIfMissing("workspaces", "agent_md_allow_edit", "INTEGER NOT NULL DEFAULT 0")
            db.addColumnIfMissing("workspaces", "agent_md_git_ignore", "INTEGER NOT NULL DEFAULT 0")
            db.addColumnIfMissing("workspaces", "agent_md_override", "TEXT NOT NULL DEFAULT ''")
        } finally {
            DatabaseMigrationTracker.onMigrationEnd()
        }
    }
}
