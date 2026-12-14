package me.rerere.ai.provider

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.ServerToolStatus
import me.rerere.ai.ui.StreamChunk
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentFilteringProviderTest {
    private val target = RecordingProvider()
    private val manager = ProviderManager(mapOf("openai" to target))
    private val enabled = ProviderSetting.OpenAI(
        guard = ProviderGuard(defaultContentFilter = true),
        apiKey = "opaque-test-value",
    )
    private val params = TextGenerationParams(Model(), customHeaders = listOf(CustomHeader("X-Test", "unchanged")))

    @Test
    fun `existing configuration stays off and all provider types persist independent values`() {
        val serializer = ProviderSetting.serializer()
        val legacy = Json.decodeFromString(serializer, """{"type":"openai","guard":{"rpmLimit":8}}""")
        assertFalse(legacy.guard.defaultContentFilter)
        listOf(
            legacy, ProviderSetting.Google(), ProviderSetting.Claude(),
            ProviderSetting.ChatGPT(), ProviderSetting.Grok(), ProviderSetting.DeepSeekAccount(),
        ).forEach { original ->
            val edited = original.copyProvider(guard = original.guard.copy(defaultContentFilter = true))
            val restored = Json.decodeFromString(serializer, Json.encodeToString(serializer, edited))
            assertTrue(restored.copyProvider(name = "renamed").guard.defaultContentFilter)
            assertEquals(original.guard.rpmLimit, restored.guard.rpmLimit)
            assertFalse(original.guard.defaultContentFilter)
        }
    }

    @Test
    fun `both text paths mask outbound copies only and disabled provider sends originals`() = runTest {
        val image = UIMessagePart.Image("file:///local/192.0.2.1.jpg")
        val original = listOf(
            message(MessageRole.SYSTEM, UIMessagePart.Text("alice@example.org")),
            message(MessageRole.ASSISTANT, UIMessagePart.Text("10.1.2.3")),
            message(MessageRole.USER, UIMessagePart.Text(enabled.apiKey), image),
        )
        val provider = manager.getProviderByType(enabled)
        provider.generateText(enabled, original, params)
        provider.streamText(enabled, original, params)
        assertEquals(2, target.received.size)
        target.received.forEach { sent ->
            assertEquals(original.map { it.id }, sent.map { it.id })
            assertEquals(listOf("[EMAIL]", "[IP]", "[API_KEY]"), sent.map { (it.parts.first() as UIMessagePart.Text).text })
            assertSame(image, sent.last().parts.last())
        }
        assertEquals(
            listOf("alice@example.org", "10.1.2.3", enabled.apiKey),
            original.map { (it.parts.first() as UIMessagePart.Text).text },
        )
        assertSame(params, target.lastParams)
        assertSame(enabled, target.lastProvider)

        val disabled = ProviderSetting.OpenAI()
        val unfiltered = manager.getProviderByType(disabled)
        assertSame(target, unfiltered)
        unfiltered.generateText(disabled, original, params)
        assertSame(original, target.received.last())
    }

    @Test
    fun `tool arguments results and replayed metadata are masked without corrupting JSON or protocol IDs`() = runTest {
        val input = """{"args":[{"password":"two words","limit":2,"ok":true,"host":"192.0.2.5"}]}"""
        val output = UIMessagePart.Text("""{"api_key":"example","phone":13800000000}""")
        val tool = UIMessagePart.Tool("call-1", "lookup", input, listOf(output))
        val server = UIMessagePart.ServerTool(
            toolCallId = "call-2",
            toolName = "search",
            output = JsonPrimitive("alice@example.org"),
            status = ServerToolStatus.COMPLETED,
            metadata = buildJsonObject {
                put("server_tool_result", buildJsonObject {
                    put("tool_use_id", "call-2")
                    put("content", "alice@example.org")
                })
            },
        )
        val signed = UIMessagePart.Reasoning("192.0.2.1", metadata = buildJsonObject { put("signature", "test") })
        val message = message(MessageRole.ASSISTANT, signed, tool, server)
        manager.getProviderByType(enabled).streamText(enabled, listOf(message), params)
        val sent = target.received.single().single().parts
        assertEquals(2, sent.size)
        val maskedTool = sent.first() as UIMessagePart.Tool
        assertEquals(tool.toolCallId, maskedTool.toolCallId)
        assertEquals(
            Json.parseToJsonElement("""{"args":[{"password":"[SECRET]","limit":2,"ok":true,"host":"[IP]"}]}"""),
            maskedTool.inputAsJson(),
        )
        assertEquals(
            """{"api_key":"[SECRET]","phone":"[PHONE]"}""",
            (maskedTool.output.single() as UIMessagePart.Text).text,
        )
        val maskedServer = sent.last() as UIMessagePart.ServerTool
        assertEquals(JsonPrimitive("[EMAIL]"), maskedServer.output)
        assertEquals(
            Json.parseToJsonElement("""{"tool_use_id":"call-2","content":"[EMAIL]"}"""),
            maskedServer.metadata?.get("server_tool_result"),
        )
        assertEquals(input, tool.input)
        assertSame(output, tool.output.single())
        assertEquals(JsonPrimitive("alice@example.org"), server.output)
    }

    private fun message(role: MessageRole, vararg parts: UIMessagePart) = UIMessage(role = role, parts = parts.toList())

    private class RecordingProvider : Provider<ProviderSetting.OpenAI> {
        val received = mutableListOf<List<UIMessage>>()
        lateinit var lastProvider: ProviderSetting.OpenAI
        lateinit var lastParams: TextGenerationParams

        override suspend fun listModels(providerSetting: ProviderSetting.OpenAI): List<Model> = emptyList()

        override suspend fun generateText(
            providerSetting: ProviderSetting.OpenAI,
            messages: List<UIMessage>,
            params: TextGenerationParams,
        ): TextGenerationResult {
            received.add(messages)
            lastProvider = providerSetting
            lastParams = params
            return TextGenerationResult("response", "test", messages.first())
        }

        override suspend fun streamText(
            providerSetting: ProviderSetting.OpenAI,
            messages: List<UIMessage>,
            params: TextGenerationParams,
        ): Flow<StreamChunk> {
            received.add(messages)
            lastProvider = providerSetting
            lastParams = params
            return emptyFlow()
        }
    }
}
