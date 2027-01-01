package me.rerere.rikkahub.service

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOn
import me.rerere.ai.agent.AgentEvent
import me.rerere.ai.agent.AgentHooks
import me.rerere.ai.agent.AgentRequest
import me.rerere.ai.agent.ToolResultCheckpoint
import me.rerere.ai.agent.runAgent
import kotlin.uuid.Uuid

/**
 * 把已完成工具的恢复放在 flowOn 收集范围之外：取消时缓冲帧可能丢失，但 agent 子协程已经全部退出，
 * 可以同步补回检查点。调用方随后须用 NonCancellable 完成自己的持久化。
 */
internal suspend fun ConversationSession.collectAgentWithToolRecovery(
    request: AgentRequest,
    hooks: AgentHooks,
    replyNodeId: Uuid,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    receipt: TurnInjectionReceipt? = null,
    collect: suspend (AgentEvent) -> Unit,
) {
    val checkpoint = ToolResultCheckpoint()
    try {
        val bound = request.copy(toolResultCheckpoint = checkpoint, blockToolInbox = inbox::blockForTools)
        runAgent(bound, hooks).flowOn(dispatcher).collect(collect)
    } finally {
        checkpoint.message?.let { completed ->
            update { current ->
                val latest = current.getMessageNodeByMessageId(completed.id)
                    ?.messages?.firstOrNull { it.id == completed.id }
                val recovered = checkNotNull(checkpoint.recover(latest))
                receipt?.upsertReply(current, replyNodeId, recovered) ?: current.upsertMessage(replyNodeId, recovered)
            }
            replyMessageId.value = completed.id
        }
    }
}
