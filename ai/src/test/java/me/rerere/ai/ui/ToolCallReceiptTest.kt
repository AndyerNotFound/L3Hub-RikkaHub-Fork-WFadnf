package me.rerere.ai.ui

import kotlinx.serialization.json.jsonObject
import me.rerere.ai.util.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolCallReceiptTest {
    @Test
    fun `known editors retain addressing but omit old and new bodies`() {
        val receipt = writeCallReceipt("""{"path":"/a","old_text":"old secret","new_text":"new secret","replace_all":true,"unexpected":"private"}""", "workspace_edit_file")
        assertEquals("""{"path":"/a","replace_all":true}""", receipt)
    }

    @Test
    fun `unknown tools recursively omit bodies and bound nested arrays`() {
        val receipt = writeCallReceipt("""{"payload":{"old_text":"secret one","items":[{"new_text":"secret two"}]},"id":"task-1"}""")
        assertFalse(receipt.contains("secret"))
        assertTrue(receipt.contains("task-1"))
        json.parseToJsonElement(receipt).jsonObject
    }

    @Test
    fun `UTF8 output budget and valid JSON hold with many multibyte keys and values`() {
        val input = (1..100).joinToString(prefix = "{", postfix = "}") { "\"key$it\":\"${"鱼".repeat(199)}\"" }
        val receipt = writeCallReceipt(input)
        assertTrue(receipt.toByteArray(Charsets.UTF_8).size <= MAX_TOOL_RECEIPT_BYTES)
        assertTrue(receipt.contains("receipt_truncated"))
        json.parseToJsonElement(receipt).jsonObject
        assertEquals(receipt, writeCallReceipt(input))
    }

    @Test
    fun `invalid oversized or excessively deep input never falls back to raw arguments`() {
        val deep = "[".repeat(100) + "\"secret\"" + "]".repeat(100)
        for (input in listOf("secret invalid input", deep, "x".repeat(MAX_SELECTOR_INPUT_BYTES + 1))) {
            val receipt = writeCallReceipt(input)
            assertFalse(receipt.contains("secret"))
            assertTrue(receipt.toByteArray(Charsets.UTF_8).size <= MAX_TOOL_RECEIPT_BYTES)
            json.parseToJsonElement(receipt).jsonObject
        }
    }
}
