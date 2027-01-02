package me.rerere.rikkahub.service

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.isAwaitingToolApproval
import kotlin.uuid.Uuid

/** 一次 agent 运行发给模型的消息，和回复要写进的节点 */
internal class ReplyTarget(val history: List<UIMessage>, val nodeId: Uuid) {
    /** 接着已有的助手消息写时是它的 id，新开回复时为空 */
    val continuedMessageId: Uuid? get() = history.lastOrNull()?.takeIf { it.role == MessageRole.ASSISTANT }?.id
}

/** 只跳过尾部的压缩摘要。遇到真正的新提问，不能回头续写上一轮。 */
internal fun Conversation.continuationIndex(): Int {
    if (isArchived) return -1
    val index = messageNodes.indexOfLast { !it.currentMessage.isContextCheckpoint }
    val reply = messageNodes.getOrNull(index)?.currentMessage ?: return -1
    if (reply.role != MessageRole.ASSISTANT || isAwaitingToolApproval) return -1
    // 审批和问答已有处理结果时走专门的恢复流程，不能当成中断片段丢弃。
    if (reply.getTools().any { it.canResumeExecution }) return -1
    return index
}

internal fun Conversation.canContinueMessage(messageId: Uuid): Boolean =
    messageNodes.getOrNull(continuationIndex())?.currentMessage?.id == messageId

/** 只清理本次请求的副本；在新内容到达之前，保留原回复和其他分支。 */
internal fun Conversation.forContinuation(messageId: Uuid): Conversation? {
    val index = continuationIndex()
    val node = messageNodes.getOrNull(index) ?: return null
    val reply = node.currentMessage
    if (reply.id != messageId) return null
    // 尾部是检查点时，沿用中途压缩的路径：模型从摘要续写到新节点，不改摘要前的原文。
    if (index != messageNodes.lastIndex) return this
    val parts = reply.parts.filterNot { it is UIMessagePart.Tool && !it.isExecuted }
    if (parts.size == reply.parts.size) return this
    return upsertMessage(node.id, reply.copy(parts = parts))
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
