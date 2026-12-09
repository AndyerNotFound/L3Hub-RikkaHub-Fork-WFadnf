package me.rerere.ai.core

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResultSelectorModesTest {
    private fun tool(modes: Set<ResultQueryMode>?) = Tool(
        name = "read",
        description = "read",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject { put("path", buildJsonObject { put("type", "string") }) },
                required = listOf("path"),
            )
        },
        execute = { emptyList() },
        resultSelectorModes = modes,
    )

    private fun selectorModes(schema: InputSchema): List<String> {
        val selector = (schema as InputSchema.Obj).properties.getValue(RESULT_SELECTOR_KEY).jsonObject
        return selector.getValue("properties").jsonObject
            .getValue("mode").jsonObject
            .getValue("enum").jsonArray
            .map { it.jsonPrimitive.content }
    }

    private fun selectorFields(schema: InputSchema): Set<String> =
        (schema as InputSchema.Obj).properties.getValue(RESULT_SELECTOR_KEY).jsonObject
            .getValue("properties").jsonObject.keys

    @Test
    fun `an untouched tool keeps the full selector`() {
        val schema = tool(modes = null).modelParameters()

        assertEquals(listOf("json_pointer", "line_range", "line_match"), selectorModes(schema))
        assertEquals(RESULT_SELECTOR_SCHEMA, (schema as InputSchema.Obj).properties[RESULT_SELECTOR_KEY])
    }

    @Test
    fun `checking nothing drops the selector entirely`() {
        val schema = tool(modes = emptySet()).modelParameters() as InputSchema.Obj

        assertEquals(setOf("path"), schema.properties.keys)
        assertEquals(listOf("path"), schema.required)
    }

    @Test
    fun `line range alone leaves only that mode and its coordinates`() {
        val schema = tool(modes = setOf(ResultQueryMode.LINE_RANGE)).modelParameters()

        assertEquals(listOf("line_range"), selectorModes(schema))
        assertEquals(setOf("mode", "start_line", "end_line", "part_index"), selectorFields(schema))
        // 工具自己的字段不受影响
        assertTrue((schema as InputSchema.Obj).properties.containsKey("path"))
    }

    @Test
    fun `field and regex match share one mode but expose their own keys`() {
        val both = tool(modes = setOf(ResultQueryMode.FIELD_MATCH, ResultQueryMode.REGEX_MATCH)).modelParameters()
        assertEquals(listOf("line_match"), selectorModes(both))
        assertEquals(
            setOf("mode", "field", "regex", "ignore_case", "part_index"),
            selectorFields(both),
        )

        val fieldOnly = tool(modes = setOf(ResultQueryMode.FIELD_MATCH)).modelParameters()
        assertEquals(setOf("mode", "field", "ignore_case", "part_index"), selectorFields(fieldOnly))

        val regexOnly = tool(modes = setOf(ResultQueryMode.REGEX_MATCH)).modelParameters()
        assertEquals(setOf("mode", "regex", "ignore_case", "part_index"), selectorFields(regexOnly))
    }

    @Test
    fun `line range combined with matching keeps both modes`() {
        val schema = tool(
            modes = setOf(ResultQueryMode.LINE_RANGE, ResultQueryMode.REGEX_MATCH),
        ).modelParameters()

        assertEquals(listOf("line_range", "line_match"), selectorModes(schema))
        assertEquals(
            setOf("mode", "start_line", "end_line", "regex", "ignore_case", "part_index"),
            selectorFields(schema),
        )
    }

    @Test
    fun `the narrowed selector is still strict about unknown keys`() {
        val selector = (tool(modes = setOf(ResultQueryMode.LINE_RANGE)).modelParameters() as InputSchema.Obj)
            .properties.getValue(RESULT_SELECTOR_KEY).jsonObject

        assertEquals("object", selector.getValue("type").jsonPrimitive.content)
        assertEquals("false", selector.getValue("additionalProperties").jsonPrimitive.content)
        assertEquals("mode", selector.getValue("required").jsonArray.single().jsonPrimitive.content)
    }

    @Test
    fun `an unknown mode name decodes to null instead of guessing`() {
        assertNull(ResultQueryMode.fromName("json_pointer"))
        assertNull(ResultQueryMode.fromName(null))
        assertNull(ResultQueryMode.fromName("  "))
        // 枚举名与序列化名都认，旧数据换了写法也不会丢
        assertEquals(ResultQueryMode.FIELD_MATCH, ResultQueryMode.fromName("FIELD_MATCH"))
        assertEquals(ResultQueryMode.FIELD_MATCH, ResultQueryMode.fromName("field_match"))
        assertEquals(ResultQueryMode.LINE_RANGE, ResultQueryMode.fromName("line_range"))
        assertEquals(
            listOf(ResultQueryMode.LINE_RANGE, ResultQueryMode.FIELD_MATCH, ResultQueryMode.REGEX_MATCH),
            ResultQueryMode.displayOrder,
        )
    }
}
