package me.rerere.rikkahub.data.model

import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.finishPendingTools
import me.rerere.ai.ui.finishReasoning
import kotlin.time.Clock
import kotlin.uuid.Uuid

/**
 * 删除一条消息：节点里没有别的分支时整个节点一起删掉，否则选中的分支向前收拢。
 * 消息不存在时返回 null。
 */
internal fun Conversation.deleteMessage(messageId: Uuid): Conversation? {
    val targetNodeIndex = messageNodes.indexOfFirst { node -> node.messages.any { it.id == messageId } }
    if (targetNodeIndex == -1) return null

    val updatedNodes = messageNodes.mapIndexedNotNull { index, node ->
        if (index != targetNodeIndex) return@mapIndexedNotNull node
        val nextMessages = node.messages.filterNot { it.id == messageId }
        if (nextMessages.isEmpty()) return@mapIndexedNotNull null
        node.copy(messages = nextMessages, selectIndex = node.selectIndex.coerceAtMost(nextMessages.lastIndex))
    }
    return copy(messageNodes = updatedNodes)
}

/** 用 [parts] 替换消息的内容，作为原节点的新分支；检查点原地改写。消息不存在时原样返回。 */
internal fun Conversation.editMessage(messageId: Uuid, parts: List<UIMessagePart>): Conversation {
    val node = getMessageNodeByMessageId(messageId) ?: return this
    val original = node.messages.first { it.id == messageId }
    val edited = if (original.isContextCheckpoint) {
        original.copy(parts = parts)
    } else {
        UIMessage(
            role = node.role,
            parts = parts,
            // 编辑的是原消息的内容，来源仍是生成它的模型
            modelId = original.modelId,
            modelSnapshot = original.modelSnapshot,
        )
    }
    return upsertMessage(node.id, edited)
}

/** 设置消息的翻译，[translation] 为 null 时清除；消息不存在时原样返回 */
internal fun Conversation.withTranslation(messageId: Uuid, translation: String?): Conversation {
    val node = getMessageNodeByMessageId(messageId) ?: return this
    return upsertMessage(node.id, node.messages.first { it.id == messageId }.copy(translation = translation))
}

/** 切换节点选中的分支，调用方负责校验节点和下标 */
internal fun Conversation.selectBranch(nodeId: Uuid, selectIndex: Int): Conversation = copy(
    messageNodes = messageNodes.map { node ->
        if (node.id == nodeId) node.copy(selectIndex = selectIndex) else node
    }
)

internal fun Conversation.withNodeFavorite(nodeId: Uuid, favorite: Boolean): Conversation = copy(
    messageNodes = messageNodes.map { node ->
        if (node.id == nodeId) node.copy(isFavorite = favorite) else node
    }
)

/**
 * 生成被停止时，最后一条消息里还没执行的工具补上取消的结果，否则这条消息之后没法继续发给模型。
 * 没有需要补的工具时返回 null。
 */
internal fun Conversation.cancelInterruptedTools(): Conversation? {
    val lastNode = messageNodes.lastOrNull() ?: return null
    val updatedMessage = lastNode.currentMessage.finishPendingTools(::cancelToolByUser)
    if (updatedMessage === lastNode.currentMessage) return null
    return upsertMessage(lastNode.id, updatedMessage)
}

/**
 * 进程被杀时没来得及收尾的思考段：数据层的约定是 `finishedAt == null` 恒等于「此刻正在写」，
 * 界面靠它决定要不要继续计时。真正的收尾时刻已经无从得知，取段自己的 createdAt（显示 0.0s），
 * 不拿当前时刻充数——那会把停机这段时间也算成思考耗时。没有需要收尾的段时返回 null。
 */
internal fun Conversation.closeInterruptedReasoning(): Conversation? {
    var closed = false
    val nodes = messageNodes.map { node ->
        var nodeClosed = false
        val messages = node.messages.map { message ->
            val dangling = message.parts.any { it is UIMessagePart.Reasoning && it.finishedAt == null }
            if (!dangling) {
                message
            } else {
                nodeClosed = true
                message.copy(parts = message.parts.map { part ->
                    if (part is UIMessagePart.Reasoning && part.finishedAt == null) {
                        part.copy(finishedAt = part.createdAt)
                    } else {
                        part
                    }
                })
            }
        }
        if (nodeClosed) {
            closed = true
            node.copy(messages = messages)
        } else {
            node
        }
    }
    return if (!closed) null else copy(messageNodes = nodes)
}

