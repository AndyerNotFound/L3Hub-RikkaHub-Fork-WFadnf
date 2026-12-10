package me.rerere.ai.ui

import com.google.re2j.Pattern
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import me.rerere.ai.core.ResultQueryMode
import me.rerere.ai.core.resultSelectorPolicyError
import me.rerere.ai.util.json

private const val MAX_SELECTOR_BYTES = 2 * 1024
private const val MAX_POINTER_BYTES = 1024
private const val MAX_FIELD_BYTES = 1024
private const val MAX_REGEX_BYTES = 256
private const val MAX_OUTPUT_BYTES = 8 * 1024
private const val MAX_MATCH_LINES = 100

/**
 * 用呼叫上附的 [result_selector] 取代工具結果，作為發給模型的視圖。
 *
 * 只改請求副本；會話裡保存的仍是完整結果。選擇器無效、沒有匹配或選中內容超限時，回傳帶 `kind=result_selection`
 * 的狀態物件，絕不退回未篩選的正文。三種模式與上限和 LLL 的 `result_selector` 一致。
 * [allowedModes] also applies to old history: schema changes alone cannot restrict saved calls.
 */
fun applyResultSelector(
    output: List<UIMessagePart>,
    selector: JsonElement,
    allowedModes: Set<ResultQueryMode>? = null,
): List<UIMessagePart> = listOf(UIMessagePart.Text(selectResult(output, selector, allowedModes).toString()))

private fun selectResult(
    output: List<UIMessagePart>,
    raw: JsonElement,
    allowedModes: Set<ResultQueryMode>?,
): JsonObject {
    if (raw.toString().toByteArray(Charsets.UTF_8).size > MAX_SELECTOR_BYTES) return invalid("selector_too_large").body
    resultSelectorPolicyError(raw, allowedModes)?.let { return invalid(it).body }
    val selector = raw as? JsonObject ?: return invalid("selector_must_be_an_object").body
    val parsed = try {
        parseSelector(selector)
    } catch (failure: SelectionFailure) {
        return failure.body
    }
    val (text, partIndex) = try {
        selectText(output, parsed.partIndex, parsed.mode)
    } catch (failure: SelectionFailure) {
        return failure.body
    }
    if (text.utf8SizeWithin(MAX_SELECTOR_INPUT_BYTES) == null) return invalid("selector_input_too_large").body
    return when (parsed) {
        is Selector.JsonPointer -> selectJsonPointer(parsed, text, partIndex)
        is Selector.LineRange -> selectLineRange(parsed, text, partIndex)
        is Selector.LineMatch -> selectLineMatch(parsed, text, partIndex)
    }
}

private sealed class Selector(val partIndex: Int?) {
    abstract val mode: String

    class JsonPointer(val pointer: String, partIndex: Int?) : Selector(partIndex) {
        override val mode get() = "json_pointer"
    }

    class LineRange(val startLine: Int, val endLine: Int, partIndex: Int?) : Selector(partIndex) {
        override val mode get() = "line_range"
    }

    class LineMatch(
        val field: String?,
        val regex: String?,
        val ignoreCase: Boolean,
        partIndex: Int?,
    ) : Selector(partIndex) {
        override val mode get() = "line_match"
    }
}

/** 解析階段的錯誤只帶原因，不帶模式與索引：模型還沒有可描述的選擇器。 */
private class SelectionFailure(val body: JsonObject) : RuntimeException(null, null, false, false)

