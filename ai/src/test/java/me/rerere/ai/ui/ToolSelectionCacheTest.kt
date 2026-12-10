package me.rerere.ai.ui

import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.ResultQueryMode
import me.rerere.ai.core.Tool
import me.rerere.ai.util.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolSelectionCacheTest {
    private val selector = json.parseToJsonElement("""{"mode":"line_range","start_line":1,"end_line":1}""")
    private val input = """{"result_selector":$selector}"""
    private fun call(id: Int, output: List<UIMessagePart> = listOf(UIMessagePart.Text("preview-$id"))) =
        UIMessagePart.Tool("call-$id", "read", input, output)
    private fun text(tool: UIMessagePart.Tool) = tool.output.filterIsInstance<UIMessagePart.Text>().joinToString { it.text }
    private fun message(parts: List<UIMessagePart>) = UIMessage(role = MessageRole.ASSISTANT, parts = parts)

    @Test
    fun `source identity selector mode and resolver identity all invalidate cached views`() {
        val cache = ToolSelectionCache()
        val source = listOf(UIMessagePart.Text("source"))
        var count = 0
        val compute = { count++; listOf(UIMessagePart.Text("view")) }
        val resolver = Any()
        repeat(2) { cache.select(source, selector, null, resolver, compute) }
        assertEquals(1, count)
        cache.select(source.toMutableList(), selector, null, resolver, compute)
        cache.select(source, selector, setOf(ResultQueryMode.LINE_RANGE), resolver, compute)
        cache.select(source, selector, null, Any(), compute)
        cache.select(source, json.parseToJsonElement("""{"mode":"line_range","start_line":2,"end_line":2}"""), null, resolver, compute)
        assertEquals(5, count)
    }

    @Test
    fun `cold warm and appended requests preserve the exact old prefix including budget failures`() {
        val cache = ToolSelectionCache()
        var reads = 0
        val tool = Tool(
            name = "read", description = "read", execute = { emptyList() },
            selectedResultInputBytes = { MAX_SELECTOR_INPUT_BYTES },
            projectSelectedResult = { _, _, _ -> reads++; listOf(UIMessagePart.Text("selected")) },
        )
        val original = message((0..4).map { call(it) })
        fun project(m: UIMessage, c: ToolSelectionCache?) =
            projectToolResultsForModel(listOf(m), listOf(tool), true, c).single()
        val cold = project(original, cache)
        assertEquals(4, reads)
        assertTrue(text(cold.getTools().last()).contains("input_budget_exceeded"))
        assertEquals(cold, project(original, cache))
        assertEquals(4, reads)
        assertEquals(cold, project(original, null))
        val appended = original.copy(parts = original.parts + call(5))
        assertEquals(cold.parts, project(appended, cache).parts.take(cold.parts.size))
        assertEquals(original.getTools().map { it.input }, cold.getTools().map { it.input })
        assertEquals(original, json.decodeFromString(UIMessage.serializer(), json.encodeToString(UIMessage.serializer(), original)))
    }

    @Test
    fun `output budget is deterministic and cached views cannot bypass it`() {
        val tool = Tool(
            name = "read", description = "read", execute = { emptyList() },
            projectSelectedResult = { _, _, _ -> listOf(UIMessagePart.Text("v".repeat(8000))) },
        )
        val original = message((0..9).map { call(it) })
        val cache = ToolSelectionCache()
        val cold = projectToolResultsForModel(listOf(original), listOf(tool), true, cache)
        assertTrue(text(cold.single().getTools().last()).contains("output_budget_exceeded"))
        assertEquals(cold, projectToolResultsForModel(listOf(original), listOf(tool), true, cache))
        assertFalse(original.getTools().any { text(it).contains("budget_exceeded") })
    }

    @Test
    fun `selector JSON depth and byte limits fail without exposing body`() {
        val deep = "[".repeat(65) + "0" + "]".repeat(65)
        val pointer = json.parseToJsonElement("""{"mode":"json_pointer","pointer":""}""")
        val result = applyResultSelector(listOf(UIMessagePart.Text(deep)), pointer).single() as UIMessagePart.Text
        assertTrue(result.text.contains("structure_too_large"))
        assertFalse(result.text.contains(deep))
        val huge = applyResultSelector(listOf(UIMessagePart.Text("x".repeat(MAX_SELECTOR_INPUT_BYTES + 1))), selector)
        assertTrue((huge.single() as UIMessagePart.Text).text.contains("input_too_large"))
    }

    @Test
    fun `UTF8 budget matches JVM for supplementary and malformed surrogate strings`() {
        for (text in listOf("ascii", "水妖", "😀", "\uD800", "\uDC00", "\uD800x")) {
            val bytes = text.toByteArray(Charsets.UTF_8).size
            assertEquals(bytes, text.utf8SizeWithin(bytes))
            assertEquals(null, text.utf8SizeWithin(bytes - 1))
        }
    }
}
