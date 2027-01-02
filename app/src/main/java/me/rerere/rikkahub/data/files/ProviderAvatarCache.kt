package me.rerere.rikkahub.data.files

import java.io.File
import java.security.MessageDigest

/**
 * 按链接保存的提供商 Logo 的本地副本。
 *
 * 同一个 URL 只下载一次，之后一直读这份文件；用户换头像时由 [discard] 回收。
 * 文件名由 URL 的 SHA-256 决定，多条提供商配置共用同一链接时也只存一份。
 */
internal class ProviderAvatarCache(private val dir: File) {
    fun find(url: String): File? {
        val prefix = key(url) + "."
        return dir.listFiles { file -> file.isFile && file.name.startsWith(prefix) }?.firstOrNull()
    }

    fun uri(url: String): String? = find(url)?.let { "file://${it.absolutePath}" }

    /** 把写好的临时文件放进缓存；失败或内容为空时返回 null，临时文件不留在目录里。 */
    fun store(url: String, contentType: String?, temp: File): File? {
        if (!temp.isFile || temp.length() == 0L) {
            temp.delete()
            return null
        }
        if (!dir.exists() && !dir.mkdirs()) {
            temp.delete()
            return null
        }
        val target = File(dir, "${key(url)}.${extension(contentType, url, temp)}")
        find(url)?.takeIf { it != target }?.delete()
        if (target.exists()) target.delete()
        if (!temp.renameTo(target)) {
            temp.delete()
            return null
        }
        return target
    }

    fun discard(url: String) {
        val prefix = key(url) + "."
        dir.listFiles { file -> file.isFile && file.name.startsWith(prefix) }?.forEach { it.delete() }
    }

    private fun extension(contentType: String?, url: String, file: File): String {
        val normalizedType = contentType?.substringBefore(';')?.trim()?.lowercase()
        when (normalizedType) {
            "image/png" -> return "png"
            "image/jpeg", "image/jpg" -> return "jpg"
            "image/gif" -> return "gif"
            "image/webp" -> return "webp"
            "image/svg+xml" -> return "svg"
            "image/bmp" -> return "bmp"
            "image/avif" -> return "avif"
            "image/heic", "image/heif" -> return "heic"
            "image/x-icon", "image/vnd.microsoft.icon" -> return "ico"
        }
        val fromUrl = url.substringBefore('#').substringBefore('?')
            .substringAfterLast('/')
            .substringAfterLast('.', "")
            .lowercase()
            .takeIf { ext -> ext.length in 2..5 && ext.all { c -> c.isLetterOrDigit() } }
        if (fromUrl != null) return fromUrl
        return when {
            file.startsWithBytes(0x89, 0x50, 0x4E, 0x47) -> "png"
            file.startsWithBytes(0xFF, 0xD8, 0xFF) -> "jpg"
            file.startsWithBytes(0x47, 0x49, 0x46, 0x38) -> "gif"
            file.startsWithBytes(0x52, 0x49, 0x46, 0x46) -> "webp"
            file.looksLikeSvg() -> "svg"
            else -> "img"
        }
    }

    private fun key(url: String): String = buildString {
        MessageDigest.getInstance("SHA-256")
            .digest(url.toByteArray(Charsets.UTF_8))
            .forEach { byte ->
                val value = byte.toInt() and 0xFF
                append(HEX[value ushr 4])
                append(HEX[value and 0x0F])
            }
    }

    private fun File.startsWithBytes(vararg prefix: Int): Boolean {
        val header = ByteArray(prefix.size)
        val read = runCatching { inputStream().use { it.read(header) } }.getOrDefault(-1)
        if (read < prefix.size) return false
        return prefix.indices.all { index -> (header[index].toInt() and 0xFF) == prefix[index] }
    }

    private fun File.looksLikeSvg(): Boolean = runCatching {
        val sample = ByteArray(512)
        val read = inputStream().use { it.read(sample) }
        if (read <= 0) {
            false
        } else {
            val text = sample.copyOf(read).toString(Charsets.UTF_8).trimStart()
            text.startsWith("<svg") || (text.startsWith("<?xml") && text.contains("<svg"))
        }
    }.getOrDefault(false)

    private companion object {
        const val HEX = "0123456789abcdef"
    }
}
