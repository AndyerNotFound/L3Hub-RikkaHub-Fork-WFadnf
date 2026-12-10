package me.rerere.ai.core

import me.rerere.ai.util.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ResultSelectorPolicyTest {
    private val selectors = listOf(
        ResultQueryMode.LINE_RANGE to """{"mode":"line_range","start_line":1,"end_line":1}""",
        ResultQueryMode.FIELD_MATCH to """{"mode":"line_match","field":"needle"}""",
        ResultQueryMode.REGEX_MATCH to """{"mode":"line_match","regex":"^needle"}""",
    )
    private val pointer = """{"mode":"json_pointer","pointer":"/value"}"""

    private fun error(selector: String, modes: Set<ResultQueryMode>?) =
        resultSelectorPolicyError(json.parseToJsonElement(selector), modes)

    @Test
    fun `unconfigured tools keep every supported mode`() {
        (selectors.map { it.second } + pointer).forEach { selector ->
            assertNull(selector, error(selector, null))
        }
    }

    @Test
    fun `an empty mode set rejects every selector`() {
        (selectors.map { it.second } + pointer).forEach { selector ->
            assertEquals(selector, "result_selector_disabled", error(selector, emptySet()))
        }
    }

    @Test
    fun `all configured subsets enforce field and regex independently and exclude JSON pointer`() {
        val modes = ResultQueryMode.displayOrder
        for (mask in 1 until (1 shl modes.size)) {
            val allowed = modes.filterIndexed { index, _ -> (mask and (1 shl index)) != 0 }.toSet()
            selectors.forEach { (mode, selector) ->
                val expected = if (mode in allowed) null else "result_selector_mode_disabled"
                assertEquals("$allowed: $selector", expected, error(selector, allowed))
            }
            assertEquals("result_selector_mode_disabled", error(pointer, allowed))
        }
    }

    @Test
    fun `malformed mode values return bounded errors instead of throwing`() {
        for (selector in listOf("null", "[]", "false", "\"line_range\"")) {
            assertEquals("selector_must_be_an_object", error(selector, null))
        }
        for (selector in listOf("{}", """{"mode":{}}""", """{"mode":[]}""", """{"mode":1}""")) {
            assertEquals("mode_required", error(selector, null))
        }
        assertEquals("unsupported_mode", error("""{"mode":"slice"}""", null))
    }

    @Test
    fun `ambiguous matching cannot smuggle a disabled query kind`() {
        val both = """{"mode":"line_match","field":"needle","regex":".*"}"""
        val missing = """{"mode":"line_match"}"""
        for (allowed in listOf(null, setOf(ResultQueryMode.FIELD_MATCH), setOf(ResultQueryMode.REGEX_MATCH))) {
            assertEquals("choose_exactly_one_of_field_or_regex", error(both, allowed))
            assertEquals("choose_exactly_one_of_field_or_regex", error(missing, allowed))
        }
        assertEquals(
            "result_selector_mode_disabled",
            error("""{"mode":"line_match","regex":null}""", setOf(ResultQueryMode.FIELD_MATCH)),
        )
    }
}
