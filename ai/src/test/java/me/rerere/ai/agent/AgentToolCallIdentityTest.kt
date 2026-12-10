package me.rerere.ai.agent

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.Provider
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.provider.TextGenerationResult
import me.rerere.ai.ui.InvalidToolCallIdentityException
import me.rerere.ai.ui.StreamChunk
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentToolCallIdentityTest {
    private fun call(id: String, input: String = "{}") = UIMessagePart.Tool(id, "write", input)
    private fun message(vararg calls: UIMessagePart.Tool) = UIMessage(role = MessageRole.ASSISTANT, parts = calls.toList())
    private val hooks = object : AgentHooks {
        override suspend fun prepareStep(messages: List<UIMessage>) = StepRequest(messages, TextGenerationParams(model = Model(modelId = "test")))
    }

    private fun request(
        provider: IdentityProvider,
        tool: Tool,
        initial: UIMessage = UIMessage.user("go"),
        stream: Boolean = true,
        checkpoint: ToolResultCheckpoint? = null,
        outbox: ToolOutbox? = null,
    ) = AgentRequest(
        provider = provider, providerSetting = ProviderSetting.OpenAI(), messages = listOf(initial),
        tools = listOf(tool), stream = stream, toolResultCheckpoint = checkpoint, toolOutbox = outbox,
    )

    private suspend fun rejects(block: suspend () -> Unit) {
        var failure: Throwable? = null
        try { block() } catch (e: InvalidToolCallIdentityException) { failure = e }
        assertTrue("Expected bounded identity error, got $failure", failure is InvalidToolCallIdentityException)
    }

    @Test
    fun `legacy blank and duplicate pending IDs fail before approval scheduling or side effects`() = runTest {
        for (initial in listOf(message(call("")), message(call("same"), call("same")))) {
            for (useOutbox in listOf(false, true)) {
                var executed = 0
                var approvals = 0
                val tool = Tool("write", "write", needsApproval = { approvals++; false }, execute = { executed++; emptyList() })
                val provider = IdentityProvider()
                val outbox = if (useOutbox) ToolOutbox { 1 } else null
                rejects { runAgent(request(provider, tool, initial, outbox = outbox), hooks).toList() }
                assertEquals(0, executed)
                assertEquals(0, approvals)
                assertEquals(0, provider.calls)
                if (outbox != null) {
                    assertEquals(0, outbox.runningCount)
                    assertEquals(0, outbox.queuedCount)
                }
            }
        }
    }

    @Test
    fun `invalid non-stream response does not execute the valid-looking prefix of its batch`() = runTest {
        for (calls in listOf(listOf(call("same"), call("same")), listOf(call("valid"), call("")))) {
            val provider = IdentityProvider(results = ArrayDeque(listOf(message(*calls.toTypedArray()))))
            var executed = 0
            val tool = Tool("write", "write", execute = { executed++; emptyList() })
            rejects { runAgent(request(provider, tool, stream = false), hooks).toList() }
            assertEquals(0, executed)
            assertEquals(1, provider.calls)
        }
    }

    @Test
    fun `duplicate stream start rolls back the preview and checkpoint before any side effect`() = runTest {
        val base = message()
        val provider = IdentityProvider(streams = ArrayDeque(listOf(listOf(
            StreamChunk.ToolCallStart("same", "write"), StreamChunk.ToolCallDelta("same", inputDelta = "{}"),
            StreamChunk.ToolCallStart("same", "write"),
        ))))
        var executed = 0
        val tool = Tool("write", "write", execute = { executed++; emptyList() })
        val checkpoint = ToolResultCheckpoint()
        val frames = mutableListOf<AgentEvent>()
        rejects { runAgent(request(provider, tool, base, checkpoint = checkpoint), hooks).toList(frames) }
        assertEquals(0, executed)
        assertEquals(1, provider.calls)
        val latest = frames.filterIsInstance<AgentEvent.MessageUpdated>().last().message
        assertEquals(base.parts, latest.parts)
        val restored = checkNotNull(checkpoint.recover(base.copy(parts = listOf(call("same")))))
        assertEquals(base.id, restored.id)
        assertEquals(base.parts, restored.parts)
    }

    @Test
    fun `decoder identity error after a valid-looking preview also rolls back the entire new batch`() = runTest {
        val base = message()
        val provider = IdentityProvider(
            streams = ArrayDeque(listOf(listOf(StreamChunk.ToolCallStart("first", "write"), StreamChunk.ToolCallDelta("first", inputDelta = "{}")))),
            terminalFailure = InvalidToolCallIdentityException("duplicate protocol ID in decoder"),
        )
        val checkpoint = ToolResultCheckpoint()
        var executed = 0
        val tool = Tool("write", "write", execute = { executed++; emptyList() })
        rejects { runAgent(request(provider, tool, base, checkpoint = checkpoint), hooks).toList() }
        assertEquals(0, executed)
        val restored = checkNotNull(checkpoint.recover(base.copy(parts = listOf(call("first")))))
        assertEquals(base.id, restored.id)
        assertEquals(base.parts, restored.parts)
    }

    @Test
    fun `a later round reusing an ID preserves the earlier executed call without rerunning it`() = runTest {
        val provider = IdentityProvider(streams = ArrayDeque(listOf(
            listOf(StreamChunk.ToolCallStart("same", "write"), StreamChunk.ToolCallDelta("same", inputDelta = "{}"), StreamChunk.Finish(finishReason = "tool_calls")),
            listOf(StreamChunk.ToolCallStart("same", "write")),
        )))
        val checkpoint = ToolResultCheckpoint()
        var executed = 0
        val tool = Tool("write", "write", execute = { executed++; listOf(UIMessagePart.Text("result")) })
        rejects { runAgent(request(provider, tool, checkpoint = checkpoint), hooks).toList() }
        assertEquals(1, executed)
        val saved = checkNotNull(checkpoint.message).getTools().single()
        assertTrue(saved.isExecuted)
        assertEquals("{}", saved.input)
        assertEquals("result", (saved.output.single() as UIMessagePart.Text).text)
    }

    @Test
    fun `distinct valid stream IDs execute once each and keep original protocol IDs`() = runTest {
        val provider = IdentityProvider(streams = ArrayDeque(listOf(
            listOf(StreamChunk.ToolCallStart("a", "write"), StreamChunk.ToolCallDelta("a", inputDelta = "{}"),
                StreamChunk.ToolCallStart("b", "write"), StreamChunk.ToolCallDelta("b", inputDelta = "{}"), StreamChunk.Finish(finishReason = "tool_calls")),
            listOf(StreamChunk.TextStart("text"), StreamChunk.TextDelta("text", "done"), StreamChunk.Finish(finishReason = "stop")),
        )))
        var executed = 0
        val tool = Tool("write", "write", execute = { executed++; listOf(UIMessagePart.Text("result-$executed")) })
        val finished = runAgent(request(provider, tool), hooks).toList().last() as AgentEvent.Finished
        assertEquals(2, executed)
        assertEquals(listOf("a", "b"), finished.message.getTools().map { it.toolCallId })
        assertTrue(finished.message.getTools().all { it.isExecuted })
    }

    @Test
    fun `identity-like downstream exceptions are not followed by a rollback emission`() = runTest {
        val provider = IdentityProvider(streams = ArrayDeque(listOf(listOf(StreamChunk.ToolCallStart("a", "write")))))
        val tool = Tool("write", "write", execute = { emptyList() })
        var emissions = 0
        var failure: Throwable? = null
        try {
            runAgent(request(provider, tool), hooks).collect {
                emissions++
                throw InvalidToolCallIdentityException("collector failure")
            }
        } catch (e: Throwable) { failure = e }
        assertEquals(1, emissions)
        assertTrue(failure is InvalidToolCallIdentityException)
        assertFalse(failure?.message.orEmpty().contains("Flow exception transparency"))
    }
}

private class IdentityProvider(
    private val streams: ArrayDeque<List<StreamChunk>> = ArrayDeque(),
    private val results: ArrayDeque<UIMessage> = ArrayDeque(),
    private val terminalFailure: Throwable? = null,
) : Provider<ProviderSetting> {
    var calls = 0
    override suspend fun listModels(providerSetting: ProviderSetting): List<Model> = emptyList()
    override suspend fun generateText(providerSetting: ProviderSetting, messages: List<UIMessage>, params: TextGenerationParams): TextGenerationResult {
        calls++
        return TextGenerationResult(id = "r", model = "test", message = results.removeFirst())
    }
    override suspend fun streamText(providerSetting: ProviderSetting, messages: List<UIMessage>, params: TextGenerationParams): Flow<StreamChunk> {
        calls++
        val chunks = streams.removeFirst()
        return flow {
            chunks.forEach { emit(it) }
            terminalFailure?.let { throw it }
        }
    }
}
