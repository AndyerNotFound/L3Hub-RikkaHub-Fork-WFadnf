package me.rerere.rikkahub.data.db.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import me.rerere.rikkahub.data.db.DatabaseMigrationTracker

/** workspaces 新增命令拦截开关与多行规则文本；默认不拦截，保持旧行为。 */
val Migration_42_43 = object : Migration(42, 43) {
    override fun migrate(db: SupportSQLiteDatabase) {
        DatabaseMigrationTracker.onMigrationStart(42, 43)
        try {
            db.addColumnIfMissing("workspaces", "command_intercept_enabled", "INTEGER NOT NULL DEFAULT 0")
            db.addColumnIfMissing("workspaces", "command_intercept_rules", "TEXT NOT NULL DEFAULT ''")
        } finally {
            DatabaseMigrationTracker.onMigrationEnd()
        }
    }
}
