package me.rerere.rikkahub.data.db.migrations

import android.database.Cursor
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import me.rerere.rikkahub.data.db.DatabaseMigrationTracker
import me.rerere.rikkahub.data.db.MigrationState
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy

class Migration_40_41_Test {
    private fun recordingDatabase(
        statements: MutableList<String>,
        workspaceColumns: List<String>,
        conversationColumns: List<String>,
    ): SupportSQLiteDatabase =
        Proxy.newProxyInstance(
            Migration_40_41_Test::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
        ) { _, method, args ->
            when (method.name) {
                "query" -> columnCursor(
                    when (val sql = args!![0]) {
                        "PRAGMA table_info(`workspaces`)" -> workspaceColumns
                        "PRAGMA table_info(`conversationentity`)" -> conversationColumns
                        else -> error("Unexpected query: $sql")
                    },
                )

                "execSQL" -> {
                    statements += args!![0] as String
                    null
                }

                else -> error("Unexpected database call: ${method.name}")
            }
        } as SupportSQLiteDatabase

    private fun columnCursor(columns: List<String>): Cursor {
        var index = -1
        return Proxy.newProxyInstance(
            Migration_40_41_Test::class.java.classLoader,
            arrayOf(Cursor::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getColumnIndexOrThrow" -> if (args!![0] == "name") 0 else error("Unexpected column")
                "moveToNext" -> ++index < columns.size
                "getString" -> columns[index]
                "close" -> null
                else -> error("Unexpected cursor call: ${method.name}")
            }
        } as Cursor
    }

    @Test
    fun `archive v40 keeps its archive column and gains workspace switches`() {
        val statements = mutableListOf<String>()

        Migration_40_41.migrate(
            recordingDatabase(statements, listOf("id"), listOf("id", "is_archived")),
        )

        assertEquals(
            listOf(
                "ALTER TABLE `workspaces` ADD COLUMN `allow_network` INTEGER NOT NULL DEFAULT 1",
                "ALTER TABLE `workspaces` ADD COLUMN `path_shield_enabled` INTEGER NOT NULL DEFAULT 0",
            ),
            statements,
        )
        // 迁移结束后不能把「正在迁移」状态留在界面上
        assertEquals(MigrationState.Idle, DatabaseMigrationTracker.state.value)
    }

    @Test
    fun `master v40 keeps both switches and gains the archive column`() {
        val statements = mutableListOf<String>()
        val workspaceColumns = listOf("id", "allow_network", "path_shield_enabled")

        Migration_40_41.migrate(recordingDatabase(statements, workspaceColumns, listOf("id")))

        assertEquals(
            listOf("ALTER TABLE `conversationentity` ADD COLUMN `is_archived` INTEGER NOT NULL DEFAULT 0"),
            statements,
        )
        assertEquals(MigrationState.Idle, DatabaseMigrationTracker.state.value)
    }

    @Test
    fun `migration covers exactly version 40 to 41`() {
        val migration: Migration = Migration_40_41

        assertEquals(40, migration.startVersion)
        assertEquals(41, migration.endVersion)
    }
}
