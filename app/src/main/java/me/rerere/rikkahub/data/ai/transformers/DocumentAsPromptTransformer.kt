package me.rerere.rikkahub.data.ai.transformers

import java.io.File
import androidx.core.net.toFile
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.util.audioMimeType
import me.rerere.rikkahub.data.datastore.findProvider
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.tools.DOCUMENT_PREVIEW_CHARS
import me.rerere.rikkahub.data.ai.tools.MAX_INLINE_DOCUMENT_CHARS
import me.rerere.rikkahub.data.ai.tools.READ_DOCUMENT_TOOL
import me.rerere.rikkahub.data.ai.tools.documentPageCount
import me.rerere.rikkahub.data.ai.tools.takeWholeChars
import me.rerere.rikkahub.data.files.DocumentContent
import me.rerere.rikkahub.data.files.DocumentReader
import me.rerere.rikkahub.data.files.FileFolders
import me.rerere.rikkahub.data.files.shortId

/** 把附件变成文字发给模型：短的附上全文，长的在有读取工具时只附开头一段 */
class DocumentAsPromptTransformer(private val documentReader: DocumentReader) : InputMessageTransformer {
    override suspend fun transform(
        ctx: TransformerContext,
        messages: List<UIMessage>,
    ): List<UIMessage> {
        return withContext(Dispatchers.IO) {
            val provider = ctx.model.findProvider(ctx.settings.providers)
            val audio = Modality.AUDIO in ctx.model.inputModalities
            messages.map { message ->
                message.copy(parts = message.parts.map transformPart@{ part ->
                    if (part is UIMessagePart.Audio) {
                        val native = audio && when (provider) {
                            is ProviderSetting.Google -> true
                            is ProviderSetting.OpenAI -> !provider.useResponseApi &&
                                part.audioMimeType() in setOf("audio/wav", "audio/mpeg")
                            else -> false
                        }
                        if (native) return@transformPart part
                        val file = UIMessagePart.Document(part.url, part.url.substringAfterLast('/'), part.audioMimeType())
                        val path = resolveWorkspacePath(file) ?: file.fileName
                        return@transformPart UIMessagePart.Text("[Audio attachment: $path; audio not inlined]")
                    }
                    if (part !is UIMessagePart.Document) return@transformPart part
                    UIMessagePart.Text(
                        buildDocumentPrompt(part, documentReader.read(part), resolveWorkspacePath(part), ctx.canReadDocuments)
                    )
                })
            }
        }
    }

    private fun resolveWorkspacePath(document: UIMessagePart.Document): String? {
        val file = runCatching { document.url.toUri().toFile() }.getOrNull() ?: return null
        if (file.parentFile?.name != FileFolders.UPLOAD) return null
        return "/upload/${file.name}"
    }
}

internal fun buildDocumentPrompt(
    document: UIMessagePart.Document,
    content: DocumentContent,
    path: String?,
    canReadMore: Boolean,
): String {
    val text = when (content) {
        is DocumentContent.Text -> content.text
        is DocumentContent.Unreadable -> content.reason
    }
    val previewOnly = canReadMore && text.length > MAX_INLINE_DOCUMENT_CHARS
    return buildString {
        append("<UploadFile")
        if (previewOnly) append(" id=\"${document.shortId}\"")
        append(" name=\"${document.fileName}\"")
        if (path != null) append(" path=\"$path\"")
        if (previewOnly) {
            append(" chars=\"${text.length}\"")
            documentPageCount(text)?.let { append(" pages=\"$it\"") }
        }
        appendLine(">")
        appendLine("```")
        appendLine(if (previewOnly) text.takeWholeChars(DOCUMENT_PREVIEW_CHARS) else text)
        appendLine("```")
        if (previewOnly) appendLine("[Preview only. Use $READ_DOCUMENT_TOOL with this id to read or search the rest.]")
        append("</UploadFile>")
    }
}

// Unknown extensions may be source code or binary. Bound the read even if the file grows.
internal fun readUploadText(file: File): String? {
    val limit = 2 * 1024 * 1024
    if (file.length() > limit) return null
    val bytes = file.inputStream().use { input ->
        val buffer = ByteArray(file.length().coerceIn(0L, limit.toLong()).toInt())
        var offset = 0
        while (offset < buffer.size) {
            val read = input.read(buffer, offset, buffer.size - offset)
            if (read < 0) return null
            offset += read
        }
        if (input.read() != -1) return null
        buffer
    }
    if (bytes.any { it.toInt() in 0..8 || it.toInt() in 14..31 }) return null
    return runCatching { bytes.decodeToString(throwOnInvalidSequence = true) }.getOrNull()
}
