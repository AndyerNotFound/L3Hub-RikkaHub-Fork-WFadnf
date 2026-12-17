package me.rerere.rikkahub.ui.pages.chat

import me.rerere.hugeicons.stroke.BubbleChat
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.roundToInt
import me.rerere.rikkahub.ui.components.ai.rememberGenerationSpeed
import me.rerere.rikkahub.ui.components.message.usageTokenSpeed
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import me.rerere.rikkahub.ui.components.fab.AnchoredAppFab
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowDpSize
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.rememberDrawerState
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.ModelType
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.activity.ContainerSource
import me.rerere.rikkahub.ui.activity.rememberSettingsLauncher
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.ai.subagent.SUB_AGENT_STATE_FAILED
import me.rerere.rikkahub.data.ai.tools.local.ASK_USER_TOOL_NAME
import me.rerere.rikkahub.data.ai.transformers.collectLorebookInjections
import me.rerere.rikkahub.data.datastore.ChatScrollMode
import me.rerere.rikkahub.data.datastore.findProvider
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.FloatingBarItem
import me.rerere.rikkahub.data.model.GuidanceMode
import me.rerere.rikkahub.data.model.TodoItem
import me.rerere.rikkahub.data.model.effectiveContextWindow
import me.rerere.rikkahub.data.model.isContextLimitReached
import me.rerere.rikkahub.data.model.lastContextUsage
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.service.BackgroundShellStatus
import me.rerere.rikkahub.service.SessionActivity
import me.rerere.rikkahub.ui.components.ai.AttachmentActionList
import me.rerere.rikkahub.ui.components.ai.BackgroundTasksSheet
import me.rerere.rikkahub.ui.components.ai.ChatInput
import me.rerere.rikkahub.ui.components.ai.FabUsage
import me.rerere.rikkahub.ui.components.ai.LocalFabUsage
import me.rerere.rikkahub.ui.components.message.conversationNerdStats
import me.rerere.rikkahub.ui.activity.LocalStatsLauncher
import me.rerere.rikkahub.ui.activity.rememberStatsLauncher
import me.rerere.rikkahub.data.datastore.TokenStatsDisplay
import me.rerere.rikkahub.data.datastore.effectiveTokenStatsDisplay
import me.rerere.rikkahub.ui.components.ai.ChatQuotaStrip
import me.rerere.rikkahub.ui.components.ai.QueuedNoticeOverlay
import me.rerere.rikkahub.ui.components.ai.ModelListSheet
import me.rerere.rikkahub.ui.components.ai.completion.WorkspaceCompletionProvider
import me.rerere.rikkahub.ui.components.ai.hasChatQuota
import me.rerere.rikkahub.ui.components.ai.rememberChatAttachmentPickerActions
import me.rerere.rikkahub.ui.components.ai.rememberModelListState
import me.rerere.rikkahub.ui.components.message.AskUserPendingSummary
import me.rerere.rikkahub.ui.components.message.AskUserSheet
import me.rerere.rikkahub.ui.components.message.ConversationUsageDetails
import me.rerere.rikkahub.ui.components.message.LocalConversationStatusInSidePanel
import me.rerere.rikkahub.ui.components.message.parseAskUserQuestions
import me.rerere.rikkahub.ui.components.message.tools.LocalToolDetailHost
import me.rerere.rikkahub.ui.components.message.tools.ToolDetailHostState
import me.rerere.rikkahub.ui.components.ui.ColumnResizeHandle
import me.rerere.rikkahub.ui.components.ui.ExitRequest
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.rikkahub.ui.theme.LocalUiSlots
import me.rerere.rikkahub.ui.theme.motionAnimationsEnabled
import me.rerere.rikkahub.ui.theme.rememberSlideSpec
import me.rerere.rikkahub.utils.base64Decode
import me.rerere.rikkahub.ui.components.ai.LocalNewChatReveal
import me.rerere.rikkahub.ui.components.fab.LocalAppFab
import me.rerere.rikkahub.ui.components.ai.LocalNewChatTransform
import me.rerere.rikkahub.ui.components.ai.NewChatTransform
import me.rerere.rikkahub.ui.components.ai.rememberNewChatRevealModifier
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import me.rerere.rikkahub.ui.theme.rememberFixedSpec
import me.rerere.rikkahub.utils.navigateToChatPage
import me.rerere.ui.components.AnimatedAlertDialog
import me.rerere.ui.components.RikkaConfirmDialog
import me.rerere.ui.components.SaltModalSheet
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
    val imMode = navController.isImMode
    val scope = rememberCoroutineScope()

    // 留在返回栈中的 ChatVM 仍持有会话，只有前台页面才算已读。
    LifecycleResumeEffect(vm, id) {
        vm.approvals.startViewing(id)
        onPauseOrDispose { vm.approvals.stopViewing(id) }
    }

    val setting by vm.settings.collectAsStateWithLifecycle()
    // 会话状态按 State 交给列表，页面本身只在下面这几个派生值变化时重组。
    // 直接在页面里读 conversation，流式输出每来一个 token 都会让整页（输入框、顶栏、
    // 抽屉、背景）跟着走一遍；真正需要逐 token 更新的只有消息列表。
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
    val subAgentFailed by remember(conversationState) {
        derivedStateOf { conversationState.value.subAgentState == SUB_AGENT_STATE_FAILED }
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
    // 文件夹绑了工作区时，工作区入口只展示这份绑定，改要去抽屉的文件夹菜单里改。
    // 子代理会话自己没有分组，工作区来自父会话的文件夹，那个文件夹可能属于别的助手、这里查不到名字，
    // 所以空串表示「被文件夹接管，但名字未知」
    val folderWorkspaceName = remember(ownFolder, folderBinding) {
        when {
            ownFolder != null && ownFolder.allWorkspaceIds.isNotEmpty() -> ownFolder.name
            folderBinding.isNotEmpty -> ""
            else -> null
        }
    }
    // 竖屏的侧边栏：Material 的模态抽屉，开关、边缘手势与手势仲裁都交给 DrawerState
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val newChatRequest = remember(scope) { ExitRequest(scope) }
    val backgroundHazeState = rememberHazeState()
    val chromeHazeState = rememberHazeState()
    val softwareKeyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current
    val imeInsets = WindowInsets.ime
    // 键盘开合不进组合：inset 每帧都在变，读进这一层等于整页跟着键盘重组一遍，
    // 玻璃、模糊、英雄卡都要重新走一次；这里只订阅「已经收起」这一个信号
    LaunchedEffect(imeInsets, density) {
        snapshotFlow { imeInsets.getBottom(density) > 0 }
            .drop(1) // A hardware keyboard may never open the IME.
            .filter { !it }
            .collect { focusManager.clearFocus(force = true) }
    }

    // 抽屉的开关只走这一条入口。同一个目标在动画途中再点一次，原来的写法会把第二个
    // close / open 排到动画之后再跑一遍空动画；空的这一遍不移动位移，却把 settledValue
    // 与外层读到的 isOpen 错开一帧，之后点外部、返回、拖动都落在一个「已经关掉」的状态上，
    // 抽屉看起来就是卡在原地。
    fun requestDrawer(value: DrawerValue) {
        if (value == DrawerValue.Open) newChatRequest.cancel()
        if (drawerState.targetValue == value) return
        scope.launch {
            if (value == DrawerValue.Open) drawerState.open() else drawerState.close()
        }
    }

    // 抽屉还开着（含打开动画途中、关闭动画途中）就接管返回键：
    // 正在关的时候再发一次 close 只会空转，所以那一下直接把剩下的动画落地，
    // 返回键不至于按下去什么也不发生，也不会漏到导航把页面退掉
    BackHandler(
        enabled = !imMode && (drawerState.isOpen || drawerState.targetValue == DrawerValue.Open),
    ) {
        if (drawerState.targetValue == DrawerValue.Closed) {
            scope.launch { drawerState.snapTo(DrawerValue.Closed) }
        } else {
            requestDrawer(DrawerValue.Closed)
        }
    }

    // 收尾校正：动画结束、状态判定为关闭，位移却还停在打开位置时，说明这一轮 close 没落到
    // Closed 锚点（ModalNavigationDrawer 在布局阶段重算锚点会把进行中的动画改投到最近锚点）。
    // 不补这一下，抽屉从此停在原地，而所有入口都按「已关闭」短路失效
    LaunchedEffect(drawerState) {
        snapshotFlow { drawerState.isAnimationRunning to drawerState.isOpen }
            .distinctUntilChanged()
            .collect { (running, open) ->
                if (running || open) return@collect
                if (drawerState.currentOffset > -1f) drawerState.snapTo(DrawerValue.Closed)
            }
    }

    // Clear input focus so popup transitions cannot reopen the keyboard.
    LaunchedEffect(drawerState.isOpen) {
        if (drawerState.isOpen) {
            focusManager.clearFocus(force = true)
            softwareKeyboardController?.hide()
        }
    }

    val windowDpSize = currentWindowDpSize()
    // 横屏三栏：宽度够同时放下聊天区和左右两列才启用（见 ChatSidePanel.kt）
    val threePaneLayout = !imMode && windowDpSize.width > windowDpSize.height && windowDpSize.width >= 600.dp
    // 左栏在横屏里是一列，不是抽屉：默认展开，顶栏的菜单按钮负责收合
    var sidebarOpen by rememberSaveable { mutableStateOf(true) }
    // 横屏三栏的列宽：拖分隔条改，关掉页面重进还在
    var sidebarWidthDp by rememberSaveable { mutableStateOf(LANDSCAPE_SIDEBAR_WIDTH.value) }
    var chatWidthDp by rememberSaveable { mutableStateOf(0f) }
    var sidebarResizing by remember { mutableStateOf(false) }
    // 转进横屏时把模态抽屉收掉，免得转回竖屏后它还开着（#1304）
    LaunchedEffect(threePaneLayout) {
        if (threePaneLayout && drawerState.targetValue != DrawerValue.Closed) {
            drawerState.close()
        }
    }

    val launchSettings = rememberSettingsLauncher()
    val openSettings: (ContainerSource) -> Unit = { source ->
        // 不先收抽屉：设置页整屏盖上来时它跟着一起退场，
        // 先滑回去再推设置页等于两段动画，反而拖
        newChatRequest.cancel()
        launchSettings(source)
    }
    val transform = remember(id) { NewChatTransform() }
    val newChatReveal = LocalNewChatReveal.current
    val animateNewChat = LocalAnimationsEnabled.current
    val startNewChat: () -> Unit = {
        // 新会话自己从 FAB 的矩形展开；旧页只把源矩形和目的地 id 交出去。
        val chatId = Uuid.random()
        newChatRequest.submit(exit = {
            if (threePaneLayout || imMode) return@submit true
            if (drawerState.targetValue != DrawerValue.Closed) {
                drawerState.close()
            } else if (drawerState.isAnimationRunning) {
                // 目标已关闭不代表退场结束；反向打开时立即放弃这次导航。
                snapshotFlow { drawerState.isAnimationRunning && drawerState.targetValue == DrawerValue.Closed }
                    .first { !it }
            }
            if (!drawerState.isClosed || drawerState.isAnimationRunning || drawerState.targetValue != DrawerValue.Closed) {
                return@submit false
            }
            true
        }) {
            if (animateNewChat) transform.handOff(newChatReveal, chatId)
            navigateToChatPage(navController, chatId)
        }
    }

    val startVoiceMode: () -> Unit = if (archived) ({}) else rememberVoiceModeStarter(vm, setting)

    val inputState = vm.inputState

    // 处理传入的 files 和 text 参数，和草稿的先后由 VM 决定
    LaunchedEffect(files, text) {
        vm.applyIncomingContent(files, text?.base64Decode())
    }

    val chatListState = rememberLazyListState()
    // 深链只在初次进入时定位，返回时由会话保存的阅读位置接管。
    LaunchedEffect(vm, nodeId) {
        snapshotFlow { vm.conversationReady && conversationMessageCount == vm.conversation.value.messageNodes.size }
            .first { it }
        // 首次打开的是空会话时，到这里就结束。首条消息由发送锚点独占定位。
        if (vm.chatPosition == null && conversationMessageCount > 0) {
            val index = conversationState.value.messageNodes.indexOfFirst { it.id == nodeId }
            if (index >= 0) chatListState.requestScrollToItem(index)
            else chatListState.requestScrollToItem(conversationMessageCount + 5)
        }
    }

    // 横屏的工具调用详情：挂在页面最外层，从右侧滑入，不另开窗口
    val toolDetailHost = remember { ToolDetailHostState() }
    // 页面层的只读上下文与动作收成两个对象：下面两个布局分支只 copy 自己不同的字段，
    // 不再把二十多个实参各写一遍。
    var currentView by rememberSaveable(conversationId.toString()) { mutableStateOf(ChatPageView.Messages) }
    val hasMessages = conversationMessageCount > 0
    val view = if (hasMessages) currentView else ChatPageView.Messages
    val reading = view == ChatPageView.Reading
    LaunchedEffect(threePaneLayout, hasMessages, vm.conversationReady) {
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
            subAgentFailed = subAgentFailed,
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

    val revealModifier = rememberNewChatRevealModifier(id)
    val composerOverlay = remember { me.rerere.rikkahub.ui.components.ai.ComposerOverlayState() }
    CompositionLocalProvider(
        LocalNewChatTransform provides transform,
        LocalToolDetailHost provides toolDetailHost,
        me.rerere.rikkahub.ui.components.ai.LocalComposerOverlay provides composerOverlay,
    ) {
        Box(modifier = Modifier.fillMaxSize().then(revealModifier)) {
        if (imMode) {
            ChatPageContent(
                state = pageState,
                actions = pageActions.copy(onOpenSidebar = navController::popBackStack),
            )
        } else if (threePaneLayout) {
            val baseDensity = LocalDensity.current
            // 横屏三栏：整块缩到 75%。三列并排后每列都只剩竖屏的三分之一宽，
            // 字号、行高、控件一起缩，信息量才塞得回去
            CompositionLocalProvider(
                LocalDensity provides Density(
                    density = baseDensity.density * LANDSCAPE_UI_SCALE,
                    fontScale = baseDensity.fontScale,
                ),
            ) {
                // 三列在缩放后的坐标系里量：整块窗口先除回 0.75
                val totalWidth = windowDpSize.width / LANDSCAPE_UI_SCALE
                val maxChatWidth = (totalWidth - (if (sidebarOpen) sidebarWidthDp else 0f).dp - 260.dp)
                    .coerceAtLeast(320.dp)
                // 中列默认按窗口比例，拖过以后按拖出来的宽度
                val chatWidth = (if (chatWidthDp > 0f) chatWidthDp.dp else (totalWidth * 0.4f))
                    .coerceIn(320.dp, maxChatWidth)
                Row(modifier = Modifier.fillMaxSize()) {
                    // 左栏：原来的抽屉内容，横屏里并排放，宽度动画负责开合
                    val sidebarSlideSpec = rememberSlideSpec<Dp>(
                        animated = !setting.displaySetting.disableAnimations,
                    )
                    val sidebarWidth by animateDpAsState(
                        targetValue = if (sidebarOpen) sidebarWidthDp.dp else 0.dp,
                        // 拖动时不要弹簧，手柄和边缘之间不能有一帧的滞后
                        animationSpec = if (sidebarResizing) {
                            snap()
                        } else {
                            sidebarSlideSpec
                        },
                        label = "chatSidebarWidth",
                    )
                    val sidebarVisible = sidebarWidth > 0.dp
                    if (chromeFraction > 0f && sidebarVisible) {
                        Row(Modifier.readingPane(chromeFraction, start = true)) {
                            Box(
                                modifier = Modifier
                                    .width(sidebarWidth)
                                    .fillMaxHeight()
                                    .clipToBounds(),
                            ) {
                                ChatDrawerContent(
                                    navController = navController,
                                    currentConversationId = conversationId,
                                    vm = vm,
                                    settings = setting,
                                    onNewChat = startNewChat,
                                    onOpenSettings = openSettings,
                                    hazeState = backgroundHazeState,
                                    widthOverride = sidebarWidthDp.dp,
                                )
                            }
                            ColumnResizeHandle(
                                onDrag = { delta ->
                                    sidebarWidthDp = (sidebarWidthDp + delta.value).coerceIn(200f, 440f)
                                },
                                onDragStart = { sidebarResizing = true },
                                onDragEnd = { sidebarResizing = false },
                            )
                        }
                    }
                    ChatPageContent(
                        state = pageState.copy(
                            threePane = true,
                            sidebarOpen = sidebarOpen,
                            // 按展开时的宽度测量，滑动中不让侧栏内容重新换行。
                            rightPaneWidth = (totalWidth - chatWidth -
                                (if (sidebarVisible) sidebarWidth + 10.dp else 0.dp)).coerceAtLeast(0.dp),
                        ),
                        actions = pageActions.copy(
                            onOpenSidebar = { sidebarOpen = !sidebarOpen },
                            onChatResize = { delta ->
                                val maxChat = (totalWidth - (if (sidebarOpen) sidebarWidthDp else 0f).dp - 260.dp)
                                    .coerceAtLeast(320.dp)
                                // 读状态本身，不读这一帧的 chatWidth：一次手势里可能连来好几个事件
                                val current = if (chatWidthDp > 0f) chatWidthDp.dp else (totalWidth * 0.4f)
                                chatWidthDp = (current + delta).coerceIn(320.dp, maxChat).value
                            },
                        ),
                    )
                }
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                gesturesEnabled = !reading,
                drawerContent = {
                    ChatDrawerContent(
                        drawerOpen = drawerState.isOpen,
                        navController = navController,
                        currentConversationId = conversationId,
                        vm = vm,
                        settings = setting,
                        onNewChat = startNewChat,
                        onOpenSettings = openSettings,
                        hazeState = backgroundHazeState,
                    )
                },
            ) {
                ChatPageContent(
                    state = pageState.copy(sidebarOpen = drawerState.isOpen),
                    actions = pageActions.copy(
                        onOpenSidebar = { requestDrawer(DrawerValue.Open) },
                    ),
                )
            }
        }
        ToolDetailSidePanel(host = toolDetailHost)
        composerOverlay.panel?.let { me.rerere.rikkahub.ui.components.ai.ComposerMenuLayer(it) }
        }
    }
}

@Composable
private fun ChatPageContent(
    state: ChatPageUiState,
    actions: ChatPageActions,
) {
    val scope = rememberCoroutineScope()
    val wheelReveal = LocalNewChatReveal.current
    val appFab = LocalAppFab.current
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
    // 本轮生成速度：消息列表下方的加载图标与输入区上方的表盘共用这一份采样
    val display = state.setting.displaySetting
    val tokenStatsDisplay = display.effectiveTokenStatsDisplay
    val meterLimit = state.currentChatModel?.maxContextTokens?.takeIf {
        it > 0 && tokenStatsDisplay != TokenStatsDisplay.OFF && canWrite
    }
    val conversationTitle by remember(state.conversationState) {
        derivedStateOf { state.conversationState.value.title }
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

    val workspaceCwds by remember(state.conversationState) {
        derivedStateOf { state.conversationState.value.workspaceCwds }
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
    val quotaModal = generating && quotaProvider != null && quotaExpanded

    // Usage 看板里的最近一次请求速度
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
        ).apply { restoringReading = state.vm.chatPosition is ChatPosition.Reading }
    }
    RestoreChatPosition(state.vm, state.chatListState, chatScrollAnchor)
    val sendActions = ChatSendActions(state.inputState, state.vm, chatScrollAnchor)

    val view = state.view
    val reading = view == ChatPageView.Reading
    val previewProgress = key(state.conversationId) {
        rememberPreviewSwipeProgress(view.showsPreview)
    }
    val messagesVisible by remember(previewProgress) {
        derivedStateOf { previewProgress.value < 1f }
    }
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
    var renameTitle by rememberSaveable(state.conversationId.toString(), archived) { mutableStateOf<String?>(null) }
    val folderPicker = remember(state.conversationId, state.threePane, archived) { ChatFolderPickerState() }
    var showDetails by rememberSaveable { mutableStateOf(false) }
    // Keep the persistent draft (including selection and attachments) untouched during a queue edit.
    var queueEditor by remember(state.vm) { mutableStateOf<ChatInputState?>(null) }
    val editor = queueEditor ?: state.inputState
    var fullscreen by remember(editor, state.conversationId, view, canWrite) { mutableStateOf(false) }
    val editorProgress by androidx.compose.animation.core.animateFloatAsState(
        if (fullscreen) 1f else 0f, me.rerere.rikkahub.ui.theme.rememberFixedSpec(280), label = "editorFullscreen",
    )
    BackHandler(fullscreen) { fullscreen = false }
    val userScroll = remember(editor) { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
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
    val detailsOverlayVisible = showDetails && !state.threePane
    var showFilesSheet by remember { mutableStateOf(false) }
    // 更多功能「终端」：绑了多个可用工作区时先选一个
    var showTerminalSheet by rememberSaveable(state.conversationId.toString()) { mutableStateOf(false) }
    var showUsageSheet by remember { mutableStateOf(false) }
    val chatModelListState = rememberModelListState(
        modelId = state.assistant.chatModelId,
        providers = state.setting.providers,
        type = ModelType.CHAT,
    )
    // 横屏三栏的右栏：一个看板一个标签页，顺序就是标签条上的顺序（状态见 ChatPaneTabs）
    val paneTabs = key(archived) { rememberChatPaneTabs() }
    val availablePanes = if (canWrite) ChatSidePane.entries else ReadOnlyChatPanes
    // 后台任务弹层从输入框里提到这一层：横屏要能把它放进右侧栏
    var showBackgroundTasks by remember { mutableStateOf(false) }
    val backgroundTasks by state.vm.backgroundTasks.collectAsStateWithLifecycle()
    val messageQueue by state.vm.messageQueue.collectAsStateWithLifecycle()
    LaunchedEffect(messageQueue.items, canWrite) {
        val id = queueEditor?.editingMessage ?: return@LaunchedEffect
        if (!canWrite || messageQueue.userMessages.none { it.id == id && it.isEditing }) finishQueueEdit(false)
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

    // 会话详情展开时才解析一次请求快照：工具、系统提示词和本轮注入都按当前配置重新算
    val detailsPanelVisible =
        detailsOverlayVisible || (state.threePane && paneTabs.selected == ChatSidePane.Details)
    val requestPreviewState by produceState<RequestPreviewUiState>(
        RequestPreviewUiState.Idle,
        detailsPanelVisible,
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
        if (!detailsPanelVisible) {
            value = RequestPreviewUiState.Idle
            return@produceState
        }
        value = RequestPreviewUiState.Loading
        value = try {
            RequestPreviewUiState.Ready(state.vm.buildRequestPreview())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            RequestPreviewUiState.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    // 打开某个覆盖层：横屏进右栏的标签页，竖屏还是原来的弹层 / 对话框
    fun openPane(pane: ChatSidePane) {
        if (state.threePane) {
            paneTabs.open(pane)
            return
        }
        when (pane) {
            ChatSidePane.Details -> showDetails = true
            ChatSidePane.Usage -> showUsageSheet = true
            ChatSidePane.Files -> showFilesSheet = true
            // 工作区文件只在横屏右栏里出现；竖屏从输入框的附件 / 工作区入口进
            ChatSidePane.Workspace -> Unit
            ChatSidePane.Terminal -> Unit
            ChatSidePane.TaskTree -> actions.onViewChange(ChatPageView.TaskTree)
            ChatSidePane.ModelPicker -> chatModelListState.open()
            ChatSidePane.BackgroundTasks -> showBackgroundTasks = true
            // 清单与引导在竖屏还是输入区上方那张卡片
            ChatSidePane.Status -> Unit
        }
    }

    val onShowConversationUsage = { openPane(ChatSidePane.Usage) }
    val historyStats by remember(state.conversationState) {
        derivedStateOf { state.conversationState.value.messageNodes
                .flatMap { it.messages }
                .distinctBy { it.id }
                .conversationNerdStats() }
    }
    val fabUsage = if (canWrite && hasMessages && view == ChatPageView.Messages) {
        FabUsage(
            input = contextTokens.takeIf { meterLimit != null },
            limit = meterLimit ?: 0,
            stats = if (tokenStatsDisplay == TokenStatsDisplay.OFF) null else historyStats,
            onMap = { selectionState.cancel(); actions.onViewChange(ChatPageView.Map) },
            onTree = { selectionState.cancel(); actions.onViewChange(ChatPageView.TaskTree) },
            running = generating,
            detailed = tokenStatsDisplay == TokenStatsDisplay.DETAILED,
            showSpeed = display.showGenerationSpeed,
            onShowUsage = onShowConversationUsage,
        )
    } else null
    val launchStats = rememberStatsLauncher()

    // 收掉右栏当前的标签页
    fun closePane() {
        if (!state.threePane) return
        paneTabs.closeSelected()
    }

    fun dismissFiles() {
        if (state.threePane) {
            if (paneTabs.openNames.contains(ChatSidePane.Files.name)) paneTabs.close(ChatSidePane.Files)
        } else {
            showFilesSheet = false
        }
    }

    // 清单与引导：横屏收进右栏，出现时把标签页开出来，不抢当前看板
    val hasStatusContent = canWrite && (todos.isNotEmpty() || messageQueue.guidances.isNotEmpty())
    LaunchedEffect(state.threePane, hasStatusContent) {
        if (!state.threePane || !hasStatusContent) return@LaunchedEffect
        paneTabs.ensureOpen(ChatSidePane.Status)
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
        actions.onViewChange(ChatPageView.Messages)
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

    fun wheelShowOverview() {
        if (!hasMessages) return
        selectionState.cancel()
        actions.onViewChange(ChatPageView.Map)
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
        // 底部渐变遮罩的浓淡：空会话里输入框被抬到页面中间，遮罩跟着淡出，
        // 免得跟着滑下来之前先在卡片周围显出一条底色带
        scrimAlpha: () -> Float = { 1f },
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
            // 空会话里输入区顶边钉在英雄卡下面，高度变化从顶部往下长；
            // 贴底之后再换回底部对齐
            userScroll = userScroll,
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
            onShowBackgroundTasks = { openPane(ChatSidePane.BackgroundTasks) },
            loading = state.loadingJob != null,
            settings = state.setting,
            assistant = state.assistant,
            chatModel = state.currentChatModel,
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
            onOpenModelList = { openPane(ChatSidePane.ModelPicker) },
            onUpdateAssistant = state.vm::updateAssistant,
            onMoreClick = {
                openPane(ChatSidePane.Files)
            },
            fixedAttachmentActions = { afterClose ->
                AttachmentActionList(attachmentPickerActions, state.assistant, state.currentChatModel, afterClose)
            },
            floatingBarItems = state.setting.displaySetting.floatingBarItems,
            onFloatingBarItemClick = { item, source ->
                fun open(screen: Screen) {
                    wheelReveal.start(screen, appFab.wheelPick ?: appFab.fabBounds)
                    state.navController.navigate(screen)
                }
                when (item) {
                    // 聊天槽位只负责把会话列表拉出来；已经展开时不再点一下关掉
                    FloatingBarItem.CHAT -> if (!state.sidebarOpen) actions.onOpenSidebar()
                    FloatingBarItem.MEDIA_CREATION -> open(Screen.MediaCreationSessions)
                    FloatingBarItem.TRANSLATOR -> open(Screen.Translator)
                    FloatingBarItem.ASSISTANT -> open(Screen.Assistant)
                    FloatingBarItem.FAVORITE -> open(Screen.Favorite)
                    FloatingBarItem.HISTORY -> open(Screen.History)
                    FloatingBarItem.STATS -> open(Screen.Stats)
                    FloatingBarItem.IMAGE_GEN -> open(Screen.ImageGen)
                    FloatingBarItem.WORKSPACES -> open(Screen.Workspaces)
                    FloatingBarItem.TERMINAL -> if (terminalWorkspaces.isEmpty()) {
                        state.navController.navigate(Screen.Workspaces)
                    } else {
                        focusManager.clearFocus(force = true)
                        keyboardController?.hide()
                        showTerminalSheet = true
                    }
                    FloatingBarItem.SEARCH -> open(Screen.MessageSearch)
                    FloatingBarItem.SETTINGS -> actions.onOpenSettings(source ?: ContainerSource())
                    FloatingBarItem.NEW_CHAT -> actions.onCreateNewChat()
                    FloatingBarItem.DETAILS -> {
                        focusManager.clearFocus(force = true)
                        keyboardController?.hide()
                        openPane(ChatSidePane.Details)
                    }
                    FloatingBarItem.PROMPTS -> open(Screen.Prompts)
                    FloatingBarItem.QUICK_MESSAGES -> open(Screen.QuickMessages)
                    FloatingBarItem.PROVIDERS -> open(Screen.SettingProvider)
                    FloatingBarItem.READING -> wheelRead()
                    FloatingBarItem.EXPORT -> wheelExport()
                    FloatingBarItem.MAP -> wheelShowOverview()
                    FloatingBarItem.NOTICES -> wheelShowNotices()
                    FloatingBarItem.TASK_TREE -> if (hasMessages) {
                        selectionState.cancel()
                        actions.onViewChange(ChatPageView.TaskTree)
                    }
                    FloatingBarItem.MCP -> state.navController.navigate(Screen.SettingMcp)
                }
            },
            modifier = modifier,
            liftedBy = liftedBy,
            topBarHeightPx = { topBarHeightPx },
            applyWindowInsets = applyWindowInsets,
            deferImeInset = deferImeInset,
            // 横屏三栏去掉输入区上方的渐变遮罩
            showScrim = !state.threePane,
            // 绘制阶段才读，滑动时只重画遮罩，不带着整页重组
            scrimAlpha = scrimAlpha,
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
            scrim = !state.threePane,
            animateGradient = state.loadingJob == null,
        )
        // 横屏时清单与引导收进右栏，输入区不再重复渲染
        CompositionLocalProvider(
            LocalStatsLauncher provides launchStats,
            LocalFabUsage provides fabUsage,
            me.rerere.rikkahub.ui.components.ai.LocalNoticeCount provides notices.size,
            LocalConversationStatusInSidePanel provides state.threePane,
        ) {
        Row(modifier = Modifier.fillMaxSize()) {
        val fraction = state.chromeFraction
        val showChrome = fraction > 0f
        val insets = ScaffoldDefaults.contentWindowInsets
        val densityForInsets = LocalDensity.current
        Box(modifier = Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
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
                        subtitle = "$folderName--$assistantName-$modelName-$providerName",
                        status = state.status.forDisplay(
                            awaiting = pending.any { it.conversationId == state.conversationId },
                            editing = editing,
                        ),
                        hasMessages = hasMessages,
                        threePane = state.threePane,
                        onRename = {
                            focusManager.clearFocus(force = true)
                            renameTitle = state.conversationState.value.title
                        },
                        onShowFolderPicker = {
                            focusManager.clearFocus(force = true)
                            keyboardController?.hide()
                            folderPicker.open()
                        },
                        onShowOverview = ::wheelShowOverview,
                        onExport = ::wheelExport,
                        onDelete = { showDeleteConfirm = true },
                        // 横屏的详情在右侧栏里，而侧栏是模态的、整高盖住顶栏：
                        // 这个提亮只在竖屏（顶栏底下展开）时看得见
                        onToggleDetails = {
                            focusManager.clearFocus(force = true)
                            keyboardController?.hide()
                            openPane(ChatSidePane.Details)
                        },
                    )
                }
            },
            bottomBar = {
                if (view.showsPreview) {
                    Box(
                        Modifier.fillMaxWidth().padding(bottom = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding() + 8.dp),
                        contentAlignment = androidx.compose.ui.Alignment.Center,
                    ) {
                        AnchoredAppFab(
                            icon = me.rerere.hugeicons.HugeIcons.BubbleChat,
                            label = stringResource(R.string.home_page_tab_conversations),
                            onClick = { actions.onViewChange(ChatPageView.Messages) },
                        )
                    }
                } else if (view == ChatPageView.Messages && canWrite && showChrome) {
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
                            scrimAlpha = { motion.fraction },
                        )
                    }
                }
            },
            containerColor = Color.Transparent,
        ) { innerPadding ->
            // 浏览页为返回 FAB 和系统栏保留空间。
            val safeArea = WindowInsets.safeDrawing.asPaddingValues()
            val browsePadding = PaddingValues(
                top = innerPadding.calculateTopPadding(),
                bottom = maxOf(safeArea.calculateBottomPadding(), innerPadding.calculateBottomPadding()),
            )
            Box(modifier = Modifier.fillMaxSize()) {
                ChatMessageLayer(state.conversationId, hasMessages, motion, animated) {
                    // 普通消息和子代理通知共用同一段删除判断，生成中一律拦下
                    val deleteMessage: (UIMessage) -> Unit = { message ->
                        if (state.loadingJob != null) {
                            state.vm.showDeleteBlockedWhileGeneratingError()
                        } else {
                            state.vm.deleteMessage(message)
                        }
                    }
                    ChatList(
                        onUserScroll = { userScroll.tryEmit(Unit) },
                        chromeFraction = fraction,
                        innerPadding = innerPadding,
                        conversationState = state.conversationState,
                        state = state.chatListState,
                        previewListState = previewListState,
                        selectionState = selectionState,
                        scrollAnchor = chatScrollAnchor,
                        loading = state.loadingJob != null,
                        replyMessageId = state.replyMessageId,
                        compressing = state.sessionActivity == SessionActivity.Compressing,
                        onCreateNewChat = actions.onCreateNewChat.takeUnless { reading },
                        processingStatus = state.processingStatus,
                        browsePadding = browsePadding,
                        previewProgress = previewProgress,
                        view = view,
                        onViewChange = actions.onViewChange,
                        onOpenConversation = { id ->
                            actions.onViewChange(ChatPageView.Messages)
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
                        onEditSubAgentNotice = { message, text ->
                            // 子代理通知的正文改写：直接写回会话，不进输入框的编辑状态
                            state.vm.handleMessageEdit(
                                parts = listOf(UIMessagePart.Text(text)),
                                messageId = message.id,
                            )
                        },
                        onForkMessage = {
                            scope.launch {
                                val fork = state.vm.forkMessage(message = it)
                                navigateToChatPage(state.navController, chatId = fork.id)
                            }
                        },
                        onDelete = deleteMessage,
                        onDeleteSubAgentNotice = deleteMessage,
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
                            actions.onViewChange(ChatPageView.Messages)
                            scope.launch {
                                // 预览页滑出、主列表重新挂载都在这一帧，等下一次测量再定位，
                                // 现在算距离用的是预览页那份还没挂上的布局
                                state.chatListState.requestScrollToItem(index)
                            }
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
                        onConversationSystemPromptChange = { newPrompt ->
                            state.vm.updateConversationSystemPrompt(newPrompt)
                        },
                        emptyHero = null,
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
                        onHeroPlaced = { bottom -> emptyHeroBottomPx = bottom },
                    )
                }
                // 用整页宽度计算位移，摘要、详情和点击遮罩一起离场；离屏后停止轮询。
                val queuedNotices = remember(messageQueue.items) { messageQueue.notices }
                val showNotices = canWrite && !detailsOverlayVisible && !quotaModal && queuedNotices.isNotEmpty()
                if (showChrome && messagesVisible && (quotaProvider != null || showNotices)) {
                    Box(Modifier.fillMaxSize().messagePageMotion(previewProgress, direction)) {
                        if (quotaModal) {
                            BackHandler { quotaExpanded = false }
                            Box(
                                modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                                    detectTapGestures { quotaExpanded = false }
                                },
                            )
                        }
                        Column(Modifier.align(Alignment.TopCenter).padding(innerPadding).clipToBounds().readingBar(fraction, top = true)) {
                            if (quotaProvider != null) {
                                key(quotaProvider.id) {
                                    ChatQuotaStrip(
                                        provider = quotaProvider,
                                        expanded = quotaExpanded,
                                        onToggle = { if (generating) quotaExpanded = !quotaExpanded },
                                        obscured = detailsOverlayVisible,
                                        running = generating,
                                        displaySetting = state.setting.displaySetting,
                                        hazeState = overlayHazeState,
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
                    if (index >= 0) state.chatListState.requestScrollToItem(index)
                } else {
                    navigateToChatPage(state.navController, notice.conversationId, nodeId = notice.nodeId)
                }
            },
        )

        if (!state.threePane && !reading) {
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
        // 横屏三栏：右栏是标签页式的看板，聊天区不再被弹层盖住
        if (state.threePane && showChrome) {
            ChatSidePanes(
                availablePanes = availablePanes,
                panes = paneTabs.openPanes.filter { it in availablePanes },
                selected = paneTabs.selected,
                onSelect = { paneTabs.select(it) },
                onOpen = { paneTabs.open(it) },
                onClose = { paneTabs.close(it) },
                onClosePane = { closePane() },
                onOpenConversation = { id ->
                    closePane()
                    navigateToChatPage(state.navController, chatId = id)
                },
                onResize = actions.onChatResize,
                // 右栏向外滑出，释放的宽度交给中列。
                modifier = Modifier
                    .readingPane(fraction, start = false)
                    .width(state.rightPaneWidth)
                    .fillMaxHeight()
                    .padding(start = 4.dp, top = 8.dp, end = 8.dp, bottom = 8.dp),
                // 右栏背后是页面背景，取背景那份 Haze 源；聊天内容的源只覆盖左边
                hazeState = state.backgroundHazeState,
                conversationState = state.conversationState,
                conversationId = state.conversationId,
                assistant = state.assistant,
                chatModel = state.currentChatModel,
                setting = state.setting,
                workspaces = workspaces,
                folderWorkspaceName = state.folderWorkspaceName,
                contextTokens = contextTokens,
                messageCount = state.messageCount,
                requestPreviewState = requestPreviewState,
                todos = todos,
                guidances = messageQueue.guidances,
                pendingAskUser = pendingAskUserSummaries,
                onOpenAskUserSheet = openAskUserSheet,
                hideCompletedTodoCard = state.setting.displaySetting.hideCompletedTodoCard,
                running = state.loadingJob != null,
                inputState = editor,
                attachmentPickerActions = attachmentPickerActions,
                onStartVoiceMode = actions.onStartVoiceMode,
                chatModelListState = chatModelListState,
                backgroundTasks = backgroundTasks,
                vm = state.vm,
            )
        }
        }
        }

        // 竖屏的后台任务弹层；横屏那份由上面的右侧栏接管
        BackgroundTasksSheet(
            visible = canWrite && showBackgroundTasks && !state.threePane,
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

        SaltModalSheet(
            visible = showUsageSheet && !state.threePane,
            onDismissRequest = { showUsageSheet = false },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.chat_message_usage_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                ConversationUsageDetails(
                    messages = state.conversationState.value.currentMessages,
                    contextLength = state.currentChatModel?.effectiveContextWindow,
                )
            }
        }

        // 以下弹窗会修改会话或输入草稿。上面的用量、任务树和导出仍可查看。
        if (!canWrite) return@Surface
        ConversationDetailsTopSheet(
            visible = renameTitle != null,
            onDismiss = { renameTitle = null },
            wrapContentHeight = true,
        ) {
            if (hasMessages && !archived) {
                androidx.compose.material3.TextButton(
                    enabled = renameTitle != null,
                    onClick = {
                        val conversation = state.conversationState.value
                        renameTitle = null
                        state.vm.generateTitle(conversation, force = true)
                    },
                ) {
                    androidx.compose.material3.Text(stringResource(R.string.chat_page_regenerate_title))
                }
            }
            RenameConversationForm(
                initialTitle = renameTitle.orEmpty(),
                onSave = { title -> if (renameTitle != null) state.vm.updateTitle(title) },
                onDismiss = { renameTitle = null },
            )
        }
        ChatFolderPickerSheet(
            state = folderPicker,
            assistants = state.setting.assistants,
            currentAssistantId = conversationAssistantId,
            currentFolderId = state.folderId,
            foldersOfAssistant = state.vm::foldersOfAssistant,
            onSelectFolder = state.vm::updateFolder,
            onCreateFolder = state.vm::createFolder,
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
            visible = showFilesSheet && !state.threePane,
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
            ChatTerminalSheet(
                visible = showTerminalSheet && canWrite,
                workspaces = terminalWorkspaces,
                onDismiss = { showTerminalSheet = false },
            )
        }

        // 横屏用右侧栏里的那份，这里只在竖屏组合
        if (!state.threePane) {
            ModelListSheet(
                state = chatModelListState,
            ) { model ->
                state.vm.setChatModel(model)
            }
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

// 横屏三栏的整体缩放：0.75 就是整体缩小 25%
private const val LANDSCAPE_UI_SCALE = 0.75f

// 横屏三栏左栏的宽度（缩放后的 dp）
private val LANDSCAPE_SIDEBAR_WIDTH = 300.dp
