package me.rerere.rikkahub.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.Conversation
import kotlin.uuid.Uuid

internal data class ApprovalNotice(
    val conversationId: Uuid,
    val nodeId: Uuid,
    val key: String,
    val title: String,
    val tool: String,
    val receivedAt: Long,
    val dismissed: Boolean = false,
)

// Retain routing and display data, not the entire conversation, across idle eviction.
internal class ApprovalNotices {
    private val entries = MutableStateFlow<List<ApprovalNotice>>(emptyList())
    val pending = entries.asStateFlow()

    fun dismiss(keys: Set<String>) = entries.update { notices ->
        notices.map { if (it.key in keys) it.copy(dismissed = true) else it }
    }

    fun refresh(chat: Conversation) {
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
        entries.update { old ->
            val previous = old.filter { it.conversationId == chat.id }.associateBy { it.key }
            if (previous.isEmpty() && requests.isEmpty()) return@update old
            val next = requests.map { item -> previous[item.key]?.copy(title = item.title, tool = item.tool) ?: item }
            (old.filterNot { it.conversationId == chat.id } + next).sortedByDescending { it.receivedAt }
        }
    }
}
