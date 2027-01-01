package me.rerere.rikkahub.service

import me.rerere.ai.ui.ContextInjection
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.model.Conversation
import kotlin.uuid.Uuid

/**
 * 一次 executeTurn 一份，跨工具批次和中途压缩。prepareStep 和事件收集在 flowOn 两侧，
 * 所有方法都在同一个 ConversationSession.update / tryUpdate 的锁内调用。
 *
 * 首帧前留在请求末尾的用户消息上，失败时不需要制造空助手消息。首帧到达时原子地
 * 移到对应分支；续写和审批恢复沿用该回复的回执，重新生成则不继承旧分支。
 */
internal class TurnInjectionReceipt(target: ReplyTarget) {
    private val anchorId = target.history.lastOrNull()?.id
    private var replyId = target.continuedMessageId
    private var sources = if (replyId == null) emptyList() else target.history.last().contextInjections

    /** 相同来源的下一步无须落库；首步即使没有来源，也要清掉上一次失败重试的旧回执。 */
    fun prepared(current: Conversation, step: List<ContextInjection>): Conversation? {
        sources = (sources + step).distinct()
        return current.withSources(replyId ?: anchorId, sources)
    }

    fun upsertReply(current: Conversation, nodeId: Uuid, message: UIMessage): Conversation {
        var latest = current
        if (replyId == null) {
            replyId = message.id
            latest = current.withSources(anchorId, emptyList()) ?: current
        }
        // 压缩后会新开回复节点，仍只在第一条回复上汇总本轮来源。
        val reply = if (message.id == replyId && message.contextInjections != sources) {
            message.copy(contextInjections = sources)
        } else {
            message
        }
        return latest.upsertMessage(nodeId, reply)
    }

    private fun Conversation.withSources(id: Uuid?, entries: List<ContextInjection>): Conversation? {
        if (id == null) return null
        val node = getMessageNodeByMessageId(id) ?: return null
        val message = node.messages.first { it.id == id }
        if (message.contextInjections == entries) return null
        return upsertMessage(node.id, message.copy(contextInjections = entries))
    }
}
