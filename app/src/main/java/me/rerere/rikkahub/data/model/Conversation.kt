package me.rerere.rikkahub.data.model

import android.net.Uri
import androidx.core.net.toUri
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.ModelSnapshot
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.util.InstantSerializer
import me.rerere.rikkahub.data.datastore.DEFAULT_ASSISTANT_ID
import me.rerere.rikkahub.data.datastore.Settings
import java.time.Instant
import kotlin.uuid.Uuid

@Serializable
data class Conversation(
    val id: Uuid = Uuid.random(),
    val assistantId: Uuid,
    val title: String = "",
    val messageNodes: List<MessageNode>,
    val chatSuggestions: List<String> = emptyList(),
    val isPinned: Boolean = false,
    // 归档只改变展示分组和写入权限，不改变 folderId 及其工作区绑定。
    val isArchived: Boolean = false,
    @Serializable(with = InstantSerializer::class)
    val createAt: Instant = Instant.now(),
    @Serializable(with = InstantSerializer::class)
    val updateAt: Instant = Instant.now(),
    val customSystemPrompt: String? = null,
    val modeInjectionIds: Set<Uuid> = emptySet(),
    val lorebookIds: Set<Uuid> = emptySet(),
    // 会话开始后固定的配置，null 表示尚未开始、跟随助手
    val config: ConversationConfig? = null,
    // Absolute path inside the workspace rootfs
    val workspaceCwd: String? = null,
    // 每个绑定工作区各自的默认 CWD，key 是工作区 id；旧字段保留兼容旧备份。
    val workspaceCwds: Map<String, String> = emptyMap(),
    // 会话在每个工作区绑定的目录：key 是工作区 id，值是环境内规范化绝对路径集合（见 WorkspaceFolderBinding）。
    // 绑定目录写进提示词但不收窄工具权限；默认 CWD 仍在 workspaceCwds 中。
    val workspaceFolderBindings: Map<String, Set<String>> = emptyMap(),
    // 所属文件夹（助手内分组），null 表示未归入任何文件夹
    val folderId: Uuid? = null,
    // 子代理会话记录派生它的父会话；历史会话也借此保留工作区继承关系
    val parentConversationId: Uuid? = null,
    // 子代理最近一次收到的任务摘要（列 sub_agent_task，无需迁移）
    val subAgentTask: String = "",
    // 子代理最近一次运行状态（列 sub_agent_state，无需迁移）
    val subAgentState: String = "",
    // 会话级任务清单，由 todo_write 工具维护
    val todos: List<TodoItem> = emptyList(),
    // 写下这份清单的消息节点：删掉或重新生成这条消息时清单一起清空
    val todosOwnerNodeId: Uuid? = null,
    @Transient
    val newConversation: Boolean = false,
    // 列表查询带出的最后一条消息摘要，只读；保存时会按 messageNodes 重新计算，不读这个字段
    @Transient
    val preview: String = "",
) {
    val files: List<Uri>
        get() = messageNodes
            .flatMap { node -> node.messages.flatMap { it.parts } }
            .localFileUrls()
            .map { it.toUri() }

    /**
     *  当前选中的 message
     */
    val currentMessages
        get(): List<UIMessage> {
            return messageNodes.map { node -> node.messages[node.selectIndex] }
        }

    fun getMessageNodeByMessageId(messageId: Uuid): MessageNode? {
        return messageNodes.firstOrNull { node -> node.messages.any { it.id == messageId } }
    }

    fun updateCurrentMessages(messages: List<UIMessage>): Conversation {
        val newNodes = this.messageNodes.toMutableList()

        messages.forEachIndexed { index, message ->
            val node = newNodes
                .getOrElse(index) { message.toMessageNode() }

            val newMessages = node.messages.toMutableList()
            var newMessageIndex = node.selectIndex
            if (newMessages.any { it.id == message.id }) {
                newMessages[newMessages.indexOfFirst { it.id == message.id }] = message
            } else {
                newMessages.add(message)
                newMessageIndex = newMessages.lastIndex
            }

            val newNode = node.copy(
                messages = newMessages,
                selectIndex = newMessageIndex
            )

            // 更新newNodes
            if (index > newNodes.lastIndex) {
                newNodes.add(newNode)
            } else {
                newNodes[index] = newNode
            }
        }

        return this.copy(
            messageNodes = newNodes
        )
    }

    /**
     * 写入一条消息：[nodeId] 节点里已有同 id 的消息就原地替换（不改变选中的分支），否则作为新分支加入并选中；
     * 节点不存在时追加到末尾。按节点 id 而不是下标定位，生成期间别的节点被增删、分支被切换，回复也不会写错位置。
     */
    fun upsertMessage(nodeId: Uuid, message: UIMessage): Conversation {
        // 生成中的回复几乎总在最后一个节点
        val index = messageNodes.indexOfLast { it.id == nodeId }
        if (index == -1) {
            return copy(messageNodes = messageNodes + MessageNode(id = nodeId, messages = listOf(message)))
        }
        val node = messageNodes[index]
        val existing = node.messages.indexOfFirst { it.id == message.id }
        val updated = if (existing == -1) {
            node.copy(messages = node.messages + message, selectIndex = node.messages.size)
        } else {
            node.copy(messages = node.messages.toMutableList().also { it[existing] = message })
        }
        return copy(messageNodes = messageNodes.toMutableList().also { it[index] = updated })
    }

    companion object {
        fun ofId(
            id: Uuid,
            assistantId: Uuid = DEFAULT_ASSISTANT_ID,
            messages: List<MessageNode> = emptyList(),
            newConversation: Boolean = false
        ) = Conversation(
            id = id,
            assistantId = assistantId,
            messageNodes = messages,
            newConversation = newConversation,
        )
    }
}

