package me.rerere.rikkahub.data.model

import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.ToolCallLocation
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.updateToolAt

/**
 * Resolve an external approval ID to exactly one pending call in the selected branch, then update
 * its local message/part address only. Ambiguous legacy IDs and stale clicks must not approve a batch
 * or mutate completed tools and hidden branches that happen to share the same protocol ID.
 */
internal fun Conversation.withToolApproval(toolCallId: String, approvalState: ToolApprovalState): Conversation? {
    if (toolCallId.isBlank()) return null
    val candidates = currentMessages.flatMap { message ->
        message.parts.mapIndexedNotNull { index, part ->
            (part as? UIMessagePart.Tool)?.takeIf { it.isPending && it.toolCallId == toolCallId }
                ?.let { ToolCallLocation(message.id, index) }
        }
    }
    val target = candidates.singleOrNull() ?: return null
    val nodeIndex = messageNodes.indices.singleOrNull { messageNodes[it].currentMessage.id == target.messageId }
        ?: return null
    val node = messageNodes[nodeIndex]
    val message = node.currentMessage
    val updated = message.updateToolAt(target) { it.copy(approvalState = approvalState) } ?: return null
    val selected = node.selectIndex
    if (node.messages.getOrNull(selected)?.id != target.messageId) return null
    val nextNode = node.copy(messages = node.messages.toMutableList().also { it[selected] = updated })
    return copy(messageNodes = messageNodes.toMutableList().also { it[nodeIndex] = nextNode })
}
