package me.rerere.rikkahub.data.ai.bridge

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.uuid.Uuid

/** Crash-safe archive and delivery marker. Completed tool effects are never replayed. */
internal class BridgeArchiveStore(private val root: File) {
    suspend fun save(archive: BridgeArchive) = withContext(Dispatchers.IO) {
        synchronized(this@BridgeArchiveStore) {
            check(root.isDirectory || root.mkdirs()) { "Cannot create bridge archive directory" }
            val target = File(root, "${archive.conversationId}.json")
            val temp = File(root, "${archive.conversationId}.tmp")
            FileOutputStream(temp).use { stream ->
                stream.write(BridgeJson.encodeToString(BridgeArchive.serializer(), archive).toByteArray())
                stream.fd.sync()
            }
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    suspend fun delete(id: Uuid) = withContext(Dispatchers.IO) {
        synchronized(this@BridgeArchiveStore) {
            File(root, "$id.json").delete()
            File(root, "$id.tmp").delete()
            Unit
        }
    }

    suspend fun loadAll(): List<BridgeArchive> = withContext(Dispatchers.IO) {
        root.listFiles().orEmpty().filter { it.name.endsWith(".json") }.map { file ->
            BridgeJson.decodeFromString(BridgeArchive.serializer(), file.readText())
        }
    }
}