@Serializable
data class MessageNode(
    val id: Uuid = Uuid.random(),
    val messages: List<UIMessage>,
    val selectIndex: Int = 0,
    @Transient
    val isFavorite: Boolean = false,
) {
    val currentMessage get() = if (messages.isEmpty() || selectIndex !in messages.indices) {
        throw IllegalStateException(
            "MessageNode has no valid current message: messages.size=${messages.size}, selectIndex=$selectIndex"
        )
    } else {
        messages[selectIndex]
    }

    val role get() = messages.firstOrNull()?.role ?: MessageRole.USER

    companion object {
        fun of(message: UIMessage) = MessageNode(
            messages = listOf(message),
            selectIndex = 0
        )
    }
}

/**
 * 门限使用的最近一次请求 Input token 数（含缓存输入、不含 Output），取不到时返回 null。
 * 之后又插入了压缩检查点的话，记录的占用已经过时，同样返回 null。
 */
fun Conversation.lastContextTokens(): Int? =
    lastContextUsage()?.promptTokens

/**
 * 上下文进度使用的最近一次请求用量，保留输入与输出各自的 token 数。
 * 与 MAX 门限使用同一套检查点规则，不使用多步累计值或压缩前的用量。
 */
fun Conversation.lastContextUsage(): TokenUsage? =
    lastContextRequestIndex()?.let { messageNodes[it].currentMessage.lastRequestUsage() }

/** 看板还需要这次请求的位置，以排除随后发出、尚无用量的消息。 */
internal fun Conversation.lastContextRequestIndex(): Int? {
    // 流式输出时每来一个 token 都会调用这里, 所以不构造 currentMessages 那份完整副本
    fun MessageNode.selected(): UIMessage = messages[selectIndex]
    // 压缩时检查点插在保留的尾部消息之前，尾部那些旧回复的 usage 算的是压缩前的上下文，
    // 不能拿来判断当前占用，否则压缩完会立刻再次触发一次压缩。只有检查点生成之后还在更新的
    // 回复（续写会刷新 finishedAt）才作数。
    val checkpoint = messageNodes.asReversed()
        .firstOrNull { it.selected().isContextCheckpoint }
        ?.selected()
    // 新回复没带 usage 时沿用上一条有 usage 的回复；遇到压缩检查点说明上下文已变化，不能继续往前找
    for (index in messageNodes.indices.reversed()) {
        val message = messageNodes[index].selected()
        if (message.isContextCheckpoint) return null
        if (message.role == MessageRole.ASSISTANT && message.lastRequestUsage() != null) {
            if (checkpoint == null) return index
            val updatedAt = message.finishedAt ?: message.createdAt
            return if (updatedAt > checkpoint.createdAt) index else null
        }
    }
    return null
}

/**
 * 同一套口径，作用在已经组装好的消息列表上。
 *
 * 模型循环手里那条回复比会话里的新：MessageUpdated 要经过 flowOn 的缓冲才写回会话，
 * prepareStep 跑在产出侧，这时会话里还没有刚执行完的工具输出。判断门限必须用它，
 * 否则压力最大的那一步恰好看不到增长。
 */
internal fun List<UIMessage>.lastContextTokens(): Int? =
    measuredUsageIndex()?.let { this[it].contextTokens() }

