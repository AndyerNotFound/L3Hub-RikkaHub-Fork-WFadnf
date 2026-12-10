package me.rerere.rikkahub.data.ai.tools

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.files.ToolOutputStore
import kotlin.uuid.Uuid

private const val MAX_OUTPUT_CHARS = 32 * 1024
private const val PREVIEW_CHARS = 4 * 1024

/** Both execution paths retain the same original; model selectors read the archive, never the preview. */
internal fun Tool.withManagedOutput(
    store: ToolOutputStore,
    conversationId: Uuid?,
    truncate: Boolean = true,
    shellCopy: suspend (ToolOutputStore.Saved, String) -> String? = { _, _ -> null },
): Tool {
    val ordinary = execute
    val selected = executeWithResultSelector ?: ordinary
    suspend fun retain(output: List<UIMessagePart>): List<UIMessagePart> {
        val texts = output.filterIsInstance<UIMessagePart.Text>()
        val size = texts.sumOf { it.text.length.toLong() }
        if (!truncate || size <= MAX_OUTPUT_CHARS || conversationId == null) return output
        val saved = try {
            withContext(Dispatchers.IO) { store.save(conversationId.toString(), output) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Archiving is an optimization: never lose a successfully executed tool's original on I/O failure.
            return output
        }
        val fullText = texts.joinToString("\n") { it.text }
        val hint = try {
            shellCopy(saved, fullText)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null // An unavailable shell must not invalidate the managed original.
        }
        val preview = buildString {
            appendLine("[Tool output truncated: $size characters total]")
            appendLine("Full original retained as managed attachment ${saved.id}.")
            if (hint != null) appendLine(hint)
            appendLine()
            append(fullText.take(PREVIEW_CHARS))
        }
        return store.attach(withTruncatedToolText(output, preview), saved)
    }
    // The side effect has already completed. Cancellation during archive/optional-copy I/O must not
    // turn a completed invocation into a resumable one. Same-dispatcher NonCancellable preserves the
    // return boundary; the agent's collector checkpoints synchronously immediately after this return.
    suspend fun retainCompleted(output: List<UIMessagePart>): List<UIMessagePart> =
        withContext(NonCancellable) {
            try { retain(output) } catch (_: Exception) { output }
        }
    return copy(
        execute = { retainCompleted(ordinary(it)) },
        executeWithResultSelector = { retainCompleted(selected(it)) },
        projectSelectedResult = store::select,
        selectedResultInputBytes = store::selectionInputBytes,
    )
}
