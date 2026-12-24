package me.rerere.rikkahub.ui.pages.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProfileOpenAgwCardsTest {
    @Test
    fun `cache hit rate guards zero prompt tokens`() {
        assertEquals(25.0, cacheHitRatePercent(100, 25) ?: 0.0, 0.0001)
        assertEquals(0.0, cacheHitRatePercent(100, -5) ?: 1.0, 0.0001)
        assertNull(cacheHitRatePercent(0, 0))
        assertNull(cacheHitRatePercent(0, 10))
    }

    @Test
    fun `cache hit rate formatting matches one decimal percent`() {
        assertEquals("25.0%", formatCacheHitRate(200, 50))
        assertEquals("50.0%", formatCacheHitRate(100, 50))
        assertEquals("-", formatCacheHitRate(0, 0))
    }

    @Test
    fun `profile line parts substitute numbered placeholders and mark values emphasized`() {
        val parts = profileLineParts(
            "启用渠道 %1\$d / %2\$d 个 · 助手 %3\$d 个",
            listOf("2", "5", "4"),
        )
        assertEquals("启用渠道 2 / 5 个 · 助手 4 个", parts.joinToString("") { it.text })
        assertEquals(
            listOf("2", "5", "4"),
            parts.filter { it.emphasized }.map { it.text },
        )
    }

    @Test
    fun `profile line parts handle out of order and missing placeholders safely`() {
        val parts = profileLineParts("Token %2\$s / %1\$s / %3\$s", listOf("A", "B"))
        assertEquals("Token B / A / %3\$s", parts.joinToString("") { it.text })
        assertEquals(3, parts.count { it.emphasized })
    }
}