/**
 * 最近一次请求的 usage 记在哪条消息上，取不到时返回 null。
 *
 * 检查点之前的 usage 不算数：那份占用算的是压缩前的上下文。检查点之后的消息还要比时间，
 * 压缩后尾部那条回复会继续续写，续写刷新了 finishedAt 的那一份才是压缩之后的占用。
 *
 * 自动压缩的门限判据直接用它，检查点之前的那份占用不算数。
 */
internal fun List<UIMessage>.measuredUsageIndex(): Int? {
    val checkpointIndex = indexOfLast { it.isContextCheckpoint }
    val checkpoint = getOrNull(checkpointIndex)
    return (lastIndex downTo checkpointIndex + 1).firstOrNull { index ->
        val message = this[index]
        if (message.role != MessageRole.ASSISTANT || message.contextTokens() == null) {
            return@firstOrNull false
        }
        if (checkpoint == null) return@firstOrNull true
        (message.finishedAt ?: message.createdAt) > checkpoint.createdAt
    }
}

/**
 * 在 [afterNodeId] 节点之后插入压缩检查点；该节点已不存在时返回 null。
 *
 * 检查点替代它之前的全部历史，却只改发给模型的内容：原文一条不删，聊天页仍能看到完整内容。
 * 旧版本的检查点还可能带 `contextStartMessageId` / `contextStartPartIndex`（切在一条消息中间），
 * 请求侧由 `limitContext` 兼容，新写入的检查点一律落在消息边界上。
 */
internal fun Conversation.insertContextCheckpoint(
    afterNodeId: Uuid,
    summary: String,
): Conversation? {
    // 旧检查点已经被新摘要吸收——它的文本就在这次压缩的输入里——留着只会在聊天页堆出一串
    // 摘要块，导出和 WebDto 也跟着带上全部旧摘要。请求侧本来只用最后一个，删掉不改变行为。
    // 锚点本身是检查点时留着：正常调用不会这样传，但滤掉它只会让插入无声失败
    val nodes = messageNodes
        .filterNot { node ->
            node.id != afterNodeId &&
                node.messages.getOrNull(node.selectIndex)?.isContextCheckpoint == true
        }
        .toMutableList()
    val index = nodes.indexOfFirst { it.id == afterNodeId }
    if (index == -1) return null
    val checkpoint = UIMessage.user(summary).copy(isContextCheckpoint = true).toMessageNode()
    nodes.add(index + 1, checkpoint)
    return copy(messageNodes = nodes)
}

/** 有工具调用在等待用户审批：这一轮还没结束，排队的消息要等审批完成后再发 */
internal val Conversation.isAwaitingToolApproval: Boolean
    get() = currentMessages.any { message -> message.getTools().any { it.isPending } }

/** 等待用户审批的工具调用，和 [isAwaitingToolApproval] 的判断一致 */
internal val Conversation.pendingToolCalls: List<UIMessagePart.Tool>
    get() = currentMessages.flatMap { message -> message.getTools().filter { it.isPending } }

/**
 * 去掉还有未执行、又没法继续执行的工具调用的消息（比如还在等待审批），这样的消息发给模型会被拒绝。
 * 已经批准、拒绝或回答过的工具调用之后会继续执行，保留。只处理下标小于 [untilNode] 的节点。
 */
internal fun Conversation.withoutUnresumableToolCalls(untilNode: Int = messageNodes.size): Conversation {
    val nodes = messageNodes.mapIndexedNotNull { index, node ->
        if (index >= untilNode) return@mapIndexedNotNull node
        val unexecuted = node.currentMessage.getTools().filter { !it.isExecuted }
        if (unexecuted.isEmpty() || unexecuted.any { it.canResumeExecution }) return@mapIndexedNotNull node
        val messages = node.messages.filter { it.id != node.currentMessage.id }
        if (messages.isEmpty()) return@mapIndexedNotNull null
        node.copy(messages = messages, selectIndex = (node.selectIndex - 1).coerceIn(messages.indices))
    }
    return if (nodes == messageNodes) this else copy(messageNodes = nodes)
}

/**
 * 自动审批关闭后，把接下来要继续的回复里还没执行的自动放行调用改回等待用户审批。
 *
 * 同一批里有别的调用在等审批时，已经放行的调用也留着没执行，这期间开关可能被关掉。
 * 要继续的回复是末尾的节点；[regenerateNodeId] 不为空时是它前面的那个。
 */
