package me.rerere.ai.agent

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.ResultQueryMode
import me.rerere.ai.core.Tool
import me.rerere.ai.core.ToolResultType
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.Provider
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.provider.TextGenerationResult
import me.rerere.ai.ui.StreamChunk
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentResultSelectorPolicyTest {
    private val line = """{"mode":"line_range","start_line":1,"end_line":1}"""
    private val field = """{"mode":"line_match","field":"wanted"}"""
    private val regex = """{"mode":"line_match","regex":"^wanted"}"""
    private val pointer = """{"mode":"json_pointer","pointer":"/value"}"""

    private data class Result(val saved: UIMessagePart.Tool, val sent: UIMessagePart.Tool)

    private suspend fun runCall(tool: Tool, selector: String?, outbox: ToolOutbox? = null): Result {
        val provider = SelectorPolicyProvider()
        val model = Model(modelId = "test-model")
        val input = if (selector == null) """{"path":"/a"}""" else """{"path":"/a","result_selector":$selector}"""
        val request = AgentRequest(
            provider = provider,
            providerSetting = ProviderSetting.OpenAI(),
            messages = listOf(
                UIMessage(
                    role = MessageRole.ASSISTANT,
                    parts = listOf(
                        UIMessagePart.Tool("call", tool.name, input, approvalState = ToolApprovalState.Approved),
                    ),
                ),
            ),
            tools = listOf(tool),
            toolOutbox = outbox,
            stream = false,
            maxSteps = 1,
        )
        val hooks = object : AgentHooks {
            override suspend fun prepareStep(messages: List<UIMessage>) =
                StepRequest(messages, TextGenerationParams(model = model))
        }
        val finished = runAgent(request, hooks).toList().last() as AgentEvent.Finished
        return Result(finished.message.getTools().single(), provider.sent.single().getTools().single())
    }

    private fun UIMessagePart.Tool.text() = output.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }

    @Test
    fun `disabled query modes fail before either execution callback with and without the outbox`() = runTest {
        val cases = listOf(
            emptySet<ResultQueryMode>() to line,
            setOf(ResultQueryMode.LINE_RANGE) to pointer,
            setOf(ResultQueryMode.LINE_RANGE) to field,
            setOf(ResultQueryMode.FIELD_MATCH) to regex,
            setOf(ResultQueryMode.REGEX_MATCH) to field,
            setOf(ResultQueryMode.FIELD_MATCH) to line,
        )
        for (useOutbox in listOf(false, true)) {
            for ((modes, selector) in cases) {
                var executions = 0
                val tool = Tool(
                    name = "write",
                    description = "write",
                    execute = { executions++; listOf(UIMessagePart.Text("unexpected side effect")) },
                    executeWithResultSelector = { executions++; listOf(UIMessagePart.Text("unexpected full output")) },
                    resultSelectorModes = modes,
                    returnDetailsForArguments = { false },
                    hasReturnDetailsOverride = true,
                )
                val outbox = if (useOutbox) ToolOutbox { 1 } else null
                val result = runCall(tool, selector, outbox)
                assertEquals(0, executions)
                assertTrue(result.saved.isExecuted)
                assertTrue(result.saved.executionError)
                assertTrue(result.sent.text().contains("Invalid result_selector: result_selector_"))
                assertFalse(result.sent.text().contains("unexpected"))
                if (outbox != null) {
                    assertEquals(0, outbox.runningCount)
                    assertEquals(0, outbox.queuedCount)
                }
            }
        }
    }

    @Test
    fun `permitted selectors execute exactly once without passing framework arguments to the tool`() = runTest {
        val cases = listOf(
            null to pointer,
            setOf(ResultQueryMode.LINE_RANGE) to line,
            setOf(ResultQueryMode.FIELD_MATCH) to field,
            setOf(ResultQueryMode.REGEX_MATCH) to regex,
        )
        for ((modes, selector) in cases) {
            var ordinaryCalls = 0
            var fullCalls = 0
            val tool = Tool(
                name = "read",
                description = "read",
                resultType = ToolResultType.READ,
                execute = { ordinaryCalls++; emptyList() },
                executeWithResultSelector = { args ->
                    fullCalls++
                    assertEquals("""{"path":"/a"}""", args.toString())
                    listOf(UIMessagePart.Text(if (selector == pointer) """{"value":"wanted"}""" else "wanted\nprivate body"))
                },
                resultSelectorModes = modes,
            )
            val result = runCall(tool, selector)
            assertEquals(0, ordinaryCalls)
            assertEquals(1, fullCalls)
            assertFalse(result.saved.executionError)
            assertTrue(result.sent.text().contains("selected"))
            assertFalse(result.sent.text().contains("private body"))
        }
    }

    @Test
    fun `a permitted selector still cannot override per-tool return off in a real agent request`() = runTest {
        var executions = 0
        val tool = Tool(
            name = "read",
            description = "read",
            resultType = ToolResultType.READ,
            execute = { executions++; listOf(UIMessagePart.Text("wanted\nprivate body")) },
            returnDetailsForArguments = { false },
            hasReturnDetailsOverride = true,
            resultSelectorModes = setOf(ResultQueryMode.LINE_RANGE),
        )
        val result = runCall(tool, line)
        assertEquals(1, executions)
        assertEquals("wanted\nprivate body", result.saved.text())
        assertFalse(result.sent.text().contains("wanted"))
        assertFalse(result.sent.text().contains("private body"))
        assertFalse(result.sent.text().contains("result_selection"))
        assertTrue(result.sent.text().contains("/a"))
    }

    @Test
    fun `disabling selectors does not disable ordinary tool calls`() = runTest {
        var executions = 0
        val tool = Tool(
            name = "write",
            description = "write",
            execute = { executions++; listOf(UIMessagePart.Text("saved")) },
            executeWithResultSelector = { error("Selector callback must not run") },
            resultSelectorModes = emptySet(),
        )
        val result = runCall(tool, null)
        assertEquals(1, executions)
        assertFalse(result.saved.executionError)
        assertEquals("saved", result.saved.text())
    }
}

private class SelectorPolicyProvider : Provider<ProviderSetting> {
    val sent = mutableListOf<UIMessage>()

    override suspend fun listModels(providerSetting: ProviderSetting): List<Model> = emptyList()

    override suspend fun generateText(
        providerSetting: ProviderSetting,
        messages: List<UIMessage>,
        params: TextGenerationParams,
    ): TextGenerationResult {
        sent += messages.filter { it.role == MessageRole.ASSISTANT }
        return TextGenerationResult(
            id = "result",
            model = "test-model",
            message = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("done"))),
        )
    }

    override suspend fun streamText(
        providerSetting: ProviderSetting,
        messages: List<UIMessage>,
        params: TextGenerationParams,
    ): Flow<StreamChunk> = error("This fixture uses non-streaming generation")
}
