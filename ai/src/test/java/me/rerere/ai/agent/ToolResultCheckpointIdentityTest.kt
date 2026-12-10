package me.rerere.ai.agent

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ToolResultCheckpointIdentityTest {
    private fun call(name: String = "write", input: String = "{}") = UIMessagePart.Tool("same", name, input)

    @Test
    fun `a reused protocol ID with different arguments or tool name is not restored into the local slot`() {
        val initial = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(call()))
        val checkpoint = ToolResultCheckpoint().apply {
            record(initial.copy(parts = listOf(call().copy(output = listOf(UIMessagePart.Text("completed")), executionCompleted = true))))
        }
        for (changed in listOf(call(name = "other"), call(input = "{\"new\":true}"))) {
            val latest = initial.copy(parts = listOf(changed))
            val restored = checkNotNull(checkpoint.recover(latest))
            assertEquals(latest, restored)
            assertFalse(restored.getTools().single().isExecuted)
        }
    }

    @Test
    fun `short buffered frames are restored only when their existing local call signatures still match`() {
        val initial = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(call()))
        val completed = initial.copy(parts = listOf(
            call().copy(output = listOf(UIMessagePart.Text("completed")), executionCompleted = true),
            UIMessagePart.Text("later part"),
        ))
        val checkpoint = ToolResultCheckpoint().apply { record(completed) }
        assertEquals(completed, checkpoint.recover(initial))
        val edited = initial.copy(parts = listOf(call(input = "{\"new\":true}")))
        assertEquals(edited, checkpoint.recover(edited))
        val delivered = initial.copy(parts = listOf(call().copy(output = listOf(UIMessagePart.Text("newer delivered")))))
        assertEquals(delivered, checkpoint.recover(delivered))
    }

    @Test
    fun `rejected response checkpoint discards undelivered preview calls but keeps completed prior rounds`() {
        val completed = call().copy(output = listOf(UIMessagePart.Text("already done")), executionCompleted = true)
        val base = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(completed, UIMessagePart.Text("prior text")))
        val preview = base.copy(parts = base.parts + UIMessagePart.Tool("new", "write", "{}"))
        val checkpoint = ToolResultCheckpoint().apply { rejectToolCallAttempt(base) }
        assertEquals(base, checkpoint.recover(preview))
        assertEquals(base, checkpoint.recover(null))
    }

    @Test
    fun `a rejected checkpoint does not overwrite another reply and normal record resets rejection`() {
        val base = UIMessage(role = MessageRole.ASSISTANT, parts = emptyList())
        val other = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("another reply")))
        val checkpoint = ToolResultCheckpoint().apply { rejectToolCallAttempt(base) }
        assertEquals(other, checkpoint.recover(other))
        val completed = base.copy(parts = listOf(call().copy(executionCompleted = true)))
        checkpoint.record(completed)
        val latest = completed.copy(parts = completed.parts + UIMessagePart.Text("newer text"))
        assertEquals(latest, checkpoint.recover(latest))
    }
}
