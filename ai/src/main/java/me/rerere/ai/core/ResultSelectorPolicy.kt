package me.rerere.ai.core

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Enforce the tool's query-mode policy before execution and when projecting saved results.
 *
 * null keeps all modes (including JSON Pointer); an empty set disables selectors. A configured
 * set never enables JSON Pointer, matching [resultSelectorSchema]. Field and regex matching share
 * a wire mode but must be checked separately. This checks policy, not result-dependent selection
 * or the complete selector syntax; those remain the projection parser's responsibility.
 *
 * Errors are bounded codes, never caller arguments or tool output.
 */
fun resultSelectorPolicyError(selector: JsonElement, modes: Set<ResultQueryMode>?): String? {
    if (modes?.isEmpty() == true) return "result_selector_disabled"
    val fields = selector as? JsonObject ?: return "selector_must_be_an_object"
    val mode = (fields["mode"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        ?: return "mode_required"
    val queryMode = when (mode) {
        "json_pointer" -> return if (modes == null) null else "result_selector_mode_disabled"
        "line_range" -> ResultQueryMode.LINE_RANGE
        "line_match" -> {
            val field = "field" in fields
            val regex = "regex" in fields
            if (field == regex) return "choose_exactly_one_of_field_or_regex"
            if (field) ResultQueryMode.FIELD_MATCH else ResultQueryMode.REGEX_MATCH
        }
        else -> return "unsupported_mode"
    }
    return if (modes != null && queryMode !in modes) "result_selector_mode_disabled" else null
}
