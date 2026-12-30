package me.rerere.rikkahub.data.ai.subagent

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.ui.UIMessagePart

/** 一条可被搜索与按位置回读的消息展开项。position 在会话当前分支内稳定递增。 */
data class SubAgentTranscriptEntry(
    val position: Int,
    val messageId: String,
    val nodeId: String,
    val role: String,
    val text: String,
    val toolNames: List<String>,
    val date: String,
) {
    val isContextOnly: Boolean get() = text.isBlank() && toolNames.isEmpty()
}

const val SUB_AGENT_ENTRY_MAX_CHARS = 20_000
const val SUB_AGENT_READ_MESSAGE_CHARS = 6_000
private const val SNIPPET_RADIUS = 160

/**
 * 把当前分支展开成可检索的条目。
 *
 * 除了正文，还把工具名、工具输入参数、工具输出、系统通知一起拼进可搜文本——
 * 子代理干活的大量证据在工具调用和 shell 输出里，只搜正文会漏掉大半。
 */
fun buildSubAgentTranscript(
    nodes: List<me.rerere.rikkahub.data.model.MessageNode>,
): List<SubAgentTranscriptEntry> = buildList {
    var position = 0
    nodes.forEach { node ->
        val message = node.messages.getOrNull(node.selectIndex) ?: return@forEach
        if (message.isContextCheckpoint) return@forEach
        val toolNames = mutableListOf<String>()
        val sb = StringBuilder()
        message.parts.forEach { part ->
            when (part) {
                is UIMessagePart.Text -> {
                    if (part.text.isNotBlank()) sb.append(part.text).append('\n')
                }

                is UIMessagePart.Reasoning -> {
                    if (part.reasoning.isNotBlank()) sb.append("[reasoning] ").append(part.reasoning).append('\n')
                }

                is UIMessagePart.Tool -> {
                    toolNames.add(part.toolName)
                    sb.append("[tool: ").append(part.toolName).append("] ")
                        .append(part.input.take(4_000)).append('\n')
                    part.output.filterIsInstance<UIMessagePart.Text>().forEach { out ->
                        if (out.text.isNotBlank()) sb.append(out.text).append('\n')
                    }
                }

                is UIMessagePart.Notice -> {
                    sb.append("[notice] ").append(part.text).append('\n')
                }

                else -> Unit
            }
        }
        val text = sb.toString().trim().take(SUB_AGENT_ENTRY_MAX_CHARS)
        if (text.isNotBlank() || toolNames.isNotEmpty()) {
            add(
                SubAgentTranscriptEntry(
                    position = position,
                    messageId = message.id.toString(),
                    nodeId = node.id.toString(),
                    role = message.role.name,
                    text = text,
                    toolNames = toolNames,
                    date = message.createdAt.date.toString(),
                )
            )
            position++
        }
    }
}

fun List<SubAgentTranscriptEntry>.filteredByRole(role: String?): List<SubAgentTranscriptEntry> =
    if (role == null) this else filter { it.role == role }

/**
 * 本地多关键词搜索（AND 语义，大小写不敏感）：覆盖工具输入/输出和思考段，弥补 FTS 只索引正文的盲区。
 * 按命中词总频次 + 新近度排序。
 */
fun searchTranscriptLocally(
    entries: List<SubAgentTranscriptEntry>,
    query: String,
    role: String? = null,
    limit: Int = 20,
): List<Pair<SubAgentTranscriptEntry, Int>> {
    val terms = tokenizeQuery(query)
    if (terms.isEmpty()) return emptyList()
    return entries.filteredByRole(role)
        .asSequence()
        .mapNotNull { entry ->
            val haystack = entry.text.lowercase()
            var score = 0
            for (term in terms) {
                val count = countOccurrences(haystack, term)
                if (count == 0) return@mapNotNull null
                score += count
            }
            entry to score
        }
        .toList()
        .sortedWith(compareByDescending<Pair<SubAgentTranscriptEntry, Int>> { it.second }
            .thenByDescending { it.first.position })
        .take(limit.coerceAtLeast(1))
}

/**
 * 把 FTS 命中的 messageId（按 FTS 相关度顺序）和本地全文命中合并，FTS 命中优先、其余按本地相关度补上。
 */
fun mergeSearchHits(
    entries: List<SubAgentTranscriptEntry>,
    ftsHits: List<Pair<String, String>>, // (messageId, snippet) in relevance order
    query: String,
    role: String? = null,
    limit: Int,
): List<SearchHit> {
    val byId = entries.associateBy { it.messageId }
    val result = LinkedHashMap<Int, SearchHit>()
    val terms = tokenizeQuery(query)

    ftsHits.forEach { (messageId, snippet) ->
        val entry = byId[messageId] ?: return@forEach
        if (role != null && entry.role != role) return@forEach
        result.putIfAbsent(
            entry.position,
            SearchHit(entry = entry, snippet = snippet.take(800)),
        )
    }

    searchTranscriptLocally(entries, query, role, limit = (limit * 3).coerceAtLeast(limit + 10))
        .forEach { (entry, _) ->
            result.putIfAbsent(
                entry.position,
                SearchHit(entry = entry, snippet = buildSnippet(entry.text, terms)),
            )
        }

    return result.values.take(limit)
}

data class SearchHit(
    val entry: SubAgentTranscriptEntry,
    val snippet: String,
)

internal fun tokenizeQuery(query: String): List<String> =
    query.lowercase().split(Regex("\\s+"))
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .take(12)

