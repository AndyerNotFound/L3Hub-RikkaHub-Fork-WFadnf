package me.rerere.rikkahub.data.db.migrations

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy

/**
 * 路径掩盖接入后，安全分支与普通分支可能停在 39 / 40 / 41 三种结构。
 * 迁移按列存在性补齐，避免重复 ALTER 导致升级崩掉。
 */
class WorkspaceSafetyMigrationChainTest {
    private fun recordingDatabase(
        statements: MutableList<String>,
        workspaceColumns: List<String>,
        conversationColumns: List<String>,
    ): SupportSQLiteDatabase = Proxy.newProxyInstance(
        WorkspaceSafetyMigrationChainTest::class.java.classLoader,
        arrayOf(SupportSQLiteDatabase::class.java),
    ) { _, method, args ->
        when (method.name) {
            "query" -> columnCursor(
                when (val sql = args!![0] as String) {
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
            WorkspaceSafetyMigrationChainTest::class.java.classLoader,
            arrayOf(Cursor::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getColumnIndexOrThrow" -> if (args!![0] == "name") 0 else error("Unexpected column: ${args[0]}")
                "moveToNext" -> ++index < columns.size
                "getString" -> columns[index]
                "close" -> null
                else -> error("Unexpected cursor call: ${method.name}")
            }
        } as Cursor
    }

    @Test
    fun `39 to 40 adds only the missing archive column`() {
        val statements = mutableListOf<String>()
        Migration_39_40.migrate(
            recordingDatabase(statements, workspaceColumns = listOf("id"), conversationColumns = listOf("id")),
        )
        assertEquals(
            listOf("ALTER TABLE `conversationentity` ADD COLUMN `is_archived` INTEGER NOT NULL DEFAULT 0"),
            statements,
        )
    }

    @Test
    fun `40 to 41 keeps existing columns and fills the rest`() {
        val statements = mutableListOf<String>()
        Migration_40_41.migrate(
            recordingDatabase(
                statements,
                workspaceColumns = listOf("id", "allow_network", "path_shield_enabled"),
                conversationColumns = listOf("id", "is_archived"),
            ),
        )
        assertEquals(emptyList<String>(), statements)
    }

    @Test
    fun `41 to 42 adds path mask and backfills missing columns`() {
        val statements = mutableListOf<String>()
        Migration_41_42.migrate(
            recordingDatabase(
                statements,
                workspaceColumns = listOf("id"),
                conversationColumns = listOf("id"),
            ),
        )
        assertEquals(
            listOf(
                "ALTER TABLE `conversationentity` ADD COLUMN `is_archived` INTEGER NOT NULL DEFAULT 0",
                "ALTER TABLE `workspaces` ADD COLUMN `allow_network` INTEGER NOT NULL DEFAULT 1",
                "ALTER TABLE `workspaces` ADD COLUMN `path_shield_enabled` INTEGER NOT NULL DEFAULT 0",
                "ALTER TABLE `workspaces` ADD COLUMN `path_mask_enabled` INTEGER NOT NULL DEFAULT 0",
            ),
            statements,
        )
    }

    @Test
    fun `42 to 43 adds command interception columns`() {
        val statements = mutableListOf<String>()
        Migration_42_43.migrate(
            recordingDatabase(
                statements,
                workspaceColumns = listOf("id"),
                conversationColumns = listOf("id"),
            ),
        )
        assertEquals(
            listOf(
                "ALTER TABLE `workspaces` ADD COLUMN `command_intercept_enabled` INTEGER NOT NULL DEFAULT 0",
                "ALTER TABLE `workspaces` ADD COLUMN `command_intercept_rules` TEXT NOT NULL DEFAULT ''",
            ),
            statements,
        )
    }

    @Test
    fun `43 to 44 adds the per-tool runtime column once`() {
        val statements = mutableListOf<String>()
        Migration_43_44.migrate(
            recordingDatabase(
                statements,
                workspaceColumns = listOf("id"),
                conversationColumns = listOf("id"),
            ),
        )
        assertEquals(
            listOf("ALTER TABLE `workspaces` ADD COLUMN `tool_runtime` TEXT NOT NULL DEFAULT '{}'"),
            statements,
        )

        // 已经在别的分支上有这一列时不再重复 ALTER，升级不会因为列重复而失败
        val again = mutableListOf<String>()
        Migration_43_44.migrate(
            recordingDatabase(
                again,
                workspaceColumns = listOf("id", "tool_runtime"),
                conversationColumns = listOf("id"),
            ),
        )
        assertEquals(emptyList<String>(), again)
    }

    @Test
    fun `47 to 48 preserves existing injection once without granting edit or git writes`() {
        val statements = mutableListOf<String>()
        Migration_47_48.migrate(recordingDatabase(statements, listOf("id"), emptyList()))
        assertEquals(
            listOf(
                "ALTER TABLE `workspaces` ADD COLUMN `agent_md_enabled` INTEGER NOT NULL DEFAULT 0",
                "UPDATE `workspaces` SET `agent_md_enabled` = 1",
                "ALTER TABLE `workspaces` ADD COLUMN `agent_md_file` TEXT NOT NULL DEFAULT 'AUTO'",
                "ALTER TABLE `workspaces` ADD COLUMN `agent_md_allow_edit` INTEGER NOT NULL DEFAULT 0",
                "ALTER TABLE `workspaces` ADD COLUMN `agent_md_git_ignore` INTEGER NOT NULL DEFAULT 0",
                "ALTER TABLE `workspaces` ADD COLUMN `agent_md_override` TEXT NOT NULL DEFAULT ''",
            ),
            statements,
        )
        val existing = listOf(
            "agent_md_enabled", "agent_md_file", "agent_md_allow_edit", "agent_md_git_ignore", "agent_md_override",
        )
        val repeated = mutableListOf<String>()
        Migration_47_48.migrate(recordingDatabase(repeated, existing, emptyList()))
        assertEquals(emptyList<String>(), repeated)
    }

    @Test
    fun `48 to 49 adds nullable sandbox columns without replacing existing data`() {
        val statements = mutableListOf<String>()
        Migration_48_49.migrate(recordingDatabase(statements, listOf("id"), emptyList()))
        assertEquals(
            listOf(
                "ALTER TABLE `workspaces` ADD COLUMN `sandbox_config` TEXT",
                "ALTER TABLE `workspaces` ADD COLUMN `sandbox_id` TEXT",
            ),
            statements,
        )
        val repeated = mutableListOf<String>()
        Migration_48_49.migrate(recordingDatabase(repeated, listOf("sandbox_config", "sandbox_id"), emptyList()))
        assertEquals(emptyList<String>(), repeated)
    }
}