private fun parseSelector(selector: JsonObject): Selector {
    val mode = selector.string("mode") ?: throw invalid("mode_required")
    if (mode !in setOf("json_pointer", "line_range", "line_match")) throw invalid("unsupported_mode")
    val partIndex = when (val value = selector["part_index"]) {
        null -> null
        is JsonPrimitive -> value.intOrNull?.takeIf { !value.isString && it >= 0 }
            ?: throw invalid("part_index_must_be_nonnegative")
        else -> throw invalid("part_index_must_be_nonnegative")
    }
    val ignoreCase = when (val value = selector["ignore_case"]) {
        null -> false
        is JsonPrimitive -> value.booleanOrNull?.takeIf { !value.isString } ?: throw invalid("ignore_case_must_be_boolean")
        else -> throw invalid("ignore_case_must_be_boolean")
    }
    val allowed = when (mode) {
        "json_pointer" -> setOf("mode", "pointer", "part_index")
        "line_range" -> setOf("mode", "start_line", "end_line", "part_index")
        else -> setOf("mode", "field", "regex", "ignore_case", "part_index")
    }
    if (selector.keys.any { it !in allowed }) throw invalid("unknown_selector_field")
    return when (mode) {
        "json_pointer" -> {
            val pointer = selector.string("pointer") ?: throw invalid("pointer_required")
            if (pointer.toByteArray(Charsets.UTF_8).size > MAX_POINTER_BYTES) throw invalid("pointer_too_large")
            Selector.JsonPointer(pointer, partIndex)
        }
        "line_range" -> {
            val start = selector.integer("start_line")?.takeIf { it >= 1 }
                ?: throw invalid("start_line_must_be_positive")
            val end = selector.integer("end_line")?.takeIf { it >= start }
                ?: throw invalid("end_line_must_be_at_least_start_line")
            Selector.LineRange(start, end, partIndex)
        }
        else -> {
            val field = selector.string("field")
            val regex = selector.string("regex")
            if ((field == null) == (regex == null)) throw invalid("choose_exactly_one_of_field_or_regex")
            if (field != null && (field.isEmpty() || field.toByteArray(Charsets.UTF_8).size > MAX_FIELD_BYTES)) {
                throw invalid("field_must_be_nonempty_and_bounded")
            }
            if (regex != null && (regex.isEmpty() || regex.toByteArray(Charsets.UTF_8).size > MAX_REGEX_BYTES)) {
                throw invalid("regex_must_be_nonempty_and_at_most_256_bytes")
            }
            Selector.LineMatch(field, regex, ignoreCase, partIndex)
        }
    }
}

private fun selectText(output: List<UIMessagePart>, partIndex: Int?, mode: String): Pair<String, Int> {
    if (partIndex != null) {
        val part = output.getOrNull(partIndex)
            ?: throw SelectionFailure(failed(mode, partIndex, "invalid_selector", "part_index_out_of_range"))
        if (part !is UIMessagePart.Text) {
            throw SelectionFailure(failed(mode, partIndex, "invalid_selector", "selected_part_is_not_text"))
        }
        return framed(part.text) to partIndex
    }
    // 多 part 結果必須指明 part_index；單一 part 之外不做猜測
    val single = output.singleOrNull()
        ?: throw SelectionFailure(
            failed(mode, 0, "invalid_selector", if (output.isEmpty()) "selected_part_is_not_text" else "part_index_required")
        )
    if (single !is UIMessagePart.Text) {
        throw SelectionFailure(failed(mode, 0, "invalid_selector", "selected_part_is_not_text"))
    }
    return framed(single.text) to 0
}

/** 橋接解碼下來的結果帶 LLL 的 `OK: ` 傳輸框架前綴，它不是工具輸出的一部分。 */
private fun framed(text: String): String = text.removePrefix("OK: ")

private fun selectJsonPointer(selector: Selector.JsonPointer, text: String, partIndex: Int): JsonObject {
    if (!boundedJsonShape(text)) return invalid("selector_input_structure_too_large").body
    val root = runCatching { json.parseToJsonElement(text) }.getOrNull()
        ?: return failed(selector.mode, partIndex, "invalid_selector", "selected_part_is_not_json")
    val tokens = pointerTokens(selector.pointer)
        ?: return failed(selector.mode, partIndex, "invalid_selector", "invalid_json_pointer")
    val selectedValue = walkPointer(root, tokens)
        ?: return failed(selector.mode, partIndex, "no_match", null)
    val contentLimit = selectedJsonContentLimit(selector.mode, partIndex)
    if (jsonElementSize(selectedValue, contentLimit) == null) {
        return failed(selector.mode, partIndex, "selector_output_too_large", "narrow_the_selector")
    }
    return selected(selector.mode, partIndex) {
        put("content", selectedValue)
        put("truncated", false)
    }
}

