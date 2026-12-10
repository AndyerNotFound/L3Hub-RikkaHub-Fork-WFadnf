package me.rerere.ai.ui

import kotlinx.serialization.json.JsonElement
import me.rerere.ai.core.ResultQueryMode
import java.lang.ref.WeakReference

/** Per-run, bounded cache. Weak source identity avoids rehashing/retaining huge history bodies. */
class ToolSelectionCache(private val maxEntries: Int = 64) {
    private data class Entry(
        val source: WeakReference<List<UIMessagePart>>,
        val selector: String,
        val modes: Set<ResultQueryMode>?,
        val resolver: Any?,
        val result: List<UIMessagePart>,
    )
    private val entries = ArrayDeque<Entry>()

    @Synchronized
    internal fun select(
        source: List<UIMessagePart>, selector: JsonElement, modes: Set<ResultQueryMode>?, resolver: Any?,
        compute: () -> List<UIMessagePart>,
    ): List<UIMessagePart> {
        val key = selector.toString()
        // Oversized selectors never become retained cache keys.
        if (key.utf8SizeWithin(2048) == null || maxEntries <= 0) return compute()
        entries.removeAll { it.source.get() == null }
        val cached = entries.firstOrNull {
            it.source.get() === source && it.selector == key && it.modes == modes && it.resolver === resolver
        }
        if (cached != null) return cached.result
        val result = compute()
        if (result.sumOf { (it as? UIMessagePart.Text)?.text?.utf8SizeWithin(8192) ?: 8193 } <= 8192) {
            entries.addLast(Entry(WeakReference(source), key, modes?.toSet(), resolver, result))
            while (entries.size > maxEntries) entries.removeFirst()
        }
        return result
    }
}

/** Shared for a single model request; budgets reset each round even when selected views are cached. */
internal class ToolSelectionRequestBudget {
    private var remainingInput = MAX_SELECTOR_REQUEST_INPUT_BYTES
    private var remainingOutput = MAX_SELECTOR_REQUEST_OUTPUT_BYTES

    fun reserveInputBytes(bytes: Int): Boolean {
        if (bytes < 0 || bytes > remainingInput) return false
        remainingInput -= bytes
        return true
    }

    fun reserveInput(output: List<UIMessagePart>): Boolean {
        var bytes = 0
        for (part in output) {
            if (part is UIMessagePart.Text) {
                val size = part.text.utf8SizeWithin(remainingInput - bytes) ?: return false
                bytes += size
            }
        }
        return reserveInputBytes(bytes)
    }

    fun reserveOutput(output: List<UIMessagePart>): Boolean {
        var bytes = 0
        for (part in output) {
            if (part is UIMessagePart.Text) {
                val size = part.text.utf8SizeWithin(remainingOutput - bytes) ?: return false
                bytes += size
            }
        }
        remainingOutput -= bytes
        return true
    }
}
