package me.rerere.rikkahub.data.ai.subagent

import kotlin.uuid.Uuid
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.ToolExecutionStatus
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.withToolErrorMarker
import me.rerere.ai.ui.withToolExecutionStatus

internal fun subAgentError(message: String): UIMessagePart.Text =
    UIMessagePart.Text(message.ifBlank { "Sub-agent operation failed." }).withToolErrorMarker()

/** 同步工具和异步通知共用这份正文。错误只走错误分支，不拼接未完成的回复。 */
internal fun subAgentTurnResult(
    reply: UIMessage?,
    failure: Throwable?,
    awaitingApproval: Boolean,
    returnContent: String? = null,
): UIMessagePart.Text {
    if (failure != null) {
        return subAgentError(failure.message?.takeIf { it.isNotBlank() } ?: failure.javaClass.simpleName)
    }
    if (awaitingApproval) return subAgentError("Sub-agent is waiting for tool approval.")

    // 同一条助手消息包含多步生成；最后一次工具调用或通知之前的文字是过程说明。
    val body = returnContent ?: reply?.takeIf { it.role == MessageRole.ASSISTANT && !it.isContextCheckpoint }
        ?.parts.orEmpty()
        .takeLastWhile { it !is UIMessagePart.Tool && it !is UIMessagePart.Notice }
        .filterIsInstance<UIMessagePart.Text>()
        .joinToString("\n") { it.text }
    if (returnContent == null && body.isBlank()) return subAgentError("Sub-agent returned no text.")
    // 正文可能恰好是带 error 字段的 JSON，不能让通用工具层把它误判成执行失败。
    return UIMessagePart.Text(body).withToolExecutionStatus(ToolExecutionStatus())
}

/**
 * 一次 send/patch 的交接。子代理完成只说明答案已产生，不等于调用方拿到了答案。
 * 工具协程在 IO 切回、构造回执成功后才确认；超时、取消或异常一律放行旁路。
 * 不在会话锁内等待确认，避免父子互等。一个轮次有多条插话时按调用会话合并确认。
 */
internal class SubAgentHandoff(val callerConversationId: Uuid, wait: Boolean) {
    val tag = Uuid.random().toString()
    private val reply = CompletableDeferred<UIMessagePart.Text>()
    private val accepted = CompletableDeferred<Boolean>().apply { if (!wait) complete(false) }
    private var received = false // 只有调用协程读写

    fun finish(result: UIMessagePart.Text) {
        reply.complete(result)
    }

    fun stop() = finish(subAgentError("Sub-agent was stopped or interrupted."))

    suspend fun awaitReply(timeoutSeconds: Long): UIMessagePart.Text {
        val result = withTimeoutOrNull(timeoutSeconds * 1_000L) { reply.await() }
        // 超时只结束等待，不确认交接；迟到的正文仍由收件箱派发。
        received = result != null
        return result ?: subAgentError("Timed out waiting for sub-agent after ${timeoutSeconds}s.")
    }

    suspend fun <T> runCall(block: suspend () -> T): T {
        var returned = false
        try {
            val result = block()
            returned = true
            return result
        } finally {
            accepted.complete(returned && received)
        }
    }

    suspend fun wasAccepted(): Boolean = accepted.await()
}

/** 轮末冻结收件人、轮次及正文。派发时不再读取可能已被下一轮改写的子会话。 */
internal class TurnCompletion(
    val result: String,
    defaultParent: Uuid,
    participants: List<SubAgentHandoff>,
) {
    val turnId = Uuid.random()
    private val recipients: Map<Uuid, List<SubAgentHandoff>> = participants.groupBy { it.callerConversationId }
        .ifEmpty { mapOf(defaultParent to emptyList()) }

    suspend fun pendingRecipients(): Set<Uuid> = recipients.filterValues { calls ->
        calls.none { it.wasAccepted() }
    }.keys
}
