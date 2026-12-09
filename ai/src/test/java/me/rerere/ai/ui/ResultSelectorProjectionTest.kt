package me.rerere.ai.ui

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.util.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResultSelectorProjectionTest {
    private fun select(output: List<UIMessagePart>, selector: String): JsonObject {
        val selected = applyResultSelector(output, json.parseToJsonElement(selector)).single() as UIMessagePart.Text
        return json.parseToJsonElement(selected.text) as JsonObject
    }

    private fun text(value: String) = listOf(UIMessagePart.Text(value))

    @Test
    fun `JSON Pointer follows RFC escapes and selects nested JSON`() {
        val selected = select(
            text("""{"a/b":{"~":7}}"""),
            """{"mode":"json_pointer","pointer":"/a~1b/~0"}""",
        )

        assertEquals("selected", selected["status"]?.jsonPrimitive?.content)
        assertEquals("7", selected["content"]?.jsonPrimitive?.content)
    }

    @Test
    fun `invalid JSON Pointer syntax is distinct from a missing path`() {
        val invalid = select(text("""{"value":1}"""), """{"mode":"json_pointer","pointer":"/bad~2escape"}""")
        val missing = select(text("""{"value":1}"""), """{"mode":"json_pointer","pointer":"/absent"}""")

        assertEquals("invalid_selector", invalid["status"]?.jsonPrimitive?.content)
        assertEquals("invalid_json_pointer", invalid["error"]?.jsonPrimitive?.content)
        assertEquals("no_match", missing["status"]?.jsonPrimitive?.content)
        assertFalse(missing.containsKey("content"))
    }

    @Test
    fun `line range preserves source line numbers and handles trailing newlines`() {
        val selected = select(
            text("one\r\ntwo\nthree\n"),
            """{"mode":"line_range","start_line":2,"end_line":3}""",
        )

        assertEquals("2: two\n3: three\n", selected["content"]?.jsonPrimitive?.content)
        assertEquals("false", selected["truncated"]?.jsonPrimitive?.content)
    }

    @Test
    fun `line match supports exact text and bounded RE2 expressions`() {
        val fieldMatch = select(
            text("alpha\nBETA\ngamma"),
            """{"mode":"line_match","field":"beta","ignore_case":true}""",
        )
        val regexMatch = select(
            text("alpha\nBETA\ngamma"),
            """{"mode":"line_match","regex":"^b","ignore_case":true}""",
        )
        val invalidRegex = select(text("alpha"), """{"mode":"line_match","regex":"["}""")
        val unsupportedBackreference = select(text("aa"), """{"mode":"line_match","regex":"(a)\\1"}""")

        assertEquals("2: BETA\n", fieldMatch["content"]?.jsonPrimitive?.content)
        assertEquals("2: BETA\n", regexMatch["content"]?.jsonPrimitive?.content)
        assertEquals("invalid_regex", invalidRegex["error"]?.jsonPrimitive?.content)
        assertEquals("invalid_regex", unsupportedBackreference["error"]?.jsonPrimitive?.content)
    }

    @Test
    fun `multi-part output needs an explicit text part index`() {
        val output = listOf(UIMessagePart.Image("local:image"), UIMessagePart.Text("wanted"))
        val missing = select(output, """{"mode":"line_range","start_line":1,"end_line":1}""")
        val selected = select(output, """{"mode":"line_range","start_line":1,"end_line":1,"part_index":1}""")
        val image = select(output, """{"mode":"line_range","start_line":1,"end_line":1,"part_index":0}""")
        val outOfRange = select(output, """{"mode":"line_range","start_line":1,"end_line":1,"part_index":2}""")

        assertEquals("part_index_required", missing["error"]?.jsonPrimitive?.content)
        assertEquals("1: wanted\n", selected["content"]?.jsonPrimitive?.content)
        assertEquals("selected_part_is_not_text", image["error"]?.jsonPrimitive?.content)
        assertEquals("part_index_out_of_range", outOfRange["error"]?.jsonPrimitive?.content)
    }

    @Test
    fun `a bridge result framing prefix is not part of selected content`() {
        val selected = select(
            text("OK: {\"path\":\"a\",\"text\":\"kept\"}"),
            """{"mode":"json_pointer","pointer":"/text"}""",
        )

        assertEquals("kept", selected["content"]?.jsonPrimitive?.content)
    }

    @Test
    fun `selector and output limits return status instead of leaking an unfiltered value`() {
        val tooLargeSelector = select(
            text("private"),
            """{"mode":"line_match","field":"${"x".repeat(2100)}"}""",
        )
        val tooLargeNode = select(
            text("{\"text\":\"${"x".repeat(9000)}\"}"),
            """{"mode":"json_pointer","pointer":"/text"}""",
        )
        val missing = select(text("private"), """{"mode":"line_match","field":"absent"}""")

        assertEquals("selector_too_large", tooLargeSelector["error"]?.jsonPrimitive?.content)
        assertEquals("selector_output_too_large", tooLargeNode["status"]?.jsonPrimitive?.content)
        assertFalse(tooLargeNode.containsKey("content"))
        assertEquals("no_match", missing["status"]?.jsonPrimitive?.content)
        assertFalse(missing.containsKey("content"))
    }

    @Test
    fun `line match stops at one hundred whole lines and marks truncation`() {
        val source = (1..150).joinToString("\n") { "hit $it" }
        val selected = select(text(source), """{"mode":"line_match","field":"hit"}""")
        val content = selected["content"]?.jsonPrimitive?.content.orEmpty()

        assertEquals(content, 100, content.trimEnd('\n').lineSequence().count())
        assertTrue(content.endsWith("100: hit 100\n"))
        assertEquals("true", selected["truncated"]?.jsonPrimitive?.content)
    }

    @Test
    fun `line range stops at the same hundred line ceiling`() {
        val source = (1..150).joinToString("\n")
        val selected = select(text(source), """{"mode":"line_range","start_line":1,"end_line":150}""")
        val content = selected["content"]?.jsonPrimitive?.content.orEmpty()

        assertEquals(content, 100, content.trimEnd('\n').lineSequence().count())
        assertTrue(content.endsWith("100: 100\n"))
        assertEquals("true", selected["truncated"]?.jsonPrimitive?.content)
    }

    @Test
    fun `the JSON pointer budget covers the whole selection envelope`() {
        // 8 KiB 是整個視圖的上限，不是 content 欄位的上限
        fun payload(size: Int) = "{\"v\":\"" + "x".repeat(size) + "\"}"

        val fits = select(text(payload(8000)), """{"mode":"json_pointer","pointer":"/v"}""")
        val overflows = select(text(payload(8140)), """{"mode":"json_pointer","pointer":"/v"}""")

        assertEquals("selected", fits["status"]?.jsonPrimitive?.content)
        assertEquals("false", fits["truncated"]?.jsonPrimitive?.content)
        assertTrue(fits.toString().toByteArray(Charsets.UTF_8).size <= 8 * 1024)
        // content 本身还没到 8 KiB，加上封套就该拒绝——否则序列化完才发现超限
        assertEquals("selector_output_too_large", overflows["status"]?.jsonPrimitive?.content)
        assertFalse(overflows.containsKey("content"))
    }
}
