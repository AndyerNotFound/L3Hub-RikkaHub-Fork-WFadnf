package me.rerere.rikkahub.data.ai

import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.RESULT_SELECTOR_KEY
import me.rerere.ai.core.Tool
import me.rerere.ai.core.modelParameters

/** Shared guidance; add it once per request rather than repeating it in every tool description. */
internal const val TOOL_RESULT_SELECTOR_INSTRUCTION =
    "## Tool results\n" +
        "For large results, add `result_selector` to that call: `line_range` for lines, `line_match` for text/regex, " +
        "or `json_pointer` for JSON. Use only modes in that tool's schema; omit it when you need everything."

/**
 * Return one shared instruction only if at least one active tool schema actually exposes the selector.
 * Inspect the final schema so an explicitly empty mode set (or a tool-specific schema) is respected.
 */
internal fun toolResultSelectorInstruction(tools: List<Tool>): String? {
    val selectorAvailable = tools.any { tool ->
        val schema = tool.modelParameters() as? InputSchema.Obj
        schema?.properties?.containsKey(RESULT_SELECTOR_KEY) == true
    }
    return TOOL_RESULT_SELECTOR_INSTRUCTION.takeIf { selectorAvailable }
}
