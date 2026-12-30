package me.rerere.rikkahub.data.ai.subagent

import android.util.Log
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.BuiltInTools
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.ConversationConfig
import me.rerere.rikkahub.data.model.isAwaitingToolApproval
import me.rerere.rikkahub.data.model.settleInterruptedTools
import me.rerere.rikkahub.data.model.truncateAfterLastUserTurn
import me.rerere.rikkahub.data.model.withoutEmptyAssistantNodes
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.service.BackgroundShellManager
import me.rerere.rikkahub.service.ConversationLifecycle
import me.rerere.rikkahub.service.ConversationSession
import me.rerere.rikkahub.service.ConversationSessionManager
import me.rerere.rikkahub.service.NoticeOrigin
import me.rerere.rikkahub.service.QueuedMessage
import me.rerere.rikkahub.service.SessionActivity
import me.rerere.rikkahub.service.maxContextReached

private const val TAG = "SubAgentRuntime"
private const val INTERJECT_NOTICE_KEY_PREFIX = "sub_agent_interject:"

private const val SUB_AGENT_ROLE_PROMPT =
    "You are a delegated sub-agent working on a focused task from a parent agent. " +
        "Work autonomously using your available tools, do not ask the end user for confirmation, " +
        "and finish with a concise, self-contained report of what you found or changed, including exact paths, " +
        "identifiers and unresolved issues. Your latest assistant reply is returned to the parent agent automatically."

/**
 * 子代理运行时：拉起、投递消息（中断/插话/排队）、掐断、抄起来接着打、按搜索回读。
 *
 * 与聊天页共用同一份 [ConversationSession] 和生成循环，不另起私有循环：
 * - 队列/中断消息走 `ConversationInbox` 正式入队派发；
 * - 正在跑的子代理「插话」走 `ConversationInbox` 的 `Notice` 通道，在工具间隙并入当前轮，不中断正在执行的工具；
 * - `wait=true` 占用调用会话的收件箱，但不占全局发件箱名额；
 * - 同步 `wait=true` 已经接走结果的那一轮不再往父会话收件箱塞重复 Notice；超时未接走的轮次照常异步回传，保证不丢。
 */
