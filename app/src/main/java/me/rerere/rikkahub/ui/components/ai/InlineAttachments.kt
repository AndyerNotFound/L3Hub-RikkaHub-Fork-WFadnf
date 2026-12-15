package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.ui.toast.ToastType
import me.rerere.rikkahub.ui.components.message.ChatVideoAttachment
import me.rerere.rikkahub.ui.components.message.openLocalFile
import me.rerere.rikkahub.ui.hooks.ChatInputState
import org.koin.compose.koinInject

private fun UIMessagePart.source(): String? = when (this) {
    is UIMessagePart.Image -> url
    is UIMessagePart.Video -> url
    is UIMessagePart.Audio -> url
    is UIMessagePart.Document -> url
    else -> null
}

@Composable
private fun chipStyle() = SpanStyle(
    background = MaterialTheme.colorScheme.secondaryContainer,
    color = MaterialTheme.colorScheme.onSecondaryContainer,
)

@Composable
private fun attachmentLabels(parts: List<UIMessagePart>): Map<UIMessagePart, String> {
    val files: FilesManager = koinInject()
    val names by produceState<Map<String, String>>(emptyMap(), parts) {
        value = buildMap {
            for (part in parts) {
                val url = part.source() ?: continue
                if (part is UIMessagePart.Document || !url.startsWith("file:")) continue
                val path = url.substringAfter("/files/", "")
                if (path.startsWith("upload/")) files.getByRelativePath(path)?.let { put(url, it.displayName) }
            }
        }
    }
    return remember(parts, names) {
        parts.associateWith { part ->
            val url = part.source().orEmpty()
            val icon = when (part) {
                is UIMessagePart.Image -> "🖼"
                is UIMessagePart.Audio -> "♫"
                is UIMessagePart.Video -> "▶"
                else -> "📎"
            }
            val name = (part as? UIMessagePart.Document)?.fileName ?: names[url]
                ?: url.substringAfterLast('/').takeLast(32)
            val clean = name.replace(Regex("\\s+"), " ").trim()
            val title = if (clean.length <= 22) clean else clean.take(12) + "…" + clean.takeLast(8)
            " $icon $title "
        }
    }
}

@Composable
internal fun attachmentTransformation(state: ChatInputState): OutputTransformation? {
    val markers = state.markers
    if (markers.isEmpty()) return null
    val labels = attachmentLabels(remember(markers) { markers.values.toList() })
    val style = chipStyle()
    return remember(markers, labels, style) {
        OutputTransformation {
            val ranges = mutableListOf<TextRange>()
            var index = 0
            while (index < length) {
                val part = markers[asCharSequence()[index]]
                if (part == null) {
                    index++
                    continue
                }
                val label = labels.getValue(part)
                replace(index, index + 1, label)
                ranges.add(TextRange(index, index + label.length))
                index += label.length
            }
            ranges.forEach { addStyle(style, it.start, it.end) }
        }
    }
}

@Composable
internal fun InlineUserAttachments(parts: List<UIMessagePart>, displayText: (String) -> String) {
    val toaster = LocalToaster.current
    val failure = stringResource(R.string.chat_input_file_read_failed, stringResource(R.string.chat_files))
    val context = LocalContext.current
    val labels = attachmentLabels(remember(parts) { parts.filter { it.source() != null } })
    val styles = TextLinkStyles(style = chipStyle())
    val players = remember(parts) { mutableMapOf<String, () -> Unit>() }
    parts.filterIsInstance<UIMessagePart.Video>().forEach { video ->
        ChatVideoAttachment(video.url) { play, _, _ -> players[video.url] = play }
    }
    Text(buildAnnotatedString {
        parts.forEachIndexed { index, part ->
            if (part is UIMessagePart.Text) {
                append(displayText(part.text))
            } else {
                val url = part.source() ?: return@forEachIndexed
                withLink(LinkAnnotation.Clickable("attachment-$index", styles) {
                    runCatching { players[url]?.invoke() ?: context.openLocalFile(url) }
                        .onFailure { toaster.show(failure, type = ToastType.Error) }
                }) { append(labels.getValue(part)) }
            }
        }
    })
}
