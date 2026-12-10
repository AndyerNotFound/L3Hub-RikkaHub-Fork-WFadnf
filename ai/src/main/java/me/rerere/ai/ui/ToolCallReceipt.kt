package me.rerere.ai.ui

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.rerere.ai.core.RESULT_SELECTOR_KEY
import me.rerere.ai.util.json

private val BODY_KEYS = setOf(
    "text", "content", "new_str", "old_str", "old_text", "new_text", "patch", "code", "message", "body",
)

// These are receipts, not protocol arguments: only useful addressing/control fields for known writers.
private val WORKSPACE_RECEIPT_KEYS = setOf(
    "path", "cwd", "workspace", "action", "branch", "create", "paths", "overwrite", "replace_all",
    "dry_run", "timeout", "background", "run_in_background", "task_id", "command",
)
private val KNOWN_WRITERS = setOf(
    "workspace_write_file", "workspace_edit_file", "workspace_apply_patch", "workspace_git", "workspace_shell",
)

/** Never return raw invalid/oversized input as a receipt. Output remains valid JSON within a UTF-8 budget. */
fun writeCallReceipt(input: String, toolName: String? = null): String {
    if (input.utf8SizeWithin(MAX_SELECTOR_INPUT_BYTES) == null || !boundedJsonShape(input, 32, 20_000)) {
        return """{"receipt":"arguments omitted: input budget exceeded"}"""
    }
    val params = runCatching { json.parseToJsonElement(input.ifBlank { "{}" }) as? JsonObject }.getOrNull()
        ?: return """{"receipt":"arguments omitted: invalid JSON object"}"""
    var nodes = 0
    fun compact(value: JsonElement, key: String?, depth: Int): JsonElement {
        if (++nodes > 256 || depth > 8) return JsonPrimitive("[structure omitted]")
        if (key in BODY_KEYS) return JsonPrimitive("[body omitted]")
        return when (value) {
            is JsonPrimitive -> if (value.isString && value.content.length > 200) {
                JsonPrimitive("[${value.content.length} characters omitted]")
            } else value
            is JsonObject -> JsonObject(value.entries.take(48).associate { (k, v) ->
                k.take(128) to compact(v, k, depth + 1)
            })
            is JsonArray -> JsonArray(value.take(24).map { compact(it, null, depth + 1) } +
                if (value.size > 24) listOf(JsonPrimitive("[remaining items omitted]")) else emptyList())
        }
    }
    val filtered = params.filterKeys {
        it != RESULT_SELECTOR_KEY && (toolName !in KNOWN_WRITERS || it in WORKSPACE_RECEIPT_KEYS)
    }
    val kept = linkedMapOf<String, JsonElement>()
    for ((key, value) in filtered) {
        val safeKey = key.take(128)
        val compacted = compact(value, key, 0)
        val next = JsonObject(kept + (safeKey to compacted))
        // Reserve space for an explicit omission marker rather than cutting JSON mid-token.
        if (next.toString().utf8SizeWithin(MAX_TOOL_RECEIPT_BYTES - 100) == null) {
            kept["receipt_truncated"] = JsonPrimitive(true)
            break
        }
        kept[safeKey] = compacted
    }
    return JsonObject(kept).toString()
}
