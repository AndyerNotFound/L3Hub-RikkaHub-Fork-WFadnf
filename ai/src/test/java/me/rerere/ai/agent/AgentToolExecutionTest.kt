package me.rerere.ai.agent

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.Tool
import me.rerere.ai.core.ToolInboxMode
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.Provider
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.provider.TextGenerationResult
import me.rerere.ai.ui.StreamChunk
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.ToolCallLocation
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AgentToolExecutionTest {
    private val model = Model(modelId = "test-model")
    private val provider = object : Provider<ProviderSetting> {
        override suspend fun listModels(providerSetting: ProviderSetting): List<Model> = emptyList()

        override suspend fun generateText(
            providerSetting: ProviderSetting,
            messages: List<UIMessage>,
            params: TextGenerationParams,
        ) = TextGenerationResult(
            id = "done",
            model = model.modelId,
            message = assistant(UIMessagePart.Text("done")),
        )

        override suspend fun streamText(
            providerSetting: ProviderSetting,
            messages: List<UIMessage>,
            params: TextGenerationParams,
        ): Flow<StreamChunk> = error("This fixture is non-streaming")
    }
    private val hooks = object : AgentHooks {
        override suspend fun prepareStep(messages: List<UIMessage>) =
            StepRequest(messages, TextGenerationParams(model = model))
    }

    private fun request(
        tools: List<Tool>,
        message: UIMessage = assistant(*tools.map { call(it.name) }.toTypedArray()),
        outbox: ToolOutbox? = ToolOutbox { 2 },
        checkpoint: ToolResultCheckpoint = ToolResultCheckpoint(),
    ) = AgentRequest(
        provider = provider,
        providerSetting = ProviderSetting.OpenAI(),
        messages = listOf(message),
        tools = tools,
        stream = false,
        toolOutbox = outbox,
        toolResultCheckpoint = checkpoint,
    )

    @Test
    fun `executors see the correct local slot with or without an outbox`() = runTest {
        for (outbox in listOf(ToolOutbox { 2 }, null)) {
            val message = assistant(call("one"), UIMessagePart.Text("between"), call("two"))
            val slots = mutableMapOf<String, ToolCallLocation?>()
            val tools = listOf("one", "two").map { name ->
                Tool(name, name, execute = {
                    slots[name] = currentCoroutineContext()[ToolCallLocation]
                    output("ok")
                })
            }
            runAgent(request(tools, message, outbox), hooks).toList()
            assertEquals(ToolCallLocation(message.id, 0), slots["one"])
            assertEquals(ToolCallLocation(message.id, 2), slots["two"])
            assertNull(currentCoroutineContext()[ToolCallLocation])
        }
    }

    @Test
    fun `concurrent sends retain their slots when the second one finishes first`() = runTest {
        val message = assistant(
            UIMessagePart.Tool("second", "send_subagent", """{"message":"A","bypass":false}"""),
            UIMessagePart.Text("between"),
            UIMessagePart.Tool("first", "send_subagent", """{"message":"B","bypass":false}"""),
        )
        val releaseA = CompletableDeferred<Unit>()
        val releaseB = CompletableDeferred<Unit>()
        val started = mutableMapOf<String, ToolCallLocation?>()
        val resumed = mutableMapOf<String, ToolCallLocation?>()
        val send = Tool("send_subagent", "send", waitsForExternalResult = true, execute = { args ->
            val name = args.jsonObject.getValue("message").jsonPrimitive.content
            started[name] = currentCoroutineContext()[ToolCallLocation]
            if (name == "A") releaseA.await() else releaseB.await()
            resumed[name] = currentCoroutineContext()[ToolCallLocation]
            output("reply $name")
        })
        val outbox = ToolOutbox { 2 }
        val events = mutableListOf<AgentEvent>()
        val job = launch { runAgent(request(listOf(send), message, outbox), hooks).toList(events) }
        try {
            runCurrent()
            assertEquals(ToolCallLocation(message.id, 0), started["A"])
            assertEquals(ToolCallLocation(message.id, 2), started["B"])
            releaseB.complete(Unit)
            runCurrent()
            val partial = events.filterIsInstance<AgentEvent.MessageUpdated>().last().message
            assertFalse(partial.tool("second").isExecuted)
            assertEquals("reply B", partial.tool("first").outputText())
        } finally {
            releaseA.complete(Unit)
            releaseB.complete(Unit)
        }
        job.join()
        val result = (events.last() as AgentEvent.Finished).message
        assertEquals(started, resumed)
        assertEquals("reply A", result.tool("second").outputText())
        assertEquals("reply B", result.tool("first").outputText())
        assertTrue(result.getTools().all { it.executionCompleted })
        assertNull(currentCoroutineContext()[ToolCallLocation])
        assertIdle(outbox)
    }

    @Test
    fun `outbox commits a later completed read while an earlier read is still running and never replays it`() = runTest {
        val outbox = ToolOutbox { 2 }
        val checkpoint = ToolResultCheckpoint()
        val fastCommitted = CompletableDeferred<Unit>()
        var slowRuns = 0
        var fastRuns = 0
        var resume = false
        var last: UIMessage? = null
        val tools = listOf(
            Tool("slow", "slow", isReadOnly = true, execute = {
                slowRuns++
                if (!resume) awaitCancellation()
                output("slow done")
            }),
            Tool("fast", "fast", isReadOnly = true, execute = {
                fastRuns++
                output("fast done")
            }),
        )
        val initial = request(tools, outbox = outbox, checkpoint = checkpoint)
        val job = launch {
            runAgent(initial, hooks).collect { event ->
                if (event is AgentEvent.MessageUpdated) {
                    last = event.message
                    if (event.message.tool("fast").isExecuted) fastCommitted.complete(Unit)
                }
            }
        }
        fastCommitted.await()
        job.cancelAndJoin()

        val recovered = checkNotNull(checkpoint.recover(last))
        assertEquals("fast done", recovered.tool("fast").outputText())
        assertTrue(recovered.tool("fast").executionCompleted)
        assertNotNull(recovered.tool("fast").finishedAt)
        assertFalse(recovered.tool("slow").isExecuted)
        assertNull(recovered.tool("slow").finishedAt)
        assertIdle(outbox)

        resume = true
        val finished = runAgent(initial.copy(messages = listOf(recovered)), hooks).toList().last() as AgentEvent.Finished
        assertEquals(AgentFinishReason.Completed, finished.reason)
        assertEquals(1, fastRuns)
        assertEquals(2, slowRuns)
        assertTrue(finished.message.getTools().all { it.executionCompleted })
        assertIdle(outbox)
    }

    @Test
    fun `a completed write survives flowOn frames dropped while the consumer is suspended`() = runTest {
        val outbox = ToolOutbox { 1 }
        val checkpoint = ToolResultCheckpoint()
        val consumerSuspended = CompletableDeferred<Unit>()
        var received: UIMessage? = null
        var writes = 0
        val tools = listOf(
            Tool("write", "write", execute = { writes++; output("saved") }),
            Tool("wait", "wait", execute = { awaitCancellation() }),
        )
        val job = launch {
            runAgent(request(tools, outbox = outbox, checkpoint = checkpoint), hooks)
                .flowOn(StandardTestDispatcher(testScheduler, "producer"))
                .collect { event ->
                    if (event is AgentEvent.MessageUpdated) {
                        received = event.message
                        consumerSuspended.complete(Unit)
                        awaitCancellation()
                    }
                }
        }
        consumerSuspended.await()
        runCurrent()
        assertEquals(1, writes)
        assertFalse(checkNotNull(received).tool("write").isExecuted)
        job.cancelAndJoin()

        val recovered = checkNotNull(checkpoint.recover(received))
        assertEquals("saved", recovered.tool("write").outputText())
        assertTrue(recovered.tool("write").executionCompleted)
        assertFalse(recovered.tool("wait").isExecuted)
        assertIdle(outbox)
    }

    @Test
    fun `cancellation at tool return cannot discard an undelivered channel result`() = runTest {
        val outbox = ToolOutbox { 1 }
        val checkpoint = ToolResultCheckpoint()
        lateinit var job: Job
        val tools = listOf(Tool("write", "write", execute = {
            job.cancel()
            output("side effect completed")
        }))
        job = launch(start = CoroutineStart.LAZY) {
            runAgent(request(tools, outbox = outbox, checkpoint = checkpoint), hooks).toList()
        }
        job.start()
        job.join()

        assertEquals("side effect completed", checkNotNull(checkpoint.message).tool("write").outputText())
        assertTrue(checkNotNull(checkpoint.message).tool("write").executionCompleted)
        assertIdle(outbox)
    }

    @Test
    fun `a completed serial write also commits before a later tool is stopped`() = runTest {
        val checkpoint = ToolResultCheckpoint()
        val laterStarted = CompletableDeferred<Unit>()
        val tools = listOf(
            Tool("write", "write", execute = { output("saved") }),
            Tool("later", "later", execute = { laterStarted.complete(Unit); awaitCancellation() }),
        )
        val job = launch {
            runAgent(request(tools, outbox = null, checkpoint = checkpoint), hooks).toList()
        }
        laterStarted.await()
        job.cancelAndJoin()
        assertEquals("saved", checkNotNull(checkpoint.message).tool("write").outputText())
    }

    @Test
    fun `collector failure after registration cleans every ticket before workers start`() = runTest {
        val outbox = ToolOutbox { 1 }
        var executions = 0
        val tools = listOf("first", "second").map { name ->
            Tool(name, name, execute = { executions++; output("unexpected") })
        }
        val failure = runCatching {
            runAgent(request(tools, outbox = outbox), hooks).collect { event ->
                if (event is AgentEvent.MessageUpdated && event.message.getTools().any { it.startedAt != null }) {
                    error("consumer failed before launch")
                }
            }
        }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertEquals(0, executions)
        assertIdle(outbox)
        assertEquals("next session", outbox.run(readOnly = false) { "next session" })
        assertIdle(outbox)
    }

    @Test
    fun `cancellation inside registration cleans tickets already submitted`() = runTest {
        val outbox = ToolOutbox { 1 }
        var executions = 0
        val tools = listOf(
            Tool("first", "first", execute = { executions++; output("unexpected") }),
            Tool("cancel", "cancel", execute = { executions++; output("unexpected") },
                waitsForExternalResultForArguments = { throw CancellationException("registration cancelled") }),
        )
        val failure = runCatching {
            runAgent(request(tools, outbox = outbox), hooks).toList()
        }.exceptionOrNull()

        assertTrue(failure is CancellationException)
        assertEquals(0, executions)
        assertIdle(outbox)
    }

    @Test
    fun `throwing scheduling classifier becomes one failed result without leaking or executing the tool`() = runTest {
        val outbox = ToolOutbox { 1 }
        var badExecutions = 0
        var goodExecutions = 0
        val tools = listOf(
            Tool("good", "good", execute = { goodExecutions++; output("ok") }),
            Tool("bad", "bad", execute = { badExecutions++; output("unexpected") },
                waitsForExternalResultForArguments = { error("bad classifier") }),
        )
        val finished = runAgent(request(tools, outbox = outbox), hooks).toList().last() as AgentEvent.Finished

        assertEquals(1, goodExecutions)
        assertEquals(0, badExecutions)
        assertTrue(finished.message.tool("bad").executionError)
        assertTrue(finished.message.tool("bad").executionCompleted)
        assertTrue(finished.message.tool("bad").outputText().contains("bad classifier"))
        assertIdle(outbox)
    }

    @Test
    fun `cancelling running and queued workers returns all shared outbox capacity`() = runTest {
        val outbox = ToolOutbox { 1 }
        val tools = (1..3).map { index -> Tool("tool-$index", "tool", execute = { awaitCancellation() }) }
        val job = launch { runAgent(request(tools, outbox = outbox), hooks).toList() }
        runCurrent()
        assertEquals(1, outbox.runningCount)
        assertEquals(2, outbox.queuedCount)
        job.cancelAndJoin()
        assertIdle(outbox)
        assertEquals(7, outbox.run(readOnly = false) { 7 })
        assertIdle(outbox)
    }

    @Test
    fun `malformed status fields are data instead of aborting result commit`() = runTest {
        val tools = listOf(Tool("data", "data", execute = {
            output("""{"ok":{},"success":[],"timedOut":{},"exitCode":[]}""")
        }))
        val finished = runAgent(request(tools), hooks).toList().last() as AgentEvent.Finished
        assertEquals(AgentFinishReason.Completed, finished.reason)
        assertTrue(finished.message.tool("data").executionCompleted)
        assertFalse(finished.message.tool("data").executionError)
    }

    @Test
    fun `legacy parallel reads commit completed siblings before cancellation`() = runTest {
        val checkpoint = ToolResultCheckpoint()
        val fastCommitted = CompletableDeferred<Unit>()
        val tools = listOf(
            Tool("slow", "slow", isReadOnly = true, execute = { awaitCancellation() }),
            Tool("fast", "fast", isReadOnly = true, execute = { output("fast done") }),
        )
        val job = launch {
            runAgent(request(tools, outbox = null, checkpoint = checkpoint), hooks).collect { event ->
                if (event is AgentEvent.MessageUpdated && event.message.tool("fast").isExecuted) {
                    fastCommitted.complete(Unit)
                }
            }
        }
        fastCommitted.await()
        job.cancelAndJoin()
        assertEquals("fast done", checkNotNull(checkpoint.message).tool("fast").outputText())
        assertFalse(checkNotNull(checkpoint.message).tool("slow").isExecuted)
    }

    @Test
    fun `completed silent calls never rerun even without any saved output`() = runTest {
        var executions = 0
        val tool = Tool("silent", "silent", execute = { executions++; emptyList() })
        val completed = assistant(call("silent").copy(executionCompleted = true))
        val finished = runAgent(request(listOf(tool), message = completed), hooks).toList().last() as AgentEvent.Finished
        assertEquals(0, executions)
        assertTrue(finished.message.tool("silent").executionCompleted)
    }

    @Test
    fun `a silent tool produces a completed receipt before the next call is cancelled`() = runTest {
        val checkpoint = ToolResultCheckpoint()
        val laterStarted = CompletableDeferred<Unit>()
        val tools = listOf(
            Tool("silent", "silent", execute = { emptyList() }),
            Tool("later", "later", execute = { laterStarted.complete(Unit); awaitCancellation() }),
        )
        val job = launch { runAgent(request(tools, checkpoint = checkpoint), hooks).toList() }
        laterStarted.await()
        job.cancelAndJoin()
        assertTrue(checkNotNull(checkpoint.message).tool("silent").executionCompleted)
        assertEquals("(no output)", checkNotNull(checkpoint.message).tool("silent").outputText())
    }

    @Test
    fun `cancellation in a throttle callback never falls through to side effects`() = runTest {
        val outbox = ToolOutbox { 1 }
        var executions = 0
        val tools = listOf(Tool(
            "write", "write", execute = { executions++; output("unexpected") },
            minRoundsForArguments = { throw CancellationException("cancel before write") },
        ))
        val failure = runCatching {
            runAgent(request(tools, outbox = outbox), hooks).toList()
        }.exceptionOrNull()
        assertTrue(failure is CancellationException)
        assertEquals(0, executions)
        assertIdle(outbox)
    }

    @Test
    fun `a failed throttle callback reports one error instead of bypassing its guard`() = runTest {
        val outbox = ToolOutbox { 1 }
        var executions = 0
        val tools = listOf(Tool(
            "write", "write", execute = { executions++; output("unexpected") },
            minRoundsForArguments = { error("invalid throttle arguments") },
        ))
        val finished = runAgent(request(tools, outbox = outbox), hooks).toList().last() as AgentEvent.Finished
        assertEquals(0, executions)
        assertTrue(finished.message.tool("write").executionError)
        assertTrue(finished.message.tool("write").outputText().contains("invalid throttle arguments"))
        assertIdle(outbox)
    }

    @Test
    fun `mixed batch blocks before first launch and releases before automatic read`() = runTest {
        var held = false
        var blocks = 0
        var drains = 0
        val bypass = Tool("launch", "launch", execute = {
            assertTrue(held)
            output("started")
        }, inboxModeForArguments = { ToolInboxMode.BYPASS })
        val review = Tool("review", "review", isReadOnly = true, execute = {
            assertTrue(held)
            output("reviewed")
        })
        val bound = request(listOf(bypass, review)).copy(blockToolInbox = {
            blocks++
            held = true
            AutoCloseable { held = false }
        })
        val boundary = object : AgentHooks by hooks {
            override suspend fun pendingParts(current: UIMessage?): List<UIMessagePart> {
                assertFalse(held)
                assertTrue(checkNotNull(current).getTools().all { it.isExecuted })
                drains++
                return emptyList()
            }
        }
        runAgent(bound, boundary).toList()
        assertEquals(1, blocks)
        assertEquals(1, drains)
        assertFalse(held)
    }

    @Test
    fun `bypass alone never blocks and cancelled external wait releases inbox`() = runTest {
        var held = 0
        val block = { held++; AutoCloseable { held-- } }
        val bypass = Tool("launch", "launch", execute = { output("started") },
            inboxModeForArguments = { ToolInboxMode.BYPASS })
        runAgent(request(listOf(bypass)).copy(blockToolInbox = { error("unexpected block") }), hooks).toList()
            .let { assertFalse((it.last() as AgentEvent.Finished).message.tool("launch").executionError) }
        val wait = Tool("wait", "wait", waitsForExternalResult = true, execute = { awaitCancellation() })
        val outbox = ToolOutbox { 1 }
        val bound = request(listOf(wait), outbox = outbox).copy(blockToolInbox = block)
        val job = launch { runAgent(bound, hooks).toList() }
        runCurrent()
        assertEquals(1, held)
        assertEquals(0, outbox.runningCount)
        job.cancelAndJoin()
        assertEquals(0, held)
        assertIdle(outbox)
    }

    private fun call(name: String) = UIMessagePart.Tool(
        toolCallId = name,
        toolName = name,
        input = "{}",
        approvalState = ToolApprovalState.Approved,
    )

    private fun assistant(vararg parts: UIMessagePart) = UIMessage(role = MessageRole.ASSISTANT, parts = parts.toList())
    private fun output(text: String): List<UIMessagePart> = listOf(UIMessagePart.Text(text))
    private fun UIMessage.tool(id: String) = getTools().single { it.toolCallId == id }
    private fun UIMessagePart.Tool.outputText() = output.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
    private fun assertIdle(outbox: ToolOutbox) {
        assertEquals(0, outbox.runningCount)
        assertEquals(0, outbox.queuedCount)
    }
}
