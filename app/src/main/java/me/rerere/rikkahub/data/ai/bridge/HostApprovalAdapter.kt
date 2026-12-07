package me.rerere.rikkahub.data.ai.bridge

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessagePart
import java.util.concurrent.ConcurrentHashMap
import kotlin.uuid.Uuid

/** A decision is scoped to one invocation, conversation and process lifetime. */
internal class HostApprovalAdapter(
    private val publish: suspend (Uuid, UIMessagePart.Tool) -> Unit,
    private val timeoutMillis: Long = 300_000,
) {
    private data class Key(val conversationId: Uuid, val callId: String)
    private val pending = ConcurrentHashMap<Key, CompletableDeferred<ToolApprovalState>>()

    suspend fun request(conversationId: Uuid, tool: UIMessagePart.Tool): ToolApprovalState {
        val key = Key(conversationId, tool.toolCallId)
        val decision = CompletableDeferred<ToolApprovalState>()
        check(pending.putIfAbsent(key, decision) == null) { "Duplicate tool approval" }
        var outcome: ToolApprovalState = ToolApprovalState.Denied("Sub-agent stopped")
        try {
            publish(conversationId, tool.copy(approvalState = ToolApprovalState.Pending))
            outcome = withTimeoutOrNull(timeoutMillis) { decision.await() }
                ?: ToolApprovalState.Denied("Tool approval timed out")
            return outcome
        } finally {
            pending.remove(key, decision)
            withContext(NonCancellable) {
                publish(conversationId, tool.copy(approvalState = outcome))
            }
        }
    }

    fun complete(conversationId: Uuid, toolCallId: String, approved: Boolean, reason: String, answer: String?): Boolean {
        val item = pending[Key(conversationId, toolCallId)] ?: return false
        return item.complete(when {
            answer != null -> ToolApprovalState.Answered(answer)
            approved -> ToolApprovalState.Approved
            else -> ToolApprovalState.Denied(reason)
        })
    }

    fun cancel(conversationId: Uuid) {
        pending.entries.filter { it.key.conversationId == conversationId }.forEach {
            it.value.complete(ToolApprovalState.Denied("Sub-agent stopped"))
        }
    }
}
