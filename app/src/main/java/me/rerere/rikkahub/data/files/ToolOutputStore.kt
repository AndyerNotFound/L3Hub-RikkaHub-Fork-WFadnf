package me.rerere.rikkahub.data.files

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.ui.TOOL_OUTPUT_ATTACHMENT_METADATA
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.utils.JsonInstant as json
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

private val UUID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
private val PARTS = ListSerializer(UIMessagePart.serializer())

/** Durable, app-private archives. One directory per conversation makes deletion a safe GC boundary. */
class ToolOutputStore(private val directory: File, private val shellDirectory: File? = null) {
    data class Saved(val conversationId: String, val id: String, val bytes: Int, val sha256: String, val partial: Boolean = false) {
        val archiveName get() = "$id.json" + if (partial) ".partial" else ""
    }

    @Synchronized
    fun save(conversationId: String, output: List<UIMessagePart>): Saved {
        require(UUID.matches(conversationId)) { "Invalid conversation identity" }
        val ownerDirectory = ownerDirectory(conversationId)
        check(ownerDirectory.isDirectory || ownerDirectory.mkdirs()) { "Cannot create tool output directory" }
        val id = java.util.UUID.randomUUID().toString()
        val bytes = json.encodeToString(PARTS, output).toByteArray(Charsets.UTF_8)
        val saved = Saved(conversationId, id, bytes.size, digest(bytes))
        // Publish only after the complete archive is synced; a committed message never points at a partial file.
        atomicWrite(File(ownerDirectory, saved.archiveName), bytes)
        createdHere.add(id)
        return saved
    }

    fun attach(preview: List<UIMessagePart>, saved: Saved): List<UIMessagePart> {
        var marked = false
        return preview.map { part ->
            if (marked || part !is UIMessagePart.Text) part else {
                marked = true
                part.copy(metadata = buildJsonObject {
                    part.metadata?.forEach { (k, v) -> put(k, v) }
                    put(TOOL_OUTPUT_ATTACHMENT_METADATA, buildJsonObject {
                        put("conversation_id", saved.conversationId)
                        put("id", saved.id)
                        put("bytes", saved.bytes)
                        put("sha256", saved.sha256)
                    })
                })
            }
        }
    }

    /** Exact archive names only; a process never collects a result it just produced. */
    private val createdHere = mutableSetOf<String>()

    @Synchronized
    fun candidates(olderThan: Long): List<Saved> = directory.listFiles().orEmpty()
        .filter { it.isDirectory && UUID.matches(it.name) && it.canonicalFile == it.absoluteFile }
        .flatMap { owner -> owner.listFiles().orEmpty().mapNotNull { file ->
            val partial = file.name.endsWith(".json.partial")
            val id = file.name.removeSuffix(if (partial) ".json.partial" else ".json")
            if (file.name != ("$id.json" + if (partial) ".partial" else "") || !UUID.matches(id) || !file.isFile ||
                file.canonicalFile != file.absoluteFile || file.lastModified() >= olderThan || id in createdHere
            ) null else Saved(owner.name, id, 0, "", partial)
        } }

    /** Caller must check ALL conversations and drafts, not just the original owner (forks share references). */
    @Synchronized
    fun removeUnreferenced(saved: Saved): Boolean {
        if (!UUID.matches(saved.conversationId) || !UUID.matches(saved.id) || saved.id in createdHere) return false
        val archive = File(ownerDirectory(saved.conversationId), saved.archiveName)
        if (archive.canonicalFile != archive.absoluteFile) return false
        val removed = !archive.exists() || archive.delete()
        if (removed && !saved.partial) {
            shellDirectory?.let { File(it, "${saved.id}.txt") }?.let { copy ->
                if (copy.canonicalFile == copy.absoluteFile) copy.delete()
            }
        }
        return removed
    }

    private fun ownerDirectory(conversationId: String) = File(directory, conversationId)

    private fun atomicWrite(target: File, bytes: ByteArray) {
        val temporary = File(target.parentFile, "${target.name}.partial")
        try {
            FileOutputStream(temporary).use { stream -> stream.write(bytes); stream.fd.sync() }
            check(temporary.renameTo(target)) { "Cannot publish tool result attachment" }
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    private fun digest(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

/** References are read from metadata, never scraped out of untrusted result text. */
fun List<UIMessagePart>.toolOutputAttachmentIds(): Set<String> = buildSet {
    fun collect(parts: List<UIMessagePart>) {
        for (part in parts) {
            val reference = part.metadata?.get(TOOL_OUTPUT_ATTACHMENT_METADATA) as? JsonObject
            val id = (reference?.get("id") as? JsonPrimitive)?.content
            if (id != null && UUID.matches(id)) add(id)
            if (part is UIMessagePart.Tool) collect(part.output)
        }
    }
    collect(this@toolOutputAttachmentIds)
}
