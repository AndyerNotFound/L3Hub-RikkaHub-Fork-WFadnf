package me.rerere.rikkahub.data.model

import me.rerere.ai.provider.Model
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextWindowTest {
    @Test
    fun `only compression budgets fall back to the physical window`() {
        val model = Model(contextLength = 128_000, maxContextTokens = 100_000)
        assertEquals(100_000, model.inputTokenLimit)
        for (invalid in listOf(null, 0, -1)) {
            val unbounded = model.copy(maxContextTokens = invalid)
            assertNull(unbounded.inputTokenLimit)
            assertEquals(128_000, unbounded.effectiveContextWindow)
        }
    }

    @Test
    fun `percentage floors without losing a point and only reaches 100 at MAX`() {
        assertEquals(0, contextUsagePercent(0, 100_000))
        assertEquals(29, contextUsagePercent(29_000, 100_000))
        assertEquals(70, contextUsagePercent(70_999, 100_000))
        assertEquals(99, contextUsagePercent(99_999, 100_000))
        assertEquals(100, contextUsagePercent(100_000, 100_000))
        assertEquals(100, contextUsagePercent(150_000, 100_000))
        assertEquals(99, contextUsagePercent(Int.MAX_VALUE - 1, Int.MAX_VALUE))
    }

    @Test
    fun `fraction is clamped and handles missing limits`() {
        assertEquals(0f, contextUsageFraction(used = 5_000, limit = null), 0f)
        assertEquals(0f, contextUsageFraction(used = 5_000, limit = 0), 0f)
        assertEquals(0.25f, contextUsageFraction(used = 50_000, limit = 200_000), 0.0001f)
        assertEquals(1f, contextUsageFraction(used = 300_000, limit = 200_000), 0f)
    }

    @Test
    fun `limit is only enforced when max is set`() {
        assertFalse(isContextLimitReached(tokens = 200_000, maxTokens = null))
        assertFalse(isContextLimitReached(tokens = 199_999, maxTokens = 200_000))
        assertTrue(isContextLimitReached(tokens = 200_000, maxTokens = 200_000))
        assertTrue(isContextLimitReached(tokens = 250_000, maxTokens = 200_000))
    }

    @Test
    fun `unknown usage never blocks sending`() {
        assertFalse(isContextLimitReached(tokens = null, maxTokens = 200_000))
    }
}
