package me.rerere.rikkahub.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.rerere.ai.agent.AgentEvent
import me.rerere.ai.agent.AgentHooks
import me.rerere.ai.agent.AgentRequest
import me.rerere.ai.agent.StepRequest
import me.rerere.ai.agent.ToolOutbox
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.Provider
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.provider.TextGenerationResult
import me.rerere.ai.ui.StreamChunk
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.Conversation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

@OptIn(ExperimentalCoroutinesApi::class)
class ToolResultRecoveryTest {
    private val model = Model(modelId = "test-model")
    private val provider = object : Provider<ProviderSetting> {
        override suspend fun listModels(providerSetting: ProviderSetting): List<Model> = emptyList()
        override suspend fun generateText(
            providerSetting: ProviderSetting,
            messages: List<UIMessage>,
            params: TextGenerationParams,
        ) = TextGenerationResult(
            id = "done", model = model.modelId,
            message = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("done"))),
        )
        override suspend fun streamText(
            providerSetting: ProviderSetting,
            messages: List<UIMessage>,
            params: TextGenerationParams,
        ): Flow<StreamChunk> = error("Non-streaming test")
    }
    private val hooks = object : AgentHooks {
        override suspend fun prepareStep(messages: List<UIMessage>) =
            StepRequest(messages, TextGenerationParams(model = model))
    }

    @Test
    fun `cancelled service saves buffered completed writes and reopening never executes them again`() = runTest {
        val id = Uuid.random()
        val nodeId = Uuid.random()
        val initial = Conversation.ofId(id).upsertMessage(nodeId, UIMessage(
            role = MessageRole.ASSISTANT, parts = listOf(call("write"), call("wait")),
        ))
        val store = FakeConversationStore(initial)
        val session = ConversationSession(id, initial, this, store, {})
        session.initialize(load = { store.persisted })
        val outbox = ToolOutbox { 1 }
        val consumerBlocked = CompletableDeferred<Unit>()
        var writes = 0
        var resuming = false
        val tools = listOf(
            Tool("write", "write", execute = { writes++; listOf(UIMessagePart.Text("saved")) }),
            Tool("wait", "wait", execute = {
                if (!resuming) awaitCancellation()
                listOf(UIMessagePart.Text("wait complete"))
            }),
        )
        val request = AgentRequest(
            provider = provider, providerSetting = ProviderSetting.OpenAI(),
            messages = initial.currentMessages, tools = tools, stream = false, toolOutbox = outbox,
        )
        val job = launch {
            try {
                session.collectAgentWithToolRecovery(
                    request, hooks, nodeId, StandardTestDispatcher(testScheduler, "producer"),
                ) { event ->
                    if (event is AgentEvent.MessageUpdated) {
                        session.update { it.upsertMessage(nodeId, event.message) }
                        consumerBlocked.complete(Unit)
                        awaitCancellation()
                    }
                }
            } finally {
                session.finishGeneration()
            }
        }
        consumerBlocked.await()
        runCurrent()
        assertEquals(1, writes)
        assertFalse(session.state.value.currentMessages.single().getTools()[0].isExecuted)
        job.cancelAndJoin()

        val persisted = checkNotNull(store.persisted)
        val saved = persisted.currentMessages.single().getTools()[0]
        assertTrue(saved.executionCompleted)
        assertEquals("saved", (saved.output.single() as UIMessagePart.Text).text)
        assertFalse(persisted.currentMessages.single().getTools()[1].isExecuted)
        assertEquals(saved.toolCallId, "write")
        assertEquals(persisted.currentMessages.single().id, session.replyMessageId.value)
        assertEquals(0, outbox.runningCount)
        assertEquals(0, outbox.queuedCount)

        resuming = true
        val reopened = ConversationSession(id, persisted, this, store, {})
        reopened.initialize(load = { store.persisted })
        reopened.collectAgentWithToolRecovery(
            request.copy(messages = persisted.currentMessages), hooks, nodeId,
            StandardTestDispatcher(testScheduler, "resumed-producer"),
        ) { event ->
            if (event is AgentEvent.MessageUpdated) reopened.update { it.upsertMessage(nodeId, event.message) }
        }
        reopened.finishGeneration()
        assertEquals(1, writes)
        assertTrue(checkNotNull(store.persisted).currentMessages.single().getTools().all { it.isExecuted })
        assertTrue(checkNotNull(store.persisted).currentMessages.single().parts.last() is UIMessagePart.Text)
        assertEquals(0, outbox.runningCount)
        assertEquals(0, outbox.queuedCount)
    }

    private fun call(name: String) = UIMessagePart.Tool(
        toolCallId = name, toolName = name, input = "{}", approvalState = ToolApprovalState.Approved,
    )
}
