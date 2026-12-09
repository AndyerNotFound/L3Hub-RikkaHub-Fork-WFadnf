package me.rerere.ai.core

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.util.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ResultSelectorTest {
    @Test
    fun `every tool schema gains the optional selector without touching its own fields`() {
        val tool = Tool(
            name = "read",
            description = "read",
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        put("path", buildJsonObject { put("type", "string") })
                    },
                    required = listOf("path"),
                )
            },
            execute = { emptyList() },
        )

        val schema = tool.modelParameters() as InputSchema.Obj

        assertEquals(listOf("path"), schema.required)
        assertEquals(setOf("path", RESULT_SELECTOR_KEY), schema.properties.keys)
        assertEquals("string", schema.properties.getValue("path").jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals(RESULT_SELECTOR_SCHEMA, schema.properties[RESULT_SELECTOR_KEY])
        // The catalog keeps the authored schema. Only provider-facing schemas receive the wrapper.
        assertEquals(setOf("path"), (tool.parameters() as InputSchema.Obj).properties.keys)
    }

    @Test
    fun `a tool without a schema still offers the selector and gains no required field`() {
        val tool = Tool(name = "time", description = "time", execute = { emptyList() })

        val schema = tool.modelParameters() as InputSchema.Obj

        assertNull(schema.required)
        assertEquals(setOf(RESULT_SELECTOR_KEY), schema.properties.keys)
    }

    @Test
    fun `the selector is removed from tool arguments and everything else is kept`() {
        val args = json.parseToJsonElement(
            """{"path":"/a","result_selector":{"mode":"line_range","start_line":1,"end_line":1},"nested":{"k":[1,2]}}""",
        )

        assertEquals("""{"path":"/a","nested":{"k":[1,2]}}""", args.withoutResultSelector().toString())
        assertEquals("""{"mode":"line_range","start_line":1,"end_line":1}""", args.resultSelectorOrNull().toString())
        assertEquals(args.withoutResultSelector(), args.withoutResultSelector().withoutResultSelector())
    }

    @Test
    fun `arguments without a selector are returned untouched`() {
        val plain = json.parseToJsonElement("""{"path":"/a"}""")

        assertEquals(plain, plain.withoutResultSelector())
        assertNull(plain.resultSelectorOrNull())

        val array = json.parseToJsonElement("[1,2]")
        assertEquals(array, array.withoutResultSelector())
        assertNull(array.resultSelectorOrNull())
    }
}
