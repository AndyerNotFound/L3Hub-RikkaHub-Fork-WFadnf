package me.rerere.rikkahub.data.db.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import me.rerere.rikkahub.data.db.DatabaseMigrationTracker

/** Adds per-conversation workspace folder candidates without changing existing CWD data. */
val Migration_46_47 = object : Migration(46, 47) {
    override fun migrate(db: SupportSQLiteDatabase) {
        DatabaseMigrationTracker.onMigrationStart(46, 47)
        try {
            db.addColumnIfMissing(
                table = "conversationentity",
                column = "workspace_folder_bindings",
                definition = "TEXT NOT NULL DEFAULT ''",
            )
        } finally {
            DatabaseMigrationTracker.onMigrationEnd()
        }
    }
}
