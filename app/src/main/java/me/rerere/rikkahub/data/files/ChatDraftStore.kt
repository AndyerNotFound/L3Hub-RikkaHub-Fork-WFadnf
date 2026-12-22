package me.rerere.rikkahub.data.files

import android.content.Context
import android.util.Log
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.data.model.ChatDraft
import me.rerere.rikkahub.utils.JsonInstant
import java.io.File
import kotlin.uuid.Uuid

private const val TAG = "ChatDraftStore"
private const val UNSAVED_DRAFT_TTL_MS = 7L * 24 * 60 * 60 * 1000

/** 每个会话的输入草稿存成 filesDir/chat_drafts/<会话 id>.json，空草稿不留文件 */
class ChatDraftStore(
    context: Context,
    private val filesManager: FilesManager,
) {
    private val dir = context.filesDir.resolve(FileFolders.CHAT_DRAFTS)
    private val mutex = Mutex()
    // Only live editors override disk state. Never copy draft text into the list index.
    private val editing = MutableStateFlow<Map<Uuid, Boolean>>(emptyMap())
    private val savedInputIds = MutableStateFlow<Set<Uuid>?>(null)

    // Lazy, ID-only index: switching assistants must not reopen every chat or read drafts on the UI thread.
    internal fun observeEditingIds(): Flow<Set<Uuid>> = flow {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                if (savedInputIds.value == null) {
                    savedInputIds.value = buildSet {
                        for (file in dir.listFiles().orEmpty()) {
                            if (file.extension != "json") continue
                            val id = Uuid.parseOrNull(file.nameWithoutExtension) ?: continue
                            if (read(file)?.hasInput() == true) add(id)
                        }
                    }
                }
            }
        }
        emitAll(combine(savedInputIds, editing) { saved, live ->
            buildSet {
                addAll(saved.orEmpty())
                for ((id, active) in live) if (active) add(id) else remove(id)
            }
        })
    }.distinctUntilChanged()

    private fun updateSavedInputLocked(id: Uuid, active: Boolean) {
        val saved = savedInputIds.value ?: return
        if (active != (id in saved)) savedInputIds.value = if (active) saved + id else saved - id
    }

    internal fun observeEditing(id: Uuid): Flow<Boolean> = editing
        .map { it[id] }
        .distinctUntilChanged()
        .map { live -> live ?: (load(id)?.hasInput() == true) }
        .distinctUntilChanged()

    internal fun publishEditing(id: Uuid, draft: ChatDraft) {
        val active = draft.hasInput()
        editing.update { if (it[id] == active) it else it + (id to active) }
    }

    internal fun releaseEditing(id: Uuid) {
        editing.update { it - id }
    }

    private fun fileOf(conversationId: Uuid) = dir.resolve("$conversationId.json")

    suspend fun load(conversationId: Uuid): ChatDraft? = withContext(Dispatchers.IO) {
        mutex.withLock { read(fileOf(conversationId)) }
    }

    suspend fun save(conversationId: Uuid, draft: ChatDraft) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val file = fileOf(conversationId)
            if (draft.isEmpty()) {
                file.delete()
                updateSavedInputLocked(conversationId, false)
                return@withLock
            }
            dir.mkdirs()
            // 先写临时文件再改名，写到一半被杀不会留下损坏的草稿
            val tmp = dir.resolve("$conversationId.json.tmp")
            tmp.writeText(JsonInstant.encodeToString(draft))
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
            updateSavedInputLocked(conversationId, draft.hasInput() && file.exists())
        }
    }

    /**
     * 删除草稿和它新加的附件。
     * 给了 [current]（内存里最新的草稿）就只删它的附件：磁盘上那份可能还没跟上刚发出去的消息，
     * 里面的附件已经归消息所有了。
     */
    suspend fun discard(conversationId: Uuid, current: ChatDraft? = null) = withContext(Dispatchers.IO) {
        mutex.withLock { discardLocked(fileOf(conversationId), current) }
        releaseEditing(conversationId)
    }

    /** 清掉没落库、也很久没动过的会话的草稿，它们已经没有入口能回去了 */
    suspend fun pruneUnsaved(isPersisted: suspend (Uuid) -> Boolean) = withContext(Dispatchers.IO) {
        val cutoff = System.currentTimeMillis() - UNSAVED_DRAFT_TTL_MS
        val files = dir.listFiles { file -> file.name.endsWith(".json") }.orEmpty()
        files.forEach { file ->
            val id = Uuid.parseOrNull(file.name.removeSuffix(".json")) ?: return@forEach
            if (file.lastModified() >= cutoff || isPersisted(id)) return@forEach
            mutex.withLock { discardLocked(file, current = null) }
        }
    }

    private fun discardLocked(file: File, current: ChatDraft?) {
        val draft = current ?: read(file)
        val urls = draft?.ownedFileUrls().orEmpty()
        if (urls.isNotEmpty()) filesManager.deleteChatFiles(urls.map { it.toUri() })
        file.delete()
        Uuid.parseOrNull(file.nameWithoutExtension)?.let { updateSavedInputLocked(it, false) }
    }

    private fun read(file: File): ChatDraft? {
        if (!file.exists()) return null
        return runCatching { JsonInstant.decodeFromString<ChatDraft>(file.readText()) }
            .onFailure { Log.w(TAG, "Failed to read draft ${file.name}", it) }
            .getOrNull()
    }
}

internal fun ChatDraft.hasInput(): Boolean = text.isNotBlank() || parts.isNotEmpty()