/** Maximum serialized content size after accounting for the complete selection envelope. */
private fun selectedJsonContentLimit(mode: String, partIndex: Int): Int {
    val emptyEnvelopeBytes = selected(mode, partIndex) {
        put("content", JsonNull)
        put("truncated", false)
    }.toString().toByteArray(Charsets.UTF_8).size
    return MAX_OUTPUT_BYTES - (emptyEnvelopeBytes - "null".length)
}

/** Count encoded JSON bytes with early exit so a large selected subtree is never copied. */
private fun jsonElementSize(element: JsonElement, limit: Int): Int? {
    var size = 0

    fun add(amount: Int): Boolean {
        if (amount > limit - size) return false
        size += amount
        return true
    }

    fun addString(value: String): Boolean {
        if (!add(2)) return false
        var index = 0
        while (index < value.length) {
            val character = value[index]
            val bytes = when (character) {
                '"', '\\', '\b', '\t', '\n', '\r', '\u000c' -> 2
                in '\u0000'..'\u001f' -> 6
                '\u2028', '\u2029' -> 6
                else -> {
                    if (character.isHighSurrogate() && value.getOrNull(index + 1)?.isLowSurrogate() == true) {
                        index++
                        4
                    } else if (character.isHighSurrogate() || character.isLowSurrogate()) {
                        6
                    } else {
                        character.toString().toByteArray(Charsets.UTF_8).size
                    }
                }
            }
            if (!add(bytes)) return false
            index++
        }
        return true
    }

    fun addElement(value: JsonElement): Boolean = when (value) {
        JsonNull -> add("null".length)
        is JsonPrimitive -> if (value.isString) addString(value.content) else add(value.content.length)
        is JsonArray -> {
            if (!add(1)) return false
            value.forEachIndexed { index, child ->
                if (index > 0 && !add(1)) return false
                if (!addElement(child)) return false
            }
            add(1)
        }
        is JsonObject -> {
            if (!add(1)) return false
            value.entries.forEachIndexed { index, (key, child) ->
                if (index > 0 && !add(1)) return false
                if (!addString(key) || !add(1) || !addElement(child)) return false
            }
            add(1)
        }
    }

    return if (addElement(element)) size else null
}

private fun walkPointer(root: JsonElement, tokens: List<String>): JsonElement? {
    var current: JsonElement = root
    for (token in tokens) {
        current = when (val element = current) {
            is JsonObject -> element[token] ?: return null
            is JsonArray -> {
                if (token.length > 1 && token.startsWith('0')) return null
                token.toIntOrNull()?.let(element::getOrNull) ?: return null
            }
            else -> return null
        }
    }
    return current
}

/** RFC 6901：`~1` 是 `/`，`~0` 是 `~`，其他 `~x` 序列無效。 */
private fun pointerTokens(pointer: String): List<String>? {
    if (pointer.isEmpty()) return emptyList()
    if (!pointer.startsWith('/')) return null
    return pointer.substring(1).split('/').map { token ->
        val decoded = StringBuilder()
        var index = 0
        while (index < token.length) {
            val character = token[index]
            if (character != '~') {
                decoded.append(character)
                index++
                continue
            }
            when (token.getOrNull(index + 1)) {
                '0' -> decoded.append('~')
                '1' -> decoded.append('/')
                else -> return null
            }
            index += 2
        }
        decoded.toString()
    }
}

private fun selectLineRange(selector: Selector.LineRange, text: String, partIndex: Int): JsonObject {
    val lines = resultLines(text)
        .withIndex()
        .drop(selector.startLine - 1)
        .takeWhile { (index, _) -> index + 1 <= selector.endLine }
        .take(MAX_MATCH_LINES + 1)
        .map { (index, line) -> index + 1 to line }
    return renderLines(selector.mode, partIndex, lines)
}

