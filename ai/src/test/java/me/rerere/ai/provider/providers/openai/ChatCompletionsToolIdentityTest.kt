package me.rerere.ai.provider.providers.openai

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.provider.stream.SseEvent
import me.rerere.ai.ui.InvalidToolCallIdentityException
import me.rerere.ai.ui.StreamChunk
import me.rerere.ai.util.KeyRoulette
import me.rerere.ai.util.json
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class ChatCompletionsToolIdentityTest {
    private fun parse(raw: String) = parseChatCompletionsToolCalls(json.parseToJsonElement(raw) as JsonArray)
    private fun call(id: String) = """{"id":$id,"type":"function","function":{"name":"write","arguments":"{}"}}"""

    private fun event(index: Int, id: String? = null, input: String = "") = SseEvent(data =
        buildJsonObject {
            put("id", "response")
            put("choices", buildJsonArray { add(buildJsonObject {
                put("delta", buildJsonObject { put("tool_calls", buildJsonArray { add(buildJsonObject {
                    put("index", index)
                    if (id != null) put("id", json.parseToJsonElement(id))
                    put("function", buildJsonObject { put("arguments", input) })
                }) }) })
            }) })
        }.toString(),
    )

    @Test
    fun `complete calls require original nonblank string IDs`() {
        val calls = parse("[${call("\"original-id\"")},${call("\"second-id\"")}]")
        assertEquals(listOf("original-id", "second-id"), calls.map { it.toolCallId })
        for (value in listOf("null", "\"\"", "\" \"", "1", "{}", "[]")) {
            assertThrows(InvalidToolCallIdentityException::class.java) { parse("[${call(value)}]") }
        }
        assertThrows(InvalidToolCallIdentityException::class.java) {
            parse("""[{"function":{"name":"write","arguments":"{}"}}]""")
        }
    }

    @Test
    fun `complete response duplicates and malformed call objects are rejected as a batch`() {
        for (raw in listOf("[${call("\"same\"")},${call("\"same\"")}]", "[null]", "[[]]")) {
            assertThrows(InvalidToolCallIdentityException::class.java) { parse(raw) }
        }
    }

    @Test
    fun `the actual non-stream parser delegates to identity validation`() {
        val api = ChatCompletionsAPI(OkHttpClient(), KeyRoulette.default())
        val method = ChatCompletionsAPI::class.java.getDeclaredMethod("parseMessage", kotlinx.serialization.json.JsonObject::class.java)
        method.isAccessible = true
        val payload = json.parseToJsonElement("""{"role":"assistant","tool_calls":[${call("\"\"")}]}""")
        val thrown = assertThrows(java.lang.reflect.InvocationTargetException::class.java) { method.invoke(api, payload) }
        assertEquals(InvalidToolCallIdentityException::class.java, thrown.cause?.javaClass)
    }

    @Test
    fun `stream identity allows omitted continuation IDs without changing their protocol value`() {
        val ids = ChatCompletionsToolCallIds()
        assertEquals("raw-1", ids.resolve(0, JsonPrimitive("raw-1")))
        assertEquals("raw-2", ids.resolve(1, JsonPrimitive("raw-2")))
        assertEquals("raw-1", ids.resolve(0, null))
        assertEquals("raw-2", ids.resolve(1, JsonNull))
        assertEquals("raw-1", ids.resolve(0, JsonPrimitive("raw-1")))
    }

    @Test
    fun `stream index collisions changed IDs and missing first IDs are rejected`() {
        val ids = ChatCompletionsToolCallIds()
        ids.resolve(0, JsonPrimitive("raw"))
        assertThrows(InvalidToolCallIdentityException::class.java) { ids.resolve(1, JsonPrimitive("raw")) }
        assertThrows(InvalidToolCallIdentityException::class.java) { ids.resolve(0, JsonPrimitive("changed")) }
        assertThrows(InvalidToolCallIdentityException::class.java) { ids.resolve(-1, JsonPrimitive("negative")) }
        for (raw in listOf(null, JsonNull, JsonPrimitive(""), JsonPrimitive(42), json.parseToJsonElement("{}"))) {
            assertThrows(InvalidToolCallIdentityException::class.java) { ChatCompletionsToolCallIds().resolve(0, raw) }
        }
    }

    @Test
    fun `actual decoder refuses duplicate protocol IDs before merging two parallel calls`() {
        val decoder = ChatCompletionsStreamDecoder()
        decoder.accept(event(0, "\"same\"", "{}"))
        assertThrows(InvalidToolCallIdentityException::class.java) { decoder.accept(event(1, "\"same\"", "{}")) }
    }

    @Test
    fun `actual decoder keeps interleaved continuation input on the original ID`() {
        val decoder = ChatCompletionsStreamDecoder()
        val chunks = listOf(
            event(0, "\"a\"", "{\"a\":"), event(1, "\"b\"", "{}"), event(0, input = "1}"),
        ).flatMap { decoder.accept(it).chunks }
        assertEquals(listOf("a", "b"), chunks.filterIsInstance<StreamChunk.ToolCallStart>().map { it.id })
        assertEquals("{\"a\":1}", chunks.filterIsInstance<StreamChunk.ToolCallDelta>().filter { it.id == "a" }.joinToString("") { it.inputDelta })
    }

    @Test
    fun `actual decoder rejects missing first ID and noninteger indexes instead of inventing identity`() {
        assertThrows(InvalidToolCallIdentityException::class.java) { ChatCompletionsStreamDecoder().accept(event(0)) }
        val invalid = event(0, "\"a\"").data.replace("\"index\":0", "\"index\":\"zero\"")
        assertThrows(InvalidToolCallIdentityException::class.java) { ChatCompletionsStreamDecoder().accept(SseEvent(data = invalid)) }
    }

    @Test
    fun `parallel continuations without an index must supply an unambiguous original ID`() {
        val ids = ChatCompletionsToolCallIds()
        ids.resolve(0, JsonPrimitive("a"))
        ids.resolve(1, JsonPrimitive("b"))
        assertEquals("b", ids.resolveWithoutIndex(0, JsonPrimitive("b")))
        assertThrows(InvalidToolCallIdentityException::class.java) { ids.resolveWithoutIndex(0, null) }
        assertThrows(InvalidToolCallIdentityException::class.java) { ids.resolve(0, JsonPrimitive("")) }
    }

    @Test
    fun `single-call relays may omit indexes but cannot omit the original first ID`() {
        val ids = ChatCompletionsToolCallIds()
        assertEquals("a", ids.resolveWithoutIndex(0, JsonPrimitive("a")))
        assertEquals("a", ids.resolveWithoutIndex(0, null))
        val nonzeroIndex = ChatCompletionsToolCallIds()
        nonzeroIndex.resolve(3, JsonPrimitive("only-call"))
        assertEquals("only-call", nonzeroIndex.resolveWithoutIndex(0, null))
        assertThrows(InvalidToolCallIdentityException::class.java) { ChatCompletionsToolCallIds().resolveWithoutIndex(0, null) }
    }

    @Test
    fun `error messages do not contain upstream identifiers`() {
        val ids = ChatCompletionsToolCallIds()
        ids.resolve(0, JsonPrimitive("sensitive-id"))
        val error = assertThrows(InvalidToolCallIdentityException::class.java) { ids.resolve(1, JsonPrimitive("sensitive-id")) }
        assertFalse(error.message.orEmpty().contains("sensitive-id"))
    }
}
