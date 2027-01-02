package me.rerere.rikkahub.service

import android.app.Application
import android.util.Log
import androidx.annotation.StringRes
import androidx.core.net.toUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.completeWith
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.ai.agent.AgentEvent
import me.rerere.ai.agent.AgentFinishReason
import me.rerere.ai.agent.ApprovalReview
import me.rerere.ai.agent.RetryAttempt
import me.rerere.ai.agent.isAdmissionTimeout
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.BuiltInTools
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.isEmptyInputMessage
import me.rerere.common.android.Logging
import me.rerere.rikkahub.AppScope
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.ChatRequestFactory
import me.rerere.rikkahub.data.ai.ChatRequestPreview
import me.rerere.rikkahub.data.ai.ChatTurnContext
import me.rerere.rikkahub.data.ai.ConversationMetaGenerator
import me.rerere.rikkahub.data.ai.MemoryConsolidationScheduler
import me.rerere.rikkahub.data.ai.ToolApprovalReviewer
import me.rerere.rikkahub.data.ai.TranslationHandler
import me.rerere.rikkahub.data.ai.guidanceToolPart
import me.rerere.rikkahub.data.ai.isInjectedTool
import me.rerere.rikkahub.data.ai.stepsSinceLastGuidance
import me.rerere.rikkahub.data.ai.todoReminderDue
import me.rerere.rikkahub.data.ai.todoReminderToolPart
import me.rerere.rikkahub.data.ai.mcp.McpManager
import me.rerere.rikkahub.data.ai.subagent.PatchSubAgentRequest
import me.rerere.rikkahub.data.ai.subagent.ReviewSubAgentRequest
import me.rerere.rikkahub.data.ai.subagent.SendSubAgentRequest
import me.rerere.rikkahub.data.ai.subagent.StopSubAgentRequest
import me.rerere.rikkahub.data.ai.subagent.SUB_AGENT_STATE_RUNNING
import me.rerere.rikkahub.data.ai.subagent.SubAgentRuntime
import me.rerere.rikkahub.data.ai.subagent.withSubAgentModel
import me.rerere.rikkahub.data.ai.tools.InvalidMcpServerNamesException
import me.rerere.rikkahub.data.ai.tools.shouldUseExternalWebSearch
import me.rerere.rikkahub.data.ai.transformers.withOcrResults
import me.rerere.rikkahub.data.chat.DraftStore
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.datastore.getAssistantById
import me.rerere.rikkahub.data.datastore.getCurrentAssistant
import me.rerere.rikkahub.data.event.AppEvent
import me.rerere.rikkahub.data.event.AppEventBus
import me.rerere.rikkahub.data.files.ChatDraftStore
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.Guidance
import me.rerere.rikkahub.data.model.GuidanceMode
import me.rerere.rikkahub.data.model.TodoItem
import me.rerere.rikkahub.data.model.bindConfig
import me.rerere.rikkahub.data.model.cancelInterruptedTools
import me.rerere.rikkahub.data.model.deleteMessage
import me.rerere.rikkahub.data.model.hasActiveTodo
import me.rerere.rikkahub.data.model.todoRemindersOn
import me.rerere.rikkahub.data.model.editMessage
import me.rerere.rikkahub.data.model.fillModelSnapshots
import me.rerere.rikkahub.data.model.fork
import me.rerere.rikkahub.data.model.getAssistantOf
import me.rerere.rikkahub.data.model.getChatModelOf
import me.rerere.rikkahub.data.model.getStoredAssistantOf
import me.rerere.rikkahub.data.model.isAwaitingToolApproval
import me.rerere.rikkahub.data.model.localFileUrls
import me.rerere.rikkahub.data.model.replaceUserRegexes
import me.rerere.rikkahub.data.model.revokeAutoApprovals
import me.rerere.rikkahub.data.model.selectBranch
import me.rerere.rikkahub.data.model.toMessageNode
import me.rerere.rikkahub.data.model.withAssistantUpdate
import me.rerere.rikkahub.data.model.withInjectionUpdate
import me.rerere.rikkahub.data.model.withNodeFavorite
import me.rerere.rikkahub.data.model.withToolApproval
import me.rerere.rikkahub.data.model.withTranslation
import me.rerere.rikkahub.data.model.withWorkspaceBinding
import me.rerere.rikkahub.data.model.withWorkspaceFolderSelection
import me.rerere.rikkahub.data.model.withoutConversationFields
import me.rerere.rikkahub.data.model.withoutUnresumableToolCalls
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.FolderRepository
import me.rerere.rikkahub.web.BadRequestException
import me.rerere.rikkahub.web.NotFoundException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlin.uuid.Uuid

private const val TAG = "ChatService"

// 一轮回复里连续调用工具可以跑很久，每隔这么久把已经执行完的步骤落一次库
private val TurnCheckpointInterval = 30.seconds

