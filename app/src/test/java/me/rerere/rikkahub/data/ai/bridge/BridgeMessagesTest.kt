package me.rerere.rikkahub.data.ai.bridge

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.hasToolError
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

    @Test
    fun `approval and rich output update only the latest invocation of a reused call id`() {
        val previous = UIMessagePart.Tool("same", "write", "{\"path\":\"a\"}",
            listOf(UIMessagePart.Text("denied")), ToolApprovalState.Denied("no"))
        val current = previous.copy(input = "{ \"path\": \"a\" }", output = emptyList(),
            approvalState = ToolApprovalState.Auto, metadata = buildJsonObject { put("source", "provider") })
        val messages = listOf(previous, current).map { UIMessage(role = MessageRole.ASSISTANT, parts = listOf(it)) }
        val expected = current.copy(input = "{\"path\":\"a\"}")
        val pending = BridgeMessages.updateLastTool(messages, expected) { it.copy(approvalState = ToolApprovalState.Pending) }
        assertEquals(previous, pending.first().getTools().single())
        assertEquals(ToolApprovalState.Pending, pending.last().getTools().single().approvalState)
        val completed = BridgeMessages.updateLastTool(pending, expected) {
            it.copy(output = listOf(UIMessagePart.Image("local:output")), approvalState = ToolApprovalState.Approved)
        }
        assertEquals(messages.first(), completed.first())
        assertEquals(current.input, completed.last().getTools().single().input)
        assertEquals(current.metadata, completed.last().getTools().single().metadata)
        assertEquals(listOf(UIMessagePart.Image("local:output")), completed.last().getTools().single().output)
    }

    @Test
    fun `stale or ambiguous tool updates never fall back to an older invocation`() {
        val old = UIMessagePart.Tool("same", "write", "{}")
        fun message(vararg parts: UIMessagePart.Tool) = UIMessage(role = MessageRole.ASSISTANT, parts = parts.toList())
        for (latest in listOf(
            message(old.copy(input = "{\"path\":\"changed\"}")),
            message(old.copy(toolName = "read")),
            message(old, old),
            message(old.copy(output = listOf(UIMessagePart.Text("done")))),
        )) {
            val messages = listOf(message(old), latest)
            val updated = BridgeMessages.updateLastTool(messages, old) { error("Must not update stale or ambiguous calls") }
            assertEquals(messages, updated)
        }
    }

    @Test
    fun `an error framed tool reply is decoded as a failed call`() {
        val assistant = BridgeMessage("assistant", toolCalls = listOf(BridgeToolCall("c1", function = BridgeFunction("read", "{}"))))

        val tool = BridgeMessages.decode(listOf(assistant, BridgeMessage("tool", "ERROR: disk full", toolCallId = "c1")))
            .single().getTools().single()

        // 失败必须带上标记，否则请求投影会把错误当成功结果压成回执，或者被选择器滤掉
        assertTrue(tool.executionError)
        assertTrue(hasToolError(tool.output))
        assertEquals("ERROR: disk full", (tool.output.single() as UIMessagePart.Text).text)
    }

    @Test
    fun `a canonical selector still pairs with the host executed call`() {
        val stored = UIMessagePart.Tool(
            "c1", "read", "{\"path\":\"a\"}",
            listOf(UIMessagePart.Text("line one\nline two")), ToolApprovalState.Approved,
        )
        val previous = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(stored))
        val frame = BridgeMessage(
            "assistant",
            toolCalls = listOf(
                BridgeToolCall(
                    "c1",
                    function = BridgeFunction(
                        "read",
                        "{\"path\":\"a\",\"result_selector\":{\"mode\":\"line_range\",\"start_line\":1,\"end_line\":1}}",
                    ),
                ),
            ),
        )

        val decoded = BridgeMessages.decode(listOf(frame), listOf(previous)).single().getTools().single()

        // 配对按去掉选择器的参数做；结果沿用宿主执行的那一份，参数保留带选择器的规范形态
        assertEquals(stored.output, decoded.output)
        assertTrue(decoded.input.contains("result_selector"))
        assertTrue(decoded.isExecuted)
    }
}
