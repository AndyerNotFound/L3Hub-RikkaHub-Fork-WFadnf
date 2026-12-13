package me.rerere.ai.ui

import me.rerere.ai.core.TokenUsage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MessageInputTokensTest {
    @Test
    fun `context thresholds use the last request input without output or accumulated usage`() {
        val message = UIMessage.assistant("reply").copy(
            usage = TokenUsage(promptTokens = 300_000, completionTokens = 90_000),
            lastUsage = TokenUsage(promptTokens = 70_000, completionTokens = 40_000),
        )

        assertEquals(70_000, message.contextTokens())
        assertEquals(40_000, message.lastRequestUsage()?.completionTokens)
        assertEquals(300_000, message.usage?.promptTokens)
    }

    @Test
    fun `legacy usage fallback still excludes output`() {
        val message = UIMessage.assistant("reply").copy(
            usage = TokenUsage(promptTokens = 7_000, completionTokens = 40_000),
        )

        assertEquals(7_000, message.contextTokens())
    }

    @Test
    fun `cached input is not added to prompt again`() {
        val message = UIMessage.assistant("reply").copy(
            lastUsage = TokenUsage(
                promptTokens = 80_000,
                cachedTokens = 60_000,
                cacheWriteTokens = 10_000,
                completionTokens = 30_000,
            ),
        )

        assertEquals(80_000, message.contextTokens())
    }

    @Test
    fun `zero input and unknown usage remain distinct`() {
        assertNull(UIMessage.assistant("reply").contextTokens())
        val message = UIMessage.assistant("reply").copy(
            usage = TokenUsage(promptTokens = 100_000),
            lastUsage = TokenUsage(completionTokens = 200_000),
        )

        assertEquals(0, message.contextTokens())
    }
}
