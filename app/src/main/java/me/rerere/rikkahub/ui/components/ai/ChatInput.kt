package me.rerere.rikkahub.ui.components.ai

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import me.rerere.rikkahub.ui.pages.chat.UsageAnchors
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.ModelAbility
import me.rerere.asr.ASRState
import me.rerere.asr.ASRStatus
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.activity.ContainerSource
import me.rerere.rikkahub.data.datastore.InputLayoutStyle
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
import me.rerere.rikkahub.ui.components.message.AskUserPendingSummary
import me.rerere.rikkahub.ui.components.message.ConversationTodoCard
import me.rerere.rikkahub.ui.components.message.LocalConversationStatusInSidePanel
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
import me.rerere.rikkahub.ui.theme.adaptiveHorizontalPadding
import me.rerere.rikkahub.ui.theme.adaptiveShape
import me.rerere.rikkahub.ui.theme.motionContentSize
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberSlideSpec
import me.rerere.rikkahub.ui.theme.rememberFixedSpec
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
    // 会话任务清单, 由 todo_write 工具维护, 显示在输入区最上方
    todos: List<TodoItem> = emptyList(),
    // 用户手动改清单（点完成、加一条、取消一条）; null 表示这张卡片只读
    onTodosChange: ((List<TodoItem>) -> Unit)? = null,
    usageAnchors: UsageAnchors?,
    injectedLorebookCount: Int = 0,
    hazeState: HazeState,
    modifier: Modifier = Modifier,
    completionProviders: List<ChatCompletionProvider> = emptyList(),
    onOpenModelList: () -> Unit,
    onUpdateAssistant: (Assistant) -> Unit,
    onMoreClick: () -> Unit,
    fixedAttachmentActions: @Composable ((() -> Unit) -> Unit) -> Unit,
    floatingBarItems: List<FloatingBarItem> = emptyList(),
    onFloatingBarItemClick: (FloatingBarItem, ContainerSource?) -> Unit = { _, _ -> },
    onCancelClick: () -> Unit,
    onSendClick: () -> Unit,
    onLongSendClick: () -> Unit,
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
    // 输入区顶边被钉住时（新会话里抬到英雄卡下面），高度变化要从顶部往下展开：
    // 底部对齐是给贴屏幕底部的常态用的，容器高度动画追不上卡片时，
    // 卡片顶边会先冲出去、再落回锚点，收起和再展开都能看到闪一下
    pinContentToTop: Boolean = false,
    userScroll: Flow<Unit>,
    status: ChatStatus,
    // 嵌在页面内容里时由外层负责键盘和导航栏 inset，避免重复留白
    applyWindowInsets: Boolean = true,
    topBarHeightPx: () -> Int = { 0 },
    // 空会话把键盘位移交给页面层做绘制期平移：底栏不再随输入法每帧改高度，
    // 英雄卡、Scaffold 的底部内边距和整页布局都不会跟着键盘动画重排
    deferImeInset: Boolean = false,
    // 输入区上方的底部渐变遮罩；横屏三栏里消息本来就有边界，不再压这一层
    showScrim: Boolean = true,
    // 遮罩浓淡：空会话里输入框被抬到页面中间，遮罩要跟着淡出，
    // 否则一张卡片周围先多出一圈底色带。用取值函数而不是数值：
    // 滑动那几百毫秒里它每帧都在变，读在绘制阶段，别让整页跟着重组
    scrimAlpha: () -> Float = { 1f },
) {
    val toaster = LocalToaster.current
    val containerColor = LocalUiSlots.current.inputBar
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    val singleLine = settings.displaySetting.inputLayoutStyle == InputLayoutStyle.SINGLE
    val containerShape = if (singleLine) RoundedCornerShape(32.dp) else adaptiveShape(settings.displaySetting.uiCornerRadius.dp)
    // 内层圆角按固定的 8dp 内缩算，左右内边距怎么调都不会影响上下观感
    val innerShape = adaptiveShape((settings.displaySetting.uiCornerRadius - 8).coerceAtLeast(2).dp)
    var isEditingReasoning by remember { mutableStateOf(false) }
    // 退出编辑态时收起思考编辑器，否则下次编辑另一条带思考的消息会自己弹出来
    LaunchedEffect(state.isEditing()) {
        if (!state.isEditing()) isEditingReasoning = false
    }
    var showReasoningPicker by remember { mutableStateOf(false) }
    var fieldFocused by remember(state) { mutableStateOf(false) }
    val hasContent by remember(state) { derivedStateOf { state.textContent.text.isNotEmpty() } }
    val draft = hasContent || state.isEditing() || editingQueue
    var intent by remember(state, state.editingMessage, singleLine) { mutableStateOf(InputIntent.Automatic) }
    val editorScroll = remember(state, state.editingMessage) { androidx.compose.foundation.ScrollState(0) }

    val enabledActions = if (settings.displaySetting.enableFloatingBar) fixedAttachmentActions else null

    // Keep both anchors mounted through the last frame of the popup exit.
    val moreMenu = remember(state, singleLine, enabledActions != null) { mutableStateOf(false) }
    val quickMenu = remember(state, singleLine) { mutableStateOf(false) }
    val menuOpen = moreMenu.value || quickMenu.value
    val asr = LocalASRState.current
    val asrState by asr.state.collectAsState()
    val audioInput = chatModel?.inputModalities?.contains(Modality.AUDIO) == true &&
        !voiceState.isActive && !asrState.isRecording
    val (recorder, toggleRecording) = rememberAttachmentRecorder(state, audioInput)
    val recording = asrState.isRecording || recorder.active
    // Permission prompts may precede the first recording frame. Keep a folded draft
    // folded until the recorder actually starts, then hold the mic through partial results.
    val dictating = recording && singleLine && intent != InputIntent.Automatic
    val expanded = fullscreen || fullscreenProgress > 0f || !singleLine || voiceState.isActive || showEditor(
        intent, fieldFocused, state.requestGuidanceFocus, draft, recording, menuOpen,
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
        if (!singleLine) {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
        onSendClick()
    }

    fun sendMessageWithoutAnswer() {
        if (recorder.active) return
        onFullscreen(false)
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        if (!state.isEmpty()) onLongSendClick()
    }

    // IME dismissal is handled once by ChatPage. Read insets only at layout/draw time.
    val safe = WindowInsets.safeDrawing
    val nav = WindowInsets.navigationBars

    // 关闭消息队列后，插话用的临时项只会停留几毫秒，别让它闪一下「待发送」。
    // 后台通知由页面单独展示，不能让它影响底部临时消息的显隐。
    val visibleQueue = remember(messageQueue, settings.enableMessageQueue) {
        val messages = messageQueue.userMessages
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
    if (singleLine && expanded && !recording && !voiceState.isActive &&
        !fullscreen && fullscreenProgress == 0f && !menuOpen && !showQueue && !showReasoningPicker && !isEditingReasoning
    ) {
        LaunchedEffect(userScroll, state, state.editingMessage) {
            userScroll.collect {
                if (intent != InputIntent.Reading) {
                    intent = InputIntent.Reading
                    fieldFocused = false
                    state.requestGuidanceFocus = false
                    focusManager.clearFocus(force = true)
                    keyboardController?.hide()
                }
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
    var asrBaseText by remember(state) { mutableStateOf("") }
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
    val toggleAsr: () -> Unit = {
        when (asrState.status) {
            ASRStatus.Listening -> asr.stop()
            ASRStatus.Idle, ASRStatus.Error -> {
                if (!asrPermission.allRequiredPermissionsGranted) {
                    asrPermission.requestPermissions()
                } else {
                    asrBaseText = state.textContent.text.toString()
                    asr.start { transcript ->
                        val spacer =
                            if (asrBaseText.isBlank() || transcript.isBlank()) "" else " "
                        state.setMessageText(asrBaseText + spacer + transcript)
                    }
                }
            }
            ASRStatus.Connecting, ASRStatus.Stopping -> {}
        }
    }
    val toggleMic = if (audioInput) toggleRecording else toggleAsr
    val mic = !voiceState.isActive && (audioInput || asrState.isAvailable || recording)
    val toggleFabMic: () -> Unit = {
        if (!recording) intent = InputIntent.Reading
        toggleMic()
    }
    // 保留遮罩和键盘边界，滑动切页时不叠加主题底色。
    val scrimColor = Color.Transparent
    // 嵌在空会话页面中间时不需要底部渐变遮罩
    val scrimModifier = if (applyWindowInsets && showScrim) {
        Modifier.drawBehind {
            val endY = if (deferImeInset) {
                // 空态底栏本来就不含键盘 inset，不必再读它，免得跟着键盘每帧重画遮罩
                size.height.toFloat()
            } else {
                (size.height - imeInsets.getBottom(this)).coerceAtLeast(1f)
            }
            val brush = Brush.verticalGradient(
                colors = listOf(
                    scrimColor.copy(alpha = 0f),
                    scrimColor.copy(alpha = scrimColor.alpha * scrimAlpha()),
                ),
                startY = 0f,
                endY = endY,
            )
            drawRect(brush)
        }
    } else {
        Modifier
    }
    Box(modifier = scrimModifier) {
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
                .then(if (singleLine) Modifier.padding(horizontal = 8.dp * (1f - fullscreenProgress))
                    else Modifier.adaptiveHorizontalPadding(8.dp * (1f - fullscreenProgress)))
                .padding(bottom = (8.dp + liftedBy) * (1f - fullscreenProgress))
                // 内容贴底对齐：输入框向上长高时按钮的屏幕位置不动。
                // 空会话里输入区是顶部钉住、向下生长的，槽位已经是定值，容器高度不该再跟着
                // 每一次测量走一段动画：animateContentSize 会把槽位里 1px 的抖动抹成一段
                // 300ms 的高矮动画，底栏高度逐帧变，英雄卡和输入区抬升量就跟着逐帧重排。
                // 贴底以后才需要这段平滑：清单、消息队列、编辑提示条进出都靠它。
                .then(
                    if (pinContentToTop || singleLine || fullscreenProgress > 0f) Modifier
                    else Modifier.motionContentSize(alignment = Alignment.BottomStart)
                ),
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
                val cards = if (!LocalConversationStatusInSidePanel.current &&
                    (showTodoSection || visibleQueue.guidances.isNotEmpty() || pendingAskUser.isNotEmpty())
                ) {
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
                    Text(
                        text = stringResource(R.string.chat_page_worldbook_injected, injectedLorebookCount),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                usageAnchors?.DockSlot()
            }

            ChatInputContainer(
                fullscreenProgress = fullscreenProgress,
                appearance = if (singleLine) fabAppearance(status, draft, dictating) else null,
                expanded = expanded,
                editorShape = containerShape,
                color = containerColor,
                haze = hazeState,
                settings = settings.displaySetting,
                audioInput = audioInput,
                onClick = {
                    if (dictating) toggleFabMic() else {
                        intent = InputIntent.Automatic
                        state.requestGuidanceFocus = true
                    }
                },
                onHold = if (mic) toggleFabMic else null,
                onWheelAction = { onFloatingBarItemClick(it, null) },
            ) { ready ->
                Column(
                    modifier = if (singleLine) Modifier.padding(8.dp) else Modifier.padding(
                        horizontal = settings.displaySetting.inputPadding.dp,
                        vertical = 4.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    val quickMessages = remember(settings.quickMessages, assistant.quickMessageIds) {
                        settings.getQuickMessagesOfAssistant(assistant)
                    }
                    val asrButton: @Composable () -> Unit = {
                        if (mic) AsrButton(
                            state = if (audioInput) ASRState(
                                status = if (recorder.active) ASRStatus.Listening else ASRStatus.Idle,
                                isAvailable = true,
                            ) else asrState,
                            audioInput = audioInput,
                            onClick = toggleMic,
                        )
                    }
                    val interjectButton: @Composable () -> Unit = {
                        if (actions.interject && !recorder.active) {
                            InterjectAction(actions, 36.dp, true, onInterjectClick) { showQueue = true }
                        }
                    }
                    val sendButton: @Composable () -> Unit = {
                        AnimatedVisibility(
                            visible = !recording,
                            enter = fadeIn(rememberEffectsSpec()) + expandHorizontally(rememberFixedSpec(200)),
                            exit = fadeOut(rememberEffectsSpec()) + shrinkHorizontally(rememberFixedSpec(200)),
                        ) {
                            SendButton(
                                showStop = actions.stop,
                                saving = editingQueue,
                                empty = !actions.draft,
                                onClick = { sendMessage() },
                                onLongClick = if (actions.stop) onCancelClick else ::sendMessageWithoutAnswer,
                            )
                        }
                    }
                    val reasoningButton: @Composable () -> Unit = {
                        if (chatModel?.abilities?.contains(ModelAbility.REASONING) == true) {
                            ReasoningButton(
                                modelName = chatModel.displayName,
                                onOpenModelList = onOpenModelList,
                                reasoningLevel = assistant.reasoningLevel,
                                onUpdateReasoningLevel = {
                                    onUpdateAssistant(assistant.copy(reasoningLevel = it))
                                },
                                onlyIcon = true,
                                useL3HubStyle = settings.displaySetting.useL3HubReasoningStyle,
                            )
                        }
                    }

                    if (singleLine) {
                        val modelName = chatModel?.displayName
                        val expandedPlaceholder = if (modelName != null) {
                            stringResource(R.string.chat_input_placeholder_expanded, modelName)
                        } else {
                            stringResource(R.string.chat_input_placeholder)
                        }
                        val reasoningSupported = chatModel?.abilities?.contains(ModelAbility.REASONING) == true
                        TextInputRow(
                            state = state,
                            assistant = assistant,
                            completionProviders = completionProviders,
                            onSendMessage = { sendMessage() },
                            modifier = Modifier.weight(1f, fill = false),
                            showQuickMessageButton = false,
                            compact = true,
                            fullscreen = fullscreen,
                            fullscreenProgress = fullscreenProgress,
                            onFullscreen = onFullscreen,
                            editorScroll = editorScroll,
                            placeholder = { MorphingPlaceholder(expandedPlaceholder) },
                            onFocusChange = { fieldFocused = it },
                        )
                        ComposerRow(
                            actions = actions,
                            ready = ready,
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
                                AttachmentButton(onMoreClick, floatingBarItems, onFloatingBarItemClick, enabledActions, width, moreMenu)
                            },
                            holdModel = onOpenModelList,
                            tapModel = {
                                if (reasoningSupported) showReasoningPicker = true else onOpenModelList()
                            },
                            hasReasoning = reasoningSupported,
                            model = {
                                ChatInputModelPill(chatModel, assistant.reasoningLevel.takeIf { reasoningSupported }, expanded)
                            },
                            quick = { width, last ->
                                QuickMessageButton(
                                    quickMessages, guideMessages, state, onAddGuidance,
                                    onSendAsGuidance, width, last, quickMenu,
                                )
                            },
                        )
                    } else {
                        TextInputRow(
                            fullscreen = fullscreen,
                            fullscreenProgress = fullscreenProgress,
                            onFullscreen = onFullscreen,
                            editorScroll = editorScroll,
                            modifier = Modifier.weight(1f, fill = false),
                            state = state,
                            assistant = assistant,
                            completionProviders = completionProviders,
                            onSendMessage = { sendMessage() },
                            guideMessages = guideMessages,
                            onAddGuidance = onAddGuidance,
                            onSendAsGuidance = onSendAsGuidance,
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                IconButton(
                                    onClick = onOpenModelList,
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    ChatInputModelIcon(chatModel)
                                }
                                reasoningButton()
                            }

                            AttachmentButton(onMoreClick, floatingBarItems, onFloatingBarItemClick, enabledActions)

                            asrButton()
                            interjectButton()
                            sendButton()
                        }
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

    ReasoningPicker(
        visible = showReasoningPicker,
        reasoningLevel = assistant.reasoningLevel,
        onDismissRequest = { showReasoningPicker = false },
        onUpdateReasoningLevel = { onUpdateAssistant(assistant.copy(reasoningLevel = it)) },
        modelName = chatModel?.displayName,
        onOpenModelList = onOpenModelList,
        useL3HubStyle = settings.displaySetting.useL3HubReasoningStyle,
    )
}

internal fun composerHeadroomPx(topBar: Int, safeTop: Int, gap: Int): Int =
    maxOf(topBar, safeTop) + gap

private data class InputStatus(
    val todos: List<TodoItem>,
    val guidances: List<Guidance>,
    val questions: List<AskUserPendingSummary>,
)
