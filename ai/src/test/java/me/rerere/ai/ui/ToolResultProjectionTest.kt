package me.rerere.ai.ui

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.Tool
import me.rerere.ai.core.ToolResultType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolResultProjectionTest {
    @Test
    fun `enabled provider preserves the exact output`() {
        val output = listOf(UIMessagePart.Text("full result"))

        assertEquals(
            output,
            projectToolResultForModel("{}", output, ToolResultType.WRITE, includeDetails = true),
        )
    }

    @Test
    fun `disabled provider preserves read output`() {
        val output = listOf(UIMessagePart.Text("file contents"))

        assertEquals(
            output,
            projectToolResultForModel("{\"path\":\"a\"}", output, ToolResultType.READ, includeDetails = false),
        )
    }

    @Test
    fun `successful write returns its arguments without the written body`() {
        val output = listOf(UIMessagePart.Text("{\"path\":\"/workspace/a.md\",\"size\":42}"))
        val input = buildJsonObject {
            put("path", JsonPrimitive("/workspace/a.md"))
            put("text", JsonPrimitive("secret body"))
        }.toString()

        val projected = projectToolResultForModel(input, output, ToolResultType.WRITE, includeDetails = false)
            .single() as UIMessagePart.Text

        val params = projected.text.let { me.rerere.ai.util.json.parseToJsonElement(it).jsonObject }
        assertEquals("/workspace/a.md", params["path"]?.jsonPrimitive?.content)
        assertFalse(projected.text.contains("secret body"))
        assertTrue(params["text"]?.jsonPrimitive?.content.orEmpty().contains("omitted"))
    }

    @Test
    fun `failed write keeps the error and the first source line`() {
        val output = listOf(
            UIMessagePart.Text(
                """{"error":"java.lang.IllegalStateException: denied\nat Tool.execute(Tool.kt:12)\nat Agent.run(Agent.kt:4)"}"""
            ).withToolErrorMarker()
        )

        val summary = projectToolResultForModel("{\"text\":\"body\"}", output, ToolResultType.WRITE, includeDetails = false)
            .single() as UIMessagePart.Text

        assertTrue(summary.text.startsWith("java.lang.IllegalStateException: denied"))
        assertTrue(summary.text.contains("at Tool.execute(Tool.kt:12)"))
        assertFalse(summary.text.contains("at Agent.run(Agent.kt:4)"))
    }

    @Test
    fun `failed read keeps its own error text`() {
        val output = listOf(UIMessagePart.Text("""{"error":"ENOENT: no such file"}"""))

        assertEquals(output, projectToolResultForModel("{}", output, ToolResultType.READ, includeDetails = false))
    }
    @Test
    fun `failing tests still return their diagnostics`() {
        val output = listOf(
            UIMessagePart.Text("""{"ok":false,"exitCode":1,"failed":2,"diagnostics":[{"file":"A.kt","line":7}]}""")
        )

        assertEquals(output, projectToolResultForModel("{}", output, ToolResultType.READ, includeDetails = false))
    }

    @Test
    fun `failed write is reduced to its error line`() {
        val output = listOf(UIMessagePart.Text("""{"error":"permission denied"}"""))

        val summary = projectToolResultForModel("{\"text\":\"body\"}", output, ToolResultType.WRITE, includeDetails = false)

        assertEquals("permission denied", (summary.single() as UIMessagePart.Text).text)
    }

    @Test
    fun `plain text failure is kept as its error line`() {
        // McpManager 对失败结果打标记；标记是判断失败的唯一可靠来源，纯文本本身看不出成功还是失败
        val output = listOf(UIMessagePart.Text("MCP tool call failed: connection reset").withToolErrorMarker())

        val summary = projectToolResultForModel("{}", output, ToolResultType.WRITE, includeDetails = false)

        assertEquals("MCP tool call failed: connection reset", (summary.single() as UIMessagePart.Text).text)
    }
    @Test
    fun `nonzero exit code counts as failure and keeps the code`() {
        val output = listOf(
            UIMessagePart.Text("""{"exitCode":2,"stdout":"long body","stderr":"no such directory"}""")
        )

        val summary = projectToolResultForModel("{\"command\":\"rm -rf x\"}", output, ToolResultType.WRITE, includeDetails = false)
            .single() as UIMessagePart.Text

        assertTrue(summary.text.contains("Command exited with code 2"))
        assertTrue(summary.text.contains("no such directory"))
        assertFalse(summary.text.contains("long body"))
    }

    @Test
    fun `payload that merely contains an error field is not a failure`() {
        val output = listOf(UIMessagePart.Text("""{"files":[{"path":"a","error":"none"}]}"""))

        assertEquals(output, projectToolResultForModel("{}", output, ToolResultType.READ, includeDetails = false))
        assertFalse(hasToolError(output))
    }

    @Test
    fun `projection is idempotent`() {
        val output = listOf(UIMessagePart.Text("""{"error":"boom\nat A.b(A.kt:1)"}"""))

        val once = projectToolResultForModel("{}", output, ToolResultType.WRITE, includeDetails = false)
        val twice = projectToolResultForModel("{}", once, ToolResultType.WRITE, includeDetails = false)

        assertEquals(once, twice)
    }

    @Test
    fun `message projection keeps the saved details intact`() {
        val definition = Tool(
            name = "write",
            description = "write",
            resultType = ToolResultType.WRITE,
            execute = { emptyList() },
        )
        val originalOutput = listOf(UIMessagePart.Text("full result"))
        val message = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Tool("call", "write", "{\"path\":\"a\"}", output = originalOutput)),
        )

        val projected = projectToolResultsForModel(listOf(message), listOf(definition), includeDetails = false).single()

        assertEquals(originalOutput, message.getTools().single().output)
        assertEquals(listOf(UIMessagePart.Text("{\"path\":\"a\"}")), projected.getTools().single().output)
    }

    @Test
    fun `message projection falls back to the known tool table`() {
        val output = listOf(UIMessagePart.Text("file contents"))
        val message = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Tool("call", "workspace_read_file", "{\"path\":\"a\"}", output = output)),
        )

        val projected = projectToolResultsForModel(listOf(message), emptyList(), includeDetails = false).single()

        assertEquals(output, projected.getTools().single().output)
    }
}
