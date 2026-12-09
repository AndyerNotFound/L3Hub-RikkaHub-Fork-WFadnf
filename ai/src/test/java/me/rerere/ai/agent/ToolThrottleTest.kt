package me.rerere.ai.agent

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.Provider
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.provider.TextGenerationResult
import me.rerere.ai.ui.StreamChunk
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 调用频率限制：同一个工具两次调用之间要隔够轮次，提前调用只拿到一句等待提示。
 *
 * 一轮 = 一批工具调用；模型每被请求一次，最多发起一批。
 */
class ToolThrottleTest {
    private val model = Model(modelId = "test-model")

    @Test
    fun `a tool limited to three rounds runs once and then asks the model to wait`() = runTest {
        val calls = mutableListOf<String>()
        val search = Tool(
            name = "search",
            description = "search",
            execute = {
                calls += "run"
                listOf(UIMessagePart.Text("hit"))
            },
            minRoundsForArguments = { 3 },
        )
        val provider = ScriptedProvider(
            listOf(
                // 第 1 轮：第一次调用，正常执行
                { toolCall("call-1", "search") },
                // 第 2、3 轮：间隔不够，只回等待提示
                { toolCall("call-2", "search") },
                { toolCall("call-3", "search") },
                // 第 4 轮：距第一次已隔 3 轮，放行
                { toolCall("call-4", "search") },
                { text("done") },
            )
        )

        val finished = runAgent(
            AgentRequest(
                provider = provider,
                providerSetting = ProviderSetting.OpenAI(),
                messages = listOf(UIMessage.user("go")),
                tools = listOf(search),
            ),
            SimpleHooks(model),
        ).toList().last() as AgentEvent.Finished

        assertEquals(AgentFinishReason.Completed, finished.reason)
        // 只有第 1 轮和第 4 轮真正执行
        assertEquals(2, calls.size)
        val message = finished.message
        assertEquals("hit", message.outputOf("call-1"))
        assertTrue(message.outputOf("call-2").startsWith("Please wait"))
        // 第 2 轮提示还差 2 轮，第 3 轮还差 1 轮
        assertTrue(message.outputOf("call-2").contains("2 more round"))
        assertTrue(message.outputOf("call-3").contains("1 more round"))
        assertEquals("hit", message.outputOf("call-4"))
    }

    @Test
    fun `the default interval of one round never throttles`() = runTest {
        val calls = mutableListOf<String>()
        val ping = Tool(
            name = "ping",
            description = "ping",
            execute = {
                calls += "call"
                listOf(UIMessagePart.Text("pong"))
            },
        )
        val provider = ScriptedProvider(
            listOf(
                { toolCall("a", "ping") },
                { toolCall("b", "ping") },
                { toolCall("c", "ping") },
                { text("done") },
            )
        )

        runAgent(
            AgentRequest(
                provider = provider,
                providerSetting = ProviderSetting.OpenAI(),
                messages = listOf(UIMessage.user("go")),
                tools = listOf(ping),
            ),
            SimpleHooks(model),
        ).toList()

        assertEquals(3, calls.size)
    }

    @Test
    fun `throttling one tool does not block another`() = runTest {
        val slow = Tool(
            name = "slow",
            description = "slow",
            execute = { listOf(UIMessagePart.Text("slow-ok")) },
            minRoundsForArguments = { 5 },
        )
        val fast = Tool(
            name = "fast",
            description = "fast",
            execute = { listOf(UIMessagePart.Text("fast-ok")) },
        )
        val provider = ScriptedProvider(
            listOf(
                { toolCall("s1", "slow") },
                { toolCall("f1", "fast") },
                { toolCall("s2", "slow") },
                { text("done") },
            )
        )

        val finished = runAgent(
            AgentRequest(
                provider = provider,
                providerSetting = ProviderSetting.OpenAI(),
                messages = listOf(UIMessage.user("go")),
                tools = listOf(slow, fast),
            ),
            SimpleHooks(model),
        ).toList().last() as AgentEvent.Finished

        assertEquals("slow-ok", finished.message.outputOf("s1"))
        assertEquals("fast-ok", finished.message.outputOf("f1"))
        assertTrue(finished.message.outputOf("s2").startsWith("Please wait"))
    }

    @Test
    fun `a throttled call does not reset the interval`() = runTest {
        // 第 2 轮被拒之后再等，间隔按「上次真正执行」算：第 3 轮正好隔够 2 轮
        val calls = mutableListOf<String>()
        val tool = Tool(
            name = "work",
            description = "work",
            execute = {
                calls += "run"
                listOf(UIMessagePart.Text("ok"))
            },
            minRoundsForArguments = { 2 },
        )
        val provider = ScriptedProvider(
            listOf(
                { toolCall("a", "work") },
                { toolCall("b", "work") },
                { toolCall("c", "work") },
                { text("done") },
            )
        )

        runAgent(
            AgentRequest(
                provider = provider,
                providerSetting = ProviderSetting.OpenAI(),
                messages = listOf(UIMessage.user("go")),
                tools = listOf(tool),
            ),
            SimpleHooks(model),
        ).toList()

        // a 与 c 之间隔了两轮；b 被拒绝不影响计数
        assertEquals(2, calls.size)
    }
}

private class SimpleHooks(private val model: Model) : AgentHooks {
    override suspend fun prepareStep(messages: List<UIMessage>): StepRequest =
        StepRequest(messages, TextGenerationParams(model = model))
}

private class ScriptedProvider(
    private val steps: List<suspend FlowCollector<StreamChunk>.() -> Unit>,
) : Provider<ProviderSetting> {
    private val queue = ArrayDeque(steps)

    override suspend fun listModels(providerSetting: ProviderSetting): List<Model> = emptyList()

    override suspend fun generateText(
        providerSetting: ProviderSetting,
        messages: List<UIMessage>,
        params: TextGenerationParams,
    ): TextGenerationResult = error("streaming only")

    override suspend fun streamText(
        providerSetting: ProviderSetting,
        messages: List<UIMessage>,
        params: TextGenerationParams,
    ): Flow<StreamChunk> = flow {
        val step = queue.removeFirstOrNull() ?: error("no scripted step left")
        // 脚本是带接收者的函数类型，这里显式把当前的 FlowCollector 传进去
        step.invoke(this)
    }
}

private suspend fun FlowCollector<StreamChunk>.toolCall(id: String, name: String, input: String = "{}") {
    emit(StreamChunk.ToolCallStart(id, name))
    emit(StreamChunk.ToolCallDelta(id, inputDelta = input))
    emit(StreamChunk.ToolCallEnd(id))
    emit(StreamChunk.Finish(finishReason = "tool_calls"))
}

private suspend fun FlowCollector<StreamChunk>.text(value: String) {
    emit(StreamChunk.TextStart("t"))
    emit(StreamChunk.TextDelta("t", value))
    emit(StreamChunk.TextEnd("t"))
    emit(StreamChunk.Usage(TokenUsage(promptTokens = 1, completionTokens = 1)))
    emit(StreamChunk.Finish(finishReason = "stop"))
}

private fun UIMessage.outputOf(id: String): String =
    getTools().single { it.toolCallId == id }
        .output.filterIsInstance<UIMessagePart.Text>().joinToString("") { it.text }