class ChatService(
    private val context: Application,
    private val appScope: AppScope,
    private val appEventBus: AppEventBus,
    private val settingsStore: SettingsStore,
    private val conversationRepo: ConversationRepository,
    private val requestFactory: ChatRequestFactory,
    private val memoryConsolidationScheduler: MemoryConsolidationScheduler,
    private val translationHandler: TranslationHandler,
    private val metaGenerator: ConversationMetaGenerator,
    private val toolApprovalReviewer: ToolApprovalReviewer,
    val mcpManager: McpManager,
    private val filesManager: FilesManager,
    private val folderRepository: FolderRepository,
    private val draftStore: DraftStore,
    private val backgroundShellManager: BackgroundShellManager,
    private val chatDraftStore: ChatDraftStore,
) {
    /** 一轮生成的结果 */
    private sealed interface TurnResult {
        data class Finished(val reason: AgentFinishReason) : TurnResult

        /** 没能完成：错误已经报告给用户，消息队列也已暂停 */
        data object Failed : TurnResult
    }

    private val conversationStore = object : ConversationStore {
        override suspend fun prepareWrite(): (Conversation) -> Conversation {
            // 会话落库即视为开始，此时把助手的配置固定到会话上
            val settings = settingsStore.awaitLoaded()
            return { it.bindConfig(settings).fillModelSnapshots(settings) }
        }

        override suspend fun write(previous: Conversation?, current: Conversation) {
            if (previous == null && !conversationRepo.existsConversationById(current.id)) {
                conversationRepo.insertConversation(current)
            } else {
                conversationRepo.updateConversation(current)
            }
            if (previous != null && previous.messageNodes !== current.messageNodes) {
                withContext(Dispatchers.IO) { deleteUnreferencedFiles(previous, current) }
                val currentNodeIds = current.messageNodes.mapTo(HashSet()) { it.id }
                val removedNodeIds = previous.messageNodes.map { it.id }.filterNot { it in currentNodeIds }
                if (removedNodeIds.isNotEmpty()) conversationRepo.deleteNodeFavorites(current.id, removedNodeIds)
            }
        }
    }

    /** 会话当前内存里的清单；会话没加载时返回 null，由调用方决定是否读库 */
    fun currentTodos(conversationId: Uuid): List<TodoItem>? =
        sessionManager.get(conversationId)?.state?.value?.todos

    /**
     * 任务清单的唯一写入口。
     *
     * 之前是「工具直接写库 + 另一次调用同步内存」，两条路没有顺序保证：库先写、内存后改，
     * 中间任何一次 flush 都会把旧清单整条写回去；而内存里算出来的归属节点要等下一次整条保存
     * 才落库，进程在这之间被杀就丢了归属（压缩恰好会删掉那条 todo_write 消息）。
     * 这里按会话的既有规矩走：先 update 再 flush。
     *
     * @param keepOwner 用户手动改清单时为 true。模型写的清单跟着那条 todo_write 消息走，
     *   手动改的清单不属于任何消息——沿用原归属。否则归属会被搬到最新一条消息上，
     *   之后重新生成或删除那条消息，会连用户自己写进去的任务一起清掉。
     */
    suspend fun updateTodos(
        conversationId: Uuid,
        todos: List<TodoItem>,
        keepOwner: Boolean = false,
    ) {
        val session = sessionManager.get(conversationId)
        if (session == null) {
            // 会话没加载（比如从终端/Web 入口触发），只能直接落库。
            // keepOwner 时得先把库里的归属读出来再写回去：传 null 等于把归属清掉，
            // 之后读出清单会退回「最后一个 todo_write 节点」的推断，重新生成那条消息照样会清掉手改的内容。
            val owner = if (keepOwner) {
                conversationRepo.getConversationSummary(conversationId)?.todosOwnerNodeId
            } else {
                null
            }
            conversationRepo.updateTodos(conversationId, todos, owner)
            return
        }
        session.update { current ->
            // 清单跟着写下它的那条消息走：记住写入时的最后一个节点
            val ownerNodeId = if (keepOwner) {
                current.todosOwnerNodeId
            } else {
                current.messageNodes.lastOrNull()?.id
            }
            if (current.todos == todos && current.todosOwnerNodeId == ownerNodeId) {
                current
            } else {
                current.copy(todos = todos, todosOwnerNodeId = ownerNodeId)
            }
        }
        session.flush()
    }

    private val sessionManager = ConversationSessionManager(
        scope = appScope,
        store = conversationStore,
        createInitialConversation = { id ->
            Conversation.ofId(id, assistantId = settingsStore.settingsFlow.value.getCurrentAssistant().id)
        },
        onGenerationFinished = ::onSessionGenerationFinished,
        onSessionRemoved = memoryConsolidationScheduler::onConversationLeft,
    )

    private val lifecycle = ConversationLifecycle(
        sessionManager = sessionManager,
        settingsStore = settingsStore,
        conversationRepo = conversationRepo,
        draftStore = draftStore,
        onFlushed = { conversationId -> dispatchInbox(conversationId) },
    )

    private val compressor = ConversationCompressor(
        context = context,
        settingsStore = settingsStore,
        requestFactory = requestFactory,
        appEventBus = appEventBus,
        reportError = { error, conversationId, title, solution ->
            errorSink.report(error, conversationId, title, solution, autoDismiss = false)
        },
        launchJob = { conversationId, keepAliveInBackground, activity, block ->
            launchGenerationJob(conversationId, keepAliveInBackground, activity, block)
        },
    )

    private val subAgentRuntime = SubAgentRuntime(
        settingsStore = settingsStore,
        conversationRepo = conversationRepo,
        sessionManager = sessionManager,
        lifecycle = lifecycle,
        backgroundShellManager = backgroundShellManager,
        ioScope = appScope,
        dispatchInbox = { id -> dispatchInbox(id) },
        clearDraft = { id -> draftStore.clear(id) },
        launchDirectResumeTurn = ::launchDirectResumeTurn,
    )

    // ---- 子代理工具运行时入口（供 SubAgentTools 调用） ----

    internal suspend fun subAgentSend(callerConversationId: Uuid, request: SendSubAgentRequest) =
        subAgentRuntime.executeSend(callerConversationId, request)

    internal suspend fun subAgentStop(callerConversationId: Uuid, request: StopSubAgentRequest) =
        subAgentRuntime.executeStop(callerConversationId, request)

    internal suspend fun subAgentPatch(callerConversationId: Uuid, request: PatchSubAgentRequest) =
        subAgentRuntime.executePatch(callerConversationId, request)

    internal suspend fun subAgentReview(callerConversationId: Uuid, request: ReviewSubAgentRequest) =
        subAgentRuntime.executeReview(callerConversationId, request)

    /**
     * 不追加用户消息，直接在当前会话末尾续跑一轮生成（供 patch_subagent 继续执行已批准工具 / retry_last 使用）。
     *
     * 返回启动的 Job；会话当前有任务在跑、正在等审批或已经归档时返回 null。
     */
    private fun launchDirectResumeTurn(conversationId: Uuid): Job? {
        val session = sessionManager.getOrCreate(conversationId)
        synchronized(session) {
            if (!session.state.value.isArchived && session.state.value.isAwaitingToolApproval) {
                // 审批已在 executePatch 里处理完，理论到不了这里；兜底拒绝
                return null
            }
            if (session.getJob() != null || session.state.value.isArchived) return null
            session.inbox.resume()
            session.replyMessageId.value = null
            val job = launchGenerationJob(conversationId = conversationId, keepAliveInBackground = true) {
                try {
                    ensureInitialized(session)
                    if (session.state.value.isArchived) return@launchGenerationJob
                    runTurn(session)
                    _generationDoneFlow.emit(conversationId)
                } catch (e: Exception) {
                    reportFailure(session, e, R.string.error_title_generation)
                }
            }
            session.setJob(job)
            return job
        }
    }

    // 错误状态：写入口在 ChatErrorSink，这几个名字留给聊天页、悬浮窗与 Web 路由
    private val errorSink = ChatErrorSink(context)
    val errors: StateFlow<List<ChatError>> = errorSink.state

    fun addError(
        error: Throwable,
        conversationId: Uuid? = null,
        title: String? = null,
        solution: ChatErrorSolution? = null,
    ) = errorSink.report(error, conversationId, title, solution)

    fun dismissError(id: Uuid) = errorSink.dismiss(id)

    fun clearAllErrors() = errorSink.clearAll()

    fun clearVisibleErrors(conversationId: Uuid) = errorSink.clearVisibleInConversation(conversationId)

    private val _generationDoneFlow = MutableSharedFlow<Uuid>()
    val generationDoneFlow: SharedFlow<Uuid> = _generationDoneFlow.asSharedFlow()

    // 会话被删除后发出，还开着这个会话的页面据此清空输入框（草稿和附件已经删掉了）
    private val _conversationDeletedFlow = MutableSharedFlow<Uuid>(extraBufferCapacity = 16)
    val conversationDeletedFlow: SharedFlow<Uuid> = _conversationDeletedFlow.asSharedFlow()

    fun cleanup() = runCatching { sessionManager.cleanup() }

    init {
        appScope.launch {
            backgroundShellManager.noticeEvents.collect { event ->
                postResultNotice(event.conversationId, event.key, event.notice, NoticeOrigin.BACKGROUND_SHELL)
            }
        }
    }

    private fun onSessionGenerationFinished(
        session: ConversationSession,
        cause: Throwable?,
        activity: SessionActivity?,
    ) {
        // 取消只来自停止（已自行暂停）或删除，这里再暂停会盖掉停止后用户发送时恢复的队列
        if (cause != null && cause !is CancellationException) session.inbox.pause()
        if (session.state.value.isAwaitingToolApproval) {
            session.inbox.failReplyWaiters(context.getString(R.string.chat_page_voice_tool_approval))
        }
        // 锁内只冻结结果并唤醒等待者。等待同步回执确认和跨会话投递必须放在锁外。
        val subAgentCompletion = subAgentRuntime.onSessionTurnFinished(session, cause, activity)
        appScope.launch {
            if (subAgentCompletion != null) {
                for (recipient in subAgentCompletion.pendingRecipients()) {
                    try {
                        postResultNotice(
                            conversationId = recipient,
                            key = subAgentNoticeKey(session.id, subAgentCompletion.turnId),
                            notice = UIMessagePart.Notice(
                                title = context.getString(R.string.chat_message_sub_agent_notice_title),
                                text = subAgentCompletion.result,
                            ),
                            origin = NoticeOrigin.SUB_AGENT,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "report sub agent result failed: ${session.id}", e)
                    }
                }
            }
            // 先压缩再处理收件箱：压缩任务结束时会再回到这里
            if (cause == null && compressor.launchAutoCompressIfNeeded(session) != null) {
                return@launch
            }
            dispatchInbox(session.id)
        }
    }

    // 保留 UI/Web 的入口，生命周期和状态查询统一交给 SessionManager。
    fun addConversationReference(conversationId: Uuid) {
        sessionManager.acquire(conversationId)
    }

    fun removeConversationReference(conversationId: Uuid) {
        sessionManager.release(conversationId)
    }

    fun getConversationFlow(conversationId: Uuid): StateFlow<Conversation> =
        sessionManager.getConversationFlow(conversationId)

    /** 会话的最新内容：已加载的以内存为准，否则读数据库 */
    suspend fun getConversation(conversationId: Uuid): Conversation? =
        sessionManager.get(conversationId)?.takeIf { it.isInitialized }?.state?.value
            ?: conversationRepo.getConversationById(conversationId)

    /** 会话详情里展示的请求快照：工具、系统提示词和本轮注入，按当前设置重新解析一次 */
    suspend fun buildRequestPreview(conversationId: Uuid): ChatRequestPreview =
        withContext(Dispatchers.IO) {
            val settings = settingsStore.awaitLoaded()
            val conversation = getConversation(conversationId)
                ?: error("Conversation not found: $conversationId")
            requestFactory.createPreview(settings, conversation)
        }

    fun getGenerationJobStateFlow(conversationId: Uuid): Flow<Job?> =
        sessionManager.getGenerationJobStateFlow(conversationId)

    fun getProcessingStatusFlow(conversationId: Uuid): StateFlow<String?> =
        sessionManager.getProcessingStatusFlow(conversationId)

    fun getReplyMessageIdFlow(conversationId: Uuid): StateFlow<Uuid?> =
        sessionManager.getReplyMessageIdFlow(conversationId)

    fun getGenerationStartedAtFlow(conversationId: Uuid): StateFlow<Long?> =
        sessionManager.getGenerationStartedAtFlow(conversationId)

    internal val approvals get() = sessionManager.approvals

    // A list row must not create or retain a session just to render its status.
    internal fun generationStartIfLoaded(id: Uuid): Long? = sessionManager.get(id)?.generationStartedAt?.value

    internal fun observeTaskTree(rootId: Uuid) = sessionManager.observeTaskTree(rootId, conversationRepo)

    fun getConversationJobs(): Flow<Map<Uuid, Job?>> = sessionManager.getConversationJobs()

    /** 任务槽里的任务在做什么，槽空着时是 null */
    fun getActivityFlow(conversationId: Uuid): Flow<SessionActivity?> =
        sessionManager.getActivityFlow(conversationId)

    private fun launchGenerationJob(
        conversationId: Uuid,
        keepAliveInBackground: Boolean = true,
        activity: SessionActivity = SessionActivity.Generating,
        block: suspend () -> Unit,
    ): Job {
        if (!keepAliveInBackground) return appScope.launch(start = CoroutineStart.LAZY) { block() }

        return appScope.launch(start = CoroutineStart.LAZY) {
            val generationId = Uuid.random()
            val foregroundStarted = ChatGenerationForegroundService.acquire(
                context = context,
                generationId = generationId,
                conversationId = conversationId,
                activity = activity,
            )
            try {
                block()
            } finally {
                if (foregroundStarted) {
                    ChatGenerationForegroundService.release(context, generationId)
                }
            }
        }
    }

    // ---- 初始化对话 ----

    /** 会话是否已经落库；内存里没有这个会话时按已落库处理 */
    fun isConversationPersisted(conversationId: Uuid): Boolean =
        sessionManager.snapshot().firstOrNull { it.id == conversationId }?.existsInDatabase ?: true

    /**
     * 加载会话并把当前助手切成会话所属的助手。
     * 会话还不存在时用 [assistantId] 新建（为空则用当前助手）：显式传入，避免其他会话初始化时并发改了当前助手。
     */
    suspend fun initializeConversation(conversationId: Uuid, assistantId: Uuid? = null) {
        withLoadedSession(conversationId, newConversationAssistantId = assistantId) { session ->
            settingsStore.selectAssistant(session.state.value.assistantId)
            // 上一轮被进程杀掉时留下的草稿和没来得及收尾的思考，进页面时补一次
            lifecycle.recoverInterruptedTurn(session)
        }
    }

    private suspend fun ensureInitialized(session: ConversationSession) =
        lifecycle.ensureInitialized(session)

    /** 持有会话引用并确保已加载后执行 [block]；语义见 [ConversationLifecycle.withLoaded] */
    private suspend fun <T> withLoadedSession(
        conversationId: Uuid,
        createIfMissing: Boolean = true,
        newConversationAssistantId: Uuid? = null,
        block: suspend (ConversationSession) -> T,
    ): T = lifecycle.withLoaded(conversationId, createIfMissing, newConversationAssistantId, block = block)

    // 只删上次落库时引用、这次落库不再引用的文件；只在内存里出现过的文件宁可漏删也不误删
    private fun deleteUnreferencedFiles(previous: Conversation, current: Conversation) {
        val session = sessionManager.get(current.id)
        val queuedFiles = (session?.inbox?.state?.value?.messages.orEmpty() +
            listOfNotNull(session?.submittingMessage))
            .flatMap { it.parts }.localFileUrls().map { it.toUri() }
        val retainedFiles = (current.files + queuedFiles).toSet()
        val deletedFiles = previous.files.filter { it !in retainedFiles }
        if (deletedFiles.isNotEmpty()) {
            filesManager.deleteChatFiles(deletedFiles)
            Log.w(TAG, "deleteUnreferencedFiles: $deletedFiles")
        }
    }

    // ---- 发送消息 ----

    fun getInboxFlow(conversationId: Uuid): StateFlow<InboxState> =
        sessionManager.getInboxFlow(conversationId)

    /** 删除收件箱里的一项：用户输入连同只被它引用的附件一起删，通知直接丢弃 */
    fun removeInboxItem(conversationId: Uuid, itemId: Uuid) {
        (sessionManager.get(conversationId)?.inbox?.remove(itemId) as? QueuedMessage)?.let {
            subAgentRuntime.onQueuedMessageRemoved(it)
            cleanupQueuedAttachments(it)
        }
        dispatchInbox(conversationId)
    }

    fun moveQueuedMessage(conversationId: Uuid, from: Uuid, to: Uuid) {
        sessionManager.get(conversationId)?.inbox?.moveMessage(from, to)
    }

    fun beginEditQueuedMessage(conversationId: Uuid, messageId: Uuid): QueuedMessage? =
        sessionManager.get(conversationId)?.inbox?.beginEdit(messageId)

    fun finishEditQueuedMessage(
        conversationId: Uuid,
        messageId: Uuid,
        parts: List<UIMessagePart>? = null
    ) {
        sessionManager.get(conversationId)?.inbox?.finishEdit(messageId, parts)
            ?.let(::cleanupQueuedAttachments)
        dispatchInbox(conversationId)
    }

    private fun cleanupQueuedAttachments(previous: QueuedMessage) {
        val candidates = previous.parts.localFileUrls()
        if (candidates.isEmpty()) return
        appScope.launch {
            try {
                // 未打开的会话及未选中的分支也可能引用同一附件。
                val persistedReferences =
                    candidates.filter { conversationRepo.hasFileReference(it) }.toSet()
                // 数据库查询挂起期间队列可能已推进，删除前重新读取内存引用。
                val currentSessions = sessionManager.snapshot()
                val unusedFiles = unreferencedQueuedAttachmentUrls(
                    previous = previous,
                    conversations = currentSessions.map { it.state.value },
                    pendingMessages = currentSessions.flatMap {
                        it.inbox.state.value.messages + listOfNotNull(it.submittingMessage)
                    },
                ) - persistedReferences
                if (unusedFiles.isNotEmpty()) {
                    filesManager.deleteChatFiles(unusedFiles.map { it.toUri() })
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                // 无法确认引用时保留文件，避免误删。
                Log.w(TAG, "Failed to clean queued attachments", e)
            }
        }
    }

    fun resumeInbox(conversationId: Uuid) {
        val session = sessionManager.get(conversationId)
        if (session?.state?.value?.isArchived == true) return
        session?.inbox?.resume()
        dispatchInbox(conversationId)
    }

    /**
     * @param interject 强制插话：不等当前回复结束，直接打断并把这条消息插到队首（只在消息队列开启时有意义，
     * 关闭后每条消息本来就按插话处理）
     * @return 消息是否已被受理。内容为空、上下文到达 MAX 又没开自动压缩、
     * 或者队列暂停又压着旧消息时返回 false；调用方据此决定要不要把内容留着下次再送
     */
    fun sendMessage(
        conversationId: Uuid,
        content: List<UIMessagePart>,
        answer: Boolean = true,
        interject: Boolean = false,
    ): Boolean {
        if (content.isEmptyInputMessage()) return false
        val session = sessionManager.getOrCreate(conversationId)
        return synchronized(session) {
            if (session.state.value.isArchived) return@synchronized false
            errorSink.clearConversation(conversationId)
            if (session.maxContextReached(settingsStore) && !autoCompressEnabled(settingsStore, session.state.value)) {
                errorSink.reportContextLimit(conversationId)
                return@synchronized false
            }
            if (!settingsStore.settingsFlow.value.enableMessageQueue) {
                return@synchronized sendWithoutQueue(session, content, answer)
            }
            if (interject) {
                session.inbox.enqueueFirst(content, answer)
                session.inbox.resume()
                val job = session.getJob()
                if (job != null) {
                    // 取消后 onSessionGenerationFinished 会立刻派发队首
                    job.cancel()
                } else {
                    dispatchInbox(conversationId)
                }
                return@synchronized true
            }
            if (session.inbox.state.value.messages.isEmpty()) session.inbox.resume()
            session.inbox.enqueue(content, answer)
            dispatchInbox(conversationId)
            return@synchronized true
        }
    }

    /**
     * 消息队列关闭时的发送：不排队等这一轮结束。
     *
     * - 正在生成或压缩上下文：打断当前任务，立刻发（压缩随这一轮一起取消）
     * - 等工具审批：同样打断，审批中的工具会标成取消
     * - 其余情况：立即派发
     */
    private fun sendWithoutQueue(
        session: ConversationSession,
        content: List<UIMessagePart>,
        answer: Boolean,
    ): Boolean {
        val conversationId = session.id
        val inbox = session.inbox.state.value
        // 队列暂停又还压着旧消息时新消息根本派发不出去（takeNext 直接返回 null）：
        // 拒绝并把内容留在输入框里，不能假装受理
        if (inbox.paused && inbox.messages.isNotEmpty()) {
            errorSink.reportRejected(conversationId, R.string.chat_page_voice_resume_queue)
            return false
        }
        return when (decideUnqueuedSend(
            hasJob = session.getJob() != null,
            awaitingApproval = session.state.value.isAwaitingToolApproval,
        )) {
            UnqueuedSend.Interrupt -> {
                // 排在队尾：关掉队列后连发两条时顺序不能反过来，旧消息也按提交顺序先走
                session.inbox.enqueue(
                    parts = content,
                    answer = answer,
                    sentWithoutQueue = true,
                )
                session.inbox.resume()
                val job = session.getJob()
                if (job != null) {
                    // 取消后 onSessionGenerationFinished 会立刻派发队首
                    job.cancel()
                } else {
                    dispatchInbox(conversationId)
                }
                true
            }

            UnqueuedSend.Dispatch -> {
                if (session.inbox.state.value.messages.isEmpty()) session.inbox.resume()
                session.inbox.enqueue(content, answer)
                dispatchInbox(conversationId)
                true
            }
        }
    }

    /** Enqueue immediately; the result belongs to this item even after edits or later turns. */
    fun enqueueVoiceMessage(conversationId: Uuid, text: String): Deferred<String?> {
        val session = sessionManager.getOrCreate(conversationId)
        val reply = CompletableDeferred<String?>()
        synchronized(session) {
            check(!session.state.value.isArchived) { context.getString(R.string.chat_archived_read_only) }
            check(text.isNotBlank()) { context.getString(R.string.chat_page_voice_empty) }
            check(!session.inbox.state.value.paused || session.inbox.state.value.messages.isEmpty()) {
                context.getString(R.string.chat_page_voice_resume_queue)
            }
            check(!session.maxContextReached(settingsStore)) {
                context.getString(R.string.chat_page_context_limit_reached)
            }
            // 关闭队列时语音同样不许排队：生成中、等审批都和打字发送一样直接打断
            val queueEnabled = settingsStore.settingsFlow.value.enableMessageQueue
            if (!queueEnabled) {
                session.inbox.enqueue(
                    parts = listOf(UIMessagePart.Text(text)),
                    reply = reply,
                    sentWithoutQueue = true,
                )
                session.inbox.resume()
                val job = session.getJob()
                if (job != null) {
                    // 取消后 onSessionGenerationFinished 会立刻派发队首
                    job.cancel()
                } else {
                    dispatchInbox(conversationId)
                }
                return reply
            }
            check(!session.state.value.isAwaitingToolApproval) {
                context.getString(R.string.chat_page_voice_tools_before_resume)
            }
            if (session.inbox.state.value.messages.isEmpty()) session.inbox.resume()
            session.inbox.enqueue(listOf(UIMessagePart.Text(text)), reply = reply)
            dispatchInbox(conversationId)
        }
        return reply
    }

    /** 正在生成时留待工具批次结束，空闲时开一轮。已读/重复投递不再触发调度。 */
    private fun postResultNotice(
        conversationId: Uuid,
        key: String,
        notice: UIMessagePart.Notice,
        origin: NoticeOrigin,
    ) {
        val session = sessionManager.getOrCreate(conversationId)
        if (session.state.value.isArchived) return
        if (session.inbox.postResult(key, notice, origin)) dispatchInbox(conversationId)
    }

    /**
     * 加入一条引导。
     *
     * 单轮的在下一个工具间隙插一次就从收件箱删掉；多轮的每一批工具之后都会再插一次，直到 [removeGuidance]。
     * 生成中加进去的，这一轮的下一步就能看到；空闲时加进去的，等下一轮真正跑起工具再插——
     * 它管的是「跑到一半改方向」，不是「代替下一条消息」。
     */
    fun addGuidance(
        conversationId: Uuid,
        content: String,
        title: String = "",
        mode: GuidanceMode = GuidanceMode.SINGLE,
    ) {
        if (content.isBlank()) return
        val session = sessionManager.getOrCreate(conversationId)
        if (session.state.value.isArchived) return
        session.inbox.addGuidance(
            Guidance(title = title.trim(), content = content.trim(), mode = mode),
        )
    }

    fun setGuidanceMode(conversationId: Uuid, guidanceId: Uuid, mode: GuidanceMode) {
        sessionManager.getOrCreate(conversationId).inbox.setGuidanceMode(guidanceId, mode)
    }

    fun removeGuidance(conversationId: Uuid, guidanceId: Uuid) {
        sessionManager.getOrCreate(conversationId).inbox.removeGuidance(guidanceId)
    }

    /**
     * 这一批要插进本轮的合成工具调用。
     *
     * 通知排在最前，清单居中，引导排在最后——模型最后读到的是用户新给的指令。
     * 清单按自己的间隔补当前进度，不受引导间隔约束，也不因刚调用 todo_write 而跳过；
     * 请求组装时还会用最新清单校对提醒，避免插入后用户又改了任务。
     *
     * [current] 为 null 表示这是一轮的第一步，模型还没动过手。这时只放通知，不插引导和清单：
     * 否则回答开头会凭空出现一条工具调用，而引导本来该出现在「跑到一半」的时候。
     *
     * 引导按助手上的 [guidanceInterval] 隔步插：1 是每步都插，4 是每四步插一次。
     * 步号记在合成调用的参数里，按 [UIMessage.stepCount] 的差值算；还没插过的这一步立刻插。
     * 间隔只挡多轮引导，单轮的当批就插——它只有一次机会。
     */
    private suspend fun ConversationSession.takeInjectionParts(
        current: UIMessage?,
        assistant: Assistant,
    ): List<UIMessagePart> {
        val parts = mutableListOf<UIMessagePart>()
        val takenNotices = inbox.takeNoticesWithKeys()
        if (takenNotices.isNotEmpty()) {
            subAgentRuntime.recordInjectedNoticeKeys(id, takenNotices.map { it.key })
        }
        parts += takenNotices.map { it.notice }
        if (current == null) return parts
        // 上下文超限后这一步会重装，[appendPendingParts] 会被再调一次；末尾还是上一次插进去的合成调用，
        // 说明中间没有跑过新的工具批次，这一批已经在消息里了
        if (current.parts.lastOrNull()?.isInjectedTool() == true) return parts

        val step = current.stepCount ?: 0

        // 清单：只按开关、活动项和提醒间隔判断；todo_write 的固定回执不能代替当前任务。
        if (assistant.todoRemindersOn() &&
            state.value.todos.hasActiveTodo() &&
            current.todoReminderDue(assistant.todoReminderInterval)
        ) {
            todoReminderToolPart(state.value.todos, step)?.let { parts += it }
        }

        // 引导按助手的插入间隔走；单轮的不等，它只有一次机会，当批就该生效
        val sinceLastGuidance = current.stepsSinceLastGuidance()
        val repeatingDue = sinceLastGuidance == null ||
            sinceLastGuidance >= assistant.guidanceInterval.coerceIn(1, 4)
        inbox.takeGuidances(includeRepeating = repeatingDue).forEach { guidance ->
            parts += guidanceToolPart(guidance, step)
        }
        return parts
    }

    /** 会话空闲时从收件箱开始下一轮：先发用户输入，只剩通知时单独开一轮 */
    private fun dispatchInbox(conversationId: Uuid): Job? {
        val session = sessionManager.get(conversationId) ?: return null
        synchronized(session) {
            if (session.state.value.isArchived) return null
            val canDispatch = canDispatchInbox(
                hasJob = session.getJob() != null,
                awaitingApproval = session.state.value.isAwaitingToolApproval,
                queueEnabled = settingsStore.settingsFlow.value.enableMessageQueue,
                hasUserMessage = session.inbox.state.value.messages.isNotEmpty(),
            )
            if (!canDispatch) return null
            // 队列里还有消息但已经到达 MAX: 暂停队列, 压缩上下文后可以手动恢复
            val nextMessage = session.inbox.state.value.messages.firstOrNull()
            if (nextMessage != null &&
                session.maxContextReached(settingsStore, nextMessage.subAgentModelId) &&
                !autoCompressEnabled(settingsStore, session.state.value)
            ) {
                session.inbox.pause()
                errorSink.reportContextLimit(conversationId)
                return null
            }
            return when (val next = session.inbox.takeNext() ?: return null) {
                is InboxTurn.Message -> {
                    session.submittingMessage = next.message
                    sendQueuedMessage(session, next.message)
                }

                InboxTurn.Notices -> sendQueuedNotices(session)
            }
        }
    }

    private fun sendQueuedMessage(session: ConversationSession, queued: QueuedMessage): Job {
        val conversationId = session.id
        // 新消息开始初始化前就清掉旧回复，初始化失败或任务启动前取消也不能留下旧预览。
        session.replyMessageId.value = null
        val job = launchGenerationJob(
            conversationId = conversationId,
            keepAliveInBackground = queued.answer,
        ) {
            try {
                errorSink.clearConversation(conversationId)
                ensureInitialized(session)
                // 后台入口可能在 Room 加载完成前就提交了消息。
                if (session.state.value.isArchived) {
                    queued.reply?.complete(null)
                    return@launchGenerationJob
                }
                finishInterruptedPendingTools(session)

                val assistant = settingsStore.awaitLoaded().getStoredAssistantOf(session.state.value)
                val processedContent = queued.parts.replaceUserRegexes(assistant)

                val previousIds = session.state.value.currentMessages.mapTo(HashSet()) { it.id }
                // 等待中的通知存成用户消息之前的节点：写进回复的话，重新生成时就丢了。
                // 不回复时留在收件箱，这一轮结束后单独开一轮
                val takenNotices = if (queued.answer) session.inbox.takeNoticesWithKeys() else emptyList()
                if (takenNotices.isNotEmpty()) {
                    subAgentRuntime.recordInjectedNoticeKeys(conversationId, takenNotices.map { it.key })
                }
                val notices = takenNotices.map { it.notice }
                val userMessageId = Uuid.random()
                session.update {
                    it.copy(
                        messageNodes = it.messageNodes +
                            listOfNotNull(notices.takeIf { n -> n.isNotEmpty() }?.toNoticeNode()) +
                            UIMessage(
                                id = userMessageId,
                                role = MessageRole.USER,
                                parts = processedContent,
                            ).toMessageNode(),
                    )
                }
                subAgentRuntime.onQueuedUserMessagePersisted(conversationId, userMessageId, queued.originTag)
                try {
                    if (queued.originTag != null) {
                        // 先绑定等待者，再校验排队期间可能被删除/禁用的模型；错误也走本次交接。
                        val settings = settingsStore.settingsFlow.value
                        session.update { current ->
                            val selected = queued.subAgentModelId?.let { current.withSubAgentModel(settings, it) } ?: current
                            selected.copy(subAgentState = SUB_AGENT_STATE_RUNNING)
                        }
                    }
                    session.flush()
                } finally {
                    session.submittingMessage = null
                }

                val result = if (queued.answer) runTurn(session) else null

                queued.reply?.completeWith(runCatching {
                    check(result != TurnResult.Failed) { context.getString(R.string.chat_page_voice_generation_failed) }
                    check((result as? TurnResult.Finished)?.reason !is AgentFinishReason.AwaitingApproval) {
                        context.getString(R.string.chat_page_voice_tool_approval)
                    }
                    session.state.value.currentMessages
                        .filter { it.id !in previousIds && it.role == MessageRole.ASSISTANT }
                        .joinToString("\n") { it.toText() }
                })
                // Voice owns playback, including when its observer has already left the page.
                // The ordinary autoplay collector must not read a late voice reply again.
                if (queued.reply == null) _generationDoneFlow.emit(conversationId)
            } catch (e: Exception) {
                queued.reply?.completeExceptionally(e)
                e.printStackTrace()
                reportFailure(session, e, R.string.error_title_send_message)
            }
        }
        job.invokeOnCompletion { cause ->
            if (cause != null) queued.reply?.completeExceptionally(cause)
            synchronized(session) {
                if (session.submittingMessage?.id == queued.id) {
                    session.submittingMessage = null
                    subAgentRuntime.onQueuedMessageRemoved(queued)
                }
            }
        }
        session.setJob(job)
        return job
    }

    /** 只有通知在等时开的一轮：通知存成一个 user 节点，模型的回复是它的下一个节点 */
    private fun sendQueuedNotices(session: ConversationSession): Job {
        val conversationId = session.id
        session.replyMessageId.value = null
        val job = launchGenerationJob(conversationId = conversationId) {
            try {
                // 通知来自已经开始过的会话；会话刚被删除时不能重新创建
                session.initialize(
                    load = { lifecycle.loadConversation(conversationId) },
                    create = { throw NotFoundException("Conversation not found") },
                )
                if (session.state.value.isArchived) {
                    session.inbox.discardNotices()
                    return@launchGenerationJob
                }
                // 加载前不知道是否在等审批；审批后执行完工具，这一轮会自己取走通知
                if (session.state.value.isAwaitingToolApproval) return@launchGenerationJob
                val taken = session.inbox.takeNoticesWithKeys()
                val notices = taken.map { it.notice }
                if (notices.isEmpty()) return@launchGenerationJob
                subAgentRuntime.recordInjectedNoticeKeys(conversationId, taken.map { it.key })
                session.update {
                    it.copy(
                        messageNodes = it.messageNodes + notices.toNoticeNode(),
                    )
                }
                session.flush()
                runTurn(session)
                _generationDoneFlow.emit(conversationId)
            } catch (e: NotFoundException) {
                Log.w(TAG, "sendQueuedNotices: conversation $conversationId not found, dropping notices")
                session.inbox.discardNotices()
            } catch (e: Exception) {
                reportFailure(session, e, R.string.error_title_generation)
            }
        }
        session.setJob(job)
        return job
    }

    private fun List<UIMessagePart.Notice>.toNoticeNode() =
        UIMessage(role = MessageRole.USER, parts = this).toMessageNode()

    // 发送、重新生成和审批失败时报告错误并暂停队列，排队的消息等用户处理完再继续
    private fun reportFailure(session: ConversationSession, error: Exception, @StringRes title: Int) {
        if (error is CancellationException) throw error
        session.lastTurnFailure = error
        session.inbox.pause()
        addError(error, session.id, title = context.getString(title))
    }

    // ---- 继续生成 / 重新生成消息 ----

    fun continueAtMessage(conversationId: Uuid, messageId: Uuid) {
        val session = sessionManager.getOrCreate(conversationId)
        synchronized(session) {
            if (session.getJob() != null || !session.state.value.canContinueMessage(messageId)) return
            session.replyMessageId.value = null
            val job = launchGenerationJob(conversationId = conversationId) {
                try {
                    ensureInitialized(session)
                    runTurn(session, continueMessageId = messageId)
                    _generationDoneFlow.emit(conversationId)
                } catch (e: Exception) {
                    reportFailure(session, e, R.string.error_title_generation)
                }
            }
            session.setJob(job)
        }
    }

    /** 重新生成用户消息时去掉它之后的节点再回复；重新生成助手消息时在它的节点上新开一个分支 */
    fun regenerateAtMessage(conversationId: Uuid, messageId: Uuid) {
        val session = sessionManager.getOrCreate(conversationId)
        synchronized(session) {
            if (session.state.value.isArchived) return
            val previousJob = session.getJob()
            val job = launchGenerationJob(conversationId = conversationId) {
                try {
                    previousJob?.join()
                    session.replyMessageId.value = null
                    ensureInitialized(session)
                    if (session.state.value.isArchived) return@launchGenerationJob
                    val node = session.state.value.getMessageNodeByMessageId(messageId)
                        ?: return@launchGenerationJob
                    if (node.role == MessageRole.USER) {
                        var todosCleared = false
                        session.tryUpdate { conversation ->
                            val index = conversation.messageNodes.indexOfFirst { it.id == node.id }
                            // 查找之后这条消息被删掉了
                            if (index == -1) return@tryUpdate null
                            val keptNodes = conversation.messageNodes.take(index + 1)
                            // 截掉的消息里就有清单的来源时，清单一起清掉
                            val ownerRemoved = conversation.todosOwnerNodeId?.let { owner ->
                                keptNodes.none { it.id == owner }
                            } == true
                            if (ownerRemoved) todosCleared = true
                            conversation.copy(
                                messageNodes = keptNodes,
                                todos = if (ownerRemoved) emptyList() else conversation.todos,
                                todosOwnerNodeId = if (ownerRemoved) null else conversation.todosOwnerNodeId,
                            )
                        } ?: return@launchGenerationJob
                        session.flush()
                        // 整条保存会把库里还在的清单当成内存没同步捡回来，清空要单独落库
                        if (todosCleared) conversationRepo.updateTodos(conversationId, emptyList())
                        runTurn(session)
                    } else {
                        runTurn(session, regenerateNodeId = node.id)
                    }

                    _generationDoneFlow.emit(conversationId)
                } catch (e: Exception) {
                    reportFailure(session, e, R.string.error_title_regenerate_message)
                }
            }

            // Clear the previous reply before publishing the new job. The lazy job
            // may wait for foreground setup or cancellation before entering its body.
            session.replyMessageId.value = null
            session.setJob(job)
        }
    }

    // ---- 处理工具调用审批 ----

    fun handleToolApproval(
        conversationId: Uuid,
        toolCallId: String,
        approved: Boolean,
        reason: String = "",
        answer: String? = null,
    ) {
        val session = sessionManager.getOrCreate(conversationId)
        synchronized(session) {
            if (session.state.value.isArchived) return
            val previousJob = session.getJob()

            val hasOtherPendingTools = session.state.value.currentMessages.any { message ->
                message.getTools().any { it.isPending && it.toolCallId != toolCallId }
            }

            val job = launchGenerationJob(
                conversationId = conversationId,
                keepAliveInBackground = !hasOtherPendingTools,
            ) {
                try {
                    afterPreviousGeneration(previousJob) {
                        ensureInitialized(session)
                        if (session.state.value.isArchived) return@afterPreviousGeneration
                        val newApprovalState = when {
                            answer != null -> ToolApprovalState.Answered(answer)
                            approved -> ToolApprovalState.Approved
                            else -> ToolApprovalState.Denied(reason)
                        }

                        val updated = session.tryUpdate { it.withToolApproval(toolCallId, newApprovalState) }
                            ?: return@afterPreviousGeneration
                        session.flush()

                        // Only continue generation when all pending tools are handled
                        if (!updated.isAwaitingToolApproval) {
                            runTurn(session)
                        }

                        _generationDoneFlow.emit(conversationId)
                    }
                } catch (e: Exception) {
                    reportFailure(session, e, R.string.error_title_tool_approval)
                }
            }

            session.setJob(job, cancelPrevious = false)
        }
    }

    // ---- 生成回复 ----

    /**
     * 生成一轮回复：请求模型、执行工具，直到模型不再调用工具、有工具需要审批或达到步数上限。
     *
     * 默认接着当前分支的末尾回复；[regenerateNodeId] 不为空时只发送这个节点之前的消息，回复作为它的新分支。
     * 发送的最后一条是助手消息时从它继续（比如审批之后），回复写回那条消息。
     * 开了自动压缩时，工具执行完发现上下文占用达到阈值就在这里压缩，之后的步骤写进检查点后面新的一条回复。
     * 失败时报告错误、暂停消息队列并返回 [TurnResult.Failed]；取消时直接抛出。
     */
    private suspend fun runTurn(
        session: ConversationSession,
        regenerateNodeId: Uuid? = null,
        continueMessageId: Uuid? = null,
    ): TurnResult {
        session.lastTurnFailure = null
        val result = executeTurn(session, regenerateNodeId, continueMessageId)
        currentCoroutineContext().ensureActive()
        val chat = session.state.value
        approvals.recordTurn(
            chat = chat,
            reason = (result as? TurnResult.Finished)?.reason,
            enabled = settingsStore.settingsFlow.value.getAssistantOf(chat).enableNotification,
        )
        return result
    }

    private suspend fun executeTurn(
        session: ConversationSession,
        regenerateNodeId: Uuid?,
        continueMessageId: Uuid?,
    ): TurnResult {
        val conversationId = session.id
        // 先清理上一轮状态；确定历史后，仅为真正的续写恢复消息 ID。
        session.replyMessageId.value = null
        // 生成开始前失败时通知只用来取消 Live Update，用不到发送者名称
        var senderName = ""
        try {
            val settings = settingsStore.awaitLoaded()
            // 清掉上一轮的建议；没法继续执行的工具调用发给模型会被拒绝，先去掉。
            // 重新生成时只清理要发给模型的节点，被重新生成的节点保持原样，旧回复留作分支
            val conversation = session.tryUpdate { latest ->
                // 加载设置期间可能切换了分支。续写的中断片段只能从请求副本里去掉，
                // 不能让常规历史清理把整条回复（甚至当前分支）从会话里删掉。
                if (continueMessageId != null) {
                    if (!latest.canContinueMessage(continueMessageId)) return@tryUpdate null
                    return@tryUpdate latest.copy(chatSuggestions = emptyList())
                }
                val untilNode = regenerateNodeId
                    ?.let { nodeId -> latest.messageNodes.indexOfFirst { it.id == nodeId } }
                    ?.takeIf { it != -1 }
                    ?: latest.messageNodes.size
                val cleaned = latest.copy(chatSuggestions = emptyList()).withoutUnresumableToolCalls(untilNode)
                // 等审批期间关掉了自动审批，之前放行但还没执行的调用也要用户确认
                if (isAutoApprovalEnabled()) cleaned else cleaned.revokeAutoApprovals(regenerateNodeId)
            } ?: return TurnResult.Failed

            val requestConversation = if (continueMessageId != null) {
                conversation.forContinuation(continueMessageId)?.withoutUnresumableToolCalls()
                    ?: return TurnResult.Failed
            } else conversation
            var target = replyTargetOf(requestConversation, regenerateNodeId)
            val receipt = TurnInjectionReceipt(target)
            // 接着上一条助手消息写时就是它，否则等第一次输出。要在 createContext 之前换掉，
            // 它会挂起也可能失败，期间或失败后不能还指着上一轮的回复
            session.replyMessageId.value = target.continuedMessageId
            // 中途压缩把检查点插在回复之后；重新生成较早的消息时后面还有别的节点，不压缩
            val canCompress = regenerateNodeId == null ||
                conversation.messageNodes.lastOrNull()?.id == regenerateNodeId

            val turn = requestFactory.createContext(
                settings, conversation, history = target.history, onReturnContent = session.subAgentReturnSink(currentCoroutineContext().job),
            )
            senderName = if (turn.assistant.useAssistantAvatar) {
                turn.assistant.name.ifEmpty { context.getString(R.string.assistant_page_default_assistant) }
            } else {
                turn.model.displayName
            }
            warnIfToolsUnavailable(turn, settings.providers, conversationId)

            // 清单和引导的开关、间隔按最新设置走：一轮可能跑很久，用户中途关掉插入要当步生效。
            // 其它字段仍用 turn 的快照，避免一轮里换模型或改系统提示词
            val liveAssistant: suspend () -> Assistant = {
                settingsStore.awaitLoaded().getAssistantOf(session.state.value)
            }
            var finishReason: AgentFinishReason? = null
            // 上一段是压缩后新开的；摘要加系统提示词本身就超过阈值时再压也没用，这一轮不再压缩
            var afterCompression = false
            var compressionUseless = false
            var lastCheckpoint = TimeSource.Monotonic.markNow()
            try {
                while (true) {
                    val replyNodeId = target.nodeId
                    val history = target.history
                    val freshReply = afterCompression
                    val (request, hooks) = requestFactory.createAgent(
                        turn = turn,
                        messages = target.history,
                        processingStatus = session.processingStatus,
                        onContextPrepared = { sources ->
                            // 首次发给提供商之前就展示、保存。即使随后取消，finally 仍会兜底落库。
                            if (session.tryUpdate { receipt.prepared(it, sources) } != null) {
                                saveTurnCheckpoint(session)
                            }
                        },
                        pauseAfterTools = pause@{ message ->
                            if (!canCompress || compressionUseless) return@pause false
                            // 同一条回复只试一次，压缩失败后接着它写时不再重试
                            if (message.id == session.autoCompressedReplyId) return@pause false
                            if (!compressor.reachesAutoCompressThreshold(turn.model, turn.assistant, message.contextTokens())) {
                                return@pause false
                            }
                            if (freshReply && (message.stepCount ?: 0) <= 1) {
                                compressionUseless = true
                                return@pause false
                            }
                            true
                        },
                        reviewApprovals = { message, calls ->
                            // 接着已有回复写时 history 的最后一条是它的旧版本
                            reviewToolApprovals(session, turn, history.filter { it.id != message.id } + message, calls)
                        },
                        liveAssistant = liveAssistant,
                        // 价目表中途改了要当步生效：下一步请求的入账和消息费用都按新价目算
                        livePricing = { model ->
                            settingsStore.awaitLoaded().findModelById(model.id)?.pricing
                        },
                        // 全部完成或取消后不再贴，和轮次开始时的判断保持一致
                        liveTodos = {
                            session.state.value.todos.takeIf { it.hasActiveTodo() } ?: emptyList()
                        },
                        // 识别结果写回会话里的图片，随后落库：下一轮、重新生成、切模型后都不用再识别一次
                        onOcrResults = { results ->
                            if (session.tryUpdate { it.withOcrResults(results) } != null) {
                                session.flush()
                            }
                        },
                        // 视频识别失败这类输入错误直接弹到界面上，别只写进请求里等模型转述
                        onInputError = { error, title ->
                            addError(error, conversationId, title = title)
                        },
                        takePendingParts = { current ->
                            session.takeInjectionParts(current, liveAssistant())
                        },
                    )
                    finishReason = null
                    session.collectAgentWithToolRecovery(request, hooks, replyNodeId, receipt = receipt) { event ->
                        when (event) {
                            is AgentEvent.MessageUpdated -> {
                                // 生成过程中只有网络重试的提示会留着，收到新内容说明重试已经成功
                                session.processingStatus.value = null
                                session.update { receipt.upsertReply(it, replyNodeId, event.message) }
                                session.replyMessageId.value = event.message.id
                                // 内存更新完就把这一帧投给草稿文件：进程被杀时这一轮还能从这里恢复
                                draftStore.record(conversationId, replyNodeId, event.message)
                                // 通知等边缘副作用由 ChatNotificationManager 消费；
                                // tryEmit 不挂起，事件丢失只影响单次通知更新，不能反压生成链
                                appEventBus.tryEmit(
                                    AppEvent.ChatGenerationUpdate(conversationId, event.message, senderName)
                                )
                                // 平时等这一轮结束才落库，中途进程崩溃或被杀时整轮的操作都没了 (#2377)。
                                // 工具执行完是完整的一步，只在这里存，不会把生成到一半的内容写进库
                                if (event.message.endsWithExecutedTool() &&
                                    lastCheckpoint.elapsedNow() >= TurnCheckpointInterval
                                ) {
                                    lastCheckpoint = TimeSource.Monotonic.markNow()
                                    saveTurnCheckpoint(session)
                                }
                            }

                            is AgentEvent.Retrying -> {
                                logRetry(event.attempt)
                                session.processingStatus.value = retryStatus(event.attempt)
                            }

                            AgentEvent.ReviewingApprovals -> if (isAutoApprovalEnabled()) {
                                session.processingStatus.value =
                                    context.getString(R.string.chat_page_auto_approval_reviewing)
                            }

                            is AgentEvent.Finished -> {
                                Log.i(TAG, "runTurn: finished (${event.reason})")
                                finishReason = event.reason
                            }
                        }
                    }
                    when (finishReason) {
                        AgentFinishReason.Paused -> {
                            afterCompression = compressor.compressMidTurn(session)
                            // 压缩成功：检查点在末尾，新开一条回复；失败：接着刚才那条回复写
                            target = replyTargetOf(session.state.value, regenerateNodeId = null)
                            session.replyMessageId.value = target.continuedMessageId
                        }

                        // 输出被上下文挤占截断：压缩历史后重试这一轮，模型从摘要继续写完
                        AgentFinishReason.Truncated -> {
                            // 压缩后新开的回复又被截断，或压缩失败：上下文没有可压的了，保留当前回复结束
                            if (afterCompression || !compressor.compressMidTurn(session)) break
                            afterCompression = true
                            target = replyTargetOf(session.state.value, regenerateNodeId = null)
                            session.replyMessageId.value = target.continuedMessageId
                        }

                        else -> break
                    }
                }
            } finally {
                withContext(NonCancellable) {
                    session.processingStatus.value = null
                    // 可能被取消了，或者意外结束，兜底保存
                    val finished = session.finishGeneration()
                    // 成功、失败、取消都走这里：内容已经落库，草稿留着只会被下次打开当成更新的一份恢复出来
                    draftStore.clear(conversationId)
                    // 生成结束：取消 Live Update 通知，后台时发送完成通知
                    appEventBus.emit(
                        AppEvent.ChatGenerationEnded(
                            conversationId = conversationId,
                            senderName = senderName,
                            contentPreview = finished.currentMessages.lastOrNull()
                                ?.toText()?.take(50)?.trim() ?: "",
                        )
                    )
                }
            }

            val reason = checkNotNull(finishReason)
            // 等待审批时这一轮还没结束，标题、建议和记忆整理等审批之后再做
            if (reason !is AgentFinishReason.AwaitingApproval) {
                sessionManager.launchWithSession(conversationId) { generateTitle(conversationId) }
                sessionManager.launchWithSession(conversationId) { generateSuggestion(conversationId) }
                if (turn.assistant.enableMemory) memoryConsolidationScheduler.onTurnFinished(session.state.value)
            }
            return TurnResult.Finished(reason)
        } catch (e: CancellationException) {
            appEventBus.tryEmit(AppEvent.ChatGenerationEnded(conversationId, senderName, null))
            throw e
        } catch (e: InvalidMcpServerNamesException) {
            session.inbox.pause()
            val failure = IllegalStateException(
                context.getString(R.string.error_mcp_invalid_server_name, e.names.joinToString(", "))
            )
            session.lastTurnFailure = failure
            addError(
                error = failure,
                conversationId = conversationId,
            )
            return TurnResult.Failed
        } catch (e: Exception) {
            // 兜底取消 Live Update 通知（生成开始前失败时上面的 finally 不会执行）
            appEventBus.tryEmit(AppEvent.ChatGenerationEnded(conversationId, senderName, null))
            session.inbox.pause()
            session.lastTurnFailure = e
            e.printStackTrace()
            addError(e, conversationId, title = context.getString(R.string.error_title_generation))
            Logging.log(TAG, "runTurn: $e")
            Logging.log(TAG, e.stackTraceToString())
            return TurnResult.Failed
        } catch (e: OutOfMemoryError) {
            session.lastTurnFailure = IllegalStateException("Out of memory while building the request")
            // 组装请求体时一次性分配上百 MB（多张大图的 base64）会 OOM。它不是 Exception，
            // 不接住就只会落到 AppScope 打日志，界面看不到任何错误 (#2365)。
            // 抛出后那块大分配已随栈展开释放，可以继续运行
            appEventBus.tryEmit(AppEvent.ChatGenerationEnded(conversationId, senderName, null))
            session.inbox.pause()
            Log.e(TAG, "runTurn: out of memory", e)
            Logging.log(TAG, "runTurn: $e")
            addError(
                IllegalStateException(
                    "Out of memory while building the request. The conversation likely contains too many " +
                        "or too large images; remove some of them or start a new conversation.",
                    e
                ),
                conversationId,
                title = context.getString(R.string.error_title_generation)
            )
            return TurnResult.Failed
        }
    }

    // 每次都读最新的开关：生成到一半关掉后，后面的工具调用要立刻恢复手动审批
    private fun isAutoApprovalEnabled(): Boolean = settingsStore.settingsFlow.value.enableToolAutoApproval

    /** 自动审批开启时让快速模型审核工具调用，审核失败时报告错误，全部留给用户审批 */
    private suspend fun reviewToolApprovals(
        session: ConversationSession,
        turn: ChatTurnContext,
        messages: List<UIMessage>,
        calls: List<UIMessagePart.Tool>,
    ): Map<String, ApprovalReview> {
        if (!isAutoApprovalEnabled()) return emptyMap()
        return try {
            val reviews = toolApprovalReviewer.review(turn, messages, calls)
            // 审核期间可能刚被关掉
            if (isAutoApprovalEnabled()) reviews else emptyMap()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to review tool approvals for ${session.id}", e)
            addError(
                error = e,
                conversationId = session.id,
                title = context.getString(R.string.error_title_auto_approval),
                solution = ChatErrorSolution.CheckFastModelSettings,
            )
            emptyMap()
        }
    }

    // 中途落库只是多一层保险，失败了不影响这一轮继续，结束时还会再存一次
    private suspend fun saveTurnCheckpoint(session: ConversationSession) {
        try {
            session.flush()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save turn checkpoint for ${session.id}", e)
        }
    }

    // 模型不支持工具调用时，搜索和 MCP 工具都不会生效，提醒一下
    private fun warnIfToolsUnavailable(
        turn: ChatTurnContext,
        providers: List<ProviderSetting>,
        conversationId: Uuid,
    ) {
        if (ModelAbility.TOOL in turn.model.abilities) return
        if (shouldUseExternalWebSearch(turn.assistant, turn.model, providers) ||
            mcpManager.getAllAvailableTools(turn.assistant).isNotEmpty()
        ) {
            addError(
                IllegalStateException(context.getString(R.string.tools_warning)),
                conversationId,
                title = context.getString(R.string.error_title_tool_unavailable)
            )
        }
    }

    private fun logRetry(attempt: RetryAttempt) {
        Log.w(
            TAG,
            "Provider request failed, retrying in ${attempt.delay} (${attempt.retry}/${attempt.maxRetries})",
            attempt.cause,
        )
    }

    private fun retryStatus(attempt: RetryAttempt): String {
        val cause = attempt.cause
        val reason = when {
            cause.isAdmissionTimeout() -> R.string.chat_generation_provider_busy
            cause is UnknownHostException -> R.string.chat_generation_network_unknown_host
            cause is SocketTimeoutException -> R.string.chat_generation_network_timeout
            cause is ConnectException || cause is NoRouteToHostException -> R.string.chat_generation_network_unreachable
            else -> R.string.chat_generation_network_disconnected
        }
        return context.getString(
            R.string.chat_generation_network_retrying,
            context.getString(reason),
            attempt.retry,
            attempt.maxRetries,
        )
    }

    private suspend fun finishInterruptedPendingTools(session: ConversationSession) {
        session.tryUpdate { it.cancelInterruptedTools() }
        session.flush()
    }

    // ---- 生成标题 ----

    suspend fun generateTitle(
        conversationId: Uuid,
        force: Boolean = false
    ): Unit = withContext(Dispatchers.IO) {
        withLoadedSession<Unit>(conversationId) { session ->
            val incarnation = session.incarnation
            val conversation = session.state.value
            if (conversation.isArchived) return@withLoadedSession
            if (!force && conversation.title.isNotBlank()) return@withLoadedSession

            val settings = settingsStore.awaitLoaded()
            // 关掉自动生成后只跳过对话结束时的自动调用，手动重新生成照常执行
            if (!force && !settings.enableAutoTitle) return@withLoadedSession

            runCatching {
                val title = metaGenerator.generateTitle(settings, conversation)
                // 只写标题这一列：这时可能已经在生成下一轮，不能把还没生成完的内容一起落库。
                // 写锁内再比一次，不能用迟到的自动标题覆盖用户刚保存的标题。
                session.updateMetadata(
                    transform = { latest ->
                        if (latest.title == conversation.title) latest.copy(title = title) else null
                    },
                    persist = { conversationRepo.updateTitle(conversationId, title) },
                    expectedIncarnation = incarnation,
                )
            }.onFailure {
                it.printStackTrace()
                addError(
                    error = it,
                    conversationId = conversationId,
                    title = context.getString(R.string.error_title_generate_title),
                    solution = ChatErrorSolution.CheckFastModelSettings,
                )
            }
        }
    }

    // ---- 生成建议 ----

    private suspend fun generateSuggestion(conversationId: Uuid): Unit = withContext(Dispatchers.IO) {
        sessionManager.withSession<Unit>(conversationId) { session ->
            runCatching {
                val settings = settingsStore.awaitLoaded()
                if (!settings.enableSuggestion) return@runCatching

                // 上一轮的建议在这一轮开始时已经清掉了
                ensureInitialized(session)
                if (session.state.value.isArchived) return@runCatching
                val incarnation = session.incarnation
                val suggestions = metaGenerator.generateSuggestions(settings, session.state.value)
                    ?: return@runCatching

                // 只写建议这一列，理由同标题
                session.updateMetadata(
                    transform = { it.copy(chatSuggestions = suggestions) },
                    persist = { conversationRepo.updateChatSuggestions(conversationId, suggestions) },
                    expectedIncarnation = incarnation,
                )
            }.onFailure {
                it.printStackTrace()
            }
        }
    }

    // ---- 压缩对话历史 ----

    /**
     * 手动压缩：把上一个检查点之后、最近 [keepRecentMessages] 条之前的消息压成摘要检查点。
     *
     * [keepRecentMessages] 为 0 时压缩全部消息，请求和上一轮对话前缀一致，缓存命中最好；
     * 大于 0 时最近的这些消息不参与压缩、留在检查点之后，对话已经超出模型上下文、整段发不出去时用来缩小压缩请求。
     */
    suspend fun compressConversation(
        conversationId: Uuid,
        additionalPrompt: String,
        keepRecentMessages: Int = 0,
    ): Result<Unit> = try {
        withLoadedSession<Unit>(conversationId) { session ->
            val result = CompletableDeferred<Unit>()
            val job = synchronized(session) {
                // 生成中的回复还没写完，压缩不到它，检查点也不能插到它前面。
                // 等审批时允许压缩：保留区可以把待审批的工具留在检查点之后
                check(!session.state.value.isArchived) { context.getString(R.string.chat_archived_read_only) }
                check(session.getJob() == null) { context.getString(R.string.chat_page_compress_blocked_generating) }
                compressor.launchCompressionJob(
                    session = session,
                    additionalPrompt = additionalPrompt,
                    keepRecentMessages = keepRecentMessages,
                    clearSuggestions = true,
                ) { outcome -> result.completeWith(outcome) }
            }
            try {
                result.await()
            } catch (e: CancellationException) {
                // 压缩弹窗取消时调用方被取消，压缩任务跟着取消
                job.cancel()
                throw e
            }
        }
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    // ---- 聊天页配置 ----

    /**
     * 聊天页对助手的修改：会话持有的字段只改当前会话，其余写回助手设置。
     *
     * @param update 接收会话视角下的助手，返回修改后的助手
     */
    suspend fun updateChatAssistant(conversationId: Uuid, update: (Assistant) -> Assistant) {
        withLoadedSession(conversationId) { session ->
            val settings = settingsStore.awaitLoaded()
            val conversation = session.state.value
            if (conversation.isArchived) return@withLoadedSession
            val stored = settings.getStoredAssistantOf(conversation)
            val current = settings.getAssistantOf(conversation)
            // 文件夹接管的只是「这个分组用哪组工作区」，不是会话自己的绑定：
            // 界面里那份助手带着文件夹的覆盖，写回前还原，离开文件夹后会话才不会留着上一个分组的工作区
            val folderBinding = folderRepository.workspaceBindingOf(conversation)
            val requested = update(current.withWorkspaceBinding(folderBinding))
            // 界面传回来的带着文件夹覆盖的工作区集合不算会话自己的绑定，写回 config 前还原；
            // 但裁剪目录绑定时要按这次实际生效的工作区来，免得误删继承来的目录
            val effectiveBoundIds = if (folderBinding.isEmpty) requested.allWorkspaceIds else folderBinding.ids
            val updated = if (folderBinding.isEmpty) {
                requested
            } else {
                requested.copy(workspaceId = current.workspaceId, workspaceIds = current.workspaceIds)
            }
            val assistant = updated.withoutConversationFields(conversation, stored)
            val applied = session.updateMetadata(
                transform = { it.withAssistantUpdate(updated, settings, effectiveBoundIds) },
                persist = conversationRepo::updateConversationConfig,
            )
            if (applied && assistant != stored) {
                settingsStore.update { latest ->
                    latest.copy(assistants = latest.assistants.map { if (it.id == assistant.id) assistant else it })
                }
            }
        }
    }

    /** 列表顶部的注入编辑器同时修改会话和助手；普通聊天页开关仍保持原来的作用域。 */
    internal suspend fun updateInjectionSettings(
        conversationId: Uuid,
        assistantId: Uuid,
        change: (Assistant) -> Assistant,
    ) {
        withLoadedSession(conversationId) { session ->
            settingsStore.awaitLoaded()
            var snapshotChanged = false
            session.updateMetadata(
                transform = { current ->
                    // 排队等写锁时可能已经开始生成、移动会话或删除助手。不能退回当前选中的助手。
                    if (session.getJob() != null) return@updateMetadata null
                    val stored = settingsStore.settingsFlow.value.getAssistantById(assistantId)
                        ?: return@updateMetadata null
                    val next = current.withInjectionUpdate(stored, change) ?: return@updateMetadata null
                    snapshotChanged = next !== current
                    next
                },
                persist = { updated ->
                    // 只对最新助手做同一项增删。新会话或仅改助手字段时，不写会话配置列。
                    withContext(NonCancellable) {
                        settingsStore.updateAssistant(assistantId, change)
                        if (snapshotChanged) conversationRepo.updateConversationConfig(updated)
                    }
                },
            )
        }
    }

    /**
     * 切换搜索方式，传 null 的一项保持不变。
     * 模型内置搜索在会话开始前是模型自身的开关，开始后固定在会话上。
     */
    suspend fun updateChatSearch(
        conversationId: Uuid,
        enableWebSearch: Boolean? = null,
        builtInSearch: Boolean? = null,
    ) {
        withLoadedSession(conversationId) { session ->
            val conversation = session.state.value
            if (conversation.isArchived) return@withLoadedSession
            if (conversation.config != null) {
                session.updateMetadata(
                    transform = {
                        it.copy(
                            config = it.config?.let { config ->
                                config.copy(
                                    enableWebSearch = enableWebSearch ?: config.enableWebSearch,
                                    builtInSearch = builtInSearch ?: config.builtInSearch,
                                )
                            }
                        )
                    },
                    persist = conversationRepo::updateConversationConfig,
                )
                return@withLoadedSession
            }
            settingsStore.update { settings ->
                val assistant = settings.getAssistantOf(conversation)
                val model = settings.getChatModelOf(conversation)
                settings.copy(
                    assistants = if (enableWebSearch == null) {
                        settings.assistants
                    } else {
                        settings.assistants.map {
                            if (it.id == assistant.id) it.copy(enableWebSearch = enableWebSearch) else it
                        }
                    },
                    providers = if (builtInSearch == null || model == null) {
                        settings.providers
                    } else {
                        settings.providers.map { provider ->
                            provider.editModel(
                                model.copy(
                                    tools = if (builtInSearch) {
                                        model.tools + BuiltInTools.Search
                                    } else {
                                        model.tools - BuiltInTools.Search
                                    }
                                )
                            )
                        }
                    },
                )
            }
        }
    }

    // 绑定目录和默认 CWD 一起按列落库；新会话先留在内存里，首条消息写入。
    // [defaultCwdRelative] 是文件区相对路径（null/空白 = 文件区根），[folders] 是环境内绝对路径集合。
    suspend fun updateWorkspaceFolders(
        conversationId: Uuid,
        workspaceId: Uuid,
        folders: Set<String>,
        defaultCwdRelative: String?,
    ) {
        withLoadedSession(conversationId) { session ->
            val settings = settingsStore.awaitLoaded()
            val conversation = session.state.value
            val primaryWorkspaceId = settings.getAssistantOf(conversation)
                .withWorkspaceBinding(folderRepository.workspaceBindingOf(conversation))
                .primaryWorkspaceId
                ?.toString()
            session.updateMetadata(
                transform = { current ->
                    current.withWorkspaceFolderSelection(
                        workspaceId = workspaceId.toString(),
                        primaryWorkspaceId = primaryWorkspaceId,
                        folders = folders,
                        defaultCwdRelative = defaultCwdRelative,
                    )
                },
                persist = conversationRepo::updateConversationConfig,
            )
        }
    }

    suspend fun updateConversationSystemPrompt(conversationId: Uuid, systemPrompt: String?) {
        updateColumn(
            conversationId = conversationId,
            transform = { it.copy(customSystemPrompt = systemPrompt) },
            persist = { conversationRepo.updateCustomSystemPrompt(conversationId, systemPrompt) },
        )
    }

    suspend fun updateTitle(conversationId: Uuid, title: String) {
        updateColumn(
            conversationId = conversationId,
            transform = { it.copy(title = title) },
            persist = { conversationRepo.updateTitle(conversationId, title) },
        )
    }

    suspend fun moveConversations(
        rows: List<Conversation>,
        assistantId: Uuid,
        folderId: Uuid?,
        newFolderName: String?,
        activeConversationId: Uuid? = null,
    ) {
        if (rows.isEmpty() || rows.any { it.isArchived }) return
        try {
            check(settingsStore.awaitLoaded().assistants.any { it.id == assistantId }) {
                context.getString(R.string.chat_page_details_no_assistant)
            }
            val destination = if (newFolderName == null) folderId else {
                val name = newFolderName.trim()
                if (name.isEmpty()) return
                folderRepository.createFolder(assistantId, name).id
            }
            for (row in rows) {
                if (row.assistantId == assistantId && row.folderId == destination) continue
                check(updateConversationFolder(row.id, assistantId, destination)) {
                    context.getString(R.string.error_title_operation)
                }
                if (row.id == activeConversationId && row.assistantId != assistantId) {
                    settingsStore.selectAssistant(assistantId)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            addError(e)
        }
    }

    /**
     * 聊天页的文件夹选择可跨助手。内存和数据库都一次更新两项归属；已落库的会话不重写消息，
     * 没内容的新会话仍留在内存中。目标已失效时保留原归属。
     */
    suspend fun updateConversationFolder(
        conversationId: Uuid,
        assistantId: Uuid,
        folderId: Uuid?,
    ): Boolean = withLoadedSession(conversationId) { session ->
        val incarnation = session.incarnation
        if (folderId != null && folderRepository.getFolderById(folderId)?.assistantId != assistantId) {
            return@withLoadedSession false
        }
        val updated = session.updateMetadata(
            transform = { it.copy(assistantId = assistantId, folderId = folderId) },
            persist = { conversation ->
                if (session.existsInDatabase) {
                    conversationRepo.updateConversationLocation(conversationId, conversation.assistantId, conversation.folderId)
                }
            },
            expectedIncarnation = incarnation,
        )
        if (updated && !session.existsInDatabase) session.flush()
        updated
    }

    /**
     * 用户在聊天页改的单列字段：已落库的会话只写这一列，生成中也不会顺带写入还没生成完的回复；
     * 还没落过库的新会话整份落库，留下记录（没有内容的新会话仍然不写）。
     */
    private suspend fun updateColumn(
        conversationId: Uuid,
        transform: (Conversation) -> Conversation,
        persist: suspend () -> Unit,
    ) {
        withLoadedSession(conversationId) { session ->
            session.updateMetadata(transform, persist = { persist() })
            if (!session.existsInDatabase) session.flush()
        }
    }

    // ---- 会话元数据 ----

    suspend fun setConversationArchived(conversationId: Uuid, archived: Boolean) {
        try {
            withLoadedSession(conversationId, createIfMissing = false) { session ->
                val changed = session.setArchived(archived) {
                    conversationRepo.updateArchiveStatus(conversationId, archived)
                }
                if (!changed) errorSink.reportRejected(conversationId, R.string.chat_archive_stop_first)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            addError(e, conversationId, title = context.getString(R.string.error_title_operation))
        }
    }

    private suspend fun updateConversationMetadata(
        conversationId: Uuid,
        transform: (Conversation) -> Conversation,
        persist: suspend (Conversation) -> Unit,
        allowArchived: Boolean = false,
    ) {
        withLoadedSession(conversationId, createIfMissing = false) { session ->
            session.updateMetadata(transform, persist, allowArchived = allowArchived)
        }
    }

    suspend fun toggleConversationPinned(conversationId: Uuid) {
        updateConversationMetadata(
            conversationId = conversationId,
            transform = { it.copy(isPinned = !it.isPinned) },
            persist = { conversationRepo.updatePinStatus(conversationId, it.isPinned) },
            allowArchived = true,
        )
    }

    suspend fun moveConversationToAssistant(conversationId: Uuid, assistantId: Uuid) {
        updateConversationMetadata(
            conversationId = conversationId,
            // 文件夹属于助手，移动后清除原助手的文件夹归属。
            transform = { it.copy(assistantId = assistantId, folderId = null) },
            persist = { conversationRepo.updateConversationLocation(conversationId, it.assistantId, folderId = null) },
        )
    }

    /**
     * 移动会话到文件夹（folderId 为 null 表示移出到未归类）。
     * 有 session 的会话先改内存，免得之后整份落库时写回旧的文件夹；没有的只改这一列，不必加载整个会话。
     */
    suspend fun moveConversationToFolder(conversationId: Uuid, folderId: Uuid?) {
        if (sessionManager.get(conversationId) == null) {
            conversationRepo.updateConversationFolderId(conversationId, folderId)
            // 写库期间页面可能刚好打开了这个会话，加载时读到的可能是旧值，再同步一次内存
            if (sessionManager.get(conversationId) == null) return
        }
        updateConversationMetadata(
            conversationId = conversationId,
            transform = { it.copy(folderId = folderId) },
            persist = { conversationRepo.updateConversationFolderId(conversationId, folderId) },
        )
    }

    /**
     * 还没开始的新会话跟随抽屉里选中的文件夹，首次落库时归入；已经落库的会话不受影响，移动走 [moveConversationToFolder]。
     */
    suspend fun updateDraftConversationFolder(conversationId: Uuid, folderId: Uuid?) {
        val folder = folderId?.let { folderRepository.getFolderById(it) }
        withLoadedSession(conversationId) { session ->
            session.updateDraft { latest ->
                // 文件夹属于助手：已被删除或不属于会话的助手时不归入
                val target = folder?.takeIf { it.assistantId == latest.assistantId }?.id
                if (latest.folderId == target) latest else latest.copy(folderId = target)
            }
        }
    }

    /**
     * 文件夹内是否存在正在生成回复的会话。
     * 仅活跃 session 可能在生成；内存态 folderId 为权威（移动会先同步内存态）。
     */
    fun hasGeneratingConversationInFolder(folderId: Uuid): Boolean {
        return sessionManager.snapshot().any { it.isGenerating && it.state.value.folderId == folderId }
    }

    /**
     * 删除文件夹（folder_id 归属会被清空，会话本身保留）。
     * 已加载的会话先改内存再删库，之后落库不会写回已删除的文件夹。
     */
    suspend fun deleteFolder(folderId: Uuid) {
        sessionManager.snapshot()
            .filter { it.isInitialized && it.state.value.folderId == folderId }
            .forEach { session ->
                // 这一列由下面删文件夹时统一清空，这里只改内存，不让会话因此变成有未落库的修改
                session.updateMetadata(
                    transform = { if (it.folderId == folderId) it.copy(folderId = null) else it },
                    allowArchived = true,
                    persist = {},
                )
            }
        folderRepository.deleteFolder(folderId)
    }

    // ---- 删除会话 ----

    /**
     * 删除会话：停掉生成后在会话的写锁内删库，内存换成一个还没落过库的新会话。
     * 还停在这个会话上的页面看到的是空会话，之后再发消息会新建记录，不会写回已删除的那条。
     */
    suspend fun deleteConversation(conversationId: Uuid) {
        val session = sessionManager.getOrCreate(conversationId)
        // 正在生成的这一轮必须先停掉：否则它会把内容写回刚被清空的会话，甚至把会话重新落库
        val jobs = synchronized(session) {
            session.inbox.pause()
            session.cancelJobs()
        }
        jobs.forEach { job -> runCatching { job.join() } }
        discardQueuedMessages(session)
        session.replace(lifecycle.newConversation(conversationId), existsInDatabase = false) { previous ->
            conversationRepo.getConversationById(conversationId)?.let { conversationRepo.deleteConversation(it) }
            // 数据库那份不知道只在内存里出现过的附件
            previous?.let { filesManager.deleteChatFiles(it.files) }
        }
        approvals.forget(conversationId)
        // 会话没了草稿也没用了，否则同一个 id 再打开会恢复出已经删掉的内容
        draftStore.clear(conversationId)
        lifecycle.forgetDraftRestore(conversationId)
        sessionManager.removeIfIdle(session)
        chatDraftStore.discard(conversationId)
        _conversationDeletedFlow.emit(conversationId)
        // 后台命令随会话一起终止, 撤销删除也不会恢复; 终止要等宽限期, 不阻塞删除
        appScope.launch { backgroundShellManager.killConversation(conversationId) }
    }

    suspend fun deleteConversationsOfAssistant(assistantId: Uuid) {
        val persisted = conversationRepo.getConversationsOfAssistant(assistantId).first().map { it.id }
        val loaded = sessionManager.snapshot()
            .filter { it.isInitialized && it.state.value.assistantId == assistantId }
            .map { it.id }
        (persisted + loaded).distinct().forEach { deleteConversation(it) }
    }

    private fun discardQueuedMessages(session: ConversationSession) {
        session.inbox.pause()
        session.inbox.state.value.messages.forEach { queued ->
            (session.inbox.remove(queued.id) as? QueuedMessage)?.let {
                subAgentRuntime.onQueuedMessageRemoved(it)
                cleanupQueuedAttachments(it)
            }
        }
        session.inbox.discardNotices()
    }

    // ---- 翻译消息 ----

    fun translateMessage(
        conversationId: Uuid,
        message: UIMessage,
        targetLanguage: Locale
    ) {
        appScope.launch(Dispatchers.IO) {
            sessionManager.withSession<Unit>(conversationId) { session ->
                try {
                    ensureInitialized(session)
                    if (session.state.value.isArchived) return@withSession
                    val settings = settingsStore.awaitLoaded()

                    val messageText = message.parts.filterIsInstance<UIMessagePart.Text>()
                        .joinToString("\n\n") { it.text }
                        .trim()

                    if (messageText.isBlank()) return@withSession

                    val loadingText = context.getString(R.string.translating)
                    session.update { it.withTranslation(message.id, loadingText) }

                    translationHandler.translateText(
                        settings = settings,
                        sourceText = messageText,
                        targetLanguage = targetLanguage
                    ) { translatedText ->
                        session.update { it.withTranslation(message.id, translatedText) }
                    }.collect()

                    session.flush()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    if (session.isInitialized) session.update { it.withTranslation(message.id, null) }
                    addError(e, conversationId, title = context.getString(R.string.error_title_translate_message))
                }
            }
        }
    }

    suspend fun clearTranslationField(conversationId: Uuid, messageId: Uuid) {
        lifecycle.mutate(conversationId) { it.withTranslation(messageId, null) }
    }

    // ---- 消息操作 ----

    suspend fun editMessage(
        conversationId: Uuid,
        messageId: Uuid,
        parts: List<UIMessagePart>
    ) {
        if (parts.isEmptyInputMessage()) return
        val settings = settingsStore.awaitLoaded()

        lifecycle.mutate(conversationId) { conversation ->
            conversation.editMessage(messageId, parts.replaceUserRegexes(settings.getStoredAssistantOf(conversation)))
        }
    }

    /** [fromLastCheckpoint] 为 true 时不带最近一次压缩之前的消息，见 [fork] */
    suspend fun forkConversationAtMessage(
        conversationId: Uuid,
        messageId: Uuid,
        fromLastCheckpoint: Boolean = false,
    ): Conversation {
        val source = withLoadedSession(conversationId) { it.state.value }
        val existingTitles = conversationRepo.getTitlesOfAssistant(source.assistantId)
        val fork = source.fork(messageId, existingTitles, fromLastCheckpoint, copyFile = ::copyChatFile)
            ?: throw NotFoundException("Message not found")
        // 新会话直接落库，打开时再从数据库加载
        val forkConversation = conversationStore.prepareWrite()(fork)
        conversationRepo.insertConversation(forkConversation)
        memoryConsolidationScheduler.onConversationForked(forkConversation)
        return forkConversation
    }

    private fun copyChatFile(url: String): String =
        filesManager.createChatFilesByContents(listOf(url.toUri())).firstOrNull()?.toString() ?: url

    suspend fun selectMessageNode(
        conversationId: Uuid,
        nodeId: Uuid,
        selectIndex: Int
    ) {
        lifecycle.mutate(conversationId) { conversation ->
            val targetNode = conversation.messageNodes.firstOrNull { it.id == nodeId }
                ?: throw NotFoundException("Message node not found")
            if (selectIndex !in targetNode.messages.indices) {
                throw BadRequestException("Invalid selectIndex")
            }
            if (targetNode.selectIndex == selectIndex) return@mutate conversation
            conversation.selectBranch(nodeId, selectIndex)
        }
    }

    // 收藏记录在单独的表里，节点上的标记只用于显示，不需要落库
    suspend fun setNodeFavorite(conversationId: Uuid, nodeId: Uuid, favorite: Boolean) {
        val session = sessionManager.get(conversationId)?.takeIf { it.isInitialized } ?: return
        session.updateMetadata(transform = { it.withNodeFavorite(nodeId, favorite) }, persist = {})
    }

    suspend fun deleteMessage(
        conversationId: Uuid,
        messageId: Uuid,
        failIfMissing: Boolean = true,
    ) {
        var todosCleared = false
        lifecycle.mutate(conversationId) { conversation ->
            val nodeId = conversation.getMessageNodeByMessageId(messageId)?.id
            val updated = conversation.deleteMessage(messageId)
                ?: if (failIfMissing) throw NotFoundException("Message not found") else conversation
            // 清单是这条消息写下的，消息没了清单也就没有来源
            if (nodeId != null && nodeId == updated.todosOwnerNodeId) {
                todosCleared = true
                updated.copy(todos = emptyList(), todosOwnerNodeId = null)
            } else {
                updated
            }
        }
        // 整条保存会把库里还在的清单当成内存没同步捡回来，清空要单独落库
        if (todosCleared) conversationRepo.updateTodos(conversationId, emptyList())
    }

    suspend fun deleteMessage(
        conversationId: Uuid,
        message: UIMessage,
    ) {
        deleteMessage(conversationId, message.id, failIfMissing = false)
    }

    // 不清理会话缓存
    suspend fun stopGeneration(conversationId: Uuid) {
        val session = sessionManager.get(conversationId) ?: return
        val jobs = synchronized(session) {
            session.inbox.pause()
            session.cancelJobs()
        }
        if (jobs.isEmpty()) return
        jobs.forEach { it.join() }
        if (session.isInitialized) finishInterruptedPendingTools(session)
        draftStore.clear(conversationId)
    }
}

// 一批工具按顺序执行，最后一个有了结果就是都执行完了；模型开始回复后末尾是新内容，不再成立
private fun UIMessage.endsWithExecutedTool(): Boolean =
    (parts.lastOrNull() as? UIMessagePart.Tool)?.isExecuted == true
