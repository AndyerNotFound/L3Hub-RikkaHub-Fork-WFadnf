package me.rerere.rikkahub.data.ai.subagent

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.bindConfig
import me.rerere.rikkahub.data.model.getAssistantOf
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.service.ChatService
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

private const val TAG = "SubAgentRunner"
private const val MAX_TREE_WALK_DEPTH = 32

/**
 * 子代理沿用普通会话与 ChatService 生命周期。所有后代共用根会话的并行池，队列按创建时间补位。
 */
class SubAgentRunner(
    private val settingsStore: SettingsStore,
    private val conversationRepository: ConversationRepository,
    private val chatServiceProvider: () -> ChatService,
    private val subAgentWaits: SubAgentWaits,
) {
    private val dispatchMutex = Mutex()
    private val waitingTargets = mutableMapOf<Uuid, Uuid>()

    private data class DispatchAdmission(
        val child: Conversation,
        val runningCount: Int,
    )

    suspend fun dispatch(
        parentConversationId: Uuid,
        target: String,
        task: String,
        wait: Boolean = false,
        timeoutSeconds: Int = DEFAULT_SUB_AGENT_WAIT_SECONDS,
    ): String {
        val settings = settingsStore.awaitLoaded()
        val parent = conversationRepository.getConversationById(parentConversationId)
            ?: return "The parent conversation no longer exists, so the task cannot be dispatched."
        val dispatcher = settings.getAssistantOf(parent)
        val named = settings.assistants.firstOrNull { it.isSubAgent && it.matchesSubAgentName(target) }
            ?: return "No sub-agent named \"$target\". Use one of the names in the available sub-agent list."
        if (named.id == dispatcher.id) {
            return "A sub-agent cannot dispatch a task to itself. Pick another sub-agent."
        }

        val candidates = dispatchableSubAgents(dispatcher, settings.assistants)
        val candidate = candidates.firstOrNull { it.matchesSubAgentName(target) }
            ?: return "Sub-agent \"${subAgentLabel(named)}\" is not in the allowed sub-agent list of \"${subAgentLabel(dispatcher)}\". Available: ${candidates.joinToString { subAgentLabel(it) }}"

        val maxDepth = settings.subAgentMaxDepth.coerceIn(1, 8)
        if (!subAgentCanDispatchAtDepth(depthOf(parentConversationId), maxDepth)) {
            return "Sub-agent nesting is limited to $maxDepth level(s) below the main conversation. This conversation is already at the deepest level, so finish the task here."
        }

        val chatService = chatServiceProvider()
        chatService.awaitSubAgentRecovery()
        val childId = Uuid.random()
        val waiter = if (wait) subAgentWaits.register(childId) else null
        val hasWaiter = waiter != null
        var yieldedParent = false
        var admittedState: String? = null
        var childStarted = false

        try {
            val capabilitySnapshot = delegatedCapabilities(
                parent.config?.bridgeDelegation?.capabilitySnapshot ?: dispatcher,
                candidate,
            )
            val delegation = SubAgentDelegation(
                rootId = parent.config?.bridgeDelegation?.rootId ?: parent.id,
                uid = "",
                parentUid = parent.id.toString(),
                allowedTools = emptySet(),
                capabilitySnapshot = capabilitySnapshot,
                allowBuiltInSearch = true,
            )
            val draft = Conversation(
                id = childId,
                assistantId = candidate.id,
                title = task.trim().lineSequence().firstOrNull()?.take(40)?.ifBlank { "Sub-agent task" }
                    ?: "Sub-agent task",
                messageNodes = emptyList(),
                parentConversationId = parent.id,
                subAgentTask = task,
                subAgentState = SUB_AGENT_STATE_RUNNING,
            ).bindConfig(settings).let { conversation ->
                conversation.copy(config = conversation.config?.copy(bridgeDelegation = delegation))
            }
            val maxParallel = settings.subAgentMaxParallel.coerceIn(1, 8)
            val admission = dispatchMutex.withLock {
                val rootId = rootConversationId(parent.id)
                    ?: throw IllegalStateException("The parent conversation no longer exists.")
                val descendants = descendantsOf(rootId)
                val occupancy = activeOccupancy(descendants)
                val running = descendants.count { it.subAgentState == SUB_AGENT_STATE_RUNNING }
                val hasQueuedTasks = descendants.any { it.subAgentState == SUB_AGENT_STATE_QUEUED }
                val state = subAgentDispatchState(occupancy, maxParallel, hasQueuedTasks)
                admittedState = state
                val child = draft.copy(subAgentState = state)
                conversationRepository.insertConversation(child)
                DispatchAdmission(child, running)
            }
            val child = admission.child
            if (waiter != null) {
                yieldedParent = yieldParentSlot(chatService, parent.id)
                registerWaitingTarget(parent.id, child.id)
            }

            if (child.subAgentState == SUB_AGENT_STATE_RUNNING) {
                if (!startChild(chatService, child)) {
                    markFailed(chatService, child.id)
                    val failure = startFailure(child.id, "the conversation refused the message")
                    waiter?.let { subAgentWaits.complete(child.id, failure) }
                    pumpQueue(parent.id)
                    return "Sub-agent \"${subAgentLabel(candidate)}\" could not start: the conversation refused the message."
                }
                childStarted = true
            }
            runCatching { pumpQueue(parent.id) }
                .onFailure { Log.w(TAG, "pump queued sub-agent tasks failed", it) }

            if (waiter == null) {
                val latestState = chatService.getConversation(child.id)?.subAgentState
                return if (latestState == SUB_AGENT_STATE_QUEUED) {
                    "Sub-agent \"${subAgentLabel(candidate)}\" is queued behind ${admission.runningCount} running task(s). It will start automatically when a slot is free. Conversation ID: ${child.id}."
                } else {
                    "Sub-agent \"${subAgentLabel(candidate)}\" is running in the shared task-tree pool. Its result will be delivered when it completes. Conversation ID: ${child.id}."
                }
            }

            val timeout = waitTimeout(timeoutSeconds)
            val received = awaitWaiter(waiter, timeout)
            if (received != null) return received
            val status = chatService.getConversation(child.id)?.subAgentState
                .let { if (it == SUB_AGENT_STATE_QUEUED) "queued" else "running" }
            return "Sub-agent \"${subAgentLabel(candidate)}\" is still $status after ${timeout.inWholeSeconds} seconds. Its result will be delivered when it completes; do not wait for it again."
        } catch (e: CancellationException) {
            if (admittedState == SUB_AGENT_STATE_RUNNING && !childStarted) {
                withContext(NonCancellable) {
                    markFailed(chatService, childId)
                    pumpQueue(parent.id)
                }
            }
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "dispatch sub agent failed", e)
            if (admittedState == SUB_AGENT_STATE_RUNNING && !childStarted) {
                markFailed(chatService, childId)
                val failure = startFailure(childId, e.message ?: e::class.simpleName.orEmpty())
                waiter?.let { subAgentWaits.complete(childId, failure) }
                pumpQueue(parent.id)
            }
            return "Sub-agent \"${subAgentLabel(candidate)}\" failed to start: ${e.message ?: e::class.simpleName}"
        } finally {
            waiter?.let { subAgentWaits.unregister(childId, it) }
            if (hasWaiter) removeWaitingTarget(parent.id, childId)
            if (yieldedParent) {
                withContext(NonCancellable) {
                    restoreParentSlot(chatService, parent.id)
                    pumpQueue(parent.id)
                }
            }
        }
    }

    suspend fun awaitResult(
        parentConversationId: Uuid,
        childConversationId: Uuid,
        timeoutSeconds: Int = DEFAULT_SUB_AGENT_WAIT_SECONDS,
    ): String {
        val chatService = chatServiceProvider()
        chatService.awaitSubAgentRecovery()
        val child = chatService.getConversation(childConversationId)
            ?: return "Sub-agent conversation $childConversationId no longer exists, so there is nothing to wait for."
        if (child.parentConversationId != parentConversationId) {
            return "Conversation $childConversationId is not a sub-agent of this conversation, so it cannot be awaited here."
        }
        val name = subAgentLabel(settingsStore.awaitLoaded().getAssistantOf(child))

        if (child.subAgentState == SUB_AGENT_STATE_FAILED) {
            return terminalWaitMessage(name, child, childConversationId)
        }
        if (!child.subAgentState.isSubAgentInProgress()) {
            val pending = chatService.takePendingSubAgentResult(parentConversationId, childConversationId)
            if (pending != null) return pending
            return terminalWaitMessage(name, child, childConversationId)
        }

        val waiter = subAgentWaits.register(childConversationId)
            ?: return "Sub-agent \"$name\" is already being awaited by another call; that call will receive the next result."
        val yieldedParent = yieldParentSlot(chatService, parentConversationId)
        registerWaitingTarget(parentConversationId, childConversationId)
        try {
            val latest = chatService.getConversation(childConversationId)
                ?: return "Sub-agent conversation $childConversationId no longer exists, so there is nothing to wait for."
            if (!latest.subAgentState.isSubAgentInProgress() && !waiter.isCompleted) {
                val pending = chatService.takePendingSubAgentResult(parentConversationId, childConversationId)
                if (pending != null) return pending
                return terminalWaitMessage(name, latest, childConversationId)
            }

            pumpQueue(parentConversationId)
            val timeout = waitTimeout(timeoutSeconds)
            val received = awaitWaiter(waiter, timeout)
            if (received != null) return received
            val status = chatService.getConversation(childConversationId)?.subAgentState
                .let { if (it == SUB_AGENT_STATE_QUEUED) "queued" else "running" }
            return "Sub-agent \"$name\" is still $status after ${timeout.inWholeSeconds} seconds. Its result will be delivered when it completes; do not wait for it again."
        } finally {
            subAgentWaits.unregister(childConversationId, waiter)
            removeWaitingTarget(parentConversationId, childConversationId)
            if (yieldedParent) {
                withContext(NonCancellable) {
                    restoreParentSlot(chatService, parentConversationId)
                    pumpQueue(parentConversationId)
                }
            }
        }
    }

    private fun terminalWaitMessage(name: String, child: Conversation, childConversationId: Uuid): String {
        if (child.subAgentState == SUB_AGENT_STATE_FAILED) {
            return "Sub-agent \"$name\" (conversation $childConversationId) ended without a result. Do not wait for it again."
        }
        val round = child.currentMessages.count { it.role == MessageRole.USER && !it.isContextCheckpoint }
        return "Sub-agent \"$name\" (conversation $childConversationId) already finished round $round and has no undelivered result left. Do not wait for it again."
    }

    private suspend fun awaitWaiter(waiter: CompletableDeferred<String>, timeout: Duration): String? {
        val received = withTimeoutOrNull(timeout) { waiter.await() }
        return received ?: if (waiter.isCompleted && !waiter.isCancelled) waiter.await() else null
    }

    private suspend fun yieldParentSlot(chatService: ChatService, parentConversationId: Uuid): Boolean {
        val parent = chatService.getConversation(parentConversationId) ?: return false
        if (parent.parentConversationId == null || parent.subAgentState != SUB_AGENT_STATE_RUNNING) return false
        chatService.updateSubAgentState(parentConversationId, SUB_AGENT_STATE_WAITING)
        return true
    }

    private suspend fun restoreParentSlot(chatService: ChatService, parentConversationId: Uuid) {
        val parent = chatService.getConversation(parentConversationId) ?: return
        if (parent.subAgentState == SUB_AGENT_STATE_WAITING) {
            chatService.updateSubAgentState(parentConversationId, SUB_AGENT_STATE_RUNNING)
        }
    }

    private fun registerWaitingTarget(parentConversationId: Uuid, childConversationId: Uuid) {
        synchronized(waitingTargets) { waitingTargets[parentConversationId] = childConversationId }
    }

    private fun removeWaitingTarget(parentConversationId: Uuid, childConversationId: Uuid) {
        synchronized(waitingTargets) {
            if (waitingTargets[parentConversationId] == childConversationId) waitingTargets.remove(parentConversationId)
        }
    }

    /** 子任务结束、删除或等待者释放执行槽后调用，按创建顺序启动有空位的任务。 */
    suspend fun pumpQueue(conversationId: Uuid) {
        val chatService = chatServiceProvider()
        chatService.awaitSubAgentRecovery()
        while (true) {
            val scheduled = dispatchMutex.withLock {
                val rootId = rootConversationId(conversationId) ?: return
                val settings = settingsStore.awaitLoaded()
                val maxParallel = settings.subAgentMaxParallel.coerceIn(1, 8)
                val descendants = descendantsOf(rootId)
                val waitingParents = descendants.filter { it.subAgentState == SUB_AGENT_STATE_WAITING }
                    .mapTo(mutableSetOf()) { it.id }
                val running = descendants.count { it.subAgentState == SUB_AGENT_STATE_RUNNING }
                val targets = synchronized(waitingTargets) {
                    waitingTargets.filterKeys { it == rootId || it in waitingParents }
                }
                val pairedRunning = targets.count { (parentId, targetId) ->
                    parentId in waitingParents && descendants.any {
                        it.id == targetId && it.subAgentState == SUB_AGENT_STATE_RUNNING
                    }
                }
                val occupancy = (running + waitingParents.size - pairedRunning).coerceAtLeast(0)
                val normalSlots = (maxParallel - occupancy).coerceAtLeast(0)
                val queued = descendants.filter { it.subAgentState == SUB_AGENT_STATE_QUEUED }
                    .sortedBy { it.createAt }
                val preferredIds = targets.values.toSet()
                val preferredQueued = queued.filter { it.id in preferredIds }
                val reservedPreferred = preferredQueued.filter { child ->
                    targets.any { (parentId, targetId) ->
                        targetId == child.id && parentId in waitingParents
                    }
                }
                val rootPreferred = preferredQueued.filterNot { it in reservedPreferred }.take(normalSlots)
                val regularSlots = (normalSlots - rootPreferred.size).coerceAtLeast(0)
                val regularQueued = queued.filterNot { it.id in preferredIds }.take(regularSlots)
                val selected = reservedPreferred + rootPreferred + regularQueued
                selected.mapNotNull { child ->
                    if (conversationRepository.updateSubAgentStateIfCurrent(
                            child.id,
                            SUB_AGENT_STATE_QUEUED,
                            SUB_AGENT_STATE_RUNNING,
                        )
                    ) child else null
                }
            }
            if (scheduled.isEmpty()) return

            var retry = false
            for ((index, child) in scheduled.withIndex()) {
                try {
                    if (!startChild(chatService, child)) {
                        markFailed(chatService, child.id)
                        subAgentWaits.complete(child.id, startFailure(child.id, "the conversation refused the message"))
                        retry = true
                    }
                } catch (e: CancellationException) {
                    withContext(NonCancellable) {
                        scheduled.drop(index).forEach { pending ->
                            markFailed(chatService, pending.id)
                            subAgentWaits.complete(pending.id, startFailure(pending.id, "the app stopped while it was queued"))
                        }
                    }
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "start queued sub agent failed: ${child.id}", e)
                    markFailed(chatService, child.id)
                    subAgentWaits.complete(child.id, startFailure(child.id, e.message ?: e::class.simpleName.orEmpty()))
                    retry = true
                }
            }
            if (!retry) return
        }
    }

    suspend fun listTree(parentConversationId: Uuid): String {
        val settings = settingsStore.awaitLoaded()
        val maxParallel = settings.subAgentMaxParallel.coerceIn(1, 8)
        val maxDepth = settings.subAgentMaxDepth.coerceIn(1, 8)
        val remainingDepth = (maxDepth - depthOf(parentConversationId)).coerceAtLeast(0)
        val names = settings.assistants.associate { it.id to subAgentLabel(it) }
        val rootId = rootConversationId(parentConversationId) ?: parentConversationId
        val descendants = descendantsOf(rootId)
        val running = descendants.count { it.subAgentState == SUB_AGENT_STATE_RUNNING }
        val waiting = descendants.count { it.subAgentState == SUB_AGENT_STATE_WAITING }
        val queued = descendants.count { it.subAgentState == SUB_AGENT_STATE_QUEUED }
        val lines = mutableListOf<String>()

        suspend fun walk(id: Uuid, depth: Int) {
            if (depth > remainingDepth) return
            conversationRepository.getChildConversationSummaries(id).forEach { child ->
                val name = names[child.assistantId] ?: child.id.toString()
                val state = child.subAgentState ?: "inactive"
                val task = child.subAgentTask?.trim()?.take(60).orEmpty()
                val indent = "  ".repeat(depth)
                lines += if (task.isEmpty()) {
                    "$indent- $name ($state) [${child.id}]"
                } else {
                    "$indent- $name ($state) [${child.id}] — $task"
                }
                walk(child.id, depth + 1)
            }
        }
        walk(parentConversationId, 1)
        val capacity = "Shared task-tree capacity: $running/$maxParallel running, $waiting waiting, $queued queued; maximum depth: $maxDepth."
        return if (lines.isEmpty()) {
            "No sub-agents have been dispatched from this conversation. $capacity"
        } else {
            "${lines.size} sub-agent(s) in this branch. $capacity\n${lines.joinToString("\n")}"
        }
    }

    private suspend fun startChild(chatService: ChatService, child: Conversation): Boolean {
        val task = child.subAgentTask?.trim().orEmpty()
        if (task.isEmpty()) {
            markFailed(chatService, child.id)
            return false
        }
        return chatService.sendMessage(child.id, listOf(UIMessagePart.Text(task)), answer = true)
    }

    private suspend fun markFailed(chatService: ChatService, conversationId: Uuid) {
        runCatching { chatService.updateSubAgentState(conversationId, SUB_AGENT_STATE_FAILED) }
            .onFailure { Log.w(TAG, "mark sub agent failed", it) }
    }

    private fun startFailure(conversationId: Uuid, reason: String): String =
        "Sub-agent conversation $conversationId could not start: $reason. Do not wait for it again."

    private fun waitTimeout(timeoutSeconds: Int): Duration =
        timeoutSeconds.coerceIn(MIN_WAIT_TIMEOUT_SECONDS, MAX_WAIT_TIMEOUT_SECONDS).seconds

    private fun activeOccupancy(descendants: List<Conversation>): Int {
        val runningIds = descendants
            .filter { it.subAgentState == SUB_AGENT_STATE_RUNNING }
            .mapTo(mutableSetOf()) { it.id }
        val waitingParents = descendants
            .filter { it.subAgentState == SUB_AGENT_STATE_WAITING }
            .mapTo(mutableSetOf()) { it.id }
        val targets = synchronized(waitingTargets) { waitingTargets.toMap() }
        val pairedRunning = targets.count { (parentId, targetId) ->
            parentId in waitingParents && targetId in runningIds
        }
        return (runningIds.size + waitingParents.size - pairedRunning).coerceAtLeast(0)
    }

    private suspend fun depthOf(conversationId: Uuid): Int {
        var current = conversationRepository.getConversationSummary(conversationId) ?: return MAX_TREE_WALK_DEPTH
        var depth = 0
        while (current.parentConversationId != null && depth < MAX_TREE_WALK_DEPTH) {
            current = conversationRepository.getConversationSummary(current.parentConversationId!!) ?: break
            depth++
        }
        return depth
    }

    private suspend fun rootConversationId(conversationId: Uuid): Uuid? {
        var current = conversationRepository.getConversationSummary(conversationId) ?: return null
        var depth = 0
        while (current.parentConversationId != null && depth < MAX_TREE_WALK_DEPTH) {
            current = conversationRepository.getConversationSummary(current.parentConversationId!!) ?: break
            depth++
        }
        return current.id
    }

    private suspend fun descendantsOf(rootId: Uuid): List<Conversation> {
        val result = mutableListOf<Conversation>()
        val visited = mutableSetOf(rootId)

        suspend fun walk(parentId: Uuid, depth: Int) {
            if (depth >= MAX_TREE_WALK_DEPTH) return
            conversationRepository.getChildConversationSummaries(parentId).forEach { child ->
                if (visited.add(child.id)) {
                    result += child
                    walk(child.id, depth + 1)
                }
            }
        }

        walk(rootId, 0)
        return result
    }
}