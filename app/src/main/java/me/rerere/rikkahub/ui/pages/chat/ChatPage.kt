package me.rerere.rikkahub.ui.pages.chat

import me.rerere.hugeicons.stroke.BubbleChat
import androidx.compose.runtime.setValue
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import me.rerere.rikkahub.ui.components.dock.DockAction
import me.rerere.rikkahub.ui.components.dock.ProvidePageDock
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import me.rerere.rikkahub.ui.hooks.ChatInputState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.ModelType
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.activity.ContainerSource
import me.rerere.rikkahub.ui.activity.LocalFabLauncher
import me.rerere.rikkahub.ui.activity.rememberSettingsLauncher
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.ai.tools.local.ASK_USER_TOOL_NAME
import me.rerere.rikkahub.data.ai.transformers.collectLorebookInjections
import me.rerere.rikkahub.data.datastore.ChatScrollMode
import me.rerere.rikkahub.data.datastore.findProvider
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.FloatingBarItem
import me.rerere.rikkahub.data.model.GuidanceMode
import me.rerere.rikkahub.data.model.TodoItem
import me.rerere.rikkahub.data.model.WorkspaceCwd
import me.rerere.rikkahub.data.model.inputTokenLimit
import me.rerere.rikkahub.data.model.isContextLimitReached
import me.rerere.rikkahub.data.model.lastContextUsage
import me.rerere.rikkahub.data.model.canForkFromCheckpoint
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.service.BackgroundShellStatus
import me.rerere.rikkahub.service.SessionActivity
import me.rerere.rikkahub.ui.components.ai.AttachmentActionList
import me.rerere.rikkahub.ui.components.ai.BackgroundTasksSheet
import me.rerere.rikkahub.ui.components.ai.ChatInput
import me.rerere.rikkahub.ui.components.ai.ChatUsageButton
import me.rerere.rikkahub.ui.components.ai.ChatWorkspacePwd
import me.rerere.rikkahub.ui.components.ai.ConversationCwdPickerSheet
import me.rerere.rikkahub.ui.components.ai.rememberCwdWorkspaces
import me.rerere.rikkahub.ui.components.ai.ContextUsageMeter
import me.rerere.rikkahub.ui.components.ai.FabUsage
import me.rerere.rikkahub.ui.components.ai.GenerationSpeedRow
import me.rerere.rikkahub.ui.components.ai.LocalFabUsage
import me.rerere.rikkahub.data.datastore.TokenStatsDisplay
import me.rerere.rikkahub.data.datastore.effectiveTokenStatsDisplay
import me.rerere.rikkahub.ui.components.ai.ChatQuotaStrip
import me.rerere.rikkahub.ui.components.ai.ChatQuotaView
import me.rerere.rikkahub.ui.components.ai.chatQuotaView
import me.rerere.rikkahub.ui.components.ai.QueuedNoticeOverlay
import me.rerere.rikkahub.ui.components.ai.ModelListSheet
import me.rerere.rikkahub.ui.components.ai.completion.WorkspaceCompletionProvider
import me.rerere.rikkahub.ui.components.ai.hasChatQuota
import me.rerere.rikkahub.ui.components.ai.rememberChatAttachmentPickerActions
import me.rerere.rikkahub.ui.components.ai.rememberGenerationSpeed
import me.rerere.rikkahub.ui.components.ai.rememberModelListState
import me.rerere.rikkahub.ui.components.message.AskUserPendingSummary
import me.rerere.rikkahub.ui.components.message.AskUserSheet
import me.rerere.rikkahub.ui.components.message.parseAskUserQuestions
import me.rerere.rikkahub.ui.components.ui.chainStickyTop
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.rikkahub.ui.theme.LocalUiSlots
import me.rerere.rikkahub.ui.theme.motionAnimationsEnabled
import me.rerere.rikkahub.ui.theme.rememberSlideSpec
import me.rerere.rikkahub.utils.base64Decode
import me.rerere.rikkahub.ui.components.dock.DockScaffold as Scaffold
import me.rerere.rikkahub.ui.components.dock.PageDockClearance
import me.rerere.rikkahub.ui.theme.rememberFixedSpec
import me.rerere.rikkahub.utils.navigateToChatPage
import me.rerere.ui.components.AnimatedAlertDialog
import me.rerere.ui.components.RikkaConfirmDialog
import me.rerere.ui.components.rememberDialogDismiss
import me.rerere.ui.toast.ToastType
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import org.koin.core.parameter.parametersOf

@Composable
fun ChatPage(id: Uuid, text: String?, files: List<Uri>, nodeId: Uuid? = null, assistantId: Uuid? = null) {
    val vm: ChatVM = koinViewModel(
        parameters = {
            parametersOf(id.toString(), assistantId?.toString())
        }
    )
    val navController = LocalNavController.current

    // 留在返回栈中的 ChatVM 仍持有会话，只有前台页面才算已读。
    LifecycleResumeEffect(vm, id) {
        vm.approvals.startViewing(id)
        onPauseOrDispose { vm.approvals.stopViewing(id) }
    }

    val setting by vm.settings.collectAsStateWithLifecycle()
    // 会话状态按 State 交给列表，页面本身只在下面这几个派生值变化时重组。
    // 直接在页面里读 conversation，流式输出每来一个 token 都会让整页（输入框、顶栏、
    // 背景）跟着走一遍；真正需要逐 token 更新的只有消息列表。
    val conversationState = vm.conversation.collectAsStateWithLifecycle()
    val conversationId by remember(conversationState) {
        derivedStateOf { conversationState.value.id }
    }
    val conversationFolderId by remember(conversationState) {
        derivedStateOf { conversationState.value.folderId }
    }
    val conversationMessageCount by remember(conversationState) {
        derivedStateOf { conversationState.value.messageNodes.size }
    }
    val archived by remember(conversationState) {
        derivedStateOf { conversationState.value.isArchived }
    }
    val generationStartedAt by vm.generationStartedAt.collectAsStateWithLifecycle()
    val loadingJob by vm.conversationJob.collectAsStateWithLifecycle()
    val replyMessageId by vm.replyMessageId.collectAsStateWithLifecycle()
    val sessionActivity by vm.sessionActivity.collectAsStateWithLifecycle()
    val processingStatus by vm.processingStatus.collectAsStateWithLifecycle()
    val currentChatModel by vm.currentChatModel.collectAsStateWithLifecycle()
    val assistant by vm.assistant.collectAsStateWithLifecycle()
    val errors by vm.errors.collectAsStateWithLifecycle()

    val folders by vm.folders.collectAsStateWithLifecycle()
    val ownFolder = remember(conversationFolderId, folders) {
        folders.firstOrNull { it.id == conversationFolderId }
    }
    val folderBinding by vm.folderWorkspaceBinding.collectAsStateWithLifecycle()
    // 文件夹绑了工作区时，工作区入口只展示这份绑定，改要去文件夹菜单里改。
    // 历史子会话自己没有分组，工作区来自父会话的文件夹，那个文件夹可能属于别的助手、这里查不到名字，
    // 所以空串表示「被文件夹接管，但名字未知」
    val folderWorkspaceName = remember(ownFolder, folderBinding) {
        when {
            ownFolder != null && ownFolder.allWorkspaceIds.isNotEmpty() -> ownFolder.name
            folderBinding.isNotEmpty -> ""
            else -> null
        }
    }
    val backgroundHazeState = rememberHazeState()
    val chromeHazeState = rememberHazeState()
    val launchSettings = rememberSettingsLauncher()
    val openSettings: (ContainerSource) -> Unit = { source -> launchSettings(source) }
    val startNewChat: () -> Unit = { navigateToChatPage(navController) }

    val startVoiceMode: () -> Unit = if (archived) ({}) else rememberVoiceModeStarter(vm, setting)

    val inputState = vm.inputState

    // 处理传入的 files 和 text 参数，和草稿的先后由 VM 决定
    LaunchedEffect(files, text) {
        vm.applyIncomingContent(files, text?.base64Decode())
    }

    val chatListState = rememberLazyListState()

    // 页面层的只读上下文与动作收成两个对象，不再把二十多个实参各写一遍。
    var currentView by rememberSaveable(conversationId.toString()) { mutableStateOf(ChatPageView.Messages) }
    val hasMessages = conversationMessageCount > 0
    val view = if (hasMessages && !(archived && currentView == ChatPageView.TaskTree)) {
        currentView
    } else ChatPageView.Messages
    val reading = view == ChatPageView.Reading
    LaunchedEffect(hasMessages, archived, vm.conversationReady) {
        if (vm.conversationReady) currentView = view
    }
    val chromeProgress by animateFloatAsState(
        targetValue = if (reading) 0f else 1f,
        animationSpec = rememberSlideSpec(animated = !setting.displaySetting.disableAnimations),
        label = "readingChrome",
    )
    val chromeFraction = chromeProgress.coerceIn(0f, 1f)
    val pageState = ChatPageUiState(
        chromeFraction = chromeFraction,
        view = view,
        inputState = inputState,
        loadingJob = loadingJob,
        replyMessageId = replyMessageId,
        sessionActivity = sessionActivity,
        processingStatus = processingStatus,
        setting = setting,
        conversationState = conversationState,
        conversationId = conversationId,
        folderId = conversationFolderId,
        status = chatStatus(
            conversationId = conversationId,
            archived = archived,
            running = loadingJob != null,
            generationStartedAt = generationStartedAt,
            errors = errors,
        ),
        messageCount = conversationMessageCount,
        folderWorkspaceName = folderWorkspaceName,
        navController = navController,
        vm = vm,
        chatListState = chatListState,
        assistant = assistant,
        currentChatModel = currentChatModel,
        errors = errors,
        backgroundHazeState = backgroundHazeState,
        chromeHazeState = chromeHazeState,
    )
    val pageActions = ChatPageActions(
        onViewChange = { currentView = it },
        onStartVoiceMode = startVoiceMode,
        onCreateNewChat = startNewChat,
        onOpenSettings = openSettings,
        onDismissError = { vm.dismissError(it) },
        onClearAllErrors = { vm.clearAllErrors() },
    )

    ChatPageContent(
        state = pageState,
        nodeId = nodeId,
        actions = pageActions.copy(onOpenSidebar = { navController.popBackStack() }),
    )
}

