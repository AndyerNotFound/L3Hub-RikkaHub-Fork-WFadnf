package me.rerere.rikkahub.service

import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.limitContext
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.insertContextCheckpoint
import me.rerere.rikkahub.data.model.toMessageNode
import me.rerere.rikkahub.data.model.withoutUnresumableToolCalls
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
        val done = UIMessagePart.Tool(toolCallId = "1", toolName = "test", input = "{}", executionCompleted = true)
        val partial = UIMessagePart.Tool(toolCallId = "2", toolName = "test", input = "{")
        val interrupted = reply.copy(parts = reply.parts + done + partial)
        val conversation = chat.upsertMessage(node.id, interrupted)
        assertTrue(conversation.canContinueMessage(interrupted.id))
        val request = requireNotNull(conversation.forContinuation(interrupted.id)).withoutUnresumableToolCalls()
        val target = replyTargetOf(request, regenerateNodeId = null)
        assertEquals(node.id, target.nodeId)
        assertEquals(reply.id, target.continuedMessageId)
        assertEquals(reply.parts + done, target.history.last().parts)
        assertEquals(interrupted, conversation.currentMessages.last())
    }

    @Test
    fun `trailing checkpoint leaves the button on the reply and starts a new node after the summary`() {
        val compressed = requireNotNull(chat.insertContextCheckpoint(node.id, "summary"))
        val checkpoint = compressed.messageNodes.last()
        assertEquals(1, compressed.continuationIndex())
        assertFalse(compressed.canContinueMessage(checkpoint.currentMessage.id))
        val request = requireNotNull(compressed.forContinuation(reply.id))
        val target = replyTargetOf(request, regenerateNodeId = null)
        assertNull(target.continuedMessageId)
        assertEquals(listOf(checkpoint.currentMessage), target.history.limitContext(0))
        val next = UIMessage.assistant("a time")
        val updated = compressed.upsertMessage(target.nodeId, next)
        assertEquals(compressed.messageNodes, updated.messageNodes.dropLast(1))
        assertTrue(updated.canContinueMessage(next.id))
        assertNull(updated.forContinuation(reply.id))
    }

    @Test
    fun `continue never skips a new user turn or consumes an approval`() {
        val next = UIMessage.user("next").toMessageNode()
        val advanced = chat.copy(messageNodes = chat.messageNodes + next)
        assertNull(advanced.insertContextCheckpoint(next.id, "summary")?.forContinuation(reply.id))
        val call = UIMessagePart.Tool(toolCallId = "1", toolName = "test", input = "{}")
        val states = listOf(ToolApprovalState.Pending(), ToolApprovalState.Approved, ToolApprovalState.Answered("yes"))
        for (state in states) {
            val waiting = reply.copy(parts = reply.parts + call.copy(approvalState = state))
            val conversation = chat.upsertMessage(node.id, waiting)
            assertFalse(conversation.canContinueMessage(waiting.id))
            assertNull(conversation.forContinuation(waiting.id))
        }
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