internal class SubAgentRuntime(
    private val settingsStore: SettingsStore,
    private val conversationRepo: ConversationRepository,
    private val sessionManager: ConversationSessionManager,
    private val lifecycle: ConversationLifecycle,
    private val backgroundShellManager: BackgroundShellManager,
    private val ioScope: kotlinx.coroutines.CoroutineScope,
    private val dispatchInbox: (Uuid) -> Job?,
    private val clearDraft: suspend (Uuid) -> Unit,
    /** 不追加用户消息、直接在当前会话末尾续跑一轮（供 patch_subagent 裸续跑 / retry_last / 批准后续跑使用） */
    private val launchDirectResumeTurn: (Uuid) -> Job?,
) {
    private val trackerLock = Any()
    private val trackersByTag = HashMap<String, SubAgentHandoff>()
    /** key = childConversationId，value = (userMessageId -> tag) */
    private val turnTags = HashMap<Uuid, MutableMap<Uuid, String>>()
    /** key = childConversationId，无新 user 消息直接续跑的那一轮对应的 tag */
    private val directRunTags = HashMap<Uuid, String>()
    /** key = childConversationId，value = (noticeKey -> tag)：插话 Notice 被取走注入的那一轮才结算 */
    private val interjectNoticeTags = HashMap<Uuid, MutableMap<String, String>>()
    /** 正在被显式停止（stop_subagent / 手动停止语义）的会话 id：区别于被 interrupt 抢占时的临时暂停 */
    private val explicitStopInProgress = HashSet<Uuid>()

    private val subAgentReviewRunner = SubAgentReviewRunner(
        settingsStore = settingsStore,
        conversationRepo = conversationRepo,
    )

    private suspend fun trackedCall(
        callerId: Uuid,
        wait: Boolean,
        block: suspend (SubAgentHandoff) -> UIMessagePart.Text,
    ): UIMessagePart.Text {
        val tracker = SubAgentHandoff(callerId, wait)
        return tracker.runCall { withContext(Dispatchers.IO) { block(tracker) } }
    }

    private fun registerTracker(tracker: SubAgentHandoff) {
        synchronized(trackerLock) { trackersByTag[tracker.tag] = tracker }
    }

    /** 被撤回、还没进入聊天历史的消息不会再触发轮末回调。 */
    fun onQueuedMessageRemoved(message: QueuedMessage) {
        val tag = message.originTag ?: return
        synchronized(trackerLock) { trackersByTag.remove(tag) }?.stop()
    }

    private fun clearQueuedMessages(session: ConversationSession): Int {
        val removed = session.inbox.state.value.messages.mapNotNull { session.inbox.remove(it.id) as? QueuedMessage }
        removed.forEach(::onQueuedMessageRemoved)
        return removed.size
    }

    /** `sendQueuedMessage` 把一条带 originTag 的收件箱消息写入会话历史后调用，把 userMessageId 与 tracker 绑定 */
    fun onQueuedUserMessagePersisted(conversationId: Uuid, userMessageId: Uuid, originTag: String?) {
        if (originTag.isNullOrBlank()) return
        synchronized(trackerLock) {
            val exists = trackersByTag.containsKey(originTag)
            if (!exists) return
            val map = turnTags.getOrPut(conversationId) { LinkedHashMap() }
            map[userMessageId] = originTag
            while (map.size > 64) {
                val oldest = map.entries.firstOrNull()?.key ?: break
                map.remove(oldest)
            }
        }
    }

    /** 轮末只冻结这一轮并唤醒等待者。是否需要入箱由 ChatService 在会话锁外等交接确认。 */
    fun onSessionTurnFinished(
        session: ConversationSession,
        cause: Throwable?,
        activity: SessionActivity?,
    ): TurnCompletion? {
        val conversation = session.state.value
        if (activity == SessionActivity.Compressing) return null
        val parentId = conversation.parentConversationId ?: return null

        val turnFailure: Throwable? = cause ?: session.lastTurnFailure
        val explicitlyStopping = synchronized(trackerLock) { session.id in explicitStopInProgress }
        val isExplicitStop = turnFailure is CancellationException && (
            explicitlyStopping || session.state.value.subAgentState == SUB_AGENT_STATE_STOPPED
            )
        val isInterruptCancelled = turnFailure is CancellationException && !isExplicitStop

        // 被 stop 或 interrupt 终结时，把还没注入模型的插话 Notice 撤回，防止它在下一条无关指令里突然冒出来；
        // 这些插话的 wait=true 等待者也要立刻结掉，否则会干等到超时。
        if (isExplicitStop || isInterruptCancelled) {
            session.inbox.withdrawByPrefix(INTERJECT_NOTICE_KEY_PREFIX)
            val abandoned = synchronized(trackerLock) {
                interjectNoticeTags.remove(session.id).orEmpty().values.mapNotNull { trackersByTag.remove(it) }
            }
            abandoned.forEach { it.stop() }
        }

        val inboxState = session.inbox.state.value
        val status = settledSubAgentStatusAfterTurn(
            cause = turnFailure,
            explicitlyStopped = isExplicitStop,
            isAwaitingApproval = conversation.isAwaitingToolApproval,
            hasQueuedMessages = inboxState.messages.isNotEmpty(),
            inboxPaused = inboxState.paused,
        )
        if (session.isInitialized && session.state.value.subAgentState != status) {
            session.update { it.copy(subAgentState = status) }
            ioScope.launch {
                runCatching { session.flush() }
                    .onFailure { Log.w(TAG, "persist sub-agent state failed: ${session.id}", it) }
            }
        }

        // 本轮最后一条新用户消息对应的 tag（patch 裸续跑用 directRunTags）
        val primaryTracker: SubAgentHandoff?
        val interjectTrackers: List<SubAgentHandoff>
        synchronized(trackerLock) {
            val directTag = directRunTags.remove(session.id)
            val tagFromUser = directTag ?: run {
                val lastUserId = conversation.currentMessages.lastOrNull {
                    it.role == MessageRole.USER && !it.isContextCheckpoint
                }?.id
                lastUserId?.let { id -> turnTags[session.id]?.remove(id) }.also {
                    if (turnTags[session.id]?.isEmpty() == true) turnTags.remove(session.id)
                }
            }
            primaryTracker = tagFromUser?.let { trackersByTag.remove(it) }

            // 本轮消费掉的所有插话 Notice：它们的模型回复就是这一轮，全部一次性结算并从映射移除，
            // 不留孤儿 tag 干扰后面的轮次。
            val consumedKeys = consumedNoticeKeysThisTurn.remove(session.id).orEmpty()
            val map = interjectNoticeTags[session.id]
            interjectTrackers = consumedKeys.mapNotNull { key -> map?.remove(key) }.distinct()
                .mapNotNull { tag -> trackersByTag.remove(tag) }
            if (map != null && map.isEmpty()) interjectNoticeTags.remove(session.id)
        }

        val participants = listOfNotNull(primaryTracker) + interjectTrackers
        if (isExplicitStop || isInterruptCancelled) {
            participants.forEach { it.stop() }
            if (isExplicitStop) stopPendingTrackers(session.id)
            return null
        }

        // 重新生成或切换分支时，末尾消息可能不是本轮回复。没有启动生成的空派发也不应回传。
        val replyId = session.replyMessageId.value
        if (replyId == null && participants.isEmpty() && turnFailure == null) return null
        val result = subAgentTurnResult(
            reply = replyId?.let { id ->
                conversation.getMessageNodeByMessageId(id)?.messages?.firstOrNull { it.id == id }
            },
            failure = turnFailure,
            awaitingApproval = status == SUB_AGENT_STATE_AWAITING_APPROVAL,
        )
        participants.forEach { it.finish(result) }
        return TurnCompletion(result.text, parentId, participants)
    }

    /** key = childConversationId：本轮 `takeNotices()` 取走的 Notice key 集合，供轮末判断哪条插话被消费了 */
    private val consumedNoticeKeysThisTurn = HashMap<Uuid, MutableSet<String>>()

    fun recordInjectedNoticeKeys(conversationId: Uuid, keys: Collection<String>) {
        // 只记录带绑定的插话；普通父会话没有子代理结算，不能为每条结果留一份 key。
        synchronized(trackerLock) {
            val bindings = interjectNoticeTags[conversationId] ?: return
            val consumed = keys.filter { it in bindings }
            if (consumed.isNotEmpty()) {
                consumedNoticeKeysThisTurn.getOrPut(conversationId) { LinkedHashSet() }.addAll(consumed)
            }
        }
    }

    private fun recordInterjectBinding(childId: Uuid, noticeKey: String, tag: String) {
        synchronized(trackerLock) {
            interjectNoticeTags.getOrPut(childId) { LinkedHashMap() }[noticeKey] = tag
        }
    }

    private fun stopPendingTrackers(childId: Uuid) {
        val pending = synchronized(trackerLock) {
            consumedNoticeKeysThisTurn.remove(childId)
            val tags = turnTags.remove(childId).orEmpty().values.toList() +
                interjectNoticeTags.remove(childId).orEmpty().values.toList() +
                listOfNotNull(directRunTags.remove(childId))
            tags.mapNotNull { trackersByTag.remove(it) }
        }
        pending.forEach { it.stop() }
    }

    private fun computeRuntimeStatus(session: ConversationSession): String {
        val conversation = session.state.value
        val inbox = session.inbox.state.value
        return effectiveSubAgentStatus(
            storedState = conversation.subAgentState,
            hasActiveJob = session.getJob()?.isActive == true,
            isAwaitingApproval = conversation.isAwaitingToolApproval,
            hasQueuedMessages = inbox.messages.isNotEmpty(),
            inboxPaused = inbox.paused,
            hasMessages = conversation.currentMessages.isNotEmpty(),
        )
    }

    // ---- send_subagent ----

    suspend fun executeSend(callerId: Uuid, request: SendSubAgentRequest): UIMessagePart.Text =
        trackedCall(callerId, request.wait) { tracker ->
            val settings = settingsStore.awaitLoaded()
            val caller = requireConversationSnapshot(callerId)
            val targetId = request.conversationId?.let { parseUuidOrThrow(it, "conversation_id") }

            val childId: Uuid
            val createdNew: Boolean

            if (targetId == null) {
                requireSubAgentEnabledOnCaller(settings, caller)
                childId = createChildSession(
                    parent = caller,
                    settings = settings,
                    request = request,
                )
                createdNew = true
            } else {
                require(targetId != callerId) {
                    "conversation_id cannot be your own conversation. Omit conversation_id to spawn a new sub-agent."
                }
                val target = requireConversationSnapshot(targetId)
                requireSubAgentInCallerTree(caller, targetId, target)
                require(!target.isArchived) { "Sub-agent conversation $targetId is archived (read-only)." }
                childId = targetId
                createdNew = false
            }

            if (createdNew) {
                deliverNewChildFirstTurn(childId, request.message, tracker)
            } else {
                deliverToExistingChild(childId, request.message, request.mode, tracker)
            }

            if (request.wait) tracker.awaitReply(request.timeoutSeconds) else UIMessagePart.Text(childId.toString())
        }

    private enum class DeliveryOutcome {
        QUEUED_NEW_TURN,
        INTERJECTED_INTO_RUNNING_TURN,
    }

    private suspend fun createChildSession(
        parent: Conversation,
        settings: Settings,
        request: SendSubAgentRequest,
    ): Uuid {
        val parentDepth = conversationDepthOf(parent.id)
        require(parentDepth < MAX_SUB_AGENT_DEPTH) {
            "Sub-agent depth limit reached: maximum nesting is $MAX_SUB_AGENT_DEPTH levels below the root conversation."
        }

        val assistant = resolveTargetAssistant(settings, parent, request.assistantId)
        val allowList = settings.subAgentModelIds
        val resolvedModel = resolveSubAgentModel(settings, assistant, parent, request.modelId, allowList)
        val builtInSearch = BuiltInTools.Search in resolvedModel.tools && assistant.enableWebSearch

        // 活跃任务和未派发的输入都会保活会话；不能把进程重启前残留的 running 当作还在占位。
        val activeCount = sessionManager.snapshot().count { session ->
            val child = session.state.value
            if (child.parentConversationId != parent.id || child.isArchived) return@count false
            val status = computeRuntimeStatus(session)
            status == SUB_AGENT_STATE_RUNNING || status == SUB_AGENT_STATE_QUEUED
        }
        require(activeCount < MAX_ACTIVE_SUB_AGENTS_PER_PARENT) {
            "Too many active sub-agents ($activeCount running/queued under this conversation; limit $MAX_ACTIVE_SUB_AGENTS_PER_PARENT). " +
                "Use stop_subagent on finished/unneeded ones, or patch_subagent on an existing one instead."
        }

        val childId = Uuid.random()
        val title = request.title?.trim()?.takeIf { it.isNotBlank() }
            ?: request.message.trim().replace(Regex("\\s+"), " ").take(48)

        val config = ConversationConfig(
            chatModelId = resolvedModel.id,
            reasoningLevel = assistant.reasoningLevel,
            enableWebSearch = assistant.enableWebSearch,
            builtInSearch = builtInSearch,
            mcpServers = assistant.mcpServers,
            workspaceId = assistant.workspaceId,
            workspaceIds = assistant.workspaceIds,
            enabledSkills = assistant.enabledSkills,
        )

        val systemPrompt = buildString {
            if (assistant.systemPrompt.isNotBlank()) {
                append(assistant.systemPrompt.trim())
                append("\n\n")
            }
            append(SUB_AGENT_ROLE_PROMPT)
        }

        // 通过生命周期正规建会话：带 assistantId 建出正确人格与预设消息，再盖上子代理专属字段，
        // 保证内存对象与首次落库的就是同一份完整配置。
        lifecycle.withLoaded(
            conversationId = childId,
            createIfMissing = true,
            newConversationAssistantId = assistant.id,
            newConversationInitializer = { base ->
                base.copy(
                    title = title,
                    parentConversationId = parent.id,
                    folderId = parent.folderId,
                    customSystemPrompt = systemPrompt,
                    config = config,
                    subAgentTask = request.message.trim().take(200),
                    subAgentState = SUB_AGENT_STATE_QUEUED,
                )
            },
            block = { session ->
                // 预写入库一次，让子会话在库里立即存在，
                // 随后 inbox 里的首轮用户消息由标准 sendQueuedMessage 写入历史并触发 flush。
                session.flush()
            },
        )
        return childId
    }

    private fun deliverNewChildFirstTurn(childId: Uuid, message: String, tracker: SubAgentHandoff) {
        val session = checkNotNull(sessionManager.get(childId)) { "Missing new sub-agent session: $childId" }
        synchronized(session) {
            registerTracker(tracker)
            session.inbox.resume()
            session.inbox.enqueue(
                parts = listOf(UIMessagePart.Text(message)),
                answer = true,
                originTag = tracker.tag,
            )
        }
        dispatchInbox(childId)
    }

    private suspend fun deliverToExistingChild(
        childId: Uuid,
        message: String,
        mode: SubAgentDeliveryMode,
        tracker: SubAgentHandoff,
    ): DeliveryOutcome {
        val session = sessionManager.getOrCreate(childId)
        lifecycle.ensureInitialized(session)

        return when (mode) {
            SubAgentDeliveryMode.INTERRUPT -> {
                val jobs = synchronized(session) {
                    session.inbox.pause()
                    session.cancelJobs()
                }
                jobs.forEach { runCatching { it.join() } }
                sessionManager.approvals.refresh(session.state.value)

                val parts = listOf(UIMessagePart.Text(formatInboundMessage(message, mode)))
                synchronized(session) {
                    clearQueuedMessages(session)
                    session.update { current ->
                        current.settleInterruptedTools("Interrupted by parent agent (send_subagent mode=interrupt).")
                            .withoutEmptyAssistantNodes()
                            .copy(
                                subAgentState = SUB_AGENT_STATE_QUEUED,
                                subAgentTask = message.take(200),
                            )
                    }
                    session.inbox.resume()
                    registerTracker(tracker)
                    session.inbox.enqueueFirst(parts = parts, answer = true, originTag = tracker.tag)
                }
                withContext(NonCancellable) { session.flush() }
                dispatchInbox(childId)
                DeliveryOutcome.QUEUED_NEW_TURN
            }

            SubAgentDeliveryMode.INTERJECT -> {
                val body = formatInboundMessage(message, mode)
                // 与 setJob 的轮末回调在同一个会话锁内判断、绑定、投递，不能跨轮注册。
                val activeJob = synchronized(session) {
                    if (session.getJob()?.isActive == true) {
                        val noticeKey = INTERJECT_NOTICE_KEY_PREFIX + tracker.tag
                        registerTracker(tracker)
                        recordInterjectBinding(childId, noticeKey, tracker.tag)
                        session.inbox.post(
                            key = noticeKey,
                            notice = UIMessagePart.Notice(title = "Parent agent instruction", text = body),
                            origin = NoticeOrigin.SUB_AGENT,
                        )
                        true
                    } else {
                        val parts = listOf(UIMessagePart.Text(body))
                        session.update { current ->
                            current.settleInterruptedTools("Approval cleared by parent interject (idle/awaiting approval).")
                                .withoutEmptyAssistantNodes()
                                .copy(subAgentTask = message.take(200))
                        }
                        session.inbox.resume()
                        registerTracker(tracker)
                        session.inbox.enqueue(parts = parts, answer = true, originTag = tracker.tag)
                        false
                    }
                }
                if (activeJob) {
                    dispatchInbox(childId)
                    DeliveryOutcome.INTERJECTED_INTO_RUNNING_TURN
                } else {
                    withContext(NonCancellable) { session.flush() }
                    sessionManager.approvals.refresh(session.state.value)
                    dispatchInbox(childId)
                    DeliveryOutcome.QUEUED_NEW_TURN
                }
            }

            SubAgentDeliveryMode.QUEUE -> {
                val parts = listOf(UIMessagePart.Text(formatInboundMessage(message, mode)))
                synchronized(session) {
                    session.inbox.resume()
                    registerTracker(tracker)
                    session.inbox.enqueue(parts = parts, answer = true, originTag = tracker.tag)
                }
                // 仅在不在审批中时立即尝试派发；在审批中时排在后面等审批结束自然轮转到，
                // 避免用户关掉全局消息队列开关时 canDispatchInbox 放行并打断审批中的工具。
                if (!session.state.value.isAwaitingToolApproval) {
                    dispatchInbox(childId)
                }
                DeliveryOutcome.QUEUED_NEW_TURN
            }
        }
    }

    private fun formatInboundMessage(message: String, mode: SubAgentDeliveryMode): String {
        val prefix = when (mode) {
            SubAgentDeliveryMode.INTERRUPT -> "(Instruction from your parent agent — this supersedes interrupted work.)\n"
            SubAgentDeliveryMode.INTERJECT -> "(Mid-task instruction from your parent agent — incorporate it into what you are doing.)\n"
            SubAgentDeliveryMode.QUEUE -> "(Follow-up task from your parent agent.)\n"
        }
        return prefix + message.trim()
    }

    // ---- stop_subagent ----

    suspend fun executeStop(callerId: Uuid, request: StopSubAgentRequest): JsonObject =
        withContext(Dispatchers.IO) {
            val childId = parseUuidOrThrow(request.conversationId, "conversation_id")
            val caller = requireConversationSnapshot(callerId)
            val target = requireConversationSnapshot(childId)
            requireSubAgentInCallerTree(caller, childId, target)

            val preState = currentChildStatus(childId)
            val session = sessionManager.get(childId)
            var cancelledJobs = 0
            var removedQueued = 0
            var cancelledJobList: List<Job> = emptyList()

            synchronized(trackerLock) { explicitStopInProgress.add(childId) }
            if (session != null) {
                try {
                    lifecycle.ensureInitialized(session)
                    synchronized(session) {
                        session.inbox.pause()
                        val jobs = session.cancelJobs()
                        cancelledJobList = jobs
                        cancelledJobs = jobs.size
                        session.update {
                            it.settleInterruptedTools("Stopped by stop_subagent.")
                                .copy(subAgentState = SUB_AGENT_STATE_STOPPED)
                        }
                        if (request.clearQueue) {
                            removedQueued = clearQueuedMessages(session)
                        }
                    }
                    cancelledJobList.forEach { runCatching { it.join() } }
                    sessionManager.approvals.refresh(session.state.value)
                    withContext(NonCancellable) {
                        clearDraft(childId)
                        session.flush()
                    }
                } finally {
                    synchronized(trackerLock) { explicitStopInProgress.remove(childId) }
                }
            } else {
                synchronized(trackerLock) { explicitStopInProgress.remove(childId) }
                val cleaned = target.settleInterruptedTools("Stopped by stop_subagent.")
                    .copy(subAgentState = SUB_AGENT_STATE_STOPPED)
                conversationRepo.updateConversation(cleaned)
            }

            var stoppedBackground = 0
            if (request.killBackground) {
                stoppedBackground = backgroundShellManager.tasksOf(childId).count {
                    it.status == me.rerere.rikkahub.service.BackgroundShellStatus.RUNNING
                }
                backgroundShellManager.killConversation(childId)
            }

            // 把该会话所有未完成 tracker 唤醒
            stopPendingTrackers(childId)

            buildJsonObject {
                put("conversation_id", childId.toString())
                put("previous_state", preState)
                put("state", SUB_AGENT_STATE_STOPPED)
                put("cancelled_jobs", cancelledJobs)
                put("removed_queued_messages", removedQueued)
                put("stopped_background_tasks", stoppedBackground)
                put("queue_paused", true)
                put("queue_cleared", request.clearQueue)
                put(
                    "note",
                    "Sub-agent is halted and its inbox is paused; it will not resume on its own. Use patch_subagent(conversation_id) to resume it.",
                )
            }
        }



    // ---- patch_subagent ----

    suspend fun executePatch(callerId: Uuid, request: PatchSubAgentRequest): UIMessagePart.Text =
        trackedCall(callerId, request.wait) { tracker ->
            val childId = parseUuidOrThrow(request.conversationId, "conversation_id")
            val caller = requireConversationSnapshot(callerId)
            val target = requireConversationSnapshot(childId)
            requireSubAgentInCallerTree(caller, childId, target)

            val preState = currentChildStatus(childId)
            val session = sessionManager.getOrCreate(childId)
            lifecycle.ensureInitialized(session)

            // 1. 停掉当前残留任务并等它收尾落库
            val jobs = synchronized(session) {
                session.inbox.pause()
                session.cancelJobs()
            }
            jobs.forEach { runCatching { it.join() } }
            sessionManager.approvals.refresh(session.state.value)

            var todosCleared = false
            var directResume = false

            if (request.clearQueue) {
                clearQueuedMessages(session)
            }

            val hasInstruction = !request.instruction.isNullOrBlank()
            when {
                hasInstruction -> {
                    synchronized(session) {
                        session.update { current ->
                            var next = current.settleInterruptedTools(
                                "Previous step interrupted by parent patch_subagent."
                            ).withoutEmptyAssistantNodes()
                            if (request.approvePending) next = next.approvePendingTools()
                            next
                        }
                        session.inbox.resume()
                    }
                }

                request.retryLast -> {
                    val truncated = session.state.value.truncateAfterLastUserTurn()
                    require(truncated != null) {
                        "Sub-agent conversation $childId has no user message to retry."
                    }
                    synchronized(session) {
                        session.update { current ->
                            val (base, removedOwner) = current.truncateAfterLastUserTurn()!!
                            todosCleared = removedOwner
                            var next = base.settleInterruptedTools("Retrying last instruction.").withoutEmptyAssistantNodes()
                            if (request.approvePending) next = next.approvePendingTools()
                            next
                        }
                        session.inbox.resume()
                    }
                    // 最后一条用户消息还在末尾，直接跑 runTurn 就会回答它，不会重复追加
                    directResume = true
                }

                else -> {
                    val approvingAndResuming = request.approvePending && preState == SUB_AGENT_STATE_AWAITING_APPROVAL
                    val resumableToolExecution = session.state.value.currentMessages.lastOrNull()
                        ?.let { msg ->
                            msg.role == MessageRole.ASSISTANT && msg.getTools().any { it.canResumeExecution }
                        } == true
                    val lastRole = session.state.value.currentMessages.lastOrNull()?.role

                    synchronized(session) {
                        session.update { current ->
                            val base = if (approvingAndResuming || resumableToolExecution) {
                                current.approvePendingTools().closeReasoningOnly()
                            } else {
                                current.settleInterruptedTools("Approval/step cancelled by patch_subagent.")
                            }
                            base.withoutEmptyAssistantNodes()
                        }
                        session.inbox.resume()
                    }

                    // 末尾是已完成的助手消息时，入队恢复指令，避免发送 assistant prefill。
                    directResume = approvingAndResuming || resumableToolExecution || lastRole == MessageRole.USER
                }
            }

            withContext(NonCancellable) { session.flush() }
            if (todosCleared) {
                conversationRepo.updateTodos(childId, session.state.value.todos, session.state.value.todosOwnerNodeId)
            }
            sessionManager.approvals.refresh(session.state.value)

            if (directResume) {
                startDirectResumeTurn(session, tracker)
            } else {
                val body = request.instruction?.trim()?.takeIf { it.isNotEmpty() }
                    ?: ("Continue from where you left off and complete the task. " +
                        "Verify the current state before repeating any side-effecting actions that may have already run.")
                val parts = listOf(UIMessagePart.Text(formatInboundMessage(body, SubAgentDeliveryMode.INTERJECT)))
                synchronized(session) {
                    registerTracker(tracker)
                    session.inbox.enqueue(parts = parts, answer = true, originTag = tracker.tag)
                    session.update { it.copy(subAgentTask = body.take(200), subAgentState = SUB_AGENT_STATE_QUEUED) }
                }
                session.flush()
                dispatchInbox(childId)
            }

            if (request.wait) tracker.awaitReply(request.timeoutSeconds) else UIMessagePart.Text(childId.toString())
        }

    private fun startDirectResumeTurn(session: ConversationSession, tracker: SubAgentHandoff) {
        synchronized(session) {
            check(session.getJob() == null && session.state.value.currentMessages.isNotEmpty()) {
                "Sub-agent ${session.id} is busy or has no runnable user turn. Provide an instruction."
            }
            check(!session.maxContextReached(settingsStore)) {
                "Sub-agent context limit reached in ${session.id}; compact or trim its history first."
            }
            synchronized(trackerLock) {
                trackersByTag[tracker.tag] = tracker
                directRunTags[session.id] = tracker.tag
            }
            try {
                // 只由 onSessionTurnFinished 结算，不能在 runTurn 返回时抢先唤醒等待者。
                checkNotNull(launchDirectResumeTurn(session.id)) { "Could not resume sub-agent ${session.id}." }
            } catch (e: Throwable) {
                synchronized(trackerLock) {
                    directRunTags.remove(session.id)
                    trackersByTag.remove(tracker.tag)
                }
                throw e
            }
        }
    }

    private fun Conversation.closeReasoningOnly(): Conversation = closeReasoningImpl()

    private fun Conversation.approvePendingTools(): Conversation {
        var changed = false
        val nodes = messageNodes.map { node ->
            val msg = node.currentMessage
            val nextParts = msg.parts.map { part ->
                if (part is UIMessagePart.Tool && part.isPending) {
                    changed = true
                    part.copy(approvalState = ToolApprovalState.Approved)
                } else {
                    part
                }
            }
            if (nextParts == msg.parts) node else node.copy(
                messages = msg.let { m ->
                    node.messages.map { if (it.id == m.id) m.copy(parts = nextParts) else it }
                }
            )
        }
        return if (changed) copy(messageNodes = nodes) else this
    }

    // ---- review_subagent / 共享查询与权限委托 ----

    suspend fun executeReview(callerId: Uuid, request: ReviewSubAgentRequest): JsonObject =
        subAgentReviewRunner.execute(
            callerId = callerId,
            request = request,
            statusResolver = { conversation, row ->
                val session = sessionManager.get(conversation.id)
                if (session != null && session.isInitialized) {
                    computeRuntimeStatus(session)
                } else {
                    storedConversationStatusOrFallback(
                        stored = conversationRepo.getConversationById(conversation.id) ?: conversation,
                        fallbackState = row?.subAgentState ?: conversation.subAgentState,
                        fallbackHasMessages = row?.subAgentTask?.isNotBlank() ?: false,
                    )
                }
            },
            authorizeTarget = { caller, childId, target ->
                requireSubAgentInCallerTree(caller, childId, target)
            },
            loadConversationSnapshot = { id -> readBestConversation(id) },
            conversationDepth = { id -> conversationDepthOf(id) },
            findLoadedConversation = { id -> sessionManager.get(id)?.takeIf { it.isInitialized }?.state?.value },
        )

    private suspend fun currentChildStatus(childId: Uuid): String {
        val session = sessionManager.get(childId)
        if (session != null && session.isInitialized) return computeRuntimeStatus(session)
        return storedConversationStatusOrFallback(
            stored = conversationRepo.getConversationById(childId),
            fallbackState = "",
            fallbackHasMessages = false,
        )
    }

    private suspend fun requireConversationSnapshot(id: Uuid): Conversation =
        readBestConversation(id) ?: throw IllegalArgumentException("Conversation $id not found.")

    private suspend fun readBestConversation(id: Uuid): Conversation? {
        sessionManager.get(id)?.let { session ->
            if (session.isInitialized) return session.state.value
        }
        return conversationRepo.getConversationById(id)
    }

    private suspend fun requireSubAgentInCallerTree(caller: Conversation, childId: Uuid, child: Conversation) =
        me.rerere.rikkahub.data.ai.subagent.requireSubAgentInCallerTree(
            caller = caller,
            childId = childId,
            child = child,
            loadParentLinks = { ids -> conversationRepo.getParentLinks(ids) },
        )

    private suspend fun conversationDepthOf(id: Uuid): Int =
        computeConversationDepth(id) { ids -> conversationRepo.getParentLinks(ids) }
}

private fun Conversation.closeReasoningImpl(): Conversation {
    var changed = false
    val nodes = messageNodes.map { node ->
        val msg = node.currentMessage
        if (msg.parts.none { it is UIMessagePart.Reasoning && it.finishedAt == null }) {
            node
        } else {
            changed = true
            node.copy(
                messages = node.messages.map { m ->
                    if (m.id == msg.id) {
                        m.copy(
                            parts = m.parts.map { part ->
                                if (part is UIMessagePart.Reasoning && part.finishedAt == null) {
                                    part.copy(finishedAt = part.createdAt)
                                } else {
                                    part
                                }
                            }
                        )
                    } else {
                        m
                    }
                }
            )
        }
    }
    return if (changed) copy(messageNodes = nodes) else this
}
