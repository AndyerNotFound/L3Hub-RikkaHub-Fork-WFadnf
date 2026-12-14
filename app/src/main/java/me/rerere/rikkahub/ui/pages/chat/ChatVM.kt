package me.rerere.rikkahub.ui.pages.chat

import android.app.Application
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.isEmptyInputMessage
import me.rerere.rikkahub.AppScope
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.ChatRequestPreview
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.files.ChatDraftStore
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.ChatDraft
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.Folder
import me.rerere.rikkahub.data.model.Guidance
import me.rerere.rikkahub.data.model.GuidanceMode
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.data.model.NodeFavoriteTarget
import me.rerere.rikkahub.data.model.TodoItem
import me.rerere.rikkahub.data.model.WorkspaceBinding
import me.rerere.rikkahub.data.model.getAssistantOf
import me.rerere.rikkahub.data.model.getChatModelOf
import me.rerere.rikkahub.data.model.withWorkspaceBinding
import me.rerere.rikkahub.data.repository.FavoriteRepository
import me.rerere.rikkahub.data.repository.FolderRepository
import me.rerere.rikkahub.service.BackgroundShellManager
import me.rerere.rikkahub.service.BackgroundShellTask
import me.rerere.rikkahub.service.ChatError
import me.rerere.rikkahub.service.ChatService
import me.rerere.rikkahub.service.SessionActivity
import me.rerere.rikkahub.service.visibleInConversation
import me.rerere.rikkahub.IM_MODE_PREFERENCE
import me.rerere.rikkahub.ui.hooks.ChatInputState
import me.rerere.rikkahub.ui.hooks.readBooleanPreference
import me.rerere.rikkahub.ui.hooks.readStringPreference
import me.rerere.rikkahub.ui.hooks.writeStringPreference
import me.rerere.rikkahub.utils.UiState
import me.rerere.rikkahub.utils.UpdateChecker
import me.rerere.rikkahub.web.ApiException
import java.util.Locale
import kotlin.uuid.Uuid

private const val TAG = "ChatVM"
private const val DRAFT_SAVE_DEBOUNCE_MS = 300L

