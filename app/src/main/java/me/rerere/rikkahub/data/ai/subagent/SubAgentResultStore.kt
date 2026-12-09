package me.rerere.rikkahub.data.ai.subagent

import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import me.rerere.rikkahub.utils.JsonInstant
import java.io.File
import kotlin.uuid.Uuid

private const val TAG = "SubAgentResultStore"
private const val RESULT_SUFFIX = ".json"
private const val RESULT_TEMP_SUFFIX = ".json.tmp"
private val ROUND_PATTERN = Regex("finished round (\\d+)")

internal data class PendingSubAgentResult(
    val entryId: String,
    val conversationId: String,
    val round: Int,
    val text: String,
)

internal data class SubAgentStoredResult(val round: Int, val text: String)

class SubAgentResultBatch internal constructor(
    val texts: List<String>,
    internal val entryIds: Set<String>,
) {
    val isEmpty: Boolean get() = texts.isEmpty()
}

/** Existing files with only results and conversationIds remain readable. */
@Serializable
internal data class PendingSubAgentResults(
    val results: List<String> = emptyList(),
    val conversationIds: List<String> = emptyList(),
    val rounds: List<Int> = emptyList(),
    val entryIds: List<String> = emptyList(),
)

/**
 * Stores the latest completed, undelivered round for each child conversation.
 * Different children remain independent and are merged into one parent inbox message.
 */
