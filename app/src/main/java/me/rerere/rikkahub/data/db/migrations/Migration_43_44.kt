package me.rerere.rikkahub.data.db.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import me.rerere.rikkahub.data.db.DatabaseMigrationTracker

/**
 * workspaces 新增每个工具的运行期设置（回传 / 限流 / 结果查询方式）。
 *
 * 默认 `{}`：升级后所有工具都按原来的行为走，不会因为多了这一列就悄悄关掉回传或加上限流。
 */
val Migration_43_44 = object : Migration(43, 44) {
    override fun migrate(db: SupportSQLiteDatabase) {
        DatabaseMigrationTracker.onMigrationStart(43, 44)
        try {
            db.addColumnIfMissing("workspaces", "tool_runtime", "TEXT NOT NULL DEFAULT '{}'")
        } finally {
            DatabaseMigrationTracker.onMigrationEnd()
        }
    }
}
