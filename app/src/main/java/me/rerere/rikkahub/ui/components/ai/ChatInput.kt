package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.layout.ime
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.ui.text.style.TextOverflow
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.QuoteUp
import me.rerere.rikkahub.utils.stripMarkdown
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import kotlin.math.roundToInt
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.Flow
import me.rerere.rikkahub.ui.pages.chat.ChatStatus
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.ModelAbility
import me.rerere.asr.ASRStatus
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.activity.ContainerSource
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.getQuickMessagesOfAssistant
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.FloatingBarItem
import me.rerere.rikkahub.data.model.Guidance
import me.rerere.rikkahub.data.model.QuickMessage
import me.rerere.rikkahub.data.model.TodoItem
import me.rerere.rikkahub.data.model.TodoStatus
import me.rerere.rikkahub.service.InboxState
import me.rerere.rikkahub.ui.components.ai.completion.ChatCompletionProvider
import me.rerere.rikkahub.ui.components.dock.DockAnchor
import me.rerere.rikkahub.ui.components.dock.DockDimensions
import me.rerere.rikkahub.ui.components.message.AskUserPendingSummary
import me.rerere.rikkahub.ui.components.message.ConversationTodoCard
import me.rerere.rikkahub.ui.components.message.StatusRows
import me.rerere.rikkahub.ui.components.message.TodoReminderUi
import me.rerere.rikkahub.ui.components.ui.KeepScreenOn
import me.rerere.rikkahub.ui.components.ui.permission.PermissionManager
import me.rerere.rikkahub.ui.components.ui.permission.PermissionRecordAudio
import me.rerere.rikkahub.ui.components.ui.permission.rememberPermissionState
import me.rerere.rikkahub.ui.context.LocalASRState
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.hooks.ChatInputState
import me.rerere.rikkahub.ui.pages.chat.VoicePhase
import me.rerere.rikkahub.ui.pages.chat.VoiceSessionState
import me.rerere.rikkahub.ui.theme.LocalUiSlots
import me.rerere.rikkahub.ui.theme.adaptiveShape
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberSlideSpec
import me.rerere.rikkahub.ui.theme.motionDpAsState
import me.rerere.rikkahub.utils.SoundEffectPlayer
import me.rerere.ui.toast.ToastType
import org.koin.compose.koinInject

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChatInput(
    fullscreen: Boolean,
    fullscreenProgress: Float,
    onFullscreen: (Boolean) -> Unit,
    imeInsets: WindowInsets,
    state: ChatInputState,
    loading: Boolean,
    settings: Settings,
    // 会话视角下的助手和模型：会话开始后以会话上固定的配置为准
    assistant: Assistant,
    chatModel: Model?,
    workspacePwd: @Composable () -> Unit,
    // 会话任务清单, 由 todo_write 工具维护, 显示在输入区最上方
    todos: List<TodoItem> = emptyList(),
    // 用户手动改清单（点完成、加一条、取消一条）; null 表示这张卡片只读
    onTodosChange: ((List<TodoItem>) -> Unit)? = null,
    injectedLorebookCount: Int = 0,
    hazeState: HazeState,
    modifier: Modifier = Modifier,
    completionProviders: List<ChatCompletionProvider> = emptyList(),
    onOpenModelList: () -> Unit,
    onUpdateAssistant: (Assistant) -> Unit,
    onMoreClick: () -> Unit,
    fixedAttachmentActions: @Composable ((() -> Unit) -> Unit) -> Unit,
    floatingBarItems: List<FloatingBarItem> = emptyList(),
    onFloatingBarItemClick: (item: FloatingBarItem, source: ContainerSource?, fromWheel: Boolean) -> Unit = { _, _, _ -> },
    onCancelClick: () -> Unit,
    onSendClick: () -> Unit,
    onLongSendClick: () -> Unit,
    backToBottom: Boolean = false,
    onBackToBottom: () -> Unit = {},
    // 强制插话：打断当前回复，立刻发送输入框里的内容
    onInterjectClick: () -> Unit = {},
    messageQueue: InboxState = InboxState(),
    onRemoveQueuedMessage: (Uuid) -> Unit = {},
    onMoveQueuedMessage: (Uuid, Uuid) -> Unit = { _, _ -> },
    onBeginEditQueuedMessage: (Uuid) -> Unit = {},
    editingQueue: Boolean = false,
    onCancelQueueEdit: () -> Unit = {},
    onResumeMessageQueue: () -> Unit = {},
    // 引导提示词预设：点选后加进本轮；长按快捷消息按钮把输入框里的内容直接当引导发出去
    guideMessages: List<QuickMessage> = emptyList(),
    onAddGuidance: (QuickMessage) -> Unit = {},
    onSendAsGuidance: () -> Unit = {},
    onGuidanceToggleMode: (Guidance) -> Unit = {},
    onGuidanceEdit: ((Guidance) -> Unit)? = null,
    onGuidanceRemove: (Guidance) -> Unit = {},
    // 待回答的 ask_user 问题：在任务清单卡里显示「需回答的问题」，点击重新打开抽屉
    pendingAskUser: List<AskUserPendingSummary> = emptyList(),
    onOpenAskUserSheet: (String) -> Unit = {},
    runningBackgroundTasks: Int = 0,
    onShowBackgroundTasks: () -> Unit = {},
    onStartVoiceMode: (() -> Unit)? = null,
    voiceState: VoiceSessionState = VoiceSessionState(),
    onStopVoiceMode: () -> Unit = {},
    // 新对话界面把输入框整体上移，放到屏幕中心偏下
    liftedBy: androidx.compose.ui.unit.Dp = 0.dp,
    // 来自消息区的空白轻点和用户滚动，不包括输入框内部滚动或自动跟随回复。
    foldRequests: Flow<Unit>,
    status: ChatStatus,
    // 嵌在页面内容里时由外层负责键盘和导航栏 inset，避免重复留白
    applyWindowInsets: Boolean = true,
    topBarHeightPx: () -> Int = { 0 },
    // 空会话把键盘位移交给页面层做绘制期平移：底栏不再随输入法每帧改高度，
    // 英雄卡、Scaffold 的底部内边距和整页布局都不会跟着键盘动画重排
    deferImeInset: Boolean = false,
) {
    val toaster = LocalToaster.current
    val containerColor = LocalUiSlots.current.inputBar
    val focusManager = LocalFocusManager.current

    val innerShape = adaptiveShape(16.dp)
    var isEditingReasoning by remember { mutableStateOf(false) }
    // 退出编辑态时收起思考编辑器，否则下次编辑另一条带思考的消息会自己弹出来
    LaunchedEffect(state.isEditing()) {
        if (!state.isEditing()) isEditingReasoning = false
    }
    var showReasoningPicker by remember { mutableStateOf(false) }
    var fieldFocused by remember(state) { mutableStateOf(false) }
    val hasContent by remember(state) { derivedStateOf { state.textContent.text.isNotEmpty() } }
    val draft = hasContent || state.isEditing() || editingQueue
    var intent by remember(state, state.editingMessage) { mutableStateOf(InputIntent.Automatic) }
    val editorScroll = remember(state, state.editingMessage) { androidx.compose.foundation.ScrollState(0) }

    val enabledActions = if (settings.displaySetting.enableFloatingBar) fixedAttachmentActions else null

    // 菜单只拦截折叠手势（包括退场期间），不决定输入栏的焦点和尺寸。
    val overlay = remember(state) { ComposerOverlayState() }
    val moreMenu = remember(state, enabledActions != null) { mutableStateOf(false) }
    val quickMenu = remember(state) { mutableStateOf(false) }
    val menuOpen = showReasoningPicker || moreMenu.value || quickMenu.value || overlay.panel != null
    val asr = LocalASRState.current
    val asrState by asr.state.collectAsState()
    val audioInput = chatModel?.inputModalities?.contains(Modality.AUDIO) == true &&
        !voiceState.isActive && !asrState.isRecording
    val (recorder, toggleRecording) = rememberAttachmentRecorder(state, audioInput)
    val recording = asrState.isRecording || recorder.active
    // Permission prompts may precede the first recording frame. Keep a folded draft
    // folded until the recorder actually starts, then hold the mic through partial results.
    val dictating = recording && intent != InputIntent.Automatic
    val ime = WindowInsets.ime
    val inputDensity = androidx.compose.ui.platform.LocalDensity.current
    val keyboardVisible by remember(ime, inputDensity) { derivedStateOf { ime.getBottom(inputDensity) > 0 } }
    val expanded = fullscreen || fullscreenProgress > 0f || voiceState.isActive || showEditor(
        intent, keyboardVisible, draft, recording,
    )
    LaunchedEffect(state, state.editingMessage, recording, state.requestGuidanceFocus, intent) {
        when {
            state.requestGuidanceFocus -> intent = InputIntent.Automatic
            dictating -> intent = InputIntent.Dictating
            intent == InputIntent.Dictating -> intent = InputIntent.Automatic
        }
    }

    fun sendMessage() {
        if (recorder.active || state.isEmpty()) return
        onFullscreen(false)
        onSendClick()
    }

    fun sendMessageWithoutAnswer() {
        if (recorder.active) return
        onFullscreen(false)
        if (!state.isEmpty()) onLongSendClick()
    }

    val edgeInset by motionDpAsState(
        if (expanded || keyboardVisible) DockDimensions.ExpandedInset else DockDimensions.CompactInset,
        label = "composerEdgeInset",
    )
    val keyboard = LocalSoftwareKeyboardController.current
    val safe = WindowInsets.safeDrawing
    val nav = WindowInsets.navigationBars

    // 关闭消息队列后，插话用的临时项只会停留几毫秒，别让它闪一下「待发送」。
    // 后台通知由页面单独展示，不能让它影响底部临时消息的显隐。
    val visibleQueue = remember(messageQueue, settings.enableMessageQueue) {
        val messages = messageQueue.messages
        val hideTransient = !settings.enableMessageQueue && !messageQueue.paused &&
            messages.all { it.sentWithoutQueue }
        messageQueue.copy(items = if (hideTransient) emptyList() else messages)
    }

    val hasDraft by remember(state) { derivedStateOf { !state.isEmpty() } }
    val actions = ComposerActions(
        running = loading, draft = hasDraft, queueCount = visibleQueue.items.size,
        queueEnabled = settings.enableMessageQueue, editingQueue = editingQueue,
    )
    var showQueue by remember(state) { mutableStateOf(false) }
    val canFold = fieldFocused && !draft && !state.requestGuidanceFocus && !recording && !voiceState.isActive &&
        !fullscreen && fullscreenProgress == 0f && !menuOpen && !showQueue && !showReasoningPicker && !isEditingReasoning
    fun foldComposer() {
        // 只切换展示意图，不改草稿、附件或正在编辑的消息。不要清掉其他输入框的焦点。
        intent = InputIntent.Reading
        if (fieldFocused) {
            focusManager.clearFocus(force = true)
            keyboard?.hide()
        }
    }
    androidx.activity.compose.BackHandler(enabled = canFold && !keyboardVisible) { foldComposer() }
    if (canFold) {
        LaunchedEffect(foldRequests, state, state.editingMessage, keyboard, focusManager) {
            foldRequests.collect {
                if (!state.requestGuidanceFocus && intent != InputIntent.Reading) foldComposer()
            }
        }
    }
    if (showQueue) {
        MessageQueueSheet(
            state = visibleQueue,
            onDismiss = { showQueue = false },
            onRemove = onRemoveQueuedMessage,
            onMove = onMoveQueuedMessage,
            onEdit = onBeginEditQueuedMessage,
            onResume = onResumeMessageQueue,
        )
    }

    val hapticFeedback = LocalHapticFeedback.current
    val soundEffectPlayer: SoundEffectPlayer = koinInject()
    LaunchedEffect(Unit) {
        soundEffectPlayer.preload(R.raw.asr_start, R.raw.asr_stop)
    }
    val asrPermission = rememberPermissionState(PermissionRecordAudio)
    PermissionManager(permissionState = asrPermission)
    LaunchedEffect(asrState.status) {
        when (asrState.status) {
            ASRStatus.Listening -> {
                hapticFeedback.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                soundEffectPlayer.play(R.raw.asr_start)
            }

            ASRStatus.Stopping -> {
                hapticFeedback.performHapticFeedback(HapticFeedbackType.GestureEnd)
                soundEffectPlayer.play(R.raw.asr_stop)
            }

            else -> {}
        }
    }
    LaunchedEffect(asrState.errorMessage) {
        asrState.errorMessage?.takeIf { it.isNotBlank() }?.let { message ->
            toaster.show(message = message, type = ToastType.Error)
        }
    }

    // 录音中熄屏会截断语音输入；两种情况共用一个，各放一个的话先结束的那个会清掉亮屏标记
    if (loading || recording) {
        KeepScreenOn()
    }
    fun startAsr() {
        val asrBaseText = state.textContent.text.toString()
        asr.start { transcript ->
            val spacer = if (asrBaseText.isBlank() || transcript.isBlank()) "" else " "
            state.setMessageText(asrBaseText + spacer + transcript)
        }
    }
    val toggleAsr: () -> Unit = {
        when (asr.state.value.status) {
            ASRStatus.Connecting, ASRStatus.Listening -> asr.stop()
            ASRStatus.Idle, ASRStatus.Error -> {
                if (asrPermission.allRequiredPermissionsGranted) startAsr() else asrPermission.requestPermissions()
            }
            ASRStatus.Stopping -> {}
        }
    }
    val toggleMic = if (audioInput) toggleRecording else toggleAsr
    val archived = status == ChatStatus.Archived
    val mic = !archived && !voiceState.isActive && (audioInput || asrState.isAvailable || recording)
    val archivedHint = stringResource(R.string.chat_archived_read_only) + " · " + stringResource(R.string.chat_unarchive)
    // 手势只结束自己启动的那次录音。授权对话框会打断按压，授权后必须重新上划。
    fun startFabVoice(): (() -> Unit)? {
        if (recorder.active || asr.state.value.isRecording) return null
        asrPermission.updatePermissionStates()
        if (!asrPermission.allRequiredPermissionsGranted) {
            asrPermission.requestPermissions()
            return null
        }
        intent = InputIntent.Reading
        if (audioInput) {
            recorder.start()
            return recorder::finish
        }
        startAsr()
        return asr::stop
    }
    val imeLift = if (applyWindowInsets && !deferImeInset) imeInsets.exclude(nav) else WindowInsets()
    val anchor = remember(inputDensity, imeLift) { DockAnchor(inputDensity, imeLift) }
    Box(anchor.pane()) {
        Column(
            modifier = modifier
                .then(
                    if (applyWindowInsets) {
                        if (deferImeInset) {
                            Modifier.navigationBarsPadding()
                        } else {
                            Modifier.windowInsetsPadding(imeInsets).navigationBarsPadding()
                        }
                    } else {
                        Modifier
                    },
                )
                .windowInsetsPadding(safe.only(WindowInsetsSides.Horizontal))
                // Reserve headroom without adding a permanent status-bar-sized spacer.
                .layout { measurable, constraints ->
                    val deferred = if (deferImeInset && applyWindowInsets) {
                        (imeInsets.getBottom(this) - nav.getBottom(this)).coerceAtLeast(0)
                    } else 0
                    // The measured top bar already includes its status bar inset.
                    val headroom = composerHeadroomPx(topBarHeightPx(), safe.getTop(this), (8.dp * (1f - fullscreenProgress)).roundToPx())
                    val cap = constraints.maxHeight - headroom - deferred
                    val child = measurable.measure(constraints.copy(maxHeight = cap.coerceAtLeast(constraints.minHeight)))
                    layout(child.width, child.height) { child.placeRelative(0, 0) }
                }
                .padding(horizontal = edgeInset * (1f - fullscreenProgress))
                .padding(bottom = (edgeInset + liftedBy) * (1f - fullscreenProgress)),
        ) {
            Column(Modifier.clipToBounds().layout { measurable, constraints ->
                val child = measurable.measure(constraints.copy(minHeight = 0))
                val h = (child.height * (1f - fullscreenProgress)).roundToInt()
                layout(child.width, h) { child.placeRelativeWithLayer(0, h - child.height) { alpha = 1f - fullscreenProgress } }
            }) {
                // 清单只在「还没做完」的时候占位置。全部完成后收起来；
                // 想再看回来（比如手动点错了、要取消完成）就关掉设置里的「完成后收起任务清单」。
                val hideCompletedTodos = LocalSettings.current.displaySetting.hideCompletedTodoCard &&
                    todos.isNotEmpty() && todos.all { it.status == TodoStatus.COMPLETED }
                val showTodoSection = todos.isNotEmpty() && !hideCompletedTodos
                // 最后一项移除时保留完整卡片退场，间距也跟着收起。
                val cards = if (showTodoSection || visibleQueue.guidances.isNotEmpty() || pendingAskUser.isNotEmpty()) {
                    listOf(InputStatus(if (showTodoSection) todos else emptyList(), visibleQueue.guidances, pendingAskUser))
                } else emptyList()
                StatusRows(cards, id = { Unit }, cardOwner = state) { _, card ->
                    ConversationTodoCard(
                        hazeState = hazeState,
                        todos = card.todos,
                        onTodosChange = onTodosChange,
                        reminder = if (card.todos.isNotEmpty()) {
                            TodoReminderUi(
                                enabled = assistant.todoReminderEnabled,
                                interval = assistant.todoReminderInterval,
                            )
                        } else {
                            null
                        },
                        onReminderChange = { next ->
                            onUpdateAssistant(
                                assistant.copy(
                                    todoReminderEnabled = next.enabled,
                                    todoReminderInterval = next.interval,
                                )
                            )
                        },
                        guidances = card.guidances,
                        onGuidanceToggleMode = onGuidanceToggleMode,
                        onGuidanceEdit = onGuidanceEdit,
                        onGuidanceRemove = onGuidanceRemove,
                        pendingQuestions = card.questions,
                        onPendingQuestionClick = onOpenAskUserSheet,
                        running = loading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 8.dp),
                    )
                }
                if (injectedLorebookCount > 0) {
                    InjectionHintText(
                        text = stringResource(R.string.chat_page_worldbook_injected, injectedLorebookCount),
                        modifier = Modifier.padding(horizontal = 8.dp).padding(bottom = 8.dp),
                    )
                }
                val rowSlideSpec = rememberSlideSpec<IntOffset>()
                val rowScaleSpec = rememberSlideSpec<Float>()
                val rowFadeSpec = rememberEffectsSpec<Float>()
                val rowEnter: EnterTransition =
                    expandVertically(rememberSlideSpec(), expandFrom = Alignment.Bottom) +
                        slideInVertically(rowSlideSpec) { it / 2 } +
                        fadeIn(rowFadeSpec) +
                        scaleIn(rowScaleSpec, initialScale = 0.96f)
                val rowExit: ExitTransition =
                    shrinkVertically(rememberSlideSpec(), shrinkTowards = Alignment.Bottom) +
                        slideOutVertically(rowSlideSpec) { it / 2 } +
                        fadeOut(rowFadeSpec) +
                        scaleOut(rowScaleSpec, targetScale = 0.96f)
                state.quote?.let { QuoteRow(quote = it, onRemove = state::clearQuote) }
                AnimatedVisibility(
                    visible = voiceState.phase != VoicePhase.Off,
                    enter = rowEnter,
                    exit = rowExit,
                ) {
                    Column(Modifier.padding(bottom = 8.dp)) {
                        VoiceModeRow(
                            state = voiceState,
                            onStop = onStopVoiceMode,
                            onRetry = { onStartVoiceMode?.invoke() },
                        )
                        androidx.compose.material3.HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        )
                    }
                }
                AnimatedVisibility(
                    visible = expanded && state.isEditing(),
                    enter = rowEnter,
                    exit = rowExit,
                ) {
                    Box(Modifier.padding(bottom = 8.dp)) {
                        EditingBanner(
                            state = state,
                            shape = innerShape,
                            onEditReasoning = { isEditingReasoning = true },
                            queueEdit = editingQueue,
                            onCancel = {
                                if (editingQueue) onCancelQueueEdit()
                                else if (state.isEditing()) state.clearInput()
                            },
                        )
                    }
                }
                // 紧贴 Dock 外侧，和其他输入提示一起在全屏编辑时收起。
                workspacePwd()
            }

            ChatInputContainer(
                overlay = overlay,
                // 宿主的停靠点已避开导航栏，只传本页实际多让出的键盘高度。
                anchor = anchor,
                fullscreenProgress = fullscreenProgress,
                appearance = fabAppearance(status, draft, dictating),
                expanded = expanded,
                color = containerColor,
                haze = hazeState,
                settings = settings.displaySetting,
                audioInput = audioInput,
                onClick = {
                    if (archived) {
                        toaster.show(archivedHint, type = ToastType.Info)
                    } else if (dictating) toggleMic() else {
                        intent = InputIntent.Automatic
                        state.requestGuidanceFocus = true
                    }
                },
                startVoice = if (mic) ::startFabVoice else null,
                onWheelAction = { onFloatingBarItemClick(it, null, true) },
                backToBottom = backToBottom,
                onBackToBottom = onBackToBottom,
            ) { ready, compactHit ->
                Box(Modifier.padding(horizontal = ComposerButtonMargin)) {
                    val quickMessages = remember(settings.quickMessages, assistant.quickMessageIds) {
                        settings.getQuickMessagesOfAssistant(assistant)
                    }
                    val modelName = chatModel?.displayName
                    val expandedPlaceholder = if (modelName != null) {
                        stringResource(R.string.chat_input_placeholder_expanded, modelName)
                    } else {
                        stringResource(R.string.chat_input_placeholder)
                    }
                    val reasoningSupported = chatModel?.abilities?.contains(ModelAbility.REASONING) == true
                    ComposerRow(
                        actions = actions,
                        ready = ready,
                        expanded = expanded,
                        compactHit = compactHit,
                        mic = mic,
                        recording = recording,
                        audioInput = audioInput,
                        toggleMic = toggleMic,
                        cancel = onCancelClick,
                        send = { sendMessage() },
                        holdSend = { sendMessageWithoutAnswer() },
                        interject = onInterjectClick,
                        openQueue = { showQueue = true },
                        more = { width ->
                            AttachmentButton(onMoreClick, floatingBarItems,
                                onSelect = { item, source -> onFloatingBarItemClick(item, source, false) },
                                fixedActions = enabledActions, joinedWidth = width, menuOpen = moreMenu,
                            )
                        },
                        holdModel = onOpenModelList,
                        hasReasoning = reasoningSupported,
                        tapModel = {
                            if (reasoningSupported) showReasoningPicker = true else onOpenModelList()
                        },
                        model = { expansion ->
                            ComposerMenu(
                                expanded = showReasoningPicker,
                                onDismiss = { showReasoningPicker = false },
                                button = {
                                    ChatInputModelPill(
                                        chatModel,
                                        assistant.reasoningLevel.takeIf { reasoningSupported },
                                        expansion,
                                    )
                                },
                            ) { afterClose ->
                                ReasoningMenuContent(
                                    reasoningLevel = assistant.reasoningLevel,
                                    onUpdateReasoningLevel = { onUpdateAssistant(assistant.copy(reasoningLevel = it)) },
                                    modelName = chatModel?.displayName,
                                    onOpenModelList = onOpenModelList,
                                    useL3HubStyle = settings.displaySetting.useL3HubReasoningStyle,
                                    afterClose = afterClose,
                                )
                            }
                        },
                        quick = { width, last ->
                            QuickMessageButton(
                                quickMessages, guideMessages, state, onAddGuidance,
                                onSendAsGuidance, width, last, quickMenu,
                            )
                        },
                    ) { expansion ->
                        val hint = if (expanded) expandedPlaceholder else stringResource(R.string.floating_bar_item_chat)
                        TextInputRow(
                            state = state,
                            assistant = assistant,
                            completionProviders = completionProviders,
                            onSendMessage = { sendMessage() },
                            expansion = expansion,
                            fullscreen = fullscreen,
                            fullscreenProgress = fullscreenProgress,
                            onFullscreen = onFullscreen,
                            editorScroll = editorScroll,
                            placeholder = { MorphingPlaceholder(hint) },
                            onFocusChange = { focused ->
                                fieldFocused = focused
                                if (focused) intent = InputIntent.Automatic
                            },
                        )
                    }
                }
            }
        }
    }

    val editingReasoning = state.editingReasoning
    if (isEditingReasoning && editingReasoning != null) {
        FullScreenEditor(
            textState = editingReasoning,
            placeholder = stringResource(R.string.chat_input_reasoning_placeholder),
        ) {
            isEditingReasoning = false
        }
    }
}

internal fun composerHeadroomPx(topBar: Int, safeTop: Int, gap: Int): Int =
    maxOf(topBar, safeTop) + gap

private data class InputStatus(
    val todos: List<TodoItem>,
    val guidances: List<Guidance>,
    val questions: List<AskUserPendingSummary>,
)

/** 输入框的世界书提示和历史回执共用同一种注入说明。 */
@Composable
internal fun InjectionHintText(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

@Composable
private fun QuoteRow(quote: String, onRemove: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = HugeIcons.QuoteUp,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = remember(quote) { quote.stripMarkdown() },
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(onClick = onRemove) {
                Icon(
                    imageVector = HugeIcons.Cancel01,
                    contentDescription = stringResource(R.string.chat_input_remove_quote),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
