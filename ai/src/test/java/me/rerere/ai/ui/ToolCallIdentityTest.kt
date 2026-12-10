package me.rerere.ai.ui

import kotlinx.serialization.json.JsonPrimitive
import me.rerere.ai.core.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import kotlin.uuid.Uuid

class ToolCallIdentityTest {
    private fun call(id: String, input: String = "{}") = UIMessagePart.Tool(id, "write", input)

    @Test
    fun `protocol IDs are preserved exactly and blank IDs are rejected`() {
        assertEquals("original-id", requireProtocolToolCallId("original-id"))
        for (id in listOf(null, "", " ", "\n\t")) {
            assertThrows(InvalidToolCallIdentityException::class.java) { requireProtocolToolCallId(id) }
        }
    }

    @Test
    fun `uniqueness covers completed pending and separated rounds in the same message`() {
        val first = call("same").copy(output = listOf(UIMessagePart.Text("saved")))
        for (second in listOf(call("same"), first.copy(input = "{\"new\":true}"))) {
            assertThrows(InvalidToolCallIdentityException::class.java) {
                requireUniqueToolCallIds(listOf(first, UIMessagePart.Text("next round"), second))
            }
        }
        requireUniqueToolCallIds(listOf(first, call("other")))
    }

    @Test
    fun `a local address updates only one part even if legacy protocol IDs repeat`() {
        val message = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(call(""), call("")))
        val location = ToolCallLocation(message.id, 1)
        val updated = checkNotNull(message.updateToolAt(location) { it.copy(executionCompleted = true) })
        assertFalse((updated.parts[0] as UIMessagePart.Tool).isExecuted)
        assertEquals(true, (updated.parts[1] as UIMessagePart.Tool).isExecuted)
        assertFalse(message.getTools().any { it.isExecuted })
    }

    @Test
    fun `local addresses cannot update another message non-tool slot or invalid index`() {
        val message = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("text"), call("a")))
        for (location in listOf(
            ToolCallLocation(Uuid.random(), 1), ToolCallLocation(message.id, 0),
            ToolCallLocation(message.id, -1), ToolCallLocation(message.id, 2),
        )) {
            assertNull(message.updateToolAt(location) { error("Wrong target") })
        }
    }

    @Test
    fun `invalid identity diagnostics never quote the upstream protocol ID`() {
        val secretId = "upstream-sensitive-identifier"
        val error = assertThrows(InvalidToolCallIdentityException::class.java) {
            requireUniqueToolCallIds(listOf(call(secretId), call(secretId)))
        }
        assertFalse(error.message.orEmpty().contains(secretId))
    }

    @Test
    fun `local message and part addressing survives serialization`() {
        val original = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(call("raw-id")))
        val restored = me.rerere.ai.util.json.let {
            it.decodeFromString(UIMessage.serializer(), it.encodeToString(UIMessage.serializer(), original))
        }
        val updated = checkNotNull(restored.updateToolAt(ToolCallLocation(original.id, 0)) {
            it.copy(output = listOf(UIMessagePart.Text("ok", metadata = kotlinx.serialization.json.buildJsonObject {
                put("seen", JsonPrimitive(true))
            })))
        })
        assertEquals("raw-id", updated.getTools().single().toolCallId)
    }
}
