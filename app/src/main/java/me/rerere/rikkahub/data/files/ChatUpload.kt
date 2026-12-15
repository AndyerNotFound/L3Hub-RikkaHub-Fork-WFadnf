package me.rerere.rikkahub.data.files

import android.net.Uri
import me.rerere.ai.ui.UIMessagePart

internal fun FilesManager.importChatUpload(uri: Uri): UIMessagePart? {
    val name = getFileNameFromUri(uri) ?: uri.lastPathSegment ?: "file"
    val mime = getFileMimeType(uri)
    val local = createChatFilesByContents(listOf(uri)).singleOrNull() ?: return null
    return chatUpload(local.toString(), name, mime)
}

// Media types select a native model part, never whether the file is accepted.
internal fun chatUpload(url: String, name: String, mime: String?): UIMessagePart {
    val type = mime?.substringBefore(';')?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        ?: "application/octet-stream"
    return when (name.substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg", "png", "webp", "gif" -> UIMessagePart.Image(url)
        "wav", "mp3", "flac", "ogg", "m4a", "aac" -> UIMessagePart.Audio(url)
        "mp4", "webm", "mov", "mkv" -> UIMessagePart.Video(url)
        "" -> when (type) {
            "image/jpeg", "image/png", "image/webp", "image/gif" -> UIMessagePart.Image(url)
            "audio/wav", "audio/x-wav", "audio/mpeg", "audio/ogg", "audio/flac" -> UIMessagePart.Audio(url)
            "video/mp4", "video/webm" -> UIMessagePart.Video(url)
            else -> UIMessagePart.Document(url, name, type)
        }
        else -> UIMessagePart.Document(url, name, type)
    }
}