private fun cancelToolByUser(tool: UIMessagePart.Tool): UIMessagePart.Tool = tool.copy(
    output = listOf(
        UIMessagePart.Text(
            """{"status":"cancelled","error":"Generation cancelled by user before tool execution completed."}"""
        )
    ),
    // 执行到一半被停止的工具，耗时算到取消为止
    finishedAt = tool.finishedAt ?: tool.startedAt?.let { Clock.System.now() },
    executionCompleted = true,
)

/**
 * 把整条分支里所有还没执行的工具调用收尾，并封掉没收尾的 reasoning。
 *
 * 子代理被掐断时，`lastNode` 不一定是唯一带未执行工具的节点（比如队列刚把新用户消息排在后面、
 * 或切过分支）。只收尾最后一个节点，剩下的未执行 tool_use 发给 provider 会直接 400。
 */
internal fun Conversation.settleInterruptedTools(reason: String): Conversation {
    val now = Clock.System.now()
    var changed = false
    val nodes = messageNodes.map { node ->
    val message = node.messages.getOrNull(node.selectIndex) ?: return@map node
    val hasUnexecuted = message.parts.any { it is UIMessagePart.Tool && !it.isExecuted }
        val hasOpenReasoning = message.parts.any { it is UIMessagePart.Reasoning && it.finishedAt == null }
        if (!hasUnexecuted && !hasOpenReasoning) return@map node
        changed = true
        val updated = message.copy(
            parts = message.parts.map { part ->
                when {
                    part is UIMessagePart.Tool && !part.isExecuted -> part.copy(
                        output = listOf(
                            UIMessagePart.Text(
                                """{"status":"cancelled","error":${jsonEscape(reason)}}"""
                            )
                        ),
                        approvalState = me.rerere.ai.ui.ToolApprovalState.Auto,
                        finishedAt = part.finishedAt ?: part.startedAt ?: now,
                        executionCompleted = true,
                        executionError = true,
                    )

                    part is UIMessagePart.Reasoning && part.finishedAt == null ->
                        part.copy(finishedAt = part.createdAt)

                    else -> part
                }
            },
        ).finishReasoning()
        node.copy(messages = node.messages.map { if (it.id == message.id) updated else it })
    }
    return if (changed) copy(messageNodes = nodes) else this
}

private fun jsonEscape(text: String): String = buildString {
    append('"')
    text.forEach { ch ->
        when (ch) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (ch.code < 0x20) append("\\u%04x".format(ch.code)) else append(ch)
        }
    }
    append('"')
}

/**
 * 保留最后一条真实用户消息、删掉它之后的所有节点（重打这条用户消息）。
 * 返回 (新会话, 被截掉的归属清单是否包含在内)；没有可重打的用户消息时返回 null。
 */
internal fun Conversation.truncateAfterLastUserTurn(): Pair<Conversation, Boolean>? {
    val lastUserIndex = messageNodes.indexOfLast { node ->
        val msg = node.currentMessage
        msg.role == me.rerere.ai.core.MessageRole.USER && !msg.isContextCheckpoint
    }
    if (lastUserIndex < 0) return null
    val kept = messageNodes.take(lastUserIndex + 1)
    val keptIds = kept.mapTo(HashSet()) { it.id }
    val ownerRemoved = todosOwnerNodeId?.let { it !in keptIds } == true
    val next = copy(
        messageNodes = kept,
        todos = if (ownerRemoved) emptyList() else todos,
        todosOwnerNodeId = if (ownerRemoved) null else todosOwnerNodeId,
    )
    return next to ownerRemoved
}

/**
 * 去掉分支里没有正文、没有工具调用的空 assistant 消息（刚起生成就被取消时常留下）。
 * 空 assistant 夹在 user 之间会被多家 provider 直接拒绝。
 */
internal fun Conversation.withoutEmptyAssistantNodes(): Conversation {
    val kept = messageNodes.filter { node ->
        val message = node.messages.getOrNull(node.selectIndex) ?: return@filter false
        if (message.role != me.rerere.ai.core.MessageRole.ASSISTANT) return@filter true
        message.parts.any { part ->
            when (part) {
                is UIMessagePart.Text -> part.text.isNotBlank()
                is UIMessagePart.Tool -> true
                is UIMessagePart.Reasoning -> part.reasoning.isNotBlank()
                is UIMessagePart.Notice -> true
                else -> true
            }
        }
    }
    return if (kept.size == messageNodes.size) this else copy(messageNodes = kept)
}
