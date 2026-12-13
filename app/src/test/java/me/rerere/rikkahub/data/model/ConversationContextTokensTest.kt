package me.rerere.rikkahub.data.model

import kotlinx.datetime.LocalDateTime
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.uuid.Uuid

class ConversationContextTokensTest {
    private fun conversation(vararg messages: UIMessage) = Conversation(
        assistantId = Uuid.random(),
        messageNodes = messages.map { it.toMessageNode() },
    )

    private fun at(minute: Int) = LocalDateTime(2026, 1, 1, 0, minute)

    private fun assistantMessage(
        minute: Int,
        usage: TokenUsage? = null,
        lastUsage: TokenUsage? = null,
    ) = UIMessage(
        role = MessageRole.ASSISTANT,
        parts = emptyList(),
        createdAt = at(minute),
        usage = usage,
        lastUsage = lastUsage,
    )

    @Test
    fun `uses the last request of the last reply instead of accumulated usage`() {
        val conversation = conversation(
            UIMessage.user("hi"),
            assistantMessage(
                1,
                usage = TokenUsage(promptTokens = 15_000, completionTokens = 140),
                lastUsage = TokenUsage(promptTokens = 7_500, completionTokens = 100),
            ),
        )

        assertEquals(7_600, conversation.lastContextTokens())
        assertEquals(TokenUsage(promptTokens = 7_500, completionTokens = 100), conversation.lastContextUsage())
    }

    @Test
    fun `falls back to usage for messages without last usage`() {
        val conversation = conversation(
            assistantMessage(1, usage = TokenUsage(promptTokens = 7_000, completionTokens = 100)),
        )

        assertEquals(7_100, conversation.lastContextTokens())
        assertEquals(TokenUsage(promptTokens = 7_000, completionTokens = 100), conversation.lastContextUsage())
    }

    @Test
    fun `returns null when compressed after the last reply`() {
        val conversation = conversation(
            assistantMessage(1, lastUsage = TokenUsage(promptTokens = 7_500, completionTokens = 100)),
            UIMessage.user("summary").copy(createdAt = at(2), isContextCheckpoint = true),
        )

        assertNull(conversation.lastContextTokens())
        assertNull(conversation.lastContextUsage())
    }

    @Test
    fun `usage of a reply kept from before the checkpoint is ignored`() {
        // 压缩把检查点插在保留的尾部消息之前：这些回复比检查点旧，usage 覆盖的是压缩前的上下文
        val conversation = conversation(
            UIMessage.user("old").copy(createdAt = at(0)),
            UIMessage.user("summary").copy(createdAt = at(3), isContextCheckpoint = true),
            assistantMessage(1, lastUsage = TokenUsage(promptTokens = 7_500, completionTokens = 100)),
            UIMessage.user("hi").copy(createdAt = at(4)),
        )

        assertNull(conversation.lastContextTokens())
        assertNull(conversation.lastContextUsage())
    }

    @Test
    fun `reply continued after the checkpoint is used even if it started earlier`() {
        // 续写复用同一条助手消息，但每一步都会刷新 finishedAt
        val continued = assistantMessage(
            1,
            lastUsage = TokenUsage(promptTokens = 2_500, completionTokens = 100),
        ).copy(finishedAt = at(3))
        val conversation = conversation(
            UIMessage.user("summary").copy(createdAt = at(2), isContextCheckpoint = true),
            continued,
        )

        assertEquals(2_600, conversation.lastContextTokens())
        assertEquals(TokenUsage(promptTokens = 2_500, completionTokens = 100), conversation.lastContextUsage())
    }

    @Test
    fun `reply after the checkpoint is used`() {
        val conversation = conversation(
            UIMessage.user("summary").copy(createdAt = at(1), isContextCheckpoint = true),
            UIMessage.user("hi").copy(createdAt = at(2)),
            assistantMessage(3, lastUsage = TokenUsage(promptTokens = 1_900, completionTokens = 100)),
        )

        assertEquals(2_000, conversation.lastContextTokens())
    }

    @Test
    fun `pending reply without usage keeps the preceding measured request`() {
        val usage = TokenUsage(promptTokens = 20_000, completionTokens = 2_000)
        val conversation = conversation(
            assistantMessage(1, lastUsage = usage),
            UIMessage.user("next").copy(createdAt = at(2)),
            assistantMessage(3),
        )

        assertEquals(usage, conversation.lastContextUsage())
    }

    @Test
    fun `input and output use only the selected message branch`() {
        val selected = TokenUsage(promptTokens = 1_000, completionTokens = 200)
        val node = MessageNode(
            messages = listOf(
                assistantMessage(1, lastUsage = TokenUsage(promptTokens = 90_000, completionTokens = 40_000)),
                assistantMessage(2, lastUsage = selected),
            ),
            selectIndex = 1,
        )
        val conversation = Conversation(assistantId = Uuid.random(), messageNodes = listOf(node))

        assertEquals(selected, conversation.lastContextUsage())
    }

    @Test
    fun `streaming request without a finish time retains separate input and output`() {
        val usage = TokenUsage(promptTokens = 3_000, completionTokens = 512)
        val conversation = conversation(assistantMessage(1, lastUsage = usage))

        assertEquals(usage, conversation.lastContextUsage())
        assertEquals(3_512, conversation.lastContextTokens())
    }

    @Test
    fun `latest request with zero output does not inherit previous output`() {
        val current = TokenUsage(promptTokens = 5_000)
        val conversation = conversation(
            assistantMessage(1, lastUsage = TokenUsage(promptTokens = 1_000, completionTokens = 20_000)),
            assistantMessage(2, lastUsage = current),
        )

        assertEquals(current, conversation.lastContextUsage())
        assertEquals(0, conversation.lastContextUsage()?.completionTokens)
    }

    @Test
    fun `returns null without any reply`() {
        assertNull(conversation(UIMessage.user("hi")).lastContextTokens())
        assertNull(conversation(UIMessage.user("hi")).lastContextUsage())
    }

    /** 模型循环手里那条回复比会话里的新，判断门限要按它算 */
    @Test
    fun `list usage follows the live reply`() {
        val sessionReply = assistantMessage(1, lastUsage = TokenUsage(1_000, 100))
        val liveReply = assistantMessage(2, lastUsage = TokenUsage(3_000, 200))
        val live = listOf(UIMessage.user("hi"), sessionReply, liveReply)

        assertEquals(3_200, live.lastContextTokens())
    }

    @Test
    fun `list usage ignores replies before the checkpoint`() {
        val live = listOf(
            assistantMessage(1, lastUsage = TokenUsage(7_500, 100)),
            UIMessage.user("summary").copy(createdAt = at(2), isContextCheckpoint = true),
            UIMessage.user("hi").copy(createdAt = at(3)),
        )

        assertNull(live.lastContextTokens())
    }
}
