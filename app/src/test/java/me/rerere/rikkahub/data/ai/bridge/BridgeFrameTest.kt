package me.rerere.rikkahub.data.ai.bridge

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlinx.serialization.json.jsonPrimitive

class BridgeFrameTest {
    private fun framing(bytes: ByteArray) = BridgeFraming(ByteArrayInputStream(bytes), ByteArrayOutputStream())

    @Test
    fun `LF separates frames and unicode survives a roundtrip`() {
        val bytes = ByteArrayOutputStream()
        val writer = BridgeFraming(ByteArrayInputStream(byteArrayOf()), bytes)
        val first = buildJsonObject { put("task", "预设\nmessage") }
        val second = buildJsonObject { put("type", "shutdown") }
        writer.write(first); writer.write(second)
        val reader = framing(bytes.toByteArray())
        assertEquals(first, reader.read())
        assertEquals(second, reader.read())
        assertNull(reader.read())
    }

    @Test
    fun `truncated and malformed UTF8 frames are refused`() {
        assertThrows(IllegalStateException::class.java) { framing("{}".toByteArray()).read() }
        assertThrows(java.nio.charset.CharacterCodingException::class.java) { framing(byteArrayOf(0xc3.toByte(), 0x28, 10)).read() }
        assertThrows(IllegalStateException::class.java) { framing("[]\n".toByteArray()).read() }
    }

    @Test
    fun `oversized frames are rejected before decoding`() {
        assertThrows(IllegalStateException::class.java) { framing(ByteArray(BRIDGE_FRAME_BYTES) { 32 }).read() }
        val writer = framing(byteArrayOf())
        assertThrows(IllegalArgumentException::class.java) { writer.write(buildJsonObject { put("body", "x".repeat(BRIDGE_FRAME_BYTES)) }) }
    }

    @Test
    fun `canceling each host request returns a correlated terminal failure`() {
        val expected = mapOf("model_request" to "model_reply", "tool_request" to "tool_reply", "approval_request" to "approval_reply")
        expected.forEach { (request, reply) ->
            val result = canceledBridgeReply(buildJsonObject { put("type", request); put("id", "request-1") })
            assertEquals(reply, result["type"]!!.jsonPrimitive.content)
            assertEquals("request-1", result["id"]!!.jsonPrimitive.content)
            if (request == "approval_request") assertEquals("false", result["approved"]!!.jsonPrimitive.content)
            else assertNotNull(result["error"])
        }
    }
}
