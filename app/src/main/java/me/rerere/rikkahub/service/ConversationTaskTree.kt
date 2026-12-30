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
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.subagent.MAX_SUB_AGENT_DEPTH
import me.rerere.rikkahub.data.ai.subagent.effectiveSubAgentStatus
import me.rerere.rikkahub.data.db.dao.TaskBranchRow
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.TodoItem
import me.rerere.rikkahub.data.repository.ConversationRepository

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
)

/** 只保留当前分支的工具，不让普通流式正文的每个 token 重排整棵树。 */
internal fun Conversation.taskNode(running: Boolean = false, inbox: InboxState? = null): TaskNode {
    val tools = messageNodes.flatMap { it.messages.getOrNull(it.selectIndex)?.getTools().orEmpty() }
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
    )
}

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

private fun TaskBranchRow.toTaskSummary(): TaskNode? {
    val conversation = Conversation(
        id = Uuid.parseOrNull(id) ?: return null,
        assistantId = Uuid.parseOrNull(assistantId) ?: return null,
        parentConversationId = Uuid.parseOrNull(parentConversationId) ?: return null,
        title = title,
        subAgentTask = subAgentTask,
        subAgentState = subAgentState,
        messageNodes = emptyList(),
    )
    return conversation.taskNode()
}

private suspend fun ConversationRepository.readTaskDetail(id: Uuid): TaskNode? = try {
    getConversationById(id)?.taskNode()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    // 单个分支消息损坏时保留摘要，不打断其它分支的观察。
    null
}
