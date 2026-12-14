package me.rerere.rikkahub.service

import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.toMessageNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class ChatReplyTargetTest {
    private val prompt = UIMessage.user("Write a story")
    private val reply = UIMessage.assistant("Once upon")
    private val node = reply.toMessageNode()
    private val chat = Conversation(
        assistantId = Uuid.random(),
        messageNodes = listOf(prompt.toMessageNode(), node),
    )

    @Test
    fun `continue keeps the assistant in history and writes to its original node`() {
        assertTrue(chat.canContinueMessage(reply.id))
        val target = replyTargetOf(chat, regenerateNodeId = null)
        assertEquals(listOf(prompt, reply), target.history)
        assertEquals(reply.id, target.continuedMessageId)
        assertEquals(node.id, target.nodeId)
    }

    @Test
    fun `continue never replays an unfinished tool call`() {
        val call = UIMessagePart.Tool(toolCallId = "1", toolName = "test", input = "{}")
        val interrupted = reply.copy(parts = reply.parts + call)
        val conversation = chat.copy(messageNodes = listOf(interrupted.toMessageNode()))
        assertFalse(conversation.canContinueMessage(interrupted.id))
    }

    @Test
    fun `regenerate excludes the assistant instead of continuing it`() {
        val target = replyTargetOf(chat, regenerateNodeId = node.id)
        assertEquals(listOf(prompt), target.history)
        assertNull(target.continuedMessageId)
    }

    @Test
    fun `continuation rejects archived chats and stale or non assistant targets`() {
        assertFalse(chat.copy(isArchived = true).canContinueMessage(reply.id))
        val next = UIMessage.user("New question")
        val advanced = chat.copy(messageNodes = chat.messageNodes + next.toMessageNode())
        assertFalse(advanced.canContinueMessage(reply.id))
        assertFalse(advanced.canContinueMessage(next.id))
        val other = UIMessage.assistant("Another answer")
        val switched = node.copy(messages = listOf(reply, other), selectIndex = 1)
        val branch = chat.copy(messageNodes = listOf(prompt.toMessageNode(), switched))
        assertFalse(branch.canContinueMessage(reply.id))
        assertTrue(branch.canContinueMessage(other.id))
    }
}
