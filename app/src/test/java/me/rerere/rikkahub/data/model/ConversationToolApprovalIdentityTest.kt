package me.rerere.rikkahub.data.model

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.uuid.Uuid

class ConversationToolApprovalIdentityTest {
    private fun call(id: String = "shared", state: ToolApprovalState = ToolApprovalState.Pending()) =
        UIMessagePart.Tool(id, "write", "{}", approvalState = state)

    private fun message(vararg calls: UIMessagePart.Tool) = UIMessage(role = MessageRole.ASSISTANT, parts = calls.toList())
    private fun conversation(vararg nodes: MessageNode) = Conversation.ofId(Uuid.random()).copy(messageNodes = nodes.toList())

    @Test
    fun `approval updates only the selected pending part not hidden branches or historical completed tools`() {
        val completed = message(call().copy(output = listOf(UIMessagePart.Text("saved")), executionCompleted = true))
        val hidden = message(call())
        val pending = message(call())
        val first = completed.toMessageNode()
        val second = MessageNode(messages = listOf(hidden, pending), selectIndex = 1)
        val original = conversation(first, second)
        val updated = checkNotNull(original.withToolApproval("shared", ToolApprovalState.Approved))
        assertEquals(first, updated.messageNodes[0])
        assertEquals(hidden, updated.messageNodes[1].messages[0])
        assertEquals(ToolApprovalState.Approved, updated.messageNodes[1].messages[1].getTools().single().approvalState)
        assertEquals(1, updated.messageNodes[1].selectIndex)
        assertEquals(ToolApprovalState.Pending(), original.messageNodes[1].currentMessage.getTools().single().approvalState)
    }

    @Test
    fun `two pending calls with the same ID in one message are ambiguous and unchanged`() {
        val original = conversation(message(call(), call()).toMessageNode())
        assertNull(original.withToolApproval("shared", ToolApprovalState.Approved))
        assertEquals(listOf(ToolApprovalState.Pending(), ToolApprovalState.Pending()), original.currentMessages.single().getTools().map { it.approvalState })
    }

    @Test
    fun `two pending calls with the same ID in different selected messages are ambiguous`() {
        val original = conversation(message(call()).toMessageNode(), message(call()).toMessageNode())
        assertNull(original.withToolApproval("shared", ToolApprovalState.Denied("no")))
    }

    @Test
    fun `approval and question answers use the same single-target path`() {
        val pending = message(call("target"), call("other"))
        val original = conversation(pending.toMessageNode())
        for (decision in listOf(ToolApprovalState.Approved, ToolApprovalState.Denied("no"), ToolApprovalState.Answered("answer"))) {
            val updated = checkNotNull(original.withToolApproval("target", decision))
            assertEquals(decision, updated.currentMessages.single().getTools()[0].approvalState)
            assertEquals(ToolApprovalState.Pending(), updated.currentMessages.single().getTools()[1].approvalState)
        }
    }

    @Test
    fun `blank unknown or stale approval IDs do not mutate the conversation`() {
        for (id in listOf("", " ", "unknown")) {
            val original = conversation(message(call()).toMessageNode())
            assertNull(original.withToolApproval(id, ToolApprovalState.Approved))
        }
        val answered = conversation(message(call(state = ToolApprovalState.Answered("done"))).toMessageNode())
        assertNull(answered.withToolApproval("shared", ToolApprovalState.Approved))
    }
}
