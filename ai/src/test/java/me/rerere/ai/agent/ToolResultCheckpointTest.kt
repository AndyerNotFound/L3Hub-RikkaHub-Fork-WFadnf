package me.rerere.ai.agent

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolResultCheckpointTest {
    private fun call(name: String, id: String = name) = UIMessagePart.Tool(
        toolCallId = id, toolName = name, input = "{}", approvalState = ToolApprovalState.Approved,
    )

    @Test
    fun `an unused checkpoint leaves the latest message alone`() {
        val checkpoint = ToolResultCheckpoint()
        val latest = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("partial")))
        assertNull(checkpoint.recover(null))
        assertSame(latest, checkpoint.recover(latest))
    }

    @Test
    fun `recovery restores completed calls without overwriting newer text`() {
        val call = call("write")
        val initial = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(call))
        val completed = call.copy(output = listOf(UIMessagePart.Text("saved")), executionCompleted = true)
        val checkpoint = ToolResultCheckpoint().apply { record(initial.copy(parts = listOf(completed))) }
        val latest = initial.copy(parts = initial.parts + UIMessagePart.Text("newer continuation"))

        val restored = checkNotNull(checkpoint.recover(latest))
        assertEquals(completed, restored.parts[0])
        assertEquals(UIMessagePart.Text("newer continuation"), restored.parts[1])
        assertEquals(initial.id, restored.id)
    }

    @Test
    fun `a checkpoint supplies a message when none of its buffered frames arrived`() {
        val completed = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(call("silent").copy(executionCompleted = true)),
        )
        val checkpoint = ToolResultCheckpoint().apply { record(completed) }
        assertSame(completed, checkpoint.recover(null))
        assertTrue((checkNotNull(checkpoint.recover(null)).parts.single() as UIMessagePart.Tool).isExecuted)
    }

    @Test
    fun `recovery targets the local part even when external call ids repeat`() {
        val first = call("first", id = "")
        val second = call("second", id = "")
        val original = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(first, second))
        val checkpoint = ToolResultCheckpoint().apply {
            record(original.copy(parts = listOf(first, second.copy(executionCompleted = true))))
        }

        val restored = checkNotNull(checkpoint.recover(original))
        assertFalse((restored.parts[0] as UIMessagePart.Tool).isExecuted)
        assertTrue((restored.parts[1] as UIMessagePart.Tool).isExecuted)
    }

    @Test
    fun `recovery does not replace an already delivered result or another message`() {
        val call = call("write")
        val initial = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(call))
        val checkpoint = ToolResultCheckpoint().apply {
            record(initial.copy(parts = listOf(call.copy(executionCompleted = true))))
        }
        val latest = initial.copy(parts = listOf(call.copy(output = listOf(UIMessagePart.Text("delivered")))))
        assertEquals(latest, checkpoint.recover(latest))
        val other = UIMessage(role = MessageRole.ASSISTANT, parts = emptyList())
        assertSame(other, checkpoint.recover(other))
    }
}