@Composable
private fun ChatPageContent(
    state: ChatPageUiState,
    nodeId: Uuid?,
    actions: ChatPageActions,
) {
    val scope = rememberCoroutineScope()
    var forkingMessageId by remember(state.conversationId) { mutableStateOf<Uuid?>(null) }
    val forkAt: (Uuid, Boolean) -> Unit = { messageId, fromCheckpoint ->
        scope.launch {
            val fork = state.vm.forkMessage(messageId, fromCheckpoint)
            navigateToChatPage(state.navController, chatId = fork.id)
        }
    }
    forkingMessageId?.let { messageId ->
        ForkConversationDialog(
            onDismiss = { forkingMessageId = null },
            onFork = { fromCheckpoint ->
                forkingMessageId = null
                forkAt(messageId, fromCheckpoint)
            },
        )
    }
    val openFromFab = LocalFabLauncher.current
    val archived = state.status == ChatStatus.Archived
    val canWrite = state.vm.conversationReady && !archived
    val overlayHazeState = state.chromeHazeState
    val toaster = LocalToaster.current
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val workspaceRepository: WorkspaceRepository = koinInject()
    // 页面这一层不直接读整份会话：流式输出每个 token 都会换一份 Conversation，
    // 直接读会让输入框、顶栏、背景、抽屉整页跟着重组。下面只派生页面真正关心的字段，
    // 结果没变就不会让页面重组；逐 token 的正文留给 ChatList 自己读 State。
    // conversationId / folderId / messageCount 由 ChatPage 算一次传进来，不在这里再挂一份。
    val display = state.setting.displaySetting
    val tokenStatsDisplay = display.effectiveTokenStatsDisplay
    val meterLimit = state.currentChatModel?.inputTokenLimit?.takeIf {
        tokenStatsDisplay != TokenStatsDisplay.OFF && canWrite
    }
    val conversationTitle by remember(state.conversationState) {
        derivedStateOf { state.conversationState.value.title }
    }
    val isSubAgent by remember(state.conversationState) {
        derivedStateOf { state.conversationState.value.parentConversationId != null }
    }
    val hasMessages by remember(state.conversationState) {
        derivedStateOf { state.conversationState.value.messageNodes.isNotEmpty() }
    }
    val messageIds by remember(state.conversationState) {
        derivedStateOf { state.conversationState.value.messageNodes.map { it.id } }
    }
    val todos by remember(state.conversationState) { derivedStateOf { state.conversationState.value.todos } }
    val conversationAssistantId by remember(state.conversationState) {
        derivedStateOf { state.conversationState.value.assistantId }
    }

    // 待回答的 ask_user 调用：抽屉关闭后显示在任务清单卡里，点击重新打开
    val pendingAskUserTools by remember(state.conversationState) {
        derivedStateOf {
            state.conversationState.value.currentMessages
                .flatMap { it.getTools() }
                .filter { it.isPending && it.toolName == ASK_USER_TOOL_NAME }
        }
    }
    val pendingAskUserSummaries by remember(pendingAskUserTools) {
        derivedStateOf {
            pendingAskUserTools.map { tool ->
                AskUserPendingSummary(
                    toolCallId = tool.toolCallId,
                    title = tool.parseAskUserQuestions().firstOrNull()?.question ?: "...",
                )
            }
        }
    }
    // 抽屉当前显示哪个调用；null 表示关闭。提交后工具不再 pending，抽屉自动收掉
    var askUserSheetCallId by rememberSaveable { mutableStateOf<String?>(null) }
    val askUserSheetTool = remember(pendingAskUserTools, askUserSheetCallId) {
        pendingAskUserTools.firstOrNull { it.toolCallId == askUserSheetCallId }
    }
    val openAskUserSheet: (String) -> Unit = { askUserSheetCallId = it }

    val primaryWorkspaceId = state.assistant.primaryWorkspaceId?.toString()
    val workspaceCwds by remember(state.conversationState, primaryWorkspaceId) {
        derivedStateOf {
            val conversation = state.conversationState.value
            WorkspaceCwd.effectiveCwds(conversation.workspaceCwd, conversation.workspaceCwds, primaryWorkspaceId)
        }
    }
    val workspaceFolderBindings by remember(state.conversationState) {
        derivedStateOf { state.conversationState.value.workspaceFolderBindings }
    }
    val customSystemPrompt by remember(state.conversationState) {
        derivedStateOf { state.conversationState.value.customSystemPrompt }
    }
    val contextUsage by remember(state.conversationState) {
        derivedStateOf { state.conversationState.value.lastContextUsage() }
    }
    val contextTokens = contextUsage?.promptTokens
    val lastAssistantMessageId by remember(state.conversationState) {
        derivedStateOf {
            state.conversationState.value.currentMessages.lastOrNull { it.role == MessageRole.ASSISTANT }?.id
        }
    }

    // 新消息入场的跟踪器放在这一层：空会话时 ChatList 还没挂载，
    // 放在列表里的话首条消息会被当成「打开会话时已经存在」而跳过动画。
    // 初始化完成时 StateFlow 可能比生命周期收集器早一帧拿到历史。两者对齐后才开始跟踪。
    val ready by remember(state.vm, state.conversationState) {
        derivedStateOf {
            state.vm.conversationReady &&
                state.vm.conversation.value.messageNodes.isNotEmpty() == hasMessages
        }
    }
    val messageEnterTracker = remember(state.conversationId, ready) { MessageEnterTracker() }
    val enteringMessageIds = messageEnterTracker.track(ids = messageIds, animateAppends = ready)
    val consumeMessageEnter = remember(messageEnterTracker) { messageEnterTracker::consume }

    // —— 空会话里输入区的落点 ——
    // 输入框始终挂在 Scaffold 的 bottomBar 上，空会话时整块往上抬到英雄卡下面：
    // 同一个组合实例从中间滑到底部，不会有「旧输入框消失、新输入框闪现」的交接。
    // 抬升量 = 输入栏高度 +（英雄卡底边 + 16dp - 输入栏底边）：
    // 底边钉在窗口底部，栏高在绘制阶段现取，高度动画的每一帧都能同一帧对齐。
    // 之前拿「输入栏顶边」的实测值反推，读到的是上一帧的位置，
    // 收起和再展开时整块会被往回拽一帧，看起来就是闪一下。
    var topBarHeightPx by remember { mutableIntStateOf(0) }
    var inputBarBottomPx by remember(state.conversationId) { mutableFloatStateOf(0f) }
    var emptyHeroBottomPx by remember(state.conversationId) { mutableFloatStateOf(0f) }
    // 英雄卡和输入栏都量到以后再显示空态：否则第一帧会按「没有输入框」的位置算，随后再跳一下
    val emptyLayoutReady by remember(state.conversationId) {
        derivedStateOf { emptyHeroBottomPx > 0f && inputBarBottomPx > 0f }
    }
    val animated = ready && motionAnimationsEnabled() && !state.setting.displaySetting.disableAnimations
    val motion = key(state.conversationId) { rememberChatEmptyTransition(hasMessages, animated) }
    // 清空首帧仍在键盘顶边。发送结束后才把键盘避让交还给底栏。
    val showHero = !hasMessages || !motion.atBottom
    val imeInsets = rememberChatImeInsets()
    val emptyAnchorGapPx = with(LocalDensity.current) { 16.dp.toPx() }

    // 上下文占用取最近一次回复的真实用量, 到达模型的 MAX 门限后禁止再发送
    val contextLimitReached = isContextLimitReached(contextTokens, state.currentChatModel?.maxContextTokens)
    // 模型可以关掉强制拦截，此时只在发送时提醒一次
    val contextLimitBlocksSend = contextLimitReached && state.currentChatModel?.enforceMaxContext != false
    val contextLimitMessage = stringResource(R.string.chat_page_context_limit_reached)
    val quotaProvider = if (state.setting.displaySetting.showQuotaBar) {
        remember(state.currentChatModel, state.setting.providers) {
            state.currentChatModel?.findProvider(state.setting.providers)?.takeIf { it.hasChatQuota }
        }
    } else {
        null
    }
    val generating = state.loadingJob != null
    var quotaExpanded by remember(state.conversationId, quotaProvider?.id, state.loadingJob) {
        mutableStateOf(false)
    }

    // 每个 chunk 都会重建消息列表，世界书匹配要扫最近几轮的全文，不能放在组合里做。
    // 键只取节点数：流式正文每来一个 token 都重启一次扫描，前一次永远跑不完，
    // 派发到 Default 的工作全成了白跑。注入数只在下一轮请求前有意义，条数变化再算就够。
    val lorebookInjectionCount by produceState(
        0,
        state.conversationId,
        state.messageCount,
        state.assistant.lorebookIds,
        state.setting.lorebooks,
    ) {
        value = if (state.assistant.lorebookIds.isEmpty()) {
            0
        } else {
            withContext(Dispatchers.Default) {
                collectLorebookInjections(
                    state.conversationState.value.currentMessages,
                    state.assistant,
                    state.setting.lorebooks,
                ).size
            }
        }
    }
    // 详情面板要显示工作区名字和路径，跟着仓库的列表数据走
    val workspaces by remember(workspaceRepository) { workspaceRepository.listFlow() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val cwdWorkspaces = rememberCwdWorkspaces(state.assistant, workspaces)
    var cwdWorkspaceId by remember(state.conversationId, canWrite) { mutableStateOf<String?>(null) }
    var pwdHeightPx by remember(state.conversationId, cwdWorkspaces.isEmpty()) { mutableIntStateOf(0) }
    // 更多功能「终端」槽位只列当前会话真正绑定、且允许命令行的本地工作区
    val terminalWorkspaces = remember(state.assistant.allWorkspaceIds, workspaces) {
        val boundIds = state.assistant.allWorkspaceIds.map { it.toString() }.toSet()
        workspaces.filter { it.id in boundIds && it.supportsTerminal() }
    }

    // 上下文已经爆了且开了自动压缩：点发送先确认，确认后由 ChatService 先压缩再发送
    var showCompressAndSendDialog by remember { mutableStateOf(false) }
    val chatScrollAnchor = remember(state.vm, state.setting.displaySetting.chatScrollMode) {
        ChatScrollAnchorState(
            followReply = state.setting.displaySetting.chatScrollMode == ChatScrollMode.FOLLOW_REPLY,
        )
    }
    val backToBottom = remember(state.conversationId) { ChatBackToBottomState() }
    val sendActions = ChatSendActions(state.inputState, state.vm, chatScrollAnchor)

    val view = state.view
    val reading = view == ChatPageView.Reading
    val previewProgress = key(state.conversationId) {
        rememberPreviewSwipeProgress(view)
    }
    val messagesVisible by remember(previewProgress) {
        derivedStateOf { kotlin.math.abs(previewProgress.value) < 1f }
    }
    if (messagesVisible) ChatPositionEffect(state, chatScrollAnchor, nodeId)
    LaunchedEffect(view) {
        if (view != ChatPageView.Messages) {
            quotaExpanded = false
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
    }
    val direction = LocalLayoutDirection.current
    val previewListState = rememberLazyListState()
    val selectionState = rememberChatSelectionState()
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val folderPicker = remember(state.conversationId, archived) { ChatFolderPickerState() }
    var editedTitle by remember(folderPicker) { mutableStateOf<String?>(null) }
    var showDetails by rememberSaveable { mutableStateOf(false) }
    // Keep the persistent draft (including selection and attachments) untouched during a queue edit.
    var queueEditor by remember(state.vm) { mutableStateOf<ChatInputState?>(null) }
    val editor = queueEditor ?: state.inputState
    var fullscreen by remember(editor, state.conversationId, view, canWrite) { mutableStateOf(false) }
    val editorProgress by androidx.compose.animation.core.animateFloatAsState(
        if (fullscreen) 1f else 0f, me.rerere.rikkahub.ui.theme.rememberFixedSpec(280), label = "editorFullscreen",
    )
    BackHandler(fullscreen) { fullscreen = false }
    val foldRequests = remember(editor) { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
    fun finishQueueEdit(save: Boolean) {
        val input = queueEditor ?: return
        val id = input.editingMessage ?: return
        if (save && input.isEmpty()) return
        queueEditor = null
        state.vm.finishEditQueuedMessage(id, if (save) input.getContents() else null)
    }
    DisposableEffect(state.vm) {
        onDispose { finishQueueEdit(false) }
    }
    val editing by remember(editor) { derivedStateOf { !editor.isEmpty() } }
    val pending by state.vm.approvals.pending.collectAsStateWithLifecycle()
    val results by state.vm.approvals.results.collectAsStateWithLifecycle()
    val notices = remember(pending, results) {
        (pending.filterNot { it.dismissed } + results).sortedByDescending { it.receivedAt }
    }
    var showApprovals by remember { mutableStateOf(false) }
    val detailsOverlayVisible = showDetails
    var showFilesSheet by remember { mutableStateOf(false) }
    // 更多功能「终端」：绑了多个可用工作区时先选一个
    var showTerminalSheet by rememberSaveable(state.conversationId.toString()) { mutableStateOf(false) }
    val chatModelListState = rememberModelListState(
        modelId = state.assistant.chatModelId,
        providers = state.setting.providers,
        type = ModelType.CHAT,
    )
    // 后台任务弹层从输入框里提到这一层
    var showBackgroundTasks by remember { mutableStateOf(false) }
    val backgroundTasks by state.vm.backgroundTasks.collectAsStateWithLifecycle()
    val messageQueue by state.vm.messageQueue.collectAsStateWithLifecycle()
    LaunchedEffect(messageQueue.items, canWrite) {
        val id = queueEditor?.editingMessage ?: return@LaunchedEffect
        if (!canWrite || messageQueue.messages.none { it.id == id && it.isEditing }) finishQueueEdit(false)
    }

    // 在分屏或抽屉里归档当前会话时，旧对话框和键盘也要一起退出。
    LaunchedEffect(archived) {
        if (!archived) return@LaunchedEffect
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        askUserSheetCallId = null
        showCompressAndSendDialog = false
        showDeleteConfirm = false
        showFilesSheet = false
        showTerminalSheet = false
        showBackgroundTasks = false
        chatModelListState.close()
    }

    // 两个入口共用详情页的请求预览；只有工具展开且位于屏内时才为它解析 MCP 等工具。
    var toolsExpanded by rememberSaveable(state.conversationId, conversationAssistantId) { mutableStateOf(false) }
    var promptsExpanded by rememberSaveable(state.conversationId, conversationAssistantId) { mutableStateOf(false) }
    var previewRetry by remember(state.conversationId) { mutableIntStateOf(0) }
    val firstItemVisible by remember(state.chatListState) {
        derivedStateOf { state.chatListState.firstVisibleItemIndex == 0 }
    }
    val needsRequestPreview = detailsOverlayVisible ||
        (toolsExpanded && messagesVisible && (!hasMessages || firstItemVisible))
    val previewLifecycle = LocalLifecycleOwner.current.lifecycle
    val requestPreviewState by produceState<RequestPreviewUiState>(
        RequestPreviewUiState.Idle,
        previewLifecycle,
        needsRequestPreview,
        previewRetry,
        state.conversationId,
        state.folderId,
        generating,
        state.setting.toolOverrides,
        state.assistant,
        state.currentChatModel,
        customSystemPrompt,
        state.messageCount,
        workspaceCwds,
        state.setting.modeInjections,
        state.setting.lorebooks,
        state.setting.mcpServers,
        state.setting.assistants,
    ) {
        if (!needsRequestPreview) {
            value = RequestPreviewUiState.Idle
            return@produceState
        }
        // 返回聊天页时，即使勾选集合没变，use_skill 的可用列表和追加提示也可能已变。
        previewLifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            value = RequestPreviewUiState.Loading
            value = try {
                RequestPreviewUiState.Ready(state.vm.buildRequestPreview())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                RequestPreviewUiState.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    // 首轮收到 usage 前就开始采样；只在看板绘制时读取瞬时值，不让整个聊天页跟着刷新。
    val generationSpeed = if (display.showGenerationSpeed && view == ChatPageView.Messages) {
        key(state.conversationId) { rememberGenerationSpeed(state.conversationState, state.loadingJob) }
    } else null
    val fabUsage = if (canWrite && hasMessages && view == ChatPageView.Messages && meterLimit != null && contextUsage != null) {
        FabUsage(
            input = contextTokens,
            cachedInput = contextUsage?.cachedTokens ?: 0,
            limit = meterLimit,
            output = contextUsage?.completionTokens?.takeIf { tokenStatsDisplay != TokenStatsDisplay.OFF },
            outputLimit = state.currentChatModel?.maxOutputTokens ?: 0,
            running = generating,
        )
    } else null
    // 按钮、摘要和展开区共用一次转场；遮罩只跟随可见的展开态，不拦截退场后的点击。
    val hasDashboard = quotaProvider != null || fabUsage != null
    val dashboard = updateTransition(
        targetState = chatQuotaView(
            hasProvider = quotaProvider != null,
            hasUsage = fabUsage != null,
            running = generating,
            expanded = quotaExpanded,
            obscured = detailsOverlayVisible || showApprovals || view != ChatPageView.Messages,
        ),
        label = "ChatUsageDashboard",
    )
    val quotaModal = dashboard.targetState == ChatQuotaView.Expanded
    val toggleDashboard = { quotaExpanded = !quotaExpanded }

    fun dismissFiles() {
        showFilesSheet = false
    }

    var showSearchPicker by remember(state.conversationId, canWrite) { mutableStateOf(false) }
    val attachmentPickerActions = rememberChatAttachmentPickerActions(
        inputState = editor,
        setting = state.setting,
        onAttachmentAdded = { dismissFiles() },
        onSearch = {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
            showSearchPicker = true
        },
    )

    // 发送入口：模型、上下文门限检查都走这里，分支见 chatSendGate
    val sendInput: () -> Unit = {
        when (
            chatSendGate(
                hasModel = state.currentChatModel != null,
                contextLimitReached = contextLimitReached,
                contextLimitBlocksSend = contextLimitBlocksSend,
                autoCompress = state.assistant.autoCompress,
            )
        ) {
            ChatSendGate.SelectModel -> toaster.show(
                context.getString(R.string.media_creation_page_select_model_first),
                type = ToastType.Error,
            )

            // 到顶且开着自动压缩：先确认，确认后由 ChatService 压缩再发送
            ChatSendGate.ConfirmCompress -> showCompressAndSendDialog = true

            // 到顶、模型开了强制拦截：提示一次，不发送
            ChatSendGate.BlockedByContextLimit ->
                toaster.show(contextLimitMessage, type = ToastType.Error)

            // 到顶但模型关了强制拦截：也提示一次，然后照常发送
            ChatSendGate.Allow -> {
                if (contextLimitReached) toaster.show(contextLimitMessage, type = ToastType.Error)
                sendActions.submit()
            }
        }
    }

    val completionProviders = remember(state.assistant.allWorkspaceIds, workspaceCwds, workspaceRepository) {
        state.assistant.allWorkspaceIds.map { workspaceId ->
            WorkspaceCompletionProvider(
                workspaceId = workspaceId.toString(),
                repository = workspaceRepository,
                currentCwd = workspaceCwds[workspaceId.toString()],
            )
        }
    }

    TTSAutoPlay(vm = state.vm, setting = state.setting)

    BackHandler(view != ChatPageView.Messages) {
        actions.onViewChange(view.back())
    }

    fun wheelRead() {
        if (!hasMessages) return
        selectionState.cancel()
        showDetails = false
        actions.onViewChange(if (view.showsPreview) ChatPageView.Messages else ChatPageView.Reading)
    }

    fun wheelExport() {
        if (!hasMessages) return
        // 跟消息上的分享一样进入多选，默认全选，用户可以再挑
        actions.onViewChange(ChatPageView.Messages)
        selectionState.start(state.conversationState.value.messageNodes.map { it.id })
    }

    fun wheelShowNotices() {
        focusManager.clearFocus(force = true)
        showApprovals = true
    }

    @Composable
    fun ChatInputContent(
        todos: List<TodoItem> = emptyList(),
        modifier: Modifier = Modifier,
        liftedBy: Dp = 0.dp,
        applyWindowInsets: Boolean = true,
        // 空会话把输入法位移交给页面绘制期平移，底栏不再随键盘改高度
        deferImeInset: Boolean = false,
    ) {
        val voiceState by state.vm.voiceSession.state.collectAsStateWithLifecycle()
        ChatInput(
            fullscreen = fullscreen,
            fullscreenProgress = editorProgress,
            onFullscreen = { fullscreen = it },
            imeInsets = imeInsets,
            onStartVoiceMode = actions.onStartVoiceMode,
            voiceState = voiceState,
            onStopVoiceMode = state.vm.voiceSession::stop,
            foldRequests = foldRequests,
            status = state.status.forDisplay(
                awaiting = pending.any { it.conversationId == state.conversationId } || pendingAskUserSummaries.isNotEmpty(),
                editing = false, // Keep running/failed visible alongside the local draft.
            ),
            state = editor,
            messageQueue = messageQueue,
            onRemoveQueuedMessage = state.vm::removeQueuedMessage,
            onMoveQueuedMessage = state.vm::moveQueuedMessage,
            editingQueue = queueEditor != null,
            onCancelQueueEdit = { finishQueueEdit(false) },
            onBeginEditQueuedMessage = { id ->
                if (queueEditor == null) {
                    state.vm.beginEditQueuedMessage(id)?.let { message ->
                        queueEditor = ChatInputState().apply {
                            editingMessage = message.id
                            setContents(message.parts)
                            requestGuidanceFocus = true
                        }
                    }
                }
            },
            onResumeMessageQueue = state.vm::resumeMessageQueue,
            guideMessages = state.setting.guideMessages,
            // 预设是长期约束，默认多轮；手输的一次性提醒默认单轮，卡片上点一下就能换
            onAddGuidance = { preset ->
                state.vm.addGuidance(preset.title, preset.content, GuidanceMode.REPEAT)
            },
            onSendAsGuidance = {
                if (queueEditor != null) return@ChatInput
                val text = state.inputState.plainText().trim()
                if (text.isNotEmpty()) {
                    state.vm.addGuidance(title = "", content = text, mode = GuidanceMode.SINGLE)
                    state.inputState.clearText()
                    toaster.show(context.getString(R.string.guidance_added), type = ToastType.Info)
                }
            },
            onGuidanceToggleMode = state.vm::toggleGuidanceMode,
            onGuidanceEdit = if (editor.isEditing()) null else state.vm::editGuidance,
            onGuidanceRemove = state.vm::removeGuidance,
            runningBackgroundTasks = backgroundTasks.count { it.status == BackgroundShellStatus.RUNNING },
            onShowBackgroundTasks = { showBackgroundTasks = true },
            loading = state.loadingJob != null,
            settings = state.setting,
            assistant = state.assistant,
            chatModel = state.currentChatModel,
            workspacePwd = {
                key(state.conversationId) {
                    ChatWorkspacePwd(
                        workspaces = cwdWorkspaces,
                        effectiveCwds = workspaceCwds,
                        onSelect = { id ->
                            focusManager.clearFocus(force = true)
                            keyboardController?.hide()
                            cwdWorkspaceId = id
                        },
                        hazeState = state.chromeHazeState,
                        modifier = Modifier.onSizeChanged { pwdHeightPx = it.height },
                    )
                }
            },
            todos = todos,
            onTodosChange = state.vm::updateTodos,
            pendingAskUser = pendingAskUserSummaries,
            onOpenAskUserSheet = openAskUserSheet,
            injectedLorebookCount = lorebookInjectionCount,
            hazeState = state.chromeHazeState,
            completionProviders = completionProviders,
            onCancelClick = {
                state.vm.stopGeneration()
            },
            backToBottom = backToBottom.visible,
            onBackToBottom = { backToBottom.jump?.invoke() },
            onSendClick = {
                if (queueEditor != null) return@ChatInput finishQueueEdit(true)
                sendInput()
            },
            onInterjectClick = {
                if (queueEditor != null) return@ChatInput
                if (contextLimitReached) {
                    toaster.show(contextLimitMessage, type = ToastType.Error)
                    if (!contextAllowsSend(contextLimitReached, contextLimitBlocksSend)) {
                        return@ChatInput
                    }
                }
                sendActions.send(interject = true)
            },
            onLongSendClick = {
                if (queueEditor != null) return@ChatInput finishQueueEdit(true)
                if (contextLimitReached) {
                    toaster.show(contextLimitMessage, type = ToastType.Error)
                    if (!contextAllowsSend(contextLimitReached, contextLimitBlocksSend)) {
                        return@ChatInput
                    }
                }
                // 编辑态写回那条消息；否则发出去但不触发回复
                if (!sendActions.submitEdit()) sendActions.send(answer = false)
            },
            onOpenModelList = { chatModelListState.open() },
            onUpdateAssistant = state.vm::updateAssistant,
            onMoreClick = {
                showFilesSheet = true
            },
            fixedAttachmentActions = { afterClose ->
                AttachmentActionList(
                    attachmentPickerActions, state.assistant, state.currentChatModel,
                    inMenu = true, launch = afterClose,
                )
            },
            floatingBarItems = state.setting.displaySetting.floatingBarItems,
            onFloatingBarItemClick = { item, source, fromWheel ->
                fun open(screen: Screen) {
                    if (fromWheel) openFromFab(screen) else state.navController.navigate(screen)
                }
                when (item) {
                    // 聊天槽位只负责把会话列表拉出来；已经展开时不再点一下关掉
                    FloatingBarItem.CHAT -> actions.onOpenSidebar()
                    FloatingBarItem.MEDIA_CREATION -> open(Screen.MediaCreationSessions)
                    FloatingBarItem.TRANSLATOR -> open(Screen.Translator)
                    FloatingBarItem.ASSISTANT -> open(Screen.AssistantSettings())
                    FloatingBarItem.FAVORITE -> open(Screen.Favorite)
                    FloatingBarItem.HISTORY -> open(Screen.History)
                    FloatingBarItem.STATS -> open(Screen.Stats)
                    FloatingBarItem.IMAGE_GEN -> open(Screen.MediaCreationSessions)
                    FloatingBarItem.WORKSPACES -> open(Screen.Workspaces)
                    FloatingBarItem.TERMINAL -> if (terminalWorkspaces.isEmpty()) {
                        open(Screen.Workspaces)
                    } else {
                        focusManager.clearFocus(force = true)
                        keyboardController?.hide()
                        showTerminalSheet = true
                    }
                    FloatingBarItem.SEARCH -> open(Screen.MessageSearch)
                    FloatingBarItem.SETTINGS -> if (fromWheel) {
                        openFromFab(Screen.Setting)
                    } else {
                        actions.onOpenSettings(source ?: ContainerSource())
                    }
                    FloatingBarItem.NEW_CHAT -> if (fromWheel) {
                        openFromFab(Screen.Chat(Uuid.random().toString()))
                    } else {
                        actions.onCreateNewChat()
                    }
                    FloatingBarItem.DETAILS -> {
                        focusManager.clearFocus(force = true)
                        keyboardController?.hide()
                        showDetails = true
                    }
                    FloatingBarItem.PROMPTS -> open(Screen.Prompts)
                    FloatingBarItem.QUICK_MESSAGES -> open(Screen.QuickMessages)
                    FloatingBarItem.PROVIDERS -> open(Screen.SettingProvider)
                    FloatingBarItem.READING -> wheelRead()
                    FloatingBarItem.EXPORT -> wheelExport()
                    FloatingBarItem.MAP -> Unit
                    FloatingBarItem.NOTICES -> wheelShowNotices()
                    FloatingBarItem.TASK_TREE -> if (hasMessages && !archived) {
                        selectionState.cancel()
                        actions.onViewChange(ChatPageView.TaskTree)
                    }
                    FloatingBarItem.MCP -> open(Screen.SettingMcp)
                }
            },
            modifier = modifier,
            liftedBy = liftedBy,
            topBarHeightPx = { topBarHeightPx },
            applyWindowInsets = applyWindowInsets,
            deferImeInset = deferImeInset,
        )
    }

    Surface(
        color = Color.Transparent,
        contentColor = contentColorFor(LocalUiSlots.current.pageBackground),
        modifier = Modifier.fillMaxSize()
    ) {
        AssistantBackground(
            setting = state.setting,
            modifier = Modifier.hazeSource(state.backgroundHazeState).hazeSource(state.chromeHazeState),
            animateGradient = state.loadingJob == null,
        )
        CompositionLocalProvider(
            LocalFabUsage provides fabUsage,
            me.rerere.rikkahub.ui.components.ai.LocalNoticeCount provides notices.size,
        ) {
        val fraction = state.chromeFraction
        val showChrome = fraction > 0f
        val insets = ScaffoldDefaults.contentWindowInsets
        // 松手后消息还在滑出，反向拖回时也要从第一帧带上输入栏。
        val hasComposerBar = !reading && messagesVisible && canWrite && showChrome
        val showPreviewDock = view.showsPreview
        if (showPreviewDock) {
            ProvidePageDock(
                primary = DockAction(
                    icon = me.rerere.hugeicons.HugeIcons.BubbleChat,
                    label = stringResource(R.string.chat_page_details_messages),
                    onClick = { actions.onViewChange(ChatPageView.Messages) },
                ),
            )
        }
        val densityForInsets = LocalDensity.current
        Box(modifier = Modifier.fillMaxSize().clipToBounds()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                if (showChrome) Box(
                    Modifier.readingBar(fraction * (1f - editorProgress), top = true, inset = insets.getTop(densityForInsets))
                        .onSizeChanged { topBarHeightPx = it.height },
                ) {
                    val folders by state.vm.folders.collectAsStateWithLifecycle()
                    val folderName = folders.firstOrNull { it.id == state.folderId }?.name
                        ?: stringResource(R.string.chat_title_uncategorized)
                    val model = state.currentChatModel
                    val provider = model?.findProvider(state.setting.providers)
                    val modelName = model?.displayName?.ifBlank { model.modelId } ?: "—"
                    val assistantName = state.assistant.name.ifBlank { "—" }
                    val providerName = provider?.name?.ifBlank { "—" } ?: "—"
                    TopBar(
                        conversationTitle = conversationTitle,
                        isSubAgent = isSubAgent,
                        subtitle = "$folderName--$assistantName-$modelName-$providerName",
                        status = state.status.forDisplay(
                            awaiting = pending.any { it.conversationId == state.conversationId },
                            editing = editing,
                        ),
                        hasMessages = hasMessages,
                        onShowFolderPicker = {
                            focusManager.clearFocus(force = true)
                            keyboardController?.hide()
                            editedTitle = null
                            folderPicker.open()
                        },
                        onExport = ::wheelExport,
                        onDelete = { showDeleteConfirm = true },
                        onToggleDetails = {
                            focusManager.clearFocus(force = true)
                            keyboardController?.hide()
                            showDetails = true
                        },
                        usageAction = {
                            ChatUsageButton(
                                usage = fabUsage,
                                visible = hasDashboard && view == ChatPageView.Messages,
                                dashboard = dashboard,
                                onToggle = toggleDashboard,
                                onShowStats = { state.navController.navigate(Screen.Stats) },
                            )
                        },
                    )
                }
            },
            bottomBar = {
                if (hasComposerBar) {
                    // 输入框常驻在 bottomBar：空会话时只是一层位移把它抬到英雄卡下面，
                    // 发送首条消息时它自己滑下去，列表的底部留白也始终按它的实际高度算。
                    // 测量放在外层，位移加在里层，免得抬升量把自己量进去形成反馈。
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .readingBar(fraction, top = false, inset = insets.getBottom(densityForInsets))
                            // 底栏钉在窗口底部，这条边不随输入区高度动，适合当抬升量的基准
                            .onGloballyPositioned { inputBarBottomPx = it.boundsInRoot().bottom }
                            .messagePageMotion(previewProgress, direction),
                    ) {
                        ChatInputContent(
                            todos = todos,
                            deferImeInset = false,
                        )
                    }
                }
            },
            containerColor = Color.Transparent,
            contentWindowInsets = insets,
        ) { innerPadding ->
            // 侧页不跟随输入栏的挂载改变尾距，避免松手时末行跳动。
            val safeArea = WindowInsets.safeDrawing.asPaddingValues()
            val browsePadding = PaddingValues(
                top = innerPadding.calculateTopPadding(),
                bottom = maxOf(
                    safeArea.calculateBottomPadding(),
                    insets.asPaddingValues().calculateBottomPadding() + PageDockClearance,
                ),
            )
            val queuedNotices = remember(messageQueue.items) { messageQueue.notices }
            val showingDashboard = quotaModal || dashboard.currentState == ChatQuotaView.Expanded
            val showNotices = canWrite && !detailsOverlayVisible && !showingDashboard && queuedNotices.isNotEmpty()
            // 首项留白在展开看板时保持不变，吸顶线跟随实际可见的顶栏、看板和通知。
            val stickyOverlayHeight = remember { mutableIntStateOf(0) }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .chainStickyTop {
                        val overlay = if (showChrome && (hasDashboard || showNotices)) {
                            stickyOverlayHeight.intValue.toFloat()
                        } else 0f
                        // 始终贴在实际可见的顶栏下方；有看板或通知时再让出它们的实测高度。
                        innerPadding.calculateTopPadding().toPx() + overlay
                    }
                    .onChatBlankTap(foldRequests)
                    .chatViewSwipe(
                        enabled = hasMessages && !reading && !selectionState.selecting && !archived && !fullscreen,
                        view = view,
                        progress = previewProgress,
                        onViewChange = actions.onViewChange,
                    ),
            ) {
                // 配额和通知浮在列表上方，只让首项避让它们，不移动消息滚动锚点。
                var overlayHeight by remember(state.conversationId, quotaProvider?.id, showNotices) { mutableIntStateOf(0) }
                val injectionMessages: @Composable () -> Unit = {
                    key(state.conversationId, conversationAssistantId) {
                        ChatInjectionMessages(
                            modifier = Modifier.padding(top = with(LocalDensity.current) { if (showChrome) overlayHeight.toDp() else 0.dp }),
                            assistant = state.assistant,
                            settings = state.setting,
                            model = state.currentChatModel,
                            customSystemPrompt = customSystemPrompt,
                            editable = canWrite && !generating && !reading && !selectionState.selecting &&
                                state.sessionActivity != SessionActivity.Compressing &&
                                state.assistant.id == conversationAssistantId,
                            toolsExpanded = toolsExpanded,
                            onToggleTools = { toolsExpanded = !toolsExpanded },
                            promptsExpanded = promptsExpanded,
                            onTogglePrompts = { promptsExpanded = !promptsExpanded },
                            previewState = requestPreviewState,
                            onRetry = { previewRetry++ },
                            onUpdate = { change -> state.vm.updateInjectionSettings(conversationAssistantId, change) },
                            onClearOverride = { state.vm.updateConversationSystemPrompt(null) },
                        )
                    }
                }
                ChatMessageLayer(state.conversationId, hasMessages, motion, animated) {
                    // 消息删除共用同一段判断，生成中一律拦下
                    val deleteMessage: (UIMessage) -> Unit = { message ->
                        if (state.loadingJob != null) {
                            state.vm.showDeleteBlockedWhileGeneratingError()
                        } else {
                            state.vm.deleteMessage(message)
                        }
                    }
                    ChatList(
                        onUserScroll = { foldRequests.tryEmit(Unit) },
                        chromeFraction = fraction,
                        innerPadding = innerPadding,
                        imeInsets = imeInsets,
                        pwdHeight = { if (hasComposerBar) pwdHeightPx * (1f - editorProgress) else 0f },
                        conversationState = state.conversationState,
                        state = state.chatListState,
                        previewListState = previewListState,
                        selectionState = selectionState,
                        scrollAnchor = chatScrollAnchor,
                        loading = state.loadingJob != null,
                        replyMessageId = state.replyMessageId,
                        compressing = state.sessionActivity == SessionActivity.Compressing,
                        onCreateNewChat = actions.onCreateNewChat.takeUnless { reading },
                        backToBottom = backToBottom,
                        processingStatus = state.processingStatus,
                        browsePadding = browsePadding,
                        previewProgress = previewProgress,
                        view = view,
                        onViewChange = actions.onViewChange,
                        onOpenConversation = { id ->
                            navigateToChatPage(state.navController, chatId = id)
                        },
                        settings = state.setting,
                        bubbleHazeState = state.backgroundHazeState,
                        contentSource = state.chromeHazeState,
                        errors = state.errors,
                        onDismissError = actions.onDismissError,
                        onClearAllErrors = actions.onClearAllErrors,
                        onContinue = state.vm::continueAtMessage,
                        onRegenerate = {
                            chatScrollAnchor.anchorTurnOf(state.conversationState.value.messageNodes, it.id)
                            state.vm.regenerateAtMessage(it)
                        },
                        onEdit = {
                            if (reading) actions.onViewChange(ChatPageView.Messages)
                            state.inputState.editingMessage = it.id
                            state.inputState.setContents(it.parts)
                        },
                        onForkMessage = {
                            if (state.conversationState.value.canForkFromCheckpoint(it.id)) {
                                forkingMessageId = it.id
                            } else {
                                forkAt(it.id, false)
                            }
                        },
                        onQuote = {
                            if (reading) actions.onViewChange(ChatPageView.Messages)
                            state.inputState.quoteText(it)
                            state.inputState.requestGuidanceFocus = true
                        },
                        onDelete = deleteMessage,
                        onUpdateMessage = { newNode ->
                            state.vm.selectMessageNode(newNode.id, newNode.selectIndex)
                        },
                        onClickSuggestion = { suggestion ->
                            state.inputState.editingMessage = null
                            state.inputState.setMessageText(suggestion)
                            state.inputState.requestGuidanceFocus = true
                        },
                        onTranslate = { message, locale ->
                            state.vm.translateMessage(message, locale)
                        },
                        onClearTranslation = { message ->
                            state.vm.clearTranslationField(message.id)
                        },
                        onJumpToMessage = { index ->
                            // 概览传入的是包含首项的列表下标。重挂前先定位，不等滑动动画结束。
                            chatScrollAnchor.onReadingJump()
                            state.chatListState.requestScrollToItem(index)
                            actions.onViewChange(ChatPageView.Messages)
                        },
                        onToolApproval = { toolCallId, approved, reason ->
                            state.vm.handleToolApproval(toolCallId, approved, reason)
                        },
                        onToolAnswer = { toolCallId, answer ->
                            state.vm.handleToolAnswer(toolCallId, answer)
                        },
                        onOpenAskUserSheet = openAskUserSheet,
                        onToggleFavorite = { node ->
                            state.vm.toggleMessageFavorite(node)
                        },
                        injectionMessages = injectionMessages,
                        enteringMessageIds = enteringMessageIds,
                        onMessageEnterFinished = consumeMessageEnter,
                    )
                }
                // 空会话的英雄卡：列表挂上来之后它只负责退场（淡出 + 缩小），
                // 输入框早在 bottomBar 上滑下去了，这里不再重复渲染输入区
                if (ready && showHero && !reading) {
                    EmptyChatContent(
                        imeInsets = imeInsets,
                        innerPadding = innerPadding,
                        assistant = state.assistant,
                        slogan = state.setting.displaySetting.emptyChatSlogan,
                        hazeState = state.backgroundHazeState,
                        motion = motion,
                        contentAlpha = 1f,
                        scrollEnabled = !hasMessages,
                        deferIme = false,
                        injectionMessages = if (hasMessages) null else injectionMessages,
                        onHeroPlaced = { bottom -> emptyHeroBottomPx = bottom },
                    )
                }
                // 用整页宽度计算位移，摘要、详情和点击遮罩一起离场；离屏后停止轮询。
                if (showChrome && messagesVisible && (hasDashboard || showNotices)) {
                    Box(Modifier.fillMaxSize().messagePageMotion(previewProgress, direction)) {
                        if (quotaModal) {
                            BackHandler { quotaExpanded = false }
                            Box(
                                modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                                    detectTapGestures { quotaExpanded = false }
                                },
                            )
                        }
                        Column(
                            Modifier.align(Alignment.TopCenter).padding(innerPadding).clipToBounds()
                                .onSizeChanged { stickyOverlayHeight.intValue = it.height }
                                .readingBar(fraction, top = true)
                                .onSizeChanged { if (!showingDashboard) overlayHeight = it.height },
                        ) {
                            if (hasDashboard) {
                                key(quotaProvider?.id) {
                                    ChatQuotaStrip(
                                        provider = quotaProvider,
                                        dashboard = dashboard,
                                        onToggle = toggleDashboard,
                                        running = generating,
                                        displaySetting = state.setting.displaySetting,
                                        hazeState = overlayHazeState,
                                        usageContent = if (fabUsage != null) {
                                            {
                                                ContextUsageMeter(fabUsage) { style ->
                                                    state.vm.updateSettings { latest ->
                                                        val current = latest.displaySetting
                                                        if (current.effectiveTokenStatsDisplay == TokenStatsDisplay.OFF) latest
                                                        else latest.copy(displaySetting = current.copy(contextMeterStyle = style))
                                                    }
                                                }
                                                generationSpeed?.let {
                                                    GenerationSpeedRow(it, running = generating)
                                                }
                                            }
                                        } else null,
                                    )
                                }
                            }
                            if (showNotices) {
                                QueuedNoticeOverlay(
                                    notices = queuedNotices,
                                    paused = messageQueue.paused && messageQueue.messages.isEmpty(),
                                    onRemove = state.vm::removeQueuedMessage,
                                    onResume = state.vm::resumeMessageQueue,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showChrome) ApprovalOverlay(
            modifier = Modifier.readingBar(fraction, top = true),
            notices = notices,
            currentId = state.conversationId,
            expanded = showApprovals,
            onClose = { showApprovals = false },
            onDismiss = state.vm.approvals::dismiss,
            onOpen = { notice ->
                showApprovals = false
                if (notice.conversationId == state.conversationId) {
                    actions.onViewChange(ChatPageView.Messages)
                    val index = state.conversationState.value.messageNodes.indexOfFirst { it.id == notice.nodeId }
                    if (index >= 0) {
                        chatScrollAnchor.onReadingJump()
                        state.chatListState.requestScrollToItem(chatListIndex(index))
                    }
                } else {
                    navigateToChatPage(state.navController, notice.conversationId, nodeId = notice.nodeId)
                }
            },
        )

        if (!reading) {
            ConversationDetailsTopSheet(
                visible = detailsOverlayVisible,
                onDismiss = { showDetails = false },
            ) {
                ConversationDetailsPanel(
                    assistant = state.assistant,
                    model = state.currentChatModel,
                    settings = state.setting,
                    workspaces = workspaces,
                    folderWorkspaceName = state.folderWorkspaceName,
                    contextTokens = contextTokens,
                    messageCount = state.messageCount,
                    previewState = requestPreviewState,
                    onCollapse = { showDetails = false },
                )
            }
        }
        }
        }

        // 后台任务弹层
        BackgroundTasksSheet(
            visible = canWrite && showBackgroundTasks,
            tasks = backgroundTasks,
            onStop = state.vm::stopBackgroundTask,
            onDismiss = { showBackgroundTasks = false },
        )

        if (canWrite && showCompressAndSendDialog) {
            AnimatedAlertDialog(
                onDismissRequest = { showCompressAndSendDialog = false },
                title = { Text(stringResource(R.string.chat_page_compress_before_send_title)) },
                text = { Text(stringResource(R.string.chat_page_compress_before_send_desc)) },
                confirmButton = {
                    val dismissThen = rememberDialogDismiss()
                    TextButton(
                        onClick = {
                            dismissThen {
                                showCompressAndSendDialog = false
                                sendActions.submit()
                            }
                        }
                    ) {
                        Text(stringResource(R.string.chat_page_compress_and_send))
                    }
                },
                dismissButton = {
                    val dismissThen = rememberDialogDismiss()
                    TextButton(onClick = { dismissThen { showCompressAndSendDialog = false } }) {
                        Text(stringResource(R.string.assistant_page_cancel))
                    }
                },
            )
        }



        // 以下弹窗会修改会话或输入草稿。上面的用量和导出仍可查看。
        if (!canWrite) return@Surface
        // 选文件夹也会关面板；只提交手改过的标题，避免覆盖刚自动生成的标题。
        fun saveEditedTitle() {
            val title = editedTitle?.trim() ?: return
            if (title != conversationTitle) state.vm.updateTitle(title)
        }
        ChatFolderPickerSheet(
            state = folderPicker,
            assistants = state.setting.assistants,
            currentAssistantId = conversationAssistantId,
            currentFolderId = state.folderId,
            foldersOfAssistant = state.vm::foldersOfAssistant,
            onSelectFolder = { assistantId, folderId ->
                saveEditedTitle()
                state.vm.updateFolder(assistantId, folderId)
            },
            onCreateFolder = { assistantId, name ->
                saveEditedTitle()
                state.vm.createFolder(assistantId, name)
            },
            onSaveTitle = ::saveEditedTitle,
            headerContent = {
                RenameConversationForm(
                    title = editedTitle ?: conversationTitle,
                    onTitleChange = { editedTitle = it },
                    onRegenerate = if (hasMessages) {
                        {
                            folderPicker.commit {
                                state.vm.generateTitle(state.conversationState.value, force = true)
                            }
                        }
                    } else null,
                )
            },
        )

        RikkaConfirmDialog(
            show = showDeleteConfirm,
            title = stringResource(R.string.confirm_delete),
            confirmText = stringResource(R.string.delete),
            dismissText = stringResource(R.string.cancel),
            onConfirm = {
                showDeleteConfirm = false
                scope.launch {
                    state.vm.deleteConversation(state.conversationState.value).join()
                    if (state.navController.isImMode) state.navController.popBackStack() else navigateToChatPage(state.navController)
                }
            },
            onDismiss = { showDeleteConfirm = false },
            text = { Text(stringResource(R.string.chat_page_delete_conversation_confirm)) },
        )

        ChatSearchPickerSheet(
            visible = showSearchPicker,
            assistant = state.assistant,
            model = state.currentChatModel,
            settings = state.setting,
            vm = state.vm,
            onDismiss = { showSearchPicker = false },
        )
        ChatFilesPickerSheet(
            visible = showFilesSheet,
            inputState = editor,
            setting = state.setting,
            conversationState = state.conversationState,
            folderWorkspaceName = state.folderWorkspaceName,
            assistant = state.assistant,
            chatModel = state.currentChatModel,
            vm = state.vm,
            attachmentPickerActions = attachmentPickerActions,
            onStartVoiceMode = actions.onStartVoiceMode,
            onDismiss = { showFilesSheet = false },
        )

        key(state.conversationId) {
            ConversationCwdPickerSheet(
                workspaceId = cwdWorkspaceId,
                workspaces = cwdWorkspaces,
                effectiveCwds = workspaceCwds,
                folderBindings = workspaceFolderBindings,
                onUpdateWorkspaceFolders = state.vm::updateWorkspaceFolders,
                onDismiss = { cwdWorkspaceId = null },
            )
            ChatTerminalSheet(
                visible = showTerminalSheet && canWrite,
                workspaces = terminalWorkspaces,
                onDismiss = { showTerminalSheet = false },
            )
        }

        ModelListSheet(
            state = chatModelListState,
        ) { model ->
            state.vm.setChatModel(model)
        }

        // ask_user 问答抽屉：作答与任务清单提示的入口都汇到这里
        AskUserSheet(
            tool = askUserSheetTool,
            onDismissRequest = { askUserSheetCallId = null },
            onSubmit = { toolCallId, answer ->
                askUserSheetCallId = null
                state.vm.handleToolAnswer(toolCallId, answer)
            },
        )
    }
}

// 只旁听消息区（含空会话）未被子控件消费的单指轻点。滚动由 ChatList 单独上报。
internal fun Modifier.onChatBlankTap(requests: MutableSharedFlow<Unit>): Modifier = pointerInput(requests) {
    awaitEachGesture {
        val down = awaitFirstDown(pass = PointerEventPass.Final)
        if (currentEvent.changes.size != 1) return@awaitEachGesture
        while (true) {
            val change = awaitPointerEvent(PointerEventPass.Final).changes.singleOrNull() ?: break
            if (change.id != down.id || change.isConsumed ||
                change.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis ||
                (change.position - down.position).getDistance() > viewConfiguration.touchSlop
            ) break
            if (!change.pressed) {
                if (change.changedToUp()) requests.tryEmit(Unit)
                break
            }
        }
    }
}