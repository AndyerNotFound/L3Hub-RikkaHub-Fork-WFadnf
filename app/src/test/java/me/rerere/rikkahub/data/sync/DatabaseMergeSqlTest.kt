package me.rerere.rikkahub.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 这几条 SQL 只在合并恢复时跑，走 requery 原生库，CI 的 JVM 单测碰不到执行结果。
 * 能在这里钉住的是「语句里到底写了什么」——上一版正是漏了 `cost` 列，合并后历史账单全变 NULL。
 */
class DatabaseMergeSqlTest {
    private val usage = DatabaseMergeSql.insertUsageRecords()

    @Test
    fun `usage insert copies the cost column`() {
        // 列清单与 SELECT 两侧都要有，只加一边就是列数不匹配的运行时错误
        assertEquals(2, Regex("""\bcost\b""").findAll(usage).count())
        assertTrue(usage.contains("cached_tokens, cost"))
        assertTrue(usage.contains("b.cached_tokens, b.cost"))
    }

    @Test
    fun `usage insert covers restored, refreshed and conversation-less rows`() {
        assertTrue(usage.contains("temp.restored_conversations"))
        assertTrue(usage.contains("temp.refreshed_conversations"))
        assertTrue(usage.contains("b.conversation_id IS NULL"))
    }

    @Test
    fun `usage insert dedupes before copying`() {
        // 没有去重条件的话，合并恢复一次统计就翻一倍
        assertTrue(usage.contains("NOT EXISTS"))
        assertTrue(usage.contains("m.created_at = b.created_at"))
        assertTrue(usage.contains("m.completion_tokens = b.completion_tokens"))
    }

    @Test
    fun `usage insert does not carry the autoincrement id`() {
        // 两边自增 id 会重号，抄过来就会撞主键
        assertFalse(usage.contains("usage_record`(id"))
        assertFalse(usage.contains("SELECT b.id"))
    }

    @Test
    fun `memory files are replaced when the backup is newer`() {
        val sql = DatabaseMergeSql.refreshMemoryFiles()
        assertTrue(sql.contains("b.updated_at > main.`memory_file`.`updated_at`"))
        // 复合主键两列都要比，只比 path 会跨助手串味
        assertTrue(sql.contains("b.assistant_id = main.`memory_file`.`assistant_id`"))
        assertTrue(sql.contains("b.path = main.`memory_file`.`path`"))
    }

    @Test
    fun `favorites are replaced when the backup is newer`() {
        val sql = DatabaseMergeSql.refreshFavorites()
        assertTrue(sql.contains("b.id = main.`favorites`.`id`"))
        assertTrue(sql.contains("b.updated_at > main.`favorites`.`updated_at`"))
    }
}
