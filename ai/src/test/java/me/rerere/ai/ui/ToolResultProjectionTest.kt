package me.rerere.ai.ui

import kotlinx.serialization.json.JsonElement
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
    fun `a read call with a selector sends only the selected view`() {
        val output = listOf(UIMessagePart.Text("""{"items":[10,20,30],"note":"hidden"}"""))
        val input = """{"path":"a.json","result_selector":{"mode":"json_pointer","pointer":"/items/1"}}"""
        val message = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Tool("call", "workspace_read_file", input, output = output)),
        )

        // 打开详情也照样缩小：选择器是模型自己要求的视图
        val projected = projectToolResultsForModel(listOf(message), emptyList(), includeDetails = true).single()
        val view = projected.getTools().single().outputText().asSelection()

        assertEquals("selected", view["status"]?.jsonPrimitive?.content)
        assertEquals("20", view["content"]?.jsonPrimitive?.content)
        assertFalse(projected.getTools().single().outputText().contains("hidden"))
        // 本地历史一个字没动
        assertEquals(output, message.getTools().single().output)
    }

    @Test
    fun `a write call with a selector returns the selected slice instead of the receipt`() {
        val output = listOf(UIMessagePart.Text("""{"ok":true,"lines":["alpha","beta"]}"""))
        val input = """{"path":"a","text":"body","result_selector":{"mode":"json_pointer","pointer":"/lines/0"}}"""
        val definition = Tool(
            name = "workspace_write_file",
            description = "",
            resultType = ToolResultType.WRITE,
            execute = { emptyList() },
        )
        val message = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Tool("call", "workspace_write_file", input, output = output)),
        )

        val projected = projectToolResultsForModel(listOf(message), listOf(definition), includeDetails = false).single()
        val text = projected.getTools().single().outputText()
        val view = text.asSelection()

        assertEquals("alpha", view["content"]?.jsonPrimitive?.content)
        assertFalse(text.contains("omitted"))
        assertFalse(text.contains("body"))
    }

    @Test
    fun `a selector never filters a failed result`() {
        val output = listOf(UIMessagePart.Text("""{"error":"permission denied","path":"a"}"""))
        val input = """{"path":"a","result_selector":{"mode":"json_pointer","pointer":"/path"}}"""
        val definition = Tool(
            name = "workspace_write_file",
            description = "",
            resultType = ToolResultType.WRITE,
            execute = { emptyList() },
        )
        val message = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Tool("call", "workspace_write_file", input, output = output)),
        )

        val text = projectToolResultsForModel(listOf(message), listOf(definition), includeDetails = false)
            .single().getTools().single().outputText()

        // 失败走原来的失败摘要，不能被选成 /path 把原因藏起来
        assertTrue(text.startsWith("permission denied"))
        assertFalse(text.contains("result_selection"))
    }

    @Test
    fun `a selector with no match reports its status instead of the full result`() {
        val output = listOf(UIMessagePart.Text("alpha\nbeta"))
        val input = """{"path":"a","result_selector":{"mode":"line_match","field":"absent"}}"""
        val message = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Tool("call", "workspace_read_file", input, output = output)),
        )

        val text = projectToolResultsForModel(listOf(message), emptyList(), includeDetails = false)
            .single().getTools().single().outputText()
        val view = text.asSelection()

        assertEquals("no_match", view["status"]?.jsonPrimitive?.content)
        assertFalse(text.contains("alpha"))
    }

    @Test
    fun `an unsupported selector mode reports an invalid selector`() {
        val output = listOf(UIMessagePart.Text("alpha\nbeta"))
        val input = """{"path":"a","result_selector":{"mode":"slice"}}"""
        val message = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Tool("call", "workspace_read_file", input, output = output)),
        )

        val text = projectToolResultsForModel(listOf(message), emptyList(), includeDetails = false)
            .single().getTools().single().outputText()
        val view = text.asSelection()

        assertEquals("invalid_selector", view["status"]?.jsonPrimitive?.content)
        assertEquals("unsupported_mode", view["error"]?.jsonPrimitive?.content)
        assertFalse(text.contains("alpha"))
    }

    @Test
    fun `the selector is invisible to a tool's own argument classifier`() {
        var seen: JsonElement? = null
        val definition = Tool(
            name = "clipboard",
            description = "",
            resultTypeForArguments = { arguments ->
                seen = arguments
                ToolResultType.READ
            },
            execute = { emptyList() },
        )
        val input = """{"action":"read","result_selector":{"mode":"line_range","start_line":1,"end_line":1}}"""
        val message = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Tool("call", "clipboard", input, output = listOf(UIMessagePart.Text("kept")))),
        )

        projectToolResultsForModel(listOf(message), listOf(definition), includeDetails = false)

        assertEquals("""{"action":"read"}""", seen.toString())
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
        val parsed = receipt.text.asSelection()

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

    private fun String.asSelection() = json.parseToJsonElement(this).jsonObject

    private fun UIMessagePart.Tool.outputText() =
        output.filterIsInstance<UIMessagePart.Text>().joinToString("") { it.text }
}