private fun selectLineMatch(selector: Selector.LineMatch, text: String, partIndex: Int): JsonObject {
    val pattern = selector.regex?.let { regex ->
        runCatching { Pattern.compile(regex, if (selector.ignoreCase) Pattern.CASE_INSENSITIVE else 0) }.getOrNull()
            ?: return failed(selector.mode, partIndex, "invalid_selector", "invalid_regex")
    }
    val needle = selector.field?.let { if (selector.ignoreCase) it.lowercase() else it }
    val lines = resultLines(text).withIndex()
        .filter { (_, line) ->
            when {
                pattern != null -> pattern.matcher(line).find()
                needle != null -> (if (selector.ignoreCase) line.lowercase() else line).contains(needle)
                else -> false
            }
        }
        .take(MAX_MATCH_LINES + 1)
        .map { (index, line) -> index + 1 to line }
    return renderLines(selector.mode, partIndex, lines)
}

/** 行號從 1 開始；最多 [MAX_MATCH_LINES] 條完整行，整個 JSON 視圖不超過 [MAX_OUTPUT_BYTES]。 */
private fun renderLines(mode: String, partIndex: Int, lines: Sequence<Pair<Int, String>>): JsonObject {
    // 先切到上限再加一：多出來的那一條只拿來判斷截斷，不進正文
    val collected = lines.take(MAX_MATCH_LINES + 1).toList()
    var truncated = collected.size > MAX_MATCH_LINES
    val content = StringBuilder()
    var matchCount = 0
    for ((lineNumber, line) in collected.take(MAX_MATCH_LINES)) {
        val rendered = "$lineNumber: $line\n"
        if (rendered.toByteArray(Charsets.UTF_8).size > MAX_OUTPUT_BYTES) {
            truncated = true
            break
        }
        content.append(rendered)
        matchCount++
        if (selected(mode, partIndex) {
                put("content", content.toString())
                put("truncated", false)
            }.toString().toByteArray(Charsets.UTF_8).size > MAX_OUTPUT_BYTES
        ) {
            content.setLength(content.length - rendered.length)
            matchCount--
            truncated = true
            break
        }
    }
    if (matchCount == 0 && !truncated) return failed(mode, partIndex, "no_match", null)
    return selected(mode, partIndex) {
        put("content", content.toString())
        put("truncated", truncated)
    }
}

/** 與 Rust `str::lines()` 一致：惰性切行，去掉末尾換行產生的空段，並剝掉 `\r`。 */
private fun resultLines(text: String): Sequence<String> = sequence {
    if (text.isEmpty()) return@sequence
    var start = 0
    for (index in text.indices) {
        if (text[index] == '\n') {
            yield(text.substring(start, index).removeSuffix("\r"))
            start = index + 1
        }
    }
    if (start < text.length) yield(text.substring(start).removeSuffix("\r"))
}

private fun invalid(error: String): SelectionFailure = SelectionFailure(
    buildJsonObject {
        put("kind", "result_selection")
        put("status", "invalid_selector")
        put("error", error)
    },
)

private fun failed(mode: String, partIndex: Int, status: String, error: String? = null): JsonObject = buildJsonObject {
    put("kind", "result_selection")
    put("status", status)
    put("mode", mode)
    put("part_index", partIndex)
    if (error != null) put("error", error)
}

private fun selected(mode: String, partIndex: Int, body: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): JsonObject =
    buildJsonObject {
        put("kind", "result_selection")
        put("status", "selected")
        put("mode", mode)
        put("part_index", partIndex)
        body()
    }

private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.integer(key: String): Int? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull

/** Explicit bounded status for storage and aggregate-budget failures; never return preview/full text. */
fun resultSelectionFailure(reason: String): List<UIMessagePart> = listOf(
    UIMessagePart.Text(buildJsonObject {
        put("kind", "result_selection")
        put("status", "invalid_selector")
        put("error", reason)
    }.toString())
)
