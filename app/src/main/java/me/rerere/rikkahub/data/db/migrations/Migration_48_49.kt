package me.rerere.rikkahub.data.db.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import me.rerere.rikkahub.data.db.DatabaseMigrationTracker

val Migration_48_49 = object : Migration(48, 49) {
    override fun migrate(db: SupportSQLiteDatabase) {
        DatabaseMigrationTracker.onMigrationStart(48, 49)
        try {
            db.addColumnIfMissing("workspaces", "sandbox_config", "TEXT")
            db.addColumnIfMissing("workspaces", "sandbox_id", "TEXT")
        } finally {
            DatabaseMigrationTracker.onMigrationEnd()
        }
    }
}
