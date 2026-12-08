package me.rerere.rikkahub.data.ai.bridge

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class BridgeControlFrameTest {
    @Test
    fun `run frame carries only the input`() {
        val frame = bridgeControlFrame("run", buildJsonObject { put("input", "hello") })

        assertEquals("run", frame["type"]?.jsonPrimitive?.content)
        assertEquals("hello", frame["input"]?.jsonPrimitive?.content)
        assertFalse("request_id" in frame)
    }

    @Test
    fun `abort and shutdown carry no body`() {
        listOf("abort", "shutdown").forEach { type ->
            val frame = bridgeControlFrame(type)
            assertEquals(type, frame["type"]?.jsonPrimitive?.content)
            assertEquals(setOf("type"), frame.keys)
        }
    }

    @Test
    fun `unknown fields and command types are refused`() {
        assertThrows(IllegalArgumentException::class.java) {
            bridgeControlFrame("run", buildJsonObject { put("request_id", "nope") })
        }
        assertThrows(IllegalStateException::class.java) { bridgeControlFrame("dispatch") }
    }
}
