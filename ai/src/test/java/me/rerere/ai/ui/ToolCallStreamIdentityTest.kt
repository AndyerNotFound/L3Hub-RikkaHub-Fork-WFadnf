package me.rerere.ai.ui

import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.TextGenerationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ToolCallStreamIdentityTest {
    private fun message(parts: List<UIMessagePart> = emptyList()) = UIMessage(role = MessageRole.ASSISTANT, parts = parts)
    private fun call(id: String) = UIMessagePart.Tool(id, "write", "{}", output = listOf(UIMessagePart.Text("old result")))

    @Test
    fun `interleaved stream updates and outputs touch only their registered local parts`() {
        val handler = StreamChunkHandler()
        var messages = listOf(message(listOf(call("old"))))
        val chunks = listOf(
            StreamChunk.ToolCallStart("a", "first"), StreamChunk.ToolCallStart("b", "second"),
            StreamChunk.ToolCallDelta("b", inputDelta = "{\"b\":2}"),
            StreamChunk.ToolCallDelta("a", inputDelta = "{\"a\":1}"),
            StreamChunk.ToolCallEnd("a"), StreamChunk.ToolCallOutput("a", "remote result"),
        )
        for (chunk in chunks) messages = handler.handle(messages, chunk)
        val tools = messages.single().getTools()
        assertEquals(listOf("old", "a", "b"), tools.map { it.toolCallId })
        assertEquals("{}", tools[0].input)
        assertEquals("old result", (tools[0].output.single() as UIMessagePart.Text).text)
        assertEquals("{\"a\":1}", tools[1].input)
        assertEquals("remote result", (tools[1].output.single() as UIMessagePart.Text).text)
        assertEquals("{\"b\":2}", tools[2].input)
        assertEquals(emptyList<UIMessagePart>(), tools[2].output)
    }

    @Test
    fun `stream start cannot reuse a prior round ID or repeat a current start`() {
        val handler = StreamChunkHandler()
        val original = listOf(message(listOf(call("old"))))
        assertThrows(InvalidToolCallIdentityException::class.java) { handler.handle(original, StreamChunk.ToolCallStart("old", "new")) }
        val started = handler.handle(original, StreamChunk.ToolCallStart("new", "write"))
        assertThrows(InvalidToolCallIdentityException::class.java) { handler.handle(started, StreamChunk.ToolCallStart("new", "write")) }
        assertEquals("write", original.single().getTools().single().toolName)
    }

    @Test
    fun `orphan deltas and outputs cannot attach to an older message tool`() {
        val original = listOf(message(listOf(call("old"))))
        for (chunk in listOf(StreamChunk.ToolCallDelta("old", inputDelta = "bad"), StreamChunk.ToolCallOutput("old", "bad"))) {
            assertThrows(InvalidToolCallIdentityException::class.java) { StreamChunkHandler().handle(original, chunk) }
        }
        assertEquals("{}", original.single().getTools().single().input)
    }

    @Test
    fun `finish clears tool locations and a stale message cannot receive the stream`() {
        val handler = StreamChunkHandler()
        val started = handler.handle(listOf(message()), StreamChunk.ToolCallStart("a", "read"))
        val other = listOf(started.single().copy(id = kotlin.uuid.Uuid.random()))
        assertThrows(InvalidToolCallIdentityException::class.java) { handler.handle(other, StreamChunk.ToolCallDelta("a", inputDelta = "{}")) }
        val finished = handler.handle(started, StreamChunk.Finish(finishReason = "stop"))
        assertThrows(InvalidToolCallIdentityException::class.java) { handler.handle(finished, StreamChunk.ToolCallOutput("a", "bad")) }
    }

    @Test
    fun `complete non-stream calls append independently rather than merging arguments`() {
        val original = listOf(message(listOf(call("a"))))
        val result = TextGenerationResult(id = "r", model = "m", message = message(listOf(call("b"))))
        val updated = original.handleTextGenerationResult(result).single().getTools()
        assertEquals(listOf("a", "b"), updated.map { it.toolCallId })
        assertEquals(listOf("{}", "{}"), updated.map { it.input })
    }

    @Test
    fun `non-stream duplicate or blank calls are rejected without changing saved calls`() {
        val original = listOf(message(listOf(call("a"))))
        for (parts in listOf(listOf(call("a")), listOf(call("")), listOf(call("b"), call("b")))) {
            val result = TextGenerationResult(id = "r", model = "m", message = message(parts))
            assertThrows(InvalidToolCallIdentityException::class.java) { original.handleTextGenerationResult(result) }
        }
        assertEquals(1, original.single().getTools().size)
        assertEquals("{}", original.single().getTools().single().input)
    }
}
