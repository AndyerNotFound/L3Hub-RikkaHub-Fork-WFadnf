package me.rerere.rikkahub.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import me.rerere.ai.agent.AgentFinishReason
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.Conversation
import kotlin.uuid.Uuid

internal enum class NoticeKind { Approval, Completed, Failed, Truncated, StepLimit }

internal data class ApprovalNotice(
    val conversationId: Uuid,
    val nodeId: Uuid?,
    val key: String,
    val title: String,
    val tool: String,
    val receivedAt: Long,
    val dismissed: Boolean = false,
    val kind: NoticeKind = NoticeKind.Approval,
)

// Retain routing and display data, not the entire conversation, across idle eviction.
internal class ApprovalNotices {
    private val entries = MutableStateFlow<List<ApprovalNotice>>(emptyList())
    val pending = entries.asStateFlow()

    // Keep history separate: dismissing an approval must not resolve the request.
    private val history = MutableStateFlow<List<ApprovalNotice>>(emptyList())
    val results = history.asStateFlow()

    // A chat can be resumed in more than one window. Serialize visibility changes with
    // publication so a background turn cannot insert a notice just after we cleared it.
    private val viewers = mutableMapOf<Uuid, Int>()

    @Synchronized
    fun startViewing(id: Uuid) {
        viewers[id] = (viewers[id] ?: 0) + 1
        history.update { list -> list.filterNot { it.conversationId == id } }
        entries.update { list ->
            list.map { if (it.conversationId == id) it.copy(dismissed = true) else it }
        }
    }

    @Synchronized
    fun stopViewing(id: Uuid) {
        val count = viewers[id] ?: return
        if (count == 1) viewers.remove(id) else viewers[id] = count - 1
    }

    // A null reason denotes a failed turn. Cancellation never reaches this method.
    @Synchronized
    fun recordTurn(chat: Conversation, reason: AgentFinishReason?, enabled: Boolean) {
        if (!enabled || chat.isArchived || chat.id in viewers) return
        val kind = when (reason) {
            null -> NoticeKind.Failed
            AgentFinishReason.Completed -> NoticeKind.Completed
            AgentFinishReason.Truncated -> NoticeKind.Truncated
            AgentFinishReason.StepLimitReached -> NoticeKind.StepLimit
            AgentFinishReason.Paused, is AgentFinishReason.AwaitingApproval -> return
        }
        val item = ApprovalNotice(
            conversationId = chat.id,
            nodeId = chat.messageNodes.lastOrNull()?.id,
            key = "turn:${Uuid.random()}",
            title = chat.title,
            tool = "",
            receivedAt = System.currentTimeMillis(),
            kind = kind,
        )
        history.update { listOf(item) + it.take(99) }
    }

    fun forget(id: Uuid) {
        history.update { list -> list.filterNot { it.conversationId == id } }
        entries.update { list -> list.filterNot { it.conversationId == id } }
    }

    fun dismiss(keys: Set<String>) {
        history.update { list -> list.filterNot { it.key in keys } }
        entries.update { notices ->
            notices.map { if (it.key in keys) it.copy(dismissed = true) else it }
        }
    }

    fun refresh(chat: Conversation) {
        if (chat.title.isNotBlank() && history.value.any { it.conversationId == chat.id && it.title != chat.title }) {
            history.update { list ->
                list.map { if (it.conversationId == chat.id) it.copy(title = chat.title) else it }
            }
        }
        val now = System.currentTimeMillis()
        val requests = buildList {
            if (chat.isArchived) return@buildList
            for (node in chat.messageNodes) {
                val message = node.currentMessage
                message.parts.forEachIndexed { index, part ->
                    if (part is UIMessagePart.Tool && part.isPending) {
                        val key = "${chat.id}:${node.id}:${message.id}:$index:${part.toolCallId}"
                        add(ApprovalNotice(chat.id, node.id, key, chat.title, part.toolName, now))
                    }
                }
            }
        }
        updateRequests(chat.id, requests)
    }

    // Keep the scan of the full conversation outside the visibility lock.
    @Synchronized
    private fun updateRequests(id: Uuid, requests: List<ApprovalNotice>) {
        entries.update { old ->
            val previous = old.filter { it.conversationId == id }.associateBy { it.key }
            if (previous.isEmpty() && requests.isEmpty()) return@update old
            val viewing = id in viewers
            val next = requests.map { item ->
                val prior = previous[item.key]
                item.copy(
                    receivedAt = prior?.receivedAt ?: item.receivedAt,
                    dismissed = viewing || prior?.dismissed == true,
                )
            }
            (old.filterNot { it.conversationId == id } + next).sortedByDescending { it.receivedAt }
        }
    }
}
