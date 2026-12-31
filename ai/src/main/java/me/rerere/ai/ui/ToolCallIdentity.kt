package me.rerere.ai.ui

import kotlinx.serialization.Serializable
import kotlin.coroutines.CoroutineContext
import kotlin.uuid.Uuid

/** Protocol IDs are not local addresses. Executing tools can read their own slot without changing arguments. */
@Serializable
data class ToolCallLocation(val messageId: Uuid, val partIndex: Int) : CoroutineContext.Element {
    override val key: CoroutineContext.Key<*> get() = Key
    companion object Key : CoroutineContext.Key<ToolCallLocation>
}

/** Bounded diagnostics: never include protocol IDs, arguments or tool output in identity errors. */
class InvalidToolCallIdentityException(reason: String) : IllegalArgumentException("Invalid tool call identity: $reason")

fun requireProtocolToolCallId(id: String?): String {
    if (id.isNullOrBlank()) throw InvalidToolCallIdentityException("missing or blank protocol ID")
    return id
}

/** Multi-round calls share a UI message, so uniqueness covers the entire message, not just one batch. */
fun requireUniqueToolCallIds(parts: List<UIMessagePart>) {
    val seen = HashSet<String>()
    parts.forEachIndexed { index, part ->
        if (part is UIMessagePart.Tool) {
            val id = requireProtocolToolCallId(part.toolCallId)
            if (!seen.add(id)) throw InvalidToolCallIdentityException("duplicate protocol ID at part $index")
        }
    }
}

/** Update exactly one local slot; a stale message or non-tool slot is never matched by external ID. */
fun UIMessage.updateToolAt(
    location: ToolCallLocation,
    transform: (UIMessagePart.Tool) -> UIMessagePart.Tool,
): UIMessage? {
    if (id != location.messageId) return null
    val tool = parts.getOrNull(location.partIndex) as? UIMessagePart.Tool ?: return null
    return copy(parts = parts.toMutableList().also { it[location.partIndex] = transform(tool) })
}
