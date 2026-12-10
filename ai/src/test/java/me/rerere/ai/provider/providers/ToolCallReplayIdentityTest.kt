package me.rerere.ai.provider.providers

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.providers.openai.ChatCompletionsAPI
import me.rerere.ai.provider.providers.openai.ReasoningReplayFormat
import me.rerere.ai.ui.InvalidToolCallIdentityException
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.util.KeyRoulette
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ToolCallReplayIdentityTest {
    private fun call(id: String) = UIMessagePart.Tool(id, "read", "{}", output = listOf(UIMessagePart.Text("result")))

    @Test
    fun `shared provider boundary rejects ambiguous IDs even across content boundaries`() {
        for (parts in listOf(
            listOf(call("")),
            listOf(call("same"), UIMessagePart.Text("next round"), call("same")),
            listOf(call("same"), call("same").copy(output = emptyList())),
        )) {
            assertThrows(InvalidToolCallIdentityException::class.java) { groupPartsByToolBoundary(parts) }
        }
    }

    @Test
    fun `OpenAI replay keeps each original protocol ID paired with its result`() {
        val api = ChatCompletionsAPI(OkHttpClient(), KeyRoulette.default())
        val method = ChatCompletionsAPI::class.java.getDeclaredMethod(
            "buildMessages", List::class.java, Boolean::class.javaPrimitiveType,
            ReasoningReplayFormat::class.java, List::class.java,
        ).apply { isAccessible = true }
        val message = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(call("original-a"), call("original-b")))
        val wire = method.invoke(api, listOf(message), false, ReasoningReplayFormat.REASONING_CONTENT, listOf(Modality.TEXT)) as JsonArray
        val ids = wire.first().jsonObject["tool_calls"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content }
        val results = wire.drop(1).map { it.jsonObject["tool_call_id"]!!.jsonPrimitive.content }
        assertEquals(listOf("original-a", "original-b"), ids)
        assertEquals(ids, results)
    }
}