class ChatVM(
    id: String,
    // 会话还不存在时用这个助手新建，为空则用当前助手
    private val assistantId: String?,
    private val context: Application,
    private val settingsStore: SettingsStore,
    private val chatService: ChatService,
    val updateChecker: UpdateChecker,
    private val filesManager: FilesManager,
    private val favoriteRepository: FavoriteRepository,
    private val folderRepository: FolderRepository,
    private val backgroundShellManager: BackgroundShellManager,
    private val draftStore: ChatDraftStore,
    private val appScope: AppScope,
) : ViewModel() {
    private val _conversationId: Uuid = Uuid.parse(id)
    val conversation: StateFlow<Conversation> = chatService.getConversationFlow(_conversationId)
    // 首帧的占位会话还没有归档标记，不应提前挂载可编辑输入栏。
    var conversationReady by mutableStateOf(false)
        private set
    var chatListInitialized by mutableStateOf(false) // 聊天列表是否已经滚动到底部

    // 聊天输入状态 - 保存在 ViewModel 中避免 TransactionTooLargeException
    val inputState = ChatInputState()

    // 草稿恢复完成前不保存，否则空输入框会覆盖掉磁盘上的草稿；值为是否恢复出了草稿
    private val draftRestored = CompletableDeferred<Boolean>()
    private var savedDraft = ChatDraft()
    private var incomingContentHandled = false

    val voiceSession = VoiceSessionController(viewModelScope, context::getString) {
        chatService.enqueueVoiceMessage(_conversationId, it)
    }

    // 异步任务 (从ChatService获取，响应式)
    val conversationJob: StateFlow<Job?> =
        chatService
            .getGenerationJobStateFlow(_conversationId)
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val generationStartedAt = chatService.getGenerationStartedAtFlow(_conversationId)
    val replyMessageId: StateFlow<Uuid?> = chatService.getReplyMessageIdFlow(_conversationId)

    val sessionActivity: StateFlow<SessionActivity?> =
        chatService
            .getActivityFlow(_conversationId)
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val processingStatus: StateFlow<String?> =
        chatService
            .getProcessingStatusFlow(_conversationId)

    val conversationJobs = chatService
        .getConversationJobs()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    @OptIn(FlowPreview::class)
    private fun launchDraftSync() = viewModelScope.launch {
        chatService.initializeConversation(_conversationId, assistantId?.let { Uuid.parse(it) })
        conversationReady = true
        draftRestored.complete(restoreDraft())
        launch {
            chatService.conversationDeletedFlow.collect { id ->
                if (id != _conversationId) return@collect
                // 草稿文件和附件已经随会话删掉了，这里只清内存
                savedDraft = ChatDraft()
                inputState.clearInput()
            }
        }
        snapshotFlow { inputState.toDraft() }
            .onEach { draftStore.publishEditing(_conversationId, it) }
            .debounce(DRAFT_SAVE_DEBOUNCE_MS)
            .collect { saveDraft(it) }
    }

    init {
        // 添加对话引用
        chatService.addConversationReference(_conversationId)

        // 初始化对话，之后恢复并持续保存输入草稿
        launchDraftSync()

        // 记住对话ID, 方便下次启动恢复
        context.writeStringPreference("lastConversationId", _conversationId.toString())
    }

    override fun onCleared() {
        voiceSession.stop()
        flushDraft()
        super.onCleared()
        // 移除对话引用
        chatService.removeConversationReference(_conversationId)
    }

    /** 返回是否恢复出了草稿 */
    private suspend fun restoreDraft(): Boolean {
        val draft = draftStore.load(_conversationId) ?: return false
        if (!inputState.isEmpty() || inputState.isEditing()) return false
        val editingId = draft.editingMessageId
        // 被编辑的消息不在了或者内容已经变了（比如在网页端改过），按原内容合并会覆盖掉新内容
        val editingStale = editingId != null && conversation.value.getMessageNodeByMessageId(editingId)
            ?.messages?.firstOrNull { it.id == editingId }?.parts != draft.editingParts
        inputState.restoreDraft(if (editingStale) draft.withoutEditing() else draft)
        savedDraft = draft
        return true
    }

    /**
     * 分享/快捷方式带进来的文字和文件。每个 VM 只处理一次，避免旋转屏幕时重复填入；
     * 已经恢复出草稿时以草稿为准：进程被杀后重建页面，路由参数还在，但用户在草稿里可能已经改过了。
     */
    fun applyIncomingContent(files: List<Uri>, text: String?) {
        if (incomingContentHandled) return
        incomingContentHandled = true
        if (files.isEmpty() && text.isNullOrEmpty()) return
        viewModelScope.launch {
            if (draftRestored.await() || conversation.value.isArchived) return@launch
            if (files.isNotEmpty()) {
                inputState.messageContent = withContext(Dispatchers.IO) { createIncomingParts(files) }
            }
            if (!text.isNullOrEmpty()) inputState.setMessageText(text)
        }
    }

    private fun createIncomingParts(files: List<Uri>): List<UIMessagePart> {
        val localFiles = filesManager.createChatFilesByContents(files)
        val contentTypes = files.mapNotNull { file -> filesManager.getFileMimeType(file) }
        return buildList {
            localFiles.forEachIndexed { index, file ->
                val type = contentTypes.getOrNull(index)
                when {
                    type?.startsWith("image/") == true -> add(UIMessagePart.Image(url = file.toString()))
                    type?.startsWith("video/") == true -> add(UIMessagePart.Video(url = file.toString()))
                    type?.startsWith("audio/") == true -> add(UIMessagePart.Audio(url = file.toString()))
                }
            }
        }
    }

    private suspend fun saveDraft(draft: ChatDraft) {
        if (draft == savedDraft) return
        draftStore.save(_conversationId, draft)
        savedDraft = draft
    }

    // viewModelScope 已经取消，防抖中还没写盘的改动放到 appScope 里写
    private fun flushDraft() {
        if (!draftRestored.isCompleted) return
        val draft = inputState.toDraft()
        draftStore.publishEditing(_conversationId, draft)
        // 没落库的新会话只有“启动时打开上次的会话”才回得去；IM 模式启动进首页，列表里也没有它
        val reachable = chatService.isConversationPersisted(_conversationId) ||
            (
                !context.readBooleanPreference(IM_MODE_PREFERENCE, false) &&
                    !context.readBooleanPreference("create_new_conversation_on_start", true) &&
                    context.readStringPreference("lastConversationId") == _conversationId.toString()
                )
        appScope.launch {
            if (reachable) {
                saveDraft(draft)
                draftStore.releaseEditing(_conversationId)
            } else {
                // 没落库的新会话离开后就找不回来了，草稿和它的附件一起清掉
                draftStore.discard(_conversationId, draft)
            }
        }
    }

    // 用户设置
    val settings: StateFlow<Settings> =
        settingsStore.settingsFlow.stateIn(viewModelScope, SharingStarted.Eagerly, Settings.dummy())

    // 流式输出时会话每个 chunk 都在变，助手和模型只取决于下面这几个字段
    private val configuredConversation = conversation.distinctUntilChanged { old, new ->
        old.assistantId == new.assistantId && old.config == new.config &&
            old.modeInjectionIds == new.modeInjectionIds && old.lorebookIds == new.lorebookIds
    }

    // 会话所在文件夹绑定的工作区。文件夹是分组的单位：换绑、移进移出都要立刻反映到界面上。
    // 子代理会话自己没有分组，跟父会话走，父链要现查一次（这里不像普通会话那样有现成的 Flow 可跟）
    val folderWorkspaceBinding: StateFlow<WorkspaceBinding> = conversation
        .map { it.folderId to it.parentConversationId }
        .distinctUntilChanged()
        .flatMapLatest { (folderId, parentId) ->
            if (parentId == null) {
                folderRepository.observeWorkspaceBinding(folderId)
            } else {
                flow { emit(folderRepository.workspaceBindingOf(folderId, parentId)) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, WorkspaceBinding.None)

    // 会话视角下的助手：会话开始后，模型、思考级别、搜索等以会话上固定的配置为准；
    // 文件夹绑了工作区时，那一组盖在会话自己的绑定上面
    val assistant: StateFlow<Assistant> = combine(
        settings,
        configuredConversation,
        folderWorkspaceBinding,
    ) { settings, conversation, binding ->
        settings.getAssistantOf(conversation).withWorkspaceBinding(binding)
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        settings.value.getAssistantOf(conversation.value),
    )

    // 当前模型
    val currentChatModel: StateFlow<Model?> = combine(settings, configuredConversation) { settings, conversation ->
        settings.getChatModelOf(conversation)
    }.stateIn(viewModelScope, SharingStarted.Lazily, settings.value.getChatModelOf(conversation.value))

    // Error cards belong to the visible conversation. Global errors remain visible everywhere.
    val errors: StateFlow<List<ChatError>> = chatService.errors
        .map { it.visibleInConversation(_conversationId) }
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            chatService.errors.value.visibleInConversation(_conversationId),
        )

    fun dismissError(id: Uuid) = chatService.dismissError(id)

    fun clearAllErrors() = chatService.clearVisibleErrors(_conversationId)

    internal val approvals get() = chatService.approvals

    val messageQueue = chatService.getInboxFlow(_conversationId)

    fun removeQueuedMessage(id: Uuid) = chatService.removeInboxItem(_conversationId, id)

    fun moveQueuedMessage(from: Uuid, to: Uuid) = chatService.moveQueuedMessage(_conversationId, from, to)

    fun beginEditQueuedMessage(id: Uuid) = chatService.beginEditQueuedMessage(_conversationId, id)

    fun finishEditQueuedMessage(id: Uuid, parts: List<UIMessagePart>?) =
        chatService.finishEditQueuedMessage(_conversationId, id, parts)

    fun resumeMessageQueue() = chatService.resumeInbox(_conversationId)

    // 这个会话启动的后台命令，按启动时间排序
    val backgroundTasks: StateFlow<List<BackgroundShellTask>> = backgroundShellManager.tasks
        .map { tasks -> tasks.values.filter { it.conversationId == _conversationId }.sortedBy { it.startedAt } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    suspend fun stopBackgroundTask(id: String) = backgroundShellManager.stop(id)

    /**
     * 清单的手动编辑入口：用户在任务卡片上点完成、加一条、取消一条时走这里。
     * 和 todo_write 共用 ChatService.updateTodos 这一个写入口，内存和库里只有一份真值。
     */
    fun updateTodos(todos: List<TodoItem>) {
        // keepOwner：手改的清单不属于任何一条消息，别把归属挪到最新节点上，
        // 否则重新生成那条消息会连清单一起清掉
        viewModelScope.launch { chatService.updateTodos(_conversationId, todos, keepOwner = true) }
    }

    // 生成完成
    val generationDoneFlow: SharedFlow<Uuid> = chatService.generationDoneFlow

    // MCP管理器
    val mcpManager = chatService.mcpManager

    // 更新设置
    fun updateSettings(fn: (Settings) -> Settings): Job {
        return viewModelScope.launch {
            var oldSettings: Settings? = null
            var newSettings: Settings? = null
            settingsStore.update { old ->
                fn(old).also { new ->
                    oldSettings = old
                    newSettings = new
                }
            }
            // 检查用户头像是否有变化，如果有则删除旧头像
            checkUserAvatarDelete(oldSettings ?: return@launch, newSettings ?: return@launch)
        }
    }

    // 检查用户头像删除
    private fun checkUserAvatarDelete(oldSettings: Settings, newSettings: Settings) {
        val oldAvatar = oldSettings.displaySetting.userAvatar
        val newAvatar = newSettings.displaySetting.userAvatar

        val oldUrl = oldAvatar.mediaUrl
        if (oldUrl != null && oldUrl != newAvatar.mediaUrl) {
            filesManager.deleteChatFiles(listOf(oldUrl.toUri()))
        }
    }

    // 聊天页对助手的修改：新会话直接改助手，会话开始后只改当前会话
    fun updateAssistant(assistant: Assistant) {
        viewModelScope.launch {
            chatService.updateChatAssistant(_conversationId) { assistant }
        }
    }

    // 顶栏显示会话所在助手的文件夹，不看抽屉或选择器当前浏览的是哪个助手。
    val folders: StateFlow<List<Folder>> = conversation
        .map { it.assistantId }
        .distinctUntilChanged()
        .flatMapLatest { assistantId -> foldersOfAssistant(assistantId) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun foldersOfAssistant(assistantId: Uuid): Flow<List<Folder>> =
        folderRepository.getFoldersOfAssistant(assistantId)

    fun updateFolder(assistantId: Uuid, folderId: Uuid?) {
        changeFolderDestination(assistantId) { folderId }
    }

    // 在打开新建对话框时选中的助手下创建文件夹，建好直接放入当前会话。
    fun createFolder(assistantId: Uuid, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        changeFolderDestination(assistantId) { folderRepository.createFolder(assistantId, trimmed).id }
    }

    private fun changeFolderDestination(assistantId: Uuid, resolveFolderId: suspend () -> Uuid?) {
        viewModelScope.launch {
            try {
                check(settingsStore.awaitLoaded().assistants.any { it.id == assistantId }) {
                    context.getString(R.string.chat_page_details_no_assistant)
                }
                if (conversation.value.isArchived) return@launch
                val folderId = resolveFolderId()
                val current = conversation.value
                if (current.assistantId == assistantId && current.folderId == folderId) return@launch
                check(chatService.updateConversationFolder(_conversationId, assistantId, folderId)) {
                    context.getString(R.string.error_title_operation)
                }
                if (current.assistantId != assistantId) settingsStore.selectAssistant(assistantId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                chatService.addError(e, conversationId = _conversationId)
            }
        }
    }

    // 设置聊天模型
    fun setChatModel(model: Model) {
        viewModelScope.launch {
            chatService.updateChatAssistant(_conversationId) { it.copy(chatModelId = model.id) }
        }
    }

    // 切换搜索方式
    fun updateSearch(enableWebSearch: Boolean, builtInSearch: Boolean) {
        viewModelScope.launch {
            chatService.updateChatSearch(_conversationId, enableWebSearch, builtInSearch)
        }
    }

    // Update checker
    val updateState = updateChecker.visibleUpdateState(settingsStore.settingsFlow)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000),
            UiState.Loading,
        )

    /**
     * 处理消息发送
     *
     * @param content 消息内容
     * @param answer 是否触发消息生成，如果为false，则仅添加消息到消息列表中
     * @return 是否已被受理；false 时调用方应把内容留在输入框里（关闭消息队列后正在压缩上下文、
     * 或者队列暂停还压着旧消息时会拒绝，不再退化成排队）
     */
    fun handleMessageSend(
        content: List<UIMessagePart>,
        answer: Boolean = true,
        interject: Boolean = false,
    ): Boolean {
        if (!conversationReady || conversation.value.isArchived || content.isEmptyInputMessage()) return false

        return chatService.sendMessage(_conversationId, content, answer, interject)
    }

    /** 加入一条引导；预设用多轮，手输的用单轮，卡片上还能再切 */
    fun addGuidance(title: String, content: String, mode: GuidanceMode) {
        chatService.addGuidance(
            conversationId = _conversationId,
            content = content,
            title = title,
            mode = mode,
        )
    }

    fun toggleGuidanceMode(guidance: Guidance) {
        chatService.setGuidanceMode(
            conversationId = _conversationId,
            guidanceId = guidance.id,
            mode = if (guidance.mode == GuidanceMode.SINGLE) GuidanceMode.REPEAT else GuidanceMode.SINGLE,
        )
    }

    fun editGuidance(guidance: Guidance) {
        if (inputState.isEditing() || messageQueue.value.guidances.none { it.id == guidance.id }) return
        val draft = inputState.textContent.text.toString()
        val separator = if (draft.isEmpty() || draft.endsWith('\n')) "" else "\n"
        inputState.setMessageText(draft + separator + guidance.content)
        inputState.requestGuidanceFocus = true
        removeGuidance(guidance)
    }

    fun removeGuidance(guidance: Guidance) {
        chatService.removeGuidance(_conversationId, guidance.id)
    }

    fun handleMessageEdit(parts: List<UIMessagePart>, messageId: Uuid) {
        if (parts.isEmptyInputMessage()) return

        viewModelScope.launch {
            chatService.editMessage(_conversationId, messageId, parts)
        }
    }

    fun handleCompressContext(additionalPrompt: String, keepRecentMessages: Int) {
        viewModelScope.launch {
            chatService.compressConversation(_conversationId, additionalPrompt, keepRecentMessages).onFailure {
                chatService.addError(
                    it,
                    _conversationId,
                    title = context.getString(R.string.error_title_compress_conversation)
                )
            }
        }
    }

    suspend fun forkMessage(message: UIMessage): Conversation {
        return chatService.forkConversationAtMessage(_conversationId, message.id)
    }

    fun deleteMessage(message: UIMessage) {
        viewModelScope.launch {
            chatService.deleteMessage(_conversationId, message)
        }
    }

    fun showDeleteBlockedWhileGeneratingError() {
        chatService.addError(
            error = IllegalStateException(context.getString(R.string.chat_page_stop_generating_to_delete)),
            conversationId = _conversationId,
            title = context.getString(R.string.error_title_operation)
        )
    }

    fun continueAtMessage(message: UIMessage) {
        chatService.continueAtMessage(_conversationId, message.id)
    }

    fun regenerateAtMessage(message: UIMessage) {
        chatService.regenerateAtMessage(_conversationId, message.id)
    }

    fun handleToolApproval(
        toolCallId: String,
        approved: Boolean,
        reason: String = ""
    ) {
        chatService.handleToolApproval(_conversationId, toolCallId, approved, reason)
    }

    fun handleToolAnswer(
        toolCallId: String,
        answer: String,
    ) {
        chatService.handleToolApproval(_conversationId, toolCallId, approved = true, answer = answer)
    }

    fun stopGeneration() {
        viewModelScope.launch {
            chatService.stopGeneration(_conversationId)
        }
    }

    fun updateTitle(title: String) {
        viewModelScope.launch {
            chatService.updateTitle(_conversationId, title)
        }
    }

    fun updateTitle(conversationId: Uuid, title: String) {
        viewModelScope.launch {
            chatService.updateTitle(conversationId, title)
        }
    }

    fun deleteConversation(conversation: Conversation): Job =
        viewModelScope.launch {
            chatService.deleteConversation(conversation.id)
        }

    fun updatePinnedStatus(conversation: Conversation) {
        viewModelScope.launch {
            chatService.toggleConversationPinned(conversation.id)
        }
    }

    fun moveConversationToAssistant(conversation: Conversation, targetAssistantId: Uuid) {
        viewModelScope.launch {
            chatService.moveConversationToAssistant(conversation.id, targetAssistantId)
            if (conversation.id == _conversationId) {
                settingsStore.selectAssistant(targetAssistantId)
            }
        }
    }

    fun translateMessage(message: UIMessage, targetLanguage: Locale) {
        chatService.translateMessage(_conversationId, message, targetLanguage)
    }

    fun generateTitle(conversation: Conversation, force: Boolean = false) {
        viewModelScope.launch {
            chatService.generateTitle(conversation.id, force)
        }
    }

    fun clearTranslationField(messageId: Uuid) {
        viewModelScope.launch {
            chatService.clearTranslationField(_conversationId, messageId)
        }
    }

    fun selectMessageNode(nodeId: Uuid, selectIndex: Int) {
        viewModelScope.launch {
            try {
                chatService.selectMessageNode(_conversationId, nodeId, selectIndex)
            } catch (e: ApiException) {
                // 界面上的分支已经过时（比如刚被清理掉），切换不了就算了
                Log.w(TAG, "selectMessageNode: ${e.message}")
            }
        }
    }

    fun updateConversationSystemPrompt(systemPrompt: String?) {
        viewModelScope.launch {
            chatService.updateConversationSystemPrompt(_conversationId, systemPrompt)
        }
    }

    /** 会话详情打开时读一次模型视角的请求快照；工具和 MCP 列表可能要等一会儿，由 ChatService 放到 IO 线程 */
    suspend fun buildRequestPreview(): ChatRequestPreview =
        chatService.buildRequestPreview(_conversationId)

    fun updateWorkspaceCwd(workspaceId: Uuid, workspaceCwd: String?) {
        viewModelScope.launch {
            chatService.updateWorkspaceCwd(_conversationId, workspaceId, workspaceCwd)
        }
    }

    fun toggleMessageFavorite(node: MessageNode) {
        viewModelScope.launch {
            val currentlyFavorited = favoriteRepository.isNodeFavorited(_conversationId, node.id)
            if (currentlyFavorited) {
                favoriteRepository.removeNodeFavorite(_conversationId, node.id)
            } else {
                favoriteRepository.addNodeFavorite(
                    NodeFavoriteTarget(
                        conversationId = _conversationId,
                        conversationTitle = conversation.value.title,
                        nodeId = node.id,
                        node = node
                    )
                )
            }

            chatService.setNodeFavorite(_conversationId, node.id, favorite = !currentlyFavorited)
        }
    }

}
