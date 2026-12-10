package me.rerere.ai.ui

/** Host metadata reference to an immutable managed original; adapters never infer it from body text. */
const val TOOL_OUTPUT_ATTACHMENT_METADATA = "tool_output_attachment"

/** Budgets concern model views, never the persisted original tool result. */
const val MAX_SELECTOR_INPUT_BYTES = 2 * 1024 * 1024
const val MAX_SELECTOR_REQUEST_INPUT_BYTES = 8 * 1024 * 1024
const val MAX_SELECTOR_REQUEST_OUTPUT_BYTES = 64 * 1024
const val MAX_TOOL_RECEIPT_BYTES = 4 * 1024

/** Count UTF-8 without allocating a second copy of an unbounded string. Returns null on overflow. */
fun String.utf8SizeWithin(limit: Int): Int? {
    var size = 0
    var index = 0
    while (index < length) {
        val c = this[index++]
        val bytes = when {
            c.code < 0x80 -> 1
            c.code < 0x800 -> 2
            c.isHighSurrogate() && index < length && this[index].isLowSurrogate() -> { index++; 4 }
            c.isSurrogate() -> 1 // JVM UTF-8 replacement for an isolated surrogate is '?'.
            else -> 3
        }
        if (bytes > limit - size) return null
        size += bytes
    }
    return size
}

/** Preflight only; kotlinx.serialization remains the JSON parser. Strings and escaped quotes are skipped. */
fun boundedJsonShape(text: String, maxDepth: Int = 64, maxTokens: Int = 100_000): Boolean {
    var depth = 0
    var tokens = 0
    var quoted = false
    var escaped = false
    for (c in text) {
        if (quoted) {
            if (escaped) escaped = false
            else if (c == '\\') escaped = true
            else if (c == '"') quoted = false
            continue
        }
        when (c) {
            '"' -> { quoted = true; tokens++ }
            '{', '[' -> { depth++; tokens++ }
            '}', ']' -> depth--
            ',', ':' -> tokens++
        }
        if (depth > maxDepth || tokens > maxTokens) return false
    }
    return true
}
