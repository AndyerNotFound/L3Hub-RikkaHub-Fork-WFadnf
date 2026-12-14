package me.rerere.rikkahub.service

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.isAwaitingToolApproval
import kotlin.uuid.Uuid

/** 一次 agent 运行发给模型的消息，和回复要写进的节点 */
internal class ReplyTarget(val history: List<UIMessage>, val nodeId: Uuid) {
    /** 接着已有的助手消息写时是它的 id，新开回复时为空 */
    val continuedMessageId: Uuid? get() = history.lastOrNull()?.takeIf { it.role == MessageRole.ASSISTANT }?.id
}

internal fun Conversation.canContinueMessage(messageId: Uuid): Boolean {
    val last = messageNodes.lastOrNull()?.currentMessage ?: return false
    return last.id == messageId && last.role == MessageRole.ASSISTANT &&
        !isArchived && config?.bridgeDelegation == null &&
        last.getTools().all { it.isExecuted } && !isAwaitingToolApproval
}

internal fun replyTargetOf(conversation: Conversation, regenerateNodeId: Uuid?): ReplyTarget {
    val nodes = conversation.messageNodes
    val history = if (regenerateNodeId != null) {
        val index = nodes.indexOfFirst { it.id == regenerateNodeId }
        check(index != -1) { "Message node $regenerateNodeId not found" }
        conversation.currentMessages.take(index)
    } else {
        conversation.currentMessages
    }
    val nodeId = when {
        history.lastOrNull()?.role == MessageRole.ASSISTANT -> nodes[history.lastIndex].id
        regenerateNodeId != null -> regenerateNodeId
        else -> Uuid.random()
    }
    return ReplyTarget(history, nodeId)
}
