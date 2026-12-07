package me.rerere.rikkahub.data.ai.bridge

import android.content.Context
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.subagent.SUB_AGENT_NOTICE_FRAMING
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.cancelInterruptedTools
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.service.ChatService
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.uuid.Uuid

/** Durable transcripts and a per-round outbox. Only persisted parent messages acknowledge delivery. */
internal class BridgeArchives(
    private val store: BridgeArchiveStore,
    private val readConversation: suspend (Uuid) -> Conversation?,
    private val updateConversation: suspend (Uuid, (Conversation) -> Conversation) -> Unit,
    private val postNotice: (Uuid, String, UIMessagePart.Notice) -> Unit,
    private val noticeTitle: String,
) {
    constructor(context: Context, conversations: ConversationRepository, chat: () -> ChatService) : this(
        store = BridgeArchiveStore(File(context.filesDir, "bridge_subagents")),
        readConversation = conversations::getConversationById,
        updateConversation = { id, transform -> chat().updateBridgeConversation(id, transform) },
        postNotice = { id, key, notice -> chat().postNotice(id, key, notice) },
        noticeTitle = context.getString(R.string.chat_message_sub_agent_notice_title),
    )

    private val updates = ConcurrentHashMap<Uuid, Mutex>()
    private val lock = Mutex()
    private val records = ConcurrentHashMap<Uuid, BridgeArchive>()
    private val claims = ConcurrentHashMap<Uuid, Uuid>()
    private val posted = ConcurrentHashMap.newKeySet<String>()

    fun get(id: Uuid): BridgeArchive? = records[id]
    fun all(): List<BridgeArchive> = records.values.toList()
    fun claim(childId: Uuid, parentId: Uuid) { claims[childId] = parentId }
    fun release(childId: Uuid) { claims.remove(childId) }

    suspend fun save(rootId: Uuid, childId: Uuid, event: BridgeAgentEvent) =
        updates.computeIfAbsent(childId) { Mutex() }.withLock {
            val saved = lock.withLock {
                val previous = records[childId]
                if (previous != null && (previous.snapshot.round > event.agent.round ||
                        (previous.snapshot.round == event.agent.round && previous.snapshot.terminal && !event.agent.terminal))) {
                    return@withLock false
                }
                val pending = previous?.pendingResults.orEmpty().toMutableList()
                if (event.agent.terminal && event.agent.parentUid == rootId.toString() &&
                    (previous == null || event.agent.round > previous.deliveredRound) && pending.none { it.round == event.agent.round }) {
                    pending += BridgeRoundResult(
                        key = "bridge:$childId:${event.agent.uid}:${event.agent.round}",
                        round = event.agent.round,
                        text = "Sub-agent \"${event.agent.name}\" ${event.agent.status.lowercase()} (round ${event.agent.round}). Conversation ID: $childId\n" +
                            event.agent.output.ifEmpty { event.agent.error ?: "No output" },
                    )
                }
                val archive = BridgeArchive(childId, rootId, event.agent,
                    event.messages.ifEmpty { previous?.messages.orEmpty() }, previous?.deliveredRound ?: 0, pending)
                store.save(archive)
                records[childId] = archive
                true
            }
            // Conversation flushes can acknowledge results; never call them under the archive lock.
            if (saved) updateConversation(childId) { current ->
                val transcript = if (event.messages.isEmpty()) current.currentMessages else
                    BridgeMessages.decode(event.messages, current.currentMessages).filter { it.role != me.rerere.ai.core.MessageRole.SYSTEM }
                current.copy(subAgentState = event.agent.state).updateCurrentMessages(transcript)
                    .let { if (event.agent.terminal) it.cancelInterruptedTools() ?: it else it }
            }
        }

    suspend fun acknowledge(parent: Conversation) = lock.withLock {
        records.values.filter { it.rootId == parent.id && it.pendingResults.isNotEmpty() }.forEach { saved ->
            val acknowledged = saved.pendingResults.filter { result -> parent.hasBridgeResult(result.key) }
            if (acknowledged.isEmpty()) return@forEach
            val updated = saved.copy(
                pendingResults = saved.pendingResults - acknowledged.toSet(),
                deliveredRound = maxOf(saved.deliveredRound, acknowledged.maxOf { it.round }),
            )
            store.save(updated)
            records[saved.conversationId] = updated
            acknowledged.forEach { posted.remove(it.key) }
            claims.remove(saved.conversationId)
        }
    }

    suspend fun settle(parentId: Uuid) {
        claims.entries.removeIf { it.value == parentId }
        // A notice removed from the in-memory inbox by an interrupted turn is still in the outbox.
        records.values.filter { it.rootId == parentId }.flatMap { it.pendingResults }.forEach { posted.remove(it.key) }
        flush(parentId)
    }

    suspend fun flush(parentId: Uuid) {
        val parent = readConversation(parentId) ?: return
        acknowledge(parent)
        records.values.filter { it.rootId == parentId && !claims.containsKey(it.conversationId) }
            .flatMap { it.pendingResults }.forEach { result ->
                if (posted.add(result.key)) postNotice(parentId, result.key, UIMessagePart.Notice(
                    title = noticeTitle,
                    text = "$SUB_AGENT_NOTICE_FRAMING\n${result.text}",
                    metadata = buildJsonObject { put("bridge_result", result.key) },
                ))
            }
    }

    suspend fun recover() {
        store.loadAll().forEach { saved ->
            if (readConversation(saved.conversationId) == null) return@forEach
            records[saved.conversationId] = saved
            if (!saved.snapshot.terminal) save(saved.rootId, saved.conversationId, BridgeAgentEvent(saved.snapshot.copy(
                status = "Failure", error = "Bridge process was interrupted; tool side effects were not replayed",
            )))
        }
        records.values.map { it.rootId }.distinct().forEach { flush(it) }
    }

    suspend fun forget(conversationId: Uuid) = lock.withLock {
        records.remove(conversationId)
        claims.remove(conversationId)
        store.delete(conversationId)
        records.values.filter { it.rootId == conversationId }.forEach { saved ->
            val updated = saved.copy(pendingResults = emptyList(), deliveredRound = saved.snapshot.round)
            store.save(updated)
            records[saved.conversationId] = updated
        }
    }
}

internal fun Conversation.hasBridgeResult(key: String): Boolean = messageNodes.any { node ->
    node.messages.any { message -> message.parts.any { part ->
        when (part) {
            is UIMessagePart.Notice -> part.metadata?.get("bridge_result")?.jsonPrimitive?.contentOrNull == key
            is UIMessagePart.Tool -> part.toolName in setOf("dispatch_sub_agent", "await_sub_agent") && part.output.filterIsInstance<UIMessagePart.Text>().any { "[bridge_result:$key]" in it.text }
            else -> false
        }
    } }
}
