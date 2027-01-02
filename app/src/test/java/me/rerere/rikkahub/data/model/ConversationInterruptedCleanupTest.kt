package me.rerere.rikkahub.data.model

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class ConversationInterruptedCleanupTest {

    private fun conversationOf(vararg messages: UIMessage) = Conversation(
        assistantId = Uuid.random(),
        messageNodes = messages.map { MessageNode(id = Uuid.random(), messages = listOf(it), selectIndex = 0) },
    )

    @Test
    fun `settleInterruptedTools settles every dangling tool across nodes and closes reasoning`() {
        val m1 = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(
                UIMessagePart.Tool(
                    toolCallId = "call_1",
                    toolName = "workspace_shell",
                    input = "{}",
                    approvalState = ToolApprovalState.Pending(),
                ),
                UIMessagePart.Reasoning(reasoning = "thinking...", finishedAt = null),
            ),
        )
        val m2 = UIMessage.user("queued follow-up")
        val m3 = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(
                UIMessagePart.Tool(
                    toolCallId = "call_2",
                    toolName = "workspace_write_file",
                    input = "{}",
                    approvalState = ToolApprovalState.Pending(),
                ),
            ),
        )

        val cleaned = conversationOf(m1, m2, m3).settleInterruptedTools("Stopped by test")
        val tools = cleaned.currentMessages.flatMap { it.getTools() }
        assertEquals(2, tools.size)
        assertTrue("No unexecuted tool calls may remain in provider history", tools.all { it.isExecuted })
        assertFalse(cleaned.isAwaitingToolApproval)
        assertTrue(cleaned.currentMessages.all { msg ->
            msg.parts.filterIsInstance<UIMessagePart.Reasoning>().none { it.finishedAt == null }
        })
        assertEquals("queued follow-up", cleaned.currentMessages[1].toText())
    }

    @Test
    fun `withoutEmptyAssistantNodes drops blank assistant placeholders`() {
        val cleaned = conversationOf(
            UIMessage.user("go"),
            UIMessage(role = MessageRole.ASSISTANT, parts = emptyList()),
            UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("ok"))),
        ).withoutEmptyAssistantNodes()
        assertEquals(2, cleaned.messageNodes.size)
        assertEquals(MessageRole.USER, cleaned.messageNodes[0].role)
        assertEquals(MessageRole.ASSISTANT, cleaned.messageNodes[1].role)
    }

    @Test
    fun `truncateAfterLastUserTurn keeps last user message and drops later attempts`() {
        val u1 = UIMessage.user("first")
        val a1 = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("a1")))
        val u2 = UIMessage.user("second")
        val a2 = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("broken half")))
        val base = conversationOf(u1, a1, u2, a2)
        val ownerNodeId = base.messageNodes.last().id
        val withTodos = base.copy(todos = listOf(TodoItem(content = "task")), todosOwnerNodeId = ownerNodeId)

        val result = withTodos.truncateAfterLastUserTurn()
        assertNotNull(result)
        val (next, ownerRemoved) = result!!
        assertTrue(ownerRemoved)
        assertEquals(3, next.messageNodes.size)
        assertEquals("second", next.messageNodes.last().currentMessage.toText())
        assertTrue(next.todos.isEmpty())
    }
}
