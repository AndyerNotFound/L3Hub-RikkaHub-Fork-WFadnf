package me.rerere.rikkahub.data.model

import kotlinx.datetime.LocalDateTime
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class TokenBreakdownTest {
    private fun conversation(vararg nodes: MessageNode) = Conversation(
        assistantId = Uuid.random(),
        messageNodes = nodes.toList(),
    )

    @Test
    fun `selected branch and latest measured step drive the board even while streaming`() {
        val selected = UIMessage.assistant("answer").copy(
            usage = TokenUsage(promptTokens = 150_000, completionTokens = 81_000),
            lastUsage = TokenUsage(promptTokens = 70_000, completionTokens = 40_000, cachedTokens = 30_000),
        )
        val other = UIMessage.assistant("other").copy(usage = TokenUsage(promptTokens = 99_000))
        val chat = conversation(
            UIMessage.user("ask").toMessageNode(),
            MessageNode(messages = listOf(selected, other), selectIndex = 0),
            UIMessage.user("字".repeat(100)).toMessageNode(),
            UIMessage.assistant("pending").toMessageNode(),
        )
        val current = requireNotNull(chat.currentTokenBreakdown())
        assertEquals(chat.lastContextTokens(), current.promptTotal)
        assertEquals(70_000, current.promptTotal)
        assertEquals(30_000, current.cachedTokens)
        assertEquals(40_000, current.completionTotal)
        assertEquals(1, current.promptBuckets.single { it.destination == TokenDestination.INPUT }.tokens)
        assertTrue(current.promptBuckets.none { it.destination == TokenDestination.HISTORY })
    }

    @Test
    fun `retained reply becomes valid only after continuation and excludes compressed history`() {
        val summary = UIMessage.user("summary").copy(
            isContextCheckpoint = true, createdAt = LocalDateTime(2026, 1, 1, 0, 2),
        )
        val reply = UIMessage.assistant("answer").copy(
            createdAt = LocalDateTime(2026, 1, 1, 0, 1),
            lastUsage = TokenUsage(promptTokens = 200, completionTokens = 50),
        )
        fun chatWith(tail: UIMessage) = conversation(
            UIMessage.user("字".repeat(300)).toMessageNode(), summary.toMessageNode(), tail.toMessageNode(),
        )
        assertNull(chatWith(reply).currentTokenBreakdown())
        assertNull(chatWith(reply.copy(finishedAt = summary.createdAt)).currentTokenBreakdown())
        val continued = reply.copy(finishedAt = LocalDateTime(2026, 1, 1, 0, 3))
        val current = requireNotNull(chatWith(continued).currentTokenBreakdown())
        assertEquals(listOf(TokenBucket(TokenDestination.SYSTEM, 200)), current.promptBuckets)
        assertEquals(50, current.completionTotal)
    }

    @Test
    fun `only text after the final tool result is current output`() {
        val message = UIMessage.assistant("").copy(
            parts = listOf(
                UIMessagePart.Reasoning("earlier"),
                UIMessagePart.Tool(toolCallId = "1", toolName = "search", input = "{}", output = listOf(UIMessagePart.Text("ok"))),
                UIMessagePart.Text("final"),
            ),
            lastUsage = TokenUsage(promptTokens = 100, completionTokens = 20),
        )
        val current = requireNotNull(conversation(message.toMessageNode()).currentTokenBreakdown())
        assertTrue(current.promptBuckets.any { it.destination == TokenDestination.REASONING })
        assertTrue(current.promptBuckets.any { it.destination == TokenDestination.TOOL })
        assertEquals(listOf(TokenBucket(TokenDestination.OUTPUT, 20)), current.completionBuckets)
    }

    @Test
    fun `prompt buckets always add up to the provider total`() {
        val messages = listOf(
            UIMessage.user("hello world"),
            UIMessage.assistant("a long answer"),
            UIMessage(
                role = MessageRole.ASSISTANT,
                parts = listOf(
                    UIMessagePart.Tool(
                        toolCallId = "1",
                        toolName = "search",
                        input = """{"q":"kotlin"}""",
                        output = listOf(UIMessagePart.Text("result text")),
                    ),
                ),
                usage = TokenUsage(promptTokens = 1_000, completionTokens = 120),
                lastUsage = TokenUsage(promptTokens = 1_000, completionTokens = 120),
            ),
        )

        val breakdown = buildTokenBreakdown(messages, messages.last().lastUsage!!)

        assertEquals(1_000, breakdown.promptBuckets.sumOf { it.tokens })
        assertEquals(120, breakdown.completionBuckets.sumOf { it.tokens })
        assertTrue(breakdown.promptBuckets.any { it.destination == TokenDestination.SYSTEM })
        assertTrue(breakdown.promptBuckets.any { it.destination == TokenDestination.TOOL })
    }

    @Test
    fun `scales content estimates down when they exceed the real prompt`() {
        val messages = listOf(
            UIMessage.user("字".repeat(10_000)),
            UIMessage.assistant("ok"),
        )

        val breakdown = buildTokenBreakdown(
            messages,
            TokenUsage(promptTokens = 100, completionTokens = 10),
        )

        assertEquals(100, breakdown.promptBuckets.sumOf { it.tokens })
        assertTrue(breakdown.promptBuckets.none { it.destination == TokenDestination.SYSTEM })
    }

    @Test
    fun `splits completion into thinking and reply`() {
        val message = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(
                UIMessagePart.Reasoning("think"),
                UIMessagePart.Text("answer"),
            ),
            usage = TokenUsage(promptTokens = 10, completionTokens = 100),
            lastUsage = TokenUsage(promptTokens = 10, completionTokens = 100),
        )

        val breakdown = buildTokenBreakdown(listOf(message), message.lastUsage!!)

        val thinking = breakdown.completionBuckets.first { it.destination == TokenDestination.REASONING }
        val reply = breakdown.completionBuckets.first { it.destination == TokenDestination.OUTPUT }
        assertEquals(50, thinking.tokens)
        assertEquals(50, reply.tokens)
    }

    @Test
    fun `cached tokens are a subset of prompt tokens`() {
        val message = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Text("answer")),
            usage = TokenUsage(promptTokens = 100, completionTokens = 10, cachedTokens = 500),
        )

        val breakdown = buildTokenBreakdown(listOf(message), message.usage!!)

        assertEquals(100, breakdown.cachedTokens)
        assertEquals(100, breakdown.promptBuckets.sumOf { it.tokens })
    }

    @Test
    fun `empty usage produces no buckets`() {
        val breakdown = buildTokenBreakdown(emptyList(), TokenUsage())

        assertTrue(!breakdown.hasUsage)
        assertTrue(breakdown.promptBuckets.isEmpty())
        assertTrue(breakdown.completionBuckets.isEmpty())
    }
}
