package me.rerere.rikkahub.data.ai.bridge

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.*
import org.junit.Test

class BridgeMessagesTest {
    @Test
    fun `target preset messages retain order and roles`() {
        val actual = listOf(UIMessage.user("question"), UIMessage.assistant("answer")).map(BridgeMessages::plain)
        assertEquals(listOf("user", "assistant"), actual.map { it.role })
        assertEquals(listOf("question", "answer"), actual.map { it.content })
    }

    @Test
    fun `unsupported presets fail before dispatch instead of silently dropping content`() {
        assertThrows(IllegalArgumentException::class.java) { BridgeMessages.plain(UIMessage.system("system")) }
        assertThrows(IllegalArgumentException::class.java) {
            BridgeMessages.plain(UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Image("local:image"))))
        }
    }

    @Test
    fun `provider secrets remain in the host and only an opaque reference crosses the bridge`() {
        val original = UIMessage.assistant("answer").copy(parts = listOf(UIMessagePart.Text("answer", buildJsonObject { put("secret", "private") })))
        val wire = BridgeMessages.encode(original, "opaque")
        assertFalse(BridgeJson.encodeToString(BridgeMessage.serializer(), wire).contains("private"))
        assertEquals(original, BridgeMessages.decode(listOf(wire)) { if (it == "opaque") original else null }.single())
    }

    @Test
    fun `tool results attach to the exact previous call`() {
        val assistant = BridgeMessage("assistant", toolCalls = listOf(BridgeToolCall("c1", function = BridgeFunction("read", "{}"))))
        val result = BridgeMessages.decode(listOf(assistant, BridgeMessage("tool", "found", toolCallId = "c1"))).single()
        assertEquals("found", (result.getTools().single().output.single() as UIMessagePart.Text).text)
        assertTrue(result.getTools().single().isExecuted)
    }
}
