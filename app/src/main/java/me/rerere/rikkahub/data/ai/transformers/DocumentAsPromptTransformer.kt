package me.rerere.rikkahub.data.ai.transformers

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
import me.rerere.document.DocxParser
import me.rerere.document.EpubParser
import me.rerere.document.PdfParser
import me.rerere.document.PptxParser
import java.io.File

object DocumentAsPromptTransformer : InputMessageTransformer {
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
                    val path = resolveWorkspacePath(part)
                    val pathAttr = path?.let { " path=\"$it\"" } ?: ""
                    val content = readDocumentContent(part)
                    UIMessagePart.Text(
                        "<UploadFile name=\"${part.fileName}\"$pathAttr>\n```\n$content\n```\n</UploadFile>"
                    )
                })
            }
        }
    }

    private fun parsePdfAsText(file: File): String {
        return PdfParser.parserPdf(file)
    }

    private fun parseDocxAsText(file: File): String {
        return DocxParser.parse(file)
    }

    private fun parsePptxAsText(file: File): String {
        return PptxParser.parse(file)
    }

    private fun parseEpubAsText(file: File): String {
        return EpubParser.parse(file)
    }

    // 上传文件保存在 filesDir/upload 下, 该目录通过 proot 挂载到 workspace 的 /upload
    // 返回文件在 workspace 内的绝对路径, 便于 AI 用 workspace 工具直接读取原始文件
    private fun resolveWorkspacePath(document: UIMessagePart.Document): String? {
        val file = runCatching { document.url.toUri().toFile() }.getOrNull() ?: return null
        if (file.parentFile?.name != "upload") return null
        return "/upload/${file.name}"
    }

    private fun readDocumentContent(document: UIMessagePart.Document): String {
        val file = runCatching { document.url.toUri().toFile() }.getOrNull()
            ?: return "[ERROR, invalid file uri: ${document.fileName}]"
        if (!file.exists() || !file.isFile) {
            return "[ERROR, file not found: ${document.fileName}]"
        }
        if (file.extension.lowercase() in setOf("dng", "jxl", "tta")) {
            return "[Original media file, ${file.length()} bytes; contents not inlined]"
        }
        return runCatching {
            when (document.mime) {
                "application/pdf" -> parsePdfAsText(file)
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> parseDocxAsText(file)
                "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> parsePptxAsText(file)
                "application/epub+zip" -> parseEpubAsText(file)
                else -> readUploadText(file) ?: "[File attached; contents not inlined, ${file.length()} bytes]"
            }
        }.getOrElse {
            "[ERROR, failed to read file: ${document.fileName}]"
        }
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