internal fun Conversation.revokeAutoApprovals(regenerateNodeId: Uuid? = null): Conversation {
    val untilNode = regenerateNodeId?.let { id -> messageNodes.indexOfFirst { it.id == id } }?.takeIf { it != -1 }
    val node = messageNodes.getOrNull((untilNode ?: messageNodes.size) - 1) ?: return this
    val message = node.currentMessage
    val parts = message.parts.map { part ->
        val state = (part as? UIMessagePart.Tool)?.takeIf { !it.isExecuted }?.approvalState
        if (state is ToolApprovalState.AutoApproved) {
            part.copy(approvalState = ToolApprovalState.Pending(state.reason))
        } else {
            part
        }
    }
    return if (parts == message.parts) this else upsertMessage(node.id, message.copy(parts = parts))
}

fun UIMessage.toMessageNode(): MessageNode {
    return MessageNode(
        messages = listOf(this),
        selectIndex = 0
    )
}

/**
 * 给还没有模型快照的消息补上快照，没有可补的消息时原样返回。
 *
 * 在保存会话时调用：新生成的消息由此带上快照，引入快照之前的旧消息也在会话下次保存时补齐。
 * 模型已经被删除的旧消息无从补起，保持原样。
 */
fun Conversation.fillModelSnapshots(settings: Settings): Conversation {
    val models = settings.providers.flatMap { it.models }.associateBy { it.id }
    val nodes = messageNodes.map { node ->
        val messages = node.messages.map { it.fillModelSnapshot(models) }
        if (messages == node.messages) node else node.copy(messages = messages)
    }
    return if (nodes == messageNodes) this else copy(messageNodes = nodes)
}

private fun UIMessage.fillModelSnapshot(models: Map<Uuid, Model>): UIMessage {
    if (modelSnapshot != null) return this
    val model = modelId?.let(models::get) ?: return this
    return copy(modelSnapshot = ModelSnapshot(modelId = model.modelId, displayName = model.displayName))
}

/** 本地附件引用，包含工具结果中的嵌套附件。 */
internal fun List<UIMessagePart>.localFileUrls(): Set<String> = buildSet {
    this@localFileUrls.forEach { part ->
        val url = when (part) {
            is UIMessagePart.Image -> part.url
            is UIMessagePart.Document -> part.url
            is UIMessagePart.Video -> part.url
            is UIMessagePart.Audio -> part.url
            is UIMessagePart.Tool -> {
                addAll(part.output.localFileUrls())
                null
            }

            else -> null
        }
        if (url?.startsWith("file://") == true) add(url)
    }
}

/** 替换本地附件的地址，覆盖范围与 [localFileUrls] 一致，包含工具结果中的嵌套附件。 */
internal fun UIMessagePart.mapLocalFileUrls(transform: (String) -> String): UIMessagePart {
    fun String.mapped() = if (startsWith("file://")) transform(this) else this
    return when (this) {
        is UIMessagePart.Image -> copy(url = url.mapped())
        is UIMessagePart.Document -> copy(url = url.mapped())
        is UIMessagePart.Video -> copy(url = url.mapped())
        is UIMessagePart.Audio -> copy(url = url.mapped())
        is UIMessagePart.Tool -> copy(output = output.map { it.mapLocalFileUrls(transform) })
        else -> this
    }
}

private const val PREVIEW_MAX_LENGTH = 100

// 摘要里不需要的 Markdown 标记：代码围栏、行内代码、粗体/删除线、标题和引用的前缀、链接和图片
private val PreviewMarkdownNoise =
    Regex("""```[\w-]*|`|\*\*|__|~~|^\s{0,3}#{1,6}\s+|^\s{0,3}>\s?|!?\[([^\]]*)]\([^)]*\)""", RegexOption.MULTILINE)
private val PreviewWhitespace = Regex("""\s+""")

/**
 * 会话列表显示的最后一条消息摘要：从最新的消息往前，取第一条有文字的用户或助手消息，
 * 去掉常见的 Markdown 标记并压成一行。还在思考、只有工具调用或图片的消息会被跳过。
 */
fun conversationPreview(messagesNewestFirst: Sequence<UIMessage>): String = messagesNewestFirst
    .filter { (it.role == MessageRole.USER || it.role == MessageRole.ASSISTANT) && !it.isContextCheckpoint }
    .map { it.toText().toPreviewLine() }
    .firstOrNull { it.isNotEmpty() }
    .orEmpty()

/** 按当前选中的分支算出的最后一条消息摘要 */
fun Conversation.computePreview(): String = conversationPreview(
    messageNodes.asReversed().asSequence().mapNotNull { it.messages.getOrNull(it.selectIndex) }
)

private fun String.toPreviewLine(): String = take(PREVIEW_MAX_LENGTH * 20)
    .replace(PreviewMarkdownNoise) { it.groupValues[1] }
    .replace(PreviewWhitespace, " ")
    .trim()
    .take(PREVIEW_MAX_LENGTH)
