package me.rerere.rikkahub.data.ai.bridge

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.ToolApprovalState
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

    @Test
    fun `archival frames preserve approved rich output and provider message identity`() {
        val original = UIMessage.assistant("answer").copy(parts = listOf(
            UIMessagePart.Tool("c1", "read", "{}", listOf(UIMessagePart.Image("local:image")), ToolApprovalState.Approved),
        ))
        val wire = BridgeMessages.encode(original, original.id.toString())
        val decoded = BridgeMessages.decode(listOf(wire, BridgeMessage("tool", "summary", toolCallId = "c1")), listOf(original)).single()
        assertEquals(original, decoded)
    }

    @Test
    fun `reused tool ids retain decisions per occurrence without granting changed arguments`() {
        val denied = UIMessagePart.Tool("same", "write", "{\"path\":\"a\"}", listOf(UIMessagePart.Text("denied")), ToolApprovalState.Denied("no"))
        val approved = denied.copy(output = listOf(UIMessagePart.Text("done")), approvalState = ToolApprovalState.Approved)
        val messages = listOf(denied, approved).map { UIMessage(role = MessageRole.ASSISTANT, parts = listOf(it)) }
        val wire = messages.map { BridgeMessages.encode(it) }
        val decoded = BridgeMessages.decode(wire, messages)
        assertEquals(listOf(denied, approved), decoded.flatMap { it.getTools() })
        val changed = BridgeMessages.decode(listOf(BridgeMessage("assistant", toolCalls = listOf(
            BridgeToolCall("same", function = BridgeFunction("write", "{\"path\":\"b\"}")),
        ))), messages).single().getTools().single()
        assertEquals(ToolApprovalState.Auto, changed.approvalState)
        assertFalse(changed.isExecuted)
    }
}
