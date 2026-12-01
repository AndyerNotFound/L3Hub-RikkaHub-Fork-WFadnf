package me.rerere.rikkahub.data.db.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.lang.reflect.Proxy
import me.rerere.rikkahub.data.db.DatabaseMigrationTracker
import me.rerere.rikkahub.data.db.MigrationState
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 40 → 41 的两条 ALTER 语句。
 *
 * 语句要和 WorkspaceEntity 生成的 schema 逐字对上（`INTEGER NOT NULL DEFAULT 1` /
 * `INTEGER NOT NULL DEFAULT 0`），Room 打开库时的结构校验才通得过；默认值也决定了升级后
 * 旧工作区的行为（允许联网、不屏蔽路径）。这里用代理记录 execSQL，不需要真机。
 */
class Migration_40_41_Test {
    private fun recordingDatabase(statements: MutableList<String>): SupportSQLiteDatabase =
        Proxy.newProxyInstance(
            Migration_40_41_Test::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
        ) { _, method, args ->
            when (method.name) {
                "execSQL" -> {
                    statements += args!![0] as String
                    null
                }

                else -> error("Unexpected database call: ${method.name}")
            }
        } as SupportSQLiteDatabase

    @Test
    fun `adds both switches with defaults that keep old behaviour`() {
        val statements = mutableListOf<String>()

        Migration_40_41.migrate(recordingDatabase(statements))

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
    fun `migration covers exactly version 40 to 41`() {
        val migration: Migration = Migration_40_41

        assertEquals(40, migration.startVersion)
        assertEquals(41, migration.endVersion)
    }
}