private fun countOccurrences(haystack: String, needle: String): Int {
    if (needle.isEmpty()) return 0
    var count = 0
    var index = haystack.indexOf(needle)
    while (index >= 0) {
        count++
        index = haystack.indexOf(needle, index + needle.length)
    }
    return count
}

/**
 * 围绕关键词命中处截取片段，命中词用 [brackets] 包起来（与 conversation_search 的片段风格一致）。
 */
fun buildSnippet(text: String, terms: List<String>, maxChars: Int = 700): String {
    if (text.isBlank()) return ""
    if (terms.isEmpty()) return text.take(maxChars)

    data class Span(val start: Int, val end: Int)
    val spans = mutableListOf<Span>()
    terms.forEach { term ->
        if (term.isEmpty()) return@forEach
        var from = 0
        var found = 0
        while (found < 20) {
            // 直接在原文上定位，避免大小写转换改变字符长度导致高亮错位。
            val idx = text.indexOf(term, startIndex = from, ignoreCase = true)
            if (idx < 0) break
            spans.add(Span(idx, idx + term.length))
            from = idx + term.length
            found++
        }
    }
    if (spans.isEmpty()) {
        val safe = text.take(maxChars)
        return if (text.length > maxChars) "$safe..." else safe
    }

    val firstStart = spans.minOf { it.start }
    val windowStart = (firstStart - SNIPPET_RADIUS).coerceAtLeast(0)
    val windowEnd = (windowStart + maxChars).coerceAtMost(text.length)
    val inWindow = spans
        .filter { it.end > windowStart && it.start < windowEnd }
        .map { Span(it.start.coerceIn(windowStart, windowEnd), it.end.coerceIn(windowStart, windowEnd)) }
        .sortedBy { it.start }

    val merged = mutableListOf<Span>()
    inWindow.forEach { span ->
        val last = merged.lastOrNull()
        if (last != null && span.start <= last.end) {
            if (span.end > last.end) merged[merged.lastIndex] = Span(last.start, span.end)
        } else {
            merged.add(span)
        }
    }

    return buildString {
        if (windowStart > 0) append("...")
        var cursor = windowStart
        merged.forEach { span ->
            if (span.start > cursor) append(text, cursor, span.start)
            append('[')
            append(text, span.start, span.end)
            append(']')
            cursor = span.end
        }
        if (windowEnd > cursor) append(text, cursor, windowEnd)
        if (windowEnd < text.length) append("...")
    }
}

private fun String.takeHeadTail(maxChars: Int): String =
    if (length <= maxChars) this
    else take(maxChars) + "\n...[truncated ${length - maxChars} chars]..."

fun SearchHit.toReviewJson(
    entriesByPosition: Map<Int, SubAgentTranscriptEntry>,
    contextRadius: Int,
): JsonObject = buildJsonObject {
    put("position", entry.position)
    put("role", entry.role)
    put("date", entry.date)
    put("snippet", snippet)
    if (entry.toolNames.isNotEmpty()) {
        put("tool_names", JsonArray(entry.toolNames.take(12).map { kotlinx.serialization.json.JsonPrimitive(it) }))
    }
    if (contextRadius > 0) {
        val before = (1..contextRadius).mapNotNull { entriesByPosition[entry.position - it] }.reversed()
        val after = (1..contextRadius).mapNotNull { entriesByPosition[entry.position + it] }
        if (before.isNotEmpty()) {
            put("context_before", buildJsonArray {
                before.forEach { ctx ->
                    add(buildJsonObject {
                        put("position", ctx.position)
                        put("role", ctx.role)
                        put("text", ctx.text.takeHeadTail(500))
                    })
                }
            })
        }
        if (after.isNotEmpty()) {
            put("context_after", buildJsonArray {
                after.forEach { ctx ->
                    add(buildJsonObject {
                        put("position", ctx.position)
                        put("role", ctx.role)
                        put("text", ctx.text.takeHeadTail(500))
                    })
                }
            })
        }
    }
}

fun SubAgentTranscriptEntry.toFullEntryJson(): JsonObject = buildJsonObject {
    put("position", position)
    put("role", role)
    put("date", date)
    put("message_id", messageId)
    put("text", text.takeHeadTail(SUB_AGENT_READ_MESSAGE_CHARS))
    if (toolNames.isNotEmpty()) {
        put("tool_names", JsonArray(toolNames.map { kotlinx.serialization.json.JsonPrimitive(it) }))
    }
}

/**
 * 按位置读取：返回目标位置的正文 + 前后各 context 条的简短上下文，去重且按位置升序。
 */
fun buildPositionReview(
    entries: List<SubAgentTranscriptEntry>,
    positions: List<Int>,
    contextRadius: Int,
): Pair<List<JsonObject>, List<Int>> {
    val byPosition = entries.associateBy { it.position }
    val full = sortedSetOf<Int>()
    positions.forEach { pos ->
        for (p in (pos - contextRadius)..(pos + contextRadius)) {
            if (byPosition.containsKey(p)) full.add(p)
        }
    }
    val items = full.mapNotNull { pos ->
        val entry = byPosition[pos] ?: return@mapNotNull null
        val isAnchor = pos in positions
        if (isAnchor) entry.toFullEntryJson() else buildJsonObject {
            put("position", entry.position)
            put("role", entry.role)
            put("date", entry.date)
            put("context_only", true)
            put("text", entry.text.takeHeadTail(600))
        }
    }
    val missing = positions.filterNot { byPosition.containsKey(it) }
    return items to missing
}
