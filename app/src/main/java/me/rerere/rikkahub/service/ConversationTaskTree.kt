package me.rerere.rikkahub.service

import java.util.concurrent.ConcurrentHashMap
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import me.rerere.ai.ui.ServerToolStatus
import me.rerere.ai.ui.ToolCallLocation
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.subagent.MAX_SUB_AGENT_DEPTH
import me.rerere.rikkahub.data.ai.subagent.SEND_SUBAGENT_TOOL_NAME
import me.rerere.rikkahub.data.ai.subagent.effectiveSubAgentStatus
import me.rerere.rikkahub.data.db.dao.TaskBranchRow
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.TodoItem
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.decodeConversationConfig

internal enum class TaskDetails { Loading, Ready, Unavailable }

internal data class TaskNode(
    val id: Uuid,
    val parentId: Uuid?,
    val assistantId: Uuid,
    val title: String,
    val task: String,
    val status: String,
    val todos: List<TodoItem>,
    val children: List<TaskNode> = emptyList(),
    val tools: List<UIMessagePart.Tool> = emptyList(),
    val details: TaskDetails = TaskDetails.Ready,
    val origin: ToolCallLocation? = null,
    val dispatchSlots: Map<ToolCallLocation, Int> = emptyMap(),
)

/** 只保留当前分支的工具，不让普通流式正文的每个 token 重排整棵树。 */
internal fun Conversation.taskNode(running: Boolean = false, inbox: InboxState? = null): TaskNode {
    // 记录消息原始位置到本节点工具列表的映射。供应商的调用 ID 可能在不同消息中重复。
    val dispatchSlots = mutableMapOf<ToolCallLocation, Int>()
    val tools = buildList<UIMessagePart.Tool> {
        for (node in messageNodes) {
            val message = node.messages.getOrNull(node.selectIndex) ?: continue
            message.parts.forEachIndexed { index, part ->
                when (part) {
                    is UIMessagePart.Tool -> {
                        if (part.toolName == SEND_SUBAGENT_TOOL_NAME) {
                            dispatchSlots[ToolCallLocation(message.id, index)] = size
                        }
                        add(part)
                    }
                    is UIMessagePart.ServerTool -> add(part.asTaskTool())
                    else -> Unit
                }
            }
        }
    }
    val status = effectiveSubAgentStatus(
        storedState = subAgentState,
        hasActiveJob = running,
        isAwaitingApproval = tools.any { it.isPending },
        hasQueuedMessages = inbox?.messages?.isNotEmpty() == true,
        inboxPaused = inbox?.paused == true,
        hasMessages = messageNodes.isNotEmpty(),
    )
    return TaskNode(
        id = id,
        parentId = parentConversationId,
        assistantId = assistantId,
        title = title,
        task = subAgentTask,
        status = status,
        todos = todos,
        tools = tools,
        origin = config?.subAgentOrigin,
        dispatchSlots = dispatchSlots,
    )
}

// 仅作只读展示。内置搜索等服务端调用也要出现在执行它的代理下面，不进入本地工具执行链。
private fun UIMessagePart.ServerTool.asTaskTool() = UIMessagePart.Tool(
    toolCallId = toolCallId,
    toolName = toolName,
    input = input?.toString().orEmpty(),
    // 本地工具有输出就视为已执行，服务端流式片段不能提前把状态改成已完成。
    output = output?.takeIf { isFinished }?.let { listOf(UIMessagePart.Text(it.toString())) }.orEmpty(),
    executionCompleted = isFinished,
    executionError = status == ServerToolStatus.FAILED,
)

internal fun assembleTaskTree(rootId: Uuid, nodes: List<TaskNode>): TaskNode? {
    val root = nodes.firstOrNull { it.id == rootId } ?: return null
    val children = nodes.groupBy { it.parentId }
    val visited = mutableSetOf<Uuid>()
    fun visit(node: TaskNode, depth: Int): TaskNode? {
        if (!visited.add(node.id)) return null
        if (depth >= MAX_SUB_AGENT_DEPTH) return node
        return node.copy(children = children[node.id].orEmpty().mapNotNull { visit(it, depth + 1) })
    }
    return visit(root, 0)
}

/** Room 负责归属和增删，已加载会话的任务、工具和审批状态直接跟随运行时。 */
internal fun ConversationSessionManager.observeTaskTree(
    rootId: Uuid,
    repository: ConversationRepository,
): Flow<TaskNode?> = flow<TaskNode?> {
    // 只在浏览期间复用未变化的冷分支；活跃会话卸载后再读一次最终落库的消息。
    val cache = ConcurrentHashMap<TaskBranchRow, TaskNode>()
    val readers = Semaphore(2)
    emitAll(repository.observeTaskBranches(rootId).distinctUntilChanged().flatMapLatest { rows ->
        cache.keys.retainAll(rows.toSet())
        val branches = rows.mapNotNull { row ->
            val summary = row.toTaskSummary() ?: return@mapNotNull null
            observeLiveTask(summary.id).transformLatest<TaskNode?, TaskNode> { live ->
                val cached = cache[row]
                when {
                    live != null -> {
                        cache.remove(row)
                        emit(live)
                    }
                    cached != null -> emit(cached)
                    else -> {
                        // 先显示所有分支，再限流读取消息；长会话不应挡住兄弟节点的跳转。
                        emit(summary)
                        val detail = readers.withPermit { repository.readTaskDetail(summary.id) }
                        if (detail != null) {
                            cache[row] = detail
                            emit(detail)
                        } else {
                            emit(summary.copy(details = TaskDetails.Unavailable))
                        }
                    }
                }
            }
        }
        combine(listOf(observeLiveTask(rootId)) + branches) { nodes ->
            assembleTaskTree(rootId, nodes.filterNotNull())
        }
    })
}.flowOn(Dispatchers.Default)

private fun ConversationSessionManager.observeLiveTask(id: Uuid): Flow<TaskNode?> =
    observeSession(id).flatMapLatest { session ->
        if (session == null) return@flatMapLatest flowOf(null)
        combine(session.state, session.generationJob, session.inbox.state) { conversation, job, inbox ->
            if (session.isInitialized) conversation.taskNode(job?.isActive == true, inbox) else null
        }
    }.distinctUntilChanged()

internal fun TaskBranchRow.toTaskSummary(): TaskNode? {
    val conversation = Conversation(
        id = Uuid.parseOrNull(id) ?: return null,
        assistantId = Uuid.parseOrNull(assistantId) ?: return null,
        parentConversationId = Uuid.parseOrNull(parentConversationId) ?: return null,
        title = title,
        subAgentTask = subAgentTask,
        subAgentState = subAgentState,
        config = decodeConversationConfig(config),
        messageNodes = emptyList(),
    )
    return conversation.taskNode().copy(details = TaskDetails.Loading)
}

private suspend fun ConversationRepository.readTaskDetail(id: Uuid): TaskNode? = try {
    getConversationById(id)?.taskNode()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    // 单个分支消息损坏时保留摘要，不打断其它分支的观察。
    null
}