class SubAgentResultStore(
    private val root: File,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val fileMutex = Mutex()

    /** Replace a child's older undelivered round with its latest completed round. */
    suspend fun append(
        parentConversationId: Uuid,
        childConversationId: Uuid,
        result: String,
        round: Int = roundFromResult(result),
    ): Boolean = withContext(dispatcher) {
        fileMutex.withLock {
            val queue = read(parentConversationId)
            val childId = childConversationId.toString()
            val previous = queue.entries.firstOrNull { it.conversationId == childId }
            if (previous != null && round < previous.round) return@withLock true
            queue.entries.removeAll { it.conversationId == childId }
            queue.entries += PendingSubAgentResult(
                entryId = Uuid.random().toString(),
                conversationId = childId,
                round = round.coerceAtLeast(0),
                text = result,
            )
            write(parentConversationId, queue)
        }
    }

    /** The child IDs with pending completed results. */
    suspend fun pendingChildIds(parentConversationId: Uuid): Set<Uuid> = withContext(dispatcher) {
        fileMutex.withLock {
            read(parentConversationId).entries
                .mapNotNull { entry -> runCatching { Uuid.parse(entry.conversationId) }.getOrNull() }
                .toSet()
        }
    }

    /** Take the latest pending result for one child. */
    internal suspend fun takeEntry(
        parentConversationId: Uuid,
        childConversationId: Uuid,
    ): SubAgentStoredResult? = withContext(dispatcher) {
        fileMutex.withLock {
            val queue = read(parentConversationId)
            val childId = childConversationId.toString()
            val index = queue.entries.indexOfLast { it.conversationId == childId }
            if (index < 0) return@withLock null
            val taken = queue.entries.removeAt(index)
            write(parentConversationId, queue)
            SubAgentStoredResult(taken.round, taken.text)
        }
    }

    suspend fun take(parentConversationId: Uuid, childConversationId: Uuid): String? =
        takeEntry(parentConversationId, childConversationId)?.text

    /** Snapshot eligible entries. Newer replacements receive new IDs and survive an older commit. */
    suspend fun peekDeliverable(
        parentConversationId: Uuid,
        eligibleChildren: Set<Uuid>? = null,
    ): SubAgentResultBatch = withContext(dispatcher) {
        fileMutex.withLock {
            val entries = read(parentConversationId).entries.filter { entry ->
                entry.conversationId.isEmpty() || eligibleChildren == null ||
                    runCatching { Uuid.parse(entry.conversationId) }.getOrNull() in eligibleChildren
            }
            SubAgentResultBatch(
                texts = entries.map { it.text },
                entryIds = entries.mapTo(mutableSetOf()) { it.entryId },
            )
        }
    }

    /** Remove exactly the entries in the delivered snapshot, leaving concurrent replacements intact. */
    suspend fun commit(parentConversationId: Uuid, batch: SubAgentResultBatch) = withContext(dispatcher) {
        fileMutex.withLock {
            val queue = read(parentConversationId)
            queue.entries.removeAll { it.entryId in batch.entryIds }
            write(parentConversationId, queue)
            Unit
        }
    }

    suspend fun clearChild(parentConversationId: Uuid, childConversationId: Uuid) = withContext(dispatcher) {
        fileMutex.withLock {
            val queue = read(parentConversationId)
            queue.entries.removeAll { it.conversationId == childConversationId.toString() }
            write(parentConversationId, queue)
            Unit
        }
    }

    /** A deleted parent has no recipient for its pending results. */
    suspend fun clear(conversationId: Uuid) = withContext(dispatcher) {
        fileMutex.withLock {
            file(conversationId).delete()
            tempFile(conversationId).delete()
            Unit
        }
    }

    suspend fun listAll(): List<Uuid> = withContext(dispatcher) {
        root.listFiles().orEmpty()
            .asSequence()
            .filter { it.isFile && it.name.endsWith(RESULT_SUFFIX) }
            .mapNotNull { runCatching { Uuid.parse(it.name.removeSuffix(RESULT_SUFFIX)) }.getOrNull() }
            .toList()
    }

    private fun read(conversationId: Uuid): QueuedResults {
        val file = file(conversationId)
        if (!file.isFile) return QueuedResults(mutableListOf())
        val stored = runCatching {
            JsonInstant.decodeFromString(PendingSubAgentResults.serializer(), file.readText())
        }.onFailure {
            Log.e(TAG, "read: dropping unreadable results of $conversationId (${file.length()} bytes)", it)
            file.delete()
        }.getOrNull() ?: return QueuedResults(mutableListOf())

        val entries = stored.results.mapIndexed { index, text ->
            val childId = stored.conversationIds.getOrNull(index).orEmpty()
            val round = stored.rounds.getOrNull(index) ?: roundFromResult(text)
            PendingSubAgentResult(
                entryId = stored.entryIds.getOrNull(index)
                    ?: "legacy:$index:${childId.hashCode()}:${text.hashCode()}",
                conversationId = childId,
                round = round,
                text = text,
            )
        }
        return QueuedResults(normalize(entries))
    }

    private fun normalize(entries: List<PendingSubAgentResult>): MutableList<PendingSubAgentResult> {
        val normalized = mutableListOf<PendingSubAgentResult>()
        entries.forEach { entry ->
            if (entry.conversationId.isEmpty()) {
                normalized += entry
            } else {
                val previousIndex = normalized.indexOfLast { it.conversationId == entry.conversationId }
                if (previousIndex < 0) {
                    normalized += entry
                } else if (entry.round >= normalized[previousIndex].round) {
                    normalized.removeAt(previousIndex)
                    normalized += entry
                }
            }
        }
        return normalized
    }

    private fun write(conversationId: Uuid, queue: QueuedResults): Boolean {
        if (queue.entries.isEmpty()) {
            file(conversationId).delete()
            tempFile(conversationId).delete()
            return true
        }
        val target = file(conversationId)
        return runCatching {
            val parent = target.parentFile
            if (parent != null && !parent.isDirectory) parent.mkdirs()
            val temp = tempFile(conversationId)
            temp.writeText(
                JsonInstant.encodeToString(
                    PendingSubAgentResults.serializer(),
                    PendingSubAgentResults(
                        results = queue.entries.map { it.text },
                        conversationIds = queue.entries.map { it.conversationId },
                        rounds = queue.entries.map { it.round },
                        entryIds = queue.entries.map { it.entryId },
                    ),
                )
            )
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
        }.onFailure {
            Log.e(TAG, "write: failed for $conversationId, ${queue.entries.size} result(s) not persisted", it)
        }.isSuccess
    }

    private fun roundFromResult(result: String): Int =
        ROUND_PATTERN.find(result)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

    private fun file(conversationId: Uuid): File = File(root, "$conversationId$RESULT_SUFFIX")

    private fun tempFile(conversationId: Uuid): File = File(root, "$conversationId$RESULT_TEMP_SUFFIX")

    private data class QueuedResults(val entries: MutableList<PendingSubAgentResult>)
}
