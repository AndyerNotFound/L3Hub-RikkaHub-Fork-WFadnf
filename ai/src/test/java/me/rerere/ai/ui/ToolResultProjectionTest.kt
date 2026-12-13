package me.rerere.ai.ui

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.Tool
import me.rerere.ai.core.ToolResultType
import me.rerere.ai.util.json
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

        assertEquals(
            "java.lang.IllegalStateException: denied\nat Tool.execute(Tool.kt:12)",
            summary.text,
        )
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

        assertTrue(summary.text.startsWith("Command exited with code 2"))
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
    fun `long arguments are omitted even when the key is unknown`() {
        // MCP 写入工具的正文键名无法穷举，超过长度上限的字符串参数一律按正文处理
        val input = buildJsonObject {
            put("documentId", JsonPrimitive("doc-1"))
            put("payload", JsonPrimitive("x".repeat(400)))
        }.toString()

        val receipt = writeCallReceipt(input)

        assertFalse(receipt.contains("x".repeat(400)))
        assertTrue(receipt.contains("doc-1"))
        assertTrue(receipt.contains("omitted"))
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

    @Test
    fun `a managed background handle survives the write receipt`() {
        val output = listOf(
            UIMessagePart.Text("""{"taskId":"7","status":"running","logPath":"/tmp/job.log"}""")
                .withManagedTaskHandle("7", "running"),
        )
        val input = """{"command":"for i in 1 2; do echo ${'$'}i; done","run_in_background":true}"""

        val receipt = projectToolResultForModel(input, output, ToolResultType.WRITE, includeDetails = false)
            .single() as UIMessagePart.Text
        val parsed = json.parseToJsonElement(receipt.text).jsonObject

        // 模型拿得到句柄，拿不到命令、日誌路徑或 stdout
        assertEquals("task_handle", parsed["kind"]?.jsonPrimitive?.content)
        assertEquals("7", parsed["taskId"]?.jsonPrimitive?.content)
        assertEquals("running", parsed["status"]?.jsonPrimitive?.content)
        assertFalse(receipt.text.contains("for i in 1 2"))
        assertFalse(receipt.text.contains("/tmp/job.log"))
    }

    @Test
    fun `a detached background result keeps the ordinary write receipt`() {
        // detached 分支只有 PID 與日誌路徑，那些不是可控句柄，不能靠欄位名猜成句柄
        val output = listOf(UIMessagePart.Text("""{"background":true,"pid":"42","log":"~/job.log"}"""))
        val input = """{"command":"sleep 9 &"}"""

        val receipt = projectToolResultForModel(input, output, ToolResultType.WRITE, includeDetails = false)
            .single() as UIMessagePart.Text

        assertTrue(receipt.text.contains("command"))
        assertFalse(receipt.text.contains("task_handle"))
        assertFalse(receipt.text.contains("42"))
    }

    @Test
    fun `enabled details still show the whole background result`() {
        val output = listOf(
            UIMessagePart.Text("""{"taskId":"7","status":"running","logPath":"/tmp/job.log"}""")
                .withManagedTaskHandle("7", "running"),
        )

        assertEquals(output, projectToolResultForModel("{}", output, ToolResultType.WRITE, includeDetails = true))
    }


    private fun UIMessagePart.Tool.outputText() =
        output.filterIsInstance<UIMessagePart.Text>().joinToString("") { it.text }
}
