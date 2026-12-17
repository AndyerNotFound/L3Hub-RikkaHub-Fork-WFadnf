package me.rerere.rikkahub.ui.pages.chat

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalScrollCaptureInProgress
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceAtLeast
import androidx.compose.ui.zIndex
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.isEmptyUIMessage
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.getAssistantById
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.data.model.getChatModelOf
import me.rerere.rikkahub.data.model.selectBranch
import me.rerere.rikkahub.data.model.withConversation
import me.rerere.rikkahub.service.ChatError
import me.rerere.rikkahub.service.canContinueMessage
import me.rerere.rikkahub.ui.components.message.ChatMessage
import me.rerere.rikkahub.ui.components.ui.ErrorCardsDisplay
import me.rerere.rikkahub.ui.components.ui.glassOverlayColor
import me.rerere.rikkahub.ui.components.ui.shadow.FilledIconButton
import me.rerere.rikkahub.ui.hooks.ImeLazyListAutoScroller
import me.rerere.rikkahub.ui.modifier.MotionExpandCollapse
import me.rerere.rikkahub.ui.pages.quickstart.QuickStartCard
import me.rerere.rikkahub.ui.style.IconButton
import me.rerere.rikkahub.ui.theme.ChatFontProvider
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import me.rerere.rikkahub.ui.theme.adaptiveHorizontalPadding
import me.rerere.rikkahub.ui.theme.adaptiveHorizontalPaddingValue
import me.rerere.rikkahub.ui.theme.fixedMotionSpec
import me.rerere.rikkahub.ui.theme.fullWidthHorizontalInset
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberFastSpatialSpec
import me.rerere.rikkahub.ui.theme.rememberSlideSpec
import me.rerere.rikkahub.utils.plus
import me.rerere.ui.components.Tooltip
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.uuid.Uuid

private const val TAG = "ChatList"
private const val LoadingIndicatorKey = "LoadingIndicator"
private const val ScrollBottomKey = "ScrollBottomKey"

// 消息之间的纵向间距：原来由 LazyColumn 的 verticalArrangement 统一给 12dp，
// 现在改成 0，交给每个 item 按分组情况自己加，这样同组和跨组才能用不同的间距。
private val MESSAGE_GAP_JOINED = 2.dp
private val MESSAGE_GAP_ROLE_CHANGE = 16.dp

@Composable
private fun ReplyLoadingRow(loading: Boolean, processingStatus: String?) {
    MotionExpandCollapse(visible = loading) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = MESSAGE_GAP_ROLE_CHANGE, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ContainedLoadingIndicator(modifier = Modifier.size(28.dp))
            MotionExpandCollapse(visible = processingStatus != null) {
                Text(
                    text = processingStatus ?: "",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 气泡分组用的角色：只有普通的气泡消息才参与分组。
 *
 * 压缩检查点、子代理通知在界面上是独立卡片，不是气泡，所以返回 null 打断分组；
 * SYSTEM / TOOL 这类不走气泡样式的节点同理，各自单独成组。空消息不占高度，也打断分组。
 */
private fun MessageNode.bubbleGroupRole(): MessageRole? {
    val message = messages.getOrNull(selectIndex) ?: return null
    if (message.isContextCheckpoint || message.isSubAgentNotice) return null
    if (message.parts.isEmptyUIMessage()) return null
    return when (message.role) {
        MessageRole.USER, MessageRole.ASSISTANT -> message.role
        else -> null
    }
}

/** 折叠过渡里要按消息 id 取回当时那条分支；节点已经换掉时退回当前分支。 */
private fun MessageNode.selectingMessage(messageId: Uuid): MessageNode {
    if (currentMessage.id == messageId) return this
    val index = messages.indexOfFirst { it.id == messageId }
    return if (index >= 0) copy(selectIndex = index) else this
}

@Composable
internal fun ChatList(
    usageMeter: (@Composable (UIMessage, List<UIMessage>) -> Unit)?,
    onUserScroll: () -> Unit,
    chromeFraction: Float,
    innerPadding: PaddingValues,
    // 直接收 State 而不是读好的值：会话每个 token 都会换一份，页面那一层读了它
    // 就会跟着整页重组。把读取留在列表自己的作用域里，流式输出只重组列表。
    conversationState: State<Conversation>,
    state: LazyListState,
    previewListState: LazyListState,
    selectionState: ChatSelectionState,
    // 新消息入场的 id 由 ChatPage 统一跟踪：空会话时 ChatList 还没挂载，
    // 跟踪器放在这里的话首条消息会被当成"打开会话的历史"，一条动画都不播
    enteringMessageIds: Set<Uuid> = emptySet(),
    onMessageEnterFinished: (Uuid) -> Unit = {},
    scrollAnchor: ChatScrollAnchorState,
    loading: Boolean,
    replyMessageId: Uuid?,
    // 当前轮次的生成速度，加载图标的颜色按它取
    compressing: Boolean = false,
    processingStatus: String? = null,
    browsePadding: PaddingValues,
    previewProgress: Animatable<Float, *>,
    view: ChatPageView,
    canOpenTree: Boolean,
    onViewChange: (ChatPageView) -> Unit,
    onOpenConversation: (Uuid) -> Unit,
    settings: Settings,
    bubbleHazeState: HazeState? = null,
    // 输入区与旧版浮层可取样消息列表，气泡本身只使用背景源。
    contentSource: HazeState? = null,
    errors: List<ChatError> = emptyList(),
    onDismissError: (Uuid) -> Unit = {},
    onClearAllErrors: () -> Unit = {},
    onRegenerate: (UIMessage) -> Unit = {},
    onContinue: ((UIMessage) -> Unit)? = null,
    onEdit: (UIMessage) -> Unit = {},
    // 子代理通知的编辑/删除；都不传时通知只读（预览、导出这类复用）
    onEditSubAgentNotice: ((UIMessage, String) -> Unit)? = null,
    onDeleteSubAgentNotice: ((UIMessage) -> Unit)? = null,
    onForkMessage: (UIMessage) -> Unit = {},
    onDelete: (UIMessage) -> Unit = {},
    onUpdateMessage: (MessageNode) -> Unit = {},
    onClickSuggestion: (String) -> Unit = {},
    onTranslate: ((UIMessage, java.util.Locale) -> Unit)? = null,
    onClearTranslation: (UIMessage) -> Unit = {},
    onJumpToMessage: (Int) -> Unit = {},
    onToolApproval: ((toolCallId: String, approved: Boolean, reason: String) -> Unit)? = null,
    onToolAnswer: ((toolCallId: String, answer: String) -> Unit)? = null,
    onOpenAskUserSheet: ((toolCallId: String) -> Unit)? = null,
    onToggleFavorite: ((MessageNode) -> Unit)? = null,
    onConversationSystemPromptChange: ((String?) -> Unit)? = null,
    emptyHero: (@Composable () -> Unit)? = null,
    // 滚到最底部后继续上拉、松手时回调；不传就不启用这个手势
    onCreateNewChat: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val currentView by rememberUpdatedState(view)
    val currentOnViewChange by rememberUpdatedState(onViewChange)
    val treeEnabled by rememberUpdatedState(canOpenTree)
    val conversationId by remember(conversationState) { derivedStateOf { conversationState.value.id } }
    val treeProgress = key(conversationId) { rememberPreviewSwipeProgress(view == ChatPageView.TaskTree) }
    val savedPages = key(conversationId) { rememberSaveableStateHolder() }
    // 归档后仍能翻看、分享其它分支，但只改页面的副本，不写回选中下标。
    val archived by remember(conversationState) { derivedStateOf { conversationState.value.isArchived } }
    val archivePreview = if (archived) {
        remember(conversationState.value) { mutableStateOf(conversationState.value) }
    } else null
    val displayedState = archivePreview ?: conversationState
    val currentConversationState by rememberUpdatedState(displayedState)
    val swipeToConversationMap by rememberUpdatedState(settings.displaySetting.swipeToConversationMap)
    val layoutDirection = LocalLayoutDirection.current
    val layoutDirectionSign = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f
    val showNormal by remember(previewProgress) { derivedStateOf { previewProgress.value < 1f } }
    val showPreview by remember(previewProgress, treeProgress) {
        derivedStateOf { previewProgress.value > 0f && treeProgress.value < 1f }
    }
    LaunchedEffect(showPreview, view) {
        if (!showPreview && !view.showsPreview) savedPages.removeState("map")
    }
    // 拖到整页宽时也要保留手势宿主，等松手完成判定再卸载。
    val showTree by remember(treeProgress) {
        derivedStateOf { currentView == ChatPageView.TaskTree || treeProgress.value > 0f }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .previewSwipeGesture(
                progress = treeProgress,
                scope = scope,
                layoutDirection = layoutDirection,
                view = view,
                canEnterPreview = { treeEnabled && currentView == ChatPageView.Map },
                isPreviewMode = { currentView == ChatPageView.TaskTree },
                onPreviewModeChange = { currentOnViewChange(if (it) ChatPageView.TaskTree else ChatPageView.Map) },
            )
            .previewSwipeGesture(
                progress = previewProgress,
                scope = scope,
                layoutDirection = layoutDirection,
                view = view,
                canEnterPreview = {
                    currentView == ChatPageView.Messages && swipeToConversationMap &&
                        currentConversationState.value.messageNodes.isNotEmpty()
                },
                isPreviewMode = { currentView.showsPreview },
                canExitPreview = { currentView == ChatPageView.Map },
                onPreviewModeChange = { currentOnViewChange(if (it) ChatPageView.Map else ChatPageView.Messages) },
            ),
    ) {
        if (showNormal) {
            Box(Modifier.fillMaxSize().messagePageMotion(previewProgress, layoutDirection)) {
                ChatListNormal(
                    usageMeter = usageMeter,
                    onUserScroll = onUserScroll,
                    chromeFraction = chromeFraction,
                    onShareStart = { if (currentView == ChatPageView.Reading) currentOnViewChange(ChatPageView.Messages) },
                    innerPadding = innerPadding,
                    conversationState = displayedState,
                    state = state,
                    scrollAnchor = scrollAnchor,
                    loading = loading,
                    replyMessageId = replyMessageId,
                    compressing = compressing,
                    processingStatus = processingStatus,
                    settings = settings,
                    bubbleHazeState = bubbleHazeState,
                    contentSource = contentSource.takeUnless { showPreview },
                    errors = errors,
                    onDismissError = onDismissError,
                    onClearAllErrors = onClearAllErrors,
                    onRegenerate = onRegenerate,
                    onContinue = onContinue,
                    onEdit = onEdit.takeUnless { archived },
                    onEditSubAgentNotice = onEditSubAgentNotice.takeUnless { archived },
                    onDeleteSubAgentNotice = onDeleteSubAgentNotice.takeUnless { archived },
                    onForkMessage = onForkMessage.takeUnless { archived },
                    onDelete = onDelete.takeUnless { archived },
                    onUpdateMessage = { node ->
                        if (archivePreview != null) {
                            archivePreview.value = archivePreview.value.selectBranch(node.id, node.selectIndex)
                        } else {
                            onUpdateMessage(node)
                        }
                    },
                    onClickSuggestion = onClickSuggestion,
                    onTranslate = onTranslate.takeUnless { archived },
                    onClearTranslation = onClearTranslation,
                    onToolApproval = onToolApproval.takeUnless { archived },
                    onToolAnswer = onToolAnswer.takeUnless { archived },
                    onOpenAskUserSheet = onOpenAskUserSheet.takeUnless { archived },
                    onToggleFavorite = onToggleFavorite.takeUnless { archived },
                    onConversationSystemPromptChange = onConversationSystemPromptChange.takeUnless { archived },
                    emptyHero = emptyHero,
                    onCreateNewChat = onCreateNewChat,
                    selectionState = selectionState,
                    enteringMessageIds = enteringMessageIds,
                    onMessageEnterFinished = onMessageEnterFinished,
                )
            }
        }

        val sideInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
        if (showPreview) {
            Box(Modifier.fillMaxSize().graphicsLayer {
                val offset = 1f - previewProgress.value - treeProgress.value
                translationX = offset * size.width * layoutDirectionSign
                alpha = 1f - kotlin.math.abs(offset) * 0.6f
            }.windowInsetsPadding(sideInsets)) {
                savedPages.SaveableStateProvider("map") {
                    ChatListPreview(
                        innerPadding = browsePadding,
                        conversation = displayedState.value,
                        chatListState = state,
                        listState = previewListState,
                        settings = settings,
                        onJumpToMessage = onJumpToMessage,
                    )
                }
            }
        }
        if (showTree) {
            savedPages.SaveableStateProvider("tree") {
                SubAgentTaskTree(
                    conversationId = conversationId,
                    onOpenConversation = onOpenConversation,
                    innerPadding = browsePadding,
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        val p = treeProgress.value
                        translationX = (1f - p) * size.width * layoutDirectionSign
                        alpha = 0.4f + p * 0.6f
                    }.windowInsetsPadding(sideInsets).treeEdgeSwipe(treeProgress, currentView == ChatPageView.TaskTree) {
                        currentOnViewChange(ChatPageView.Map)
                    },
                )
            }
        }
    }
}

@Composable
private fun ChatListNormal(
    usageMeter: (@Composable (UIMessage, List<UIMessage>) -> Unit)?,
    onUserScroll: () -> Unit,
    chromeFraction: Float,
    onShareStart: () -> Unit,
    innerPadding: PaddingValues,
    conversationState: State<Conversation>,
    state: LazyListState,
    scrollAnchor: ChatScrollAnchorState,
    loading: Boolean,
    replyMessageId: Uuid?,
    compressing: Boolean,
    processingStatus: String? = null,
    settings: Settings,
    bubbleHazeState: HazeState? = null,
    contentSource: HazeState? = null,
    errors: List<ChatError>,
    onDismissError: (Uuid) -> Unit,
    onClearAllErrors: () -> Unit,
    onRegenerate: (UIMessage) -> Unit,
    onContinue: ((UIMessage) -> Unit)?,
    onEdit: ((UIMessage) -> Unit)?,
    onEditSubAgentNotice: ((UIMessage, String) -> Unit)?,
    onDeleteSubAgentNotice: ((UIMessage) -> Unit)?,
    onForkMessage: ((UIMessage) -> Unit)?,
    onDelete: ((UIMessage) -> Unit)?,
    onUpdateMessage: (MessageNode) -> Unit,
    onClickSuggestion: (String) -> Unit,
    onTranslate: ((UIMessage, java.util.Locale) -> Unit)?,
    onClearTranslation: (UIMessage) -> Unit,
    selectionState: ChatSelectionState,
    enteringMessageIds: Set<Uuid>,
    onMessageEnterFinished: (Uuid) -> Unit,
    onToolApproval: ((toolCallId: String, approved: Boolean, reason: String) -> Unit)? = null,
    onToolAnswer: ((toolCallId: String, answer: String) -> Unit)? = null,
    onOpenAskUserSheet: ((toolCallId: String) -> Unit)? = null,
    onToggleFavorite: ((MessageNode) -> Unit)? = null,
    onConversationSystemPromptChange: ((String?) -> Unit)? = null,
    emptyHero: (@Composable () -> Unit)? = null,
    onCreateNewChat: (() -> Unit)? = null,
) {
    val conversation = conversationState.value
    val scope = rememberCoroutineScope()
    val follow = remember(state, conversation.id, loading, scrollAnchor, scrollAnchor.scrollRequest) {
        ChatFollowLock(loading && scrollAnchor.followReply &&
            (scrollAnchor.scrollPending || (!scrollAnchor.restoringReading && !state.canScrollForward)))
    }
    if (loading) {
        FollowStreamingReply(state, scrollAnchor, follow)
    }
    val currentFollow by rememberUpdatedState(follow)
    var isRecentScroll by remember { mutableStateOf(false) }
    val conversationUpdated by rememberUpdatedState(conversation)
    val density = LocalDensity.current
    val meterPlacement = remember { UsageMeterPlacement() }
    val dockInsetPx = with(density) { innerPadding.calculateBottomPadding().toPx() }.roundToInt()
    val activity = LocalActivity.current as? me.rerere.rikkahub.RouteActivity
    // 监听器只注册一次，设置和内边距要实时读：首次组合时设置可能还是 Settings.dummy()
    val currentDisplaySetting by rememberUpdatedState(settings.displaySetting)
    val bottomGap = 32.dp * chromeFraction
    val currentGap by rememberUpdatedState(bottomGap)
    val currentInnerPadding by rememberUpdatedState(innerPadding)

    DisposableEffect(Unit) {
        val listener: (Boolean) -> Boolean = { isVolumeUp ->
            val displaySetting = currentDisplaySetting
            if (displaySetting.enableVolumeKeyScroll) {
                // 列表视口包含标题栏和输入区遮住的部分，翻页时只按可见区域计算
                val padding = currentInnerPadding
                val coveredPx = with(density) {
                    (padding.calculateTopPadding() + currentGap + padding.calculateBottomPadding()).toPx()
                }
                val scrollAmount = (state.layoutInfo.viewportSize.height - coveredPx) *
                    displaySetting.volumeKeyScrollRatio
                scope.launch {
                    val lock = currentFollow
                    scrollAnchor.pinned = false
                    lock.input(false)
                    state.scrollBy(if (isVolumeUp) -scrollAmount else scrollAmount)
                    lock.input(!isVolumeUp && !state.canScrollForward)
                }
                true
            } else false
        }
        activity?.volumeKeyListeners?.add(listener)
        onDispose {
            activity?.volumeKeyListeners?.remove(listener)
        }
    }

    // 聊天选择（状态放在外层，顶栏菜单也能直接进入多选）
    val selectedItems = selectionState.selectedItems
    val selectionProgress = animateFloatAsState(
        targetValue = if (selectionState.selecting) 1f else 0f,
        animationSpec = rememberSlideSpec<Float>(),
        label = "chatSelectionSlide",
    )
    var showExportSheet by remember { mutableStateOf(false) }

    // 自动跟随键盘滚动
    ImeLazyListAutoScroller(lazyListState = state, canScroll = scrollAnchor::allowsImeScroll)

    // 发送后用户消息置顶，最后一条消息把下面不够一屏的部分用空白补上
    val lastNodeMinHeight = scrollAnchor.rememberLastNodeMinHeight(
        listState = state,
        nodes = conversation.messageNodes,
        bottomKey = ScrollBottomKey,
    )

    val assistant = remember(
        settings.assistants,
        conversation.assistantId,
        conversation.config,
        conversation.modeInjectionIds,
        conversation.lorebookIds,
    ) {
        // 工作区等配置在会话开始后以会话上固定的为准
        settings.getAssistantById(conversation.assistantId)?.withConversation(conversation)
    }
    val modelById = remember(settings.providers) {
        settings.providers
            .flatMap { it.models }
            .associateBy { it.id }
    }
    val lastMessageIndex = conversation.messageNodes.lastIndex
    val lastAssistantIndex = conversation.messageNodes.indexOfLast {
        it.currentMessage.role == MessageRole.ASSISTANT
    }
    // 捕获这个值而不是整份会话，消息条的 lambda 才能跨 chunk 复用
    val conversationId = conversation.id

    // 同一条节点里切换分支（编辑后重发、重新生成、点分支箭头）时，
    // 旧的正文向下滑走、新的从下方滑入；流式输出 id 不变，不会走这里。
    // 滑入 / 缩放与页面转场同档位；fade 仍走 effects 档。三者同时开始、同时结束，进出共用同一组参数
    val foldSize = rememberFastSpatialSpec<IntSize>()
    val foldEnterFade = rememberEffectsSpec<Float>()
    val foldSlide = rememberSlideSpec<IntOffset>()
    val foldScale = rememberSlideSpec<Float>()

    val pullEnabled = settings.displaySetting.swipeUpToNewChat &&
        onCreateNewChat != null && conversation.messageNodes.isNotEmpty()
    val createPullMax = with(density) { 300.dp.toPx() }
    val pull = remember(state, conversationId, pullEnabled, createPullMax) {
        NewChatPull(createPullMax, with(density) { 12.dp.toPx() })
    }
    val createNewChat by rememberUpdatedState(onCreateNewChat)
    // 回弹只影响绘制，不把上一轮未完成的距离带到下一轮。
    var returning by remember(pull) { mutableFloatStateOf(0f) }
    val animationsEnabled = LocalAnimationsEnabled.current
    val pullObserver = if (pullEnabled) {
        Modifier.pointerInput(pull, animationsEnabled) {
            var settleJob: Job? = null
            try {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (down.type != PointerType.Touch) return@awaitEachGesture
                    // 新手势只清空触发距离，不截断仍在绘制的回弹。
                    pull.begin()
                    // 在列表消费抬手前区分正常松手和系统取消，不消费触摸事件。
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull()
                        if (change != null && change.id == down.id && change.pressed) continue
                        val distance = pull.distance
                        val released = change != null && change.id == down.id && change.changedToUp()
                        if (pull.finish(released && !state.canScrollForward)) {
                            createNewChat?.invoke()
                        } else if (distance > 0f) {
                            val start = (distance + returning).coerceAtMost(createPullMax)
                            settleJob?.cancel()
                            returning = start
                            settleJob = scope.launch {
                                animate(start, 0f, animationSpec = fixedMotionSpec(animationsEnabled, 240)) { value, _ ->
                                    returning = value
                                }
                            }
                        }
                        break
                    }
                }
            } finally {
                settleJob?.cancel()
                returning = 0f
                pull.finish(false)
            }
        }
    } else Modifier

    // 跟随回复和取消置顶不依赖上滑新建开关。
    val notifyScroll by rememberUpdatedState(onUserScroll)
    val createPullConnection = remember(state, pull, scrollAnchor) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                if (available.y != 0f) {
                    scrollAnchor.pinned = false
                    currentFollow.input(available.y < 0f && !state.canScrollForward)
                }
                if (!pullEnabled) return Offset.Zero
                if (state.canScrollForward) {
                    if (pull.distance > 0f) pull.finish(false)
                    return Offset.Zero
                }
                // 下滑先收回拉伸量；不足一屏的短会话可能没有 post-scroll。
                if (available.y > 0f || !state.canScrollBackward) {
                    return Offset(0f, pull.drag(available.y))
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                if (consumed.y != 0f) notifyScroll()
                if (state.canScrollForward) return Offset.Zero
                if (consumed.y < 0f) currentFollow.input(true)
                return if (pullEnabled && available.y < 0f) {
                    Offset(0f, pull.drag(available.y))
                } else Offset.Zero
            }
        }
    }

    // 流式输出时会频繁重组，只在相关配置变了才重新查找模型
    val needsSetup = remember(settings.init, settings.providers, settings.chatModelId, settings.assistants, conversation.assistantId, conversation.config) {
        !settings.init && settings.getChatModelOf(conversation) == null
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { meterPlacement.updateRoot(it.boundsInRoot()) },
    ) {
        // 顶部留白放进 contentPadding，让消息可以滚动到透明标题栏下面
        // 全宽组件：左右不再留白，气泡/卡片的边缘直接对齐屏幕；
        // 刘海和侧边系统栏的安全区照样让出来
        val contentHorizontalPadding = adaptiveHorizontalPaddingValue(ChatMessageMargin) + fullWidthHorizontalInset()
        val listContentPadding = PaddingValues(
            horizontal = contentHorizontalPadding,
            vertical = 16.dp,
        ) + PaddingValues(
            top = innerPadding.calculateTopPadding(),
            bottom = innerPadding.calculateBottomPadding() + bottomGap,
        )

        // 判断最近是否滚动：滚动中就标记；键一变（开始或停止滚动）就重来，1500ms 后撤掉
        LaunchedEffect(state.isScrollInProgress) {
            if (state.isScrollInProgress) isRecentScroll = true
            delay(1500)
            isRecentScroll = false
        }

        ChatFontProvider(displaySetting = settings.displaySetting) {
            LazyColumn(
                state = state,
                contentPadding = listContentPadding,
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(0.dp),
                modifier = Modifier
                    .fillMaxSize()
                    // Drop it during generation or compression to avoid blurring every new token.
                    .then(
                        if (contentSource != null && !loading && !compressing) {
                            Modifier.hazeSource(contentSource, zIndex = 1f)
                        } else {
                            Modifier
                        }
                    )
                    // 详情面板把 topBar 撑高后，topPadding 会跟着涨到几百 dp；
                    // 渐隐带按它算会把上半屏消息整片吃掉，所以封顶到顶栏本体的量级。
                    // 生成与空闲时保持同一条渐隐带，避免消息透到透明顶栏下。
                    .then(
                        if (chromeFraction == 0f) Modifier else Modifier.topFadingEdge(
                            height = minOf(innerPadding.calculateTopPadding() + 24.dp, 160.dp) * chromeFraction,
                        )
                    )
                    .then(pullObserver)
                    .nestedScroll(createPullConnection),
            ) {
            itemsIndexed(
                items = conversation.messageNodes,
                key = { _, item -> item.id },
                // 普通消息、压缩检查点、子代理通知的 item 结构不同：标出类型，LazyColumn 才能在
                // 滚出屏幕后按类型复用组合槽位，不必为换了一种节点重建整条 item。
                contentType = { _, item -> item.currentMessage.role },
            ) { index, node ->
                // 同角色连续的两条消息算一组：气泡接缝两侧的圆角收小、间距压到最小
                val groupRole = node.bubbleGroupRole()
                val joinedToPrevious = groupRole != null &&
                    conversation.messageNodes.getOrNull(index - 1)?.bubbleGroupRole() == groupRole
                val joinedToNext = groupRole != null &&
                    conversation.messageNodes.getOrNull(index + 1)?.bubbleGroupRole() == groupRole
                val itemGap = if (joinedToPrevious) MESSAGE_GAP_JOINED else MESSAGE_GAP_ROLE_CHANGE
                MessageEnterSlide(
                    messageId = node.id,
                    animateEnter = node.id in enteringMessageIds,
                    onEnterFinished = onMessageEnterFinished,
                ) {
                    Column(
                        // 置顶时最后一条消息要撑够一屏，锚点才停得住
                        modifier = if (index == lastMessageIndex) {
                            Modifier.chatAnchorMinHeight(lastNodeMinHeight)
                        } else {
                            Modifier
                        },
                    ) {
                        if (itemGap > 0.dp) {
                            Spacer(Modifier.height(itemGap))
                        }
                        ChatSelectableMessage(
                            progress = selectionProgress,
                            endAligned = groupRole == MessageRole.USER,
                            checked = node.id in selectedItems,
                            // 加在消息本身（不含加载行）上，量出锚点高度
                            modifier = if (node.id == scrollAnchor.nodeId) {
                                Modifier.chatAnchorMessage(scrollAnchor)
                            } else {
                                Modifier
                            },
                            onSelectChange = {
                                if (!selectedItems.contains(node.id)) {
                                    selectedItems.add(node.id)
                                } else {
                                    selectedItems.remove(node.id)
                                }
                            },
                            enabled = selectionState.selecting,
                        ) {
                            val currentMessageId = node.currentMessage.id
                            AnimatedContent(
                                targetState = currentMessageId,
                                transitionSpec = {
                                    (slideInVertically(foldSlide) { it / 2 } +
                                        fadeIn(foldEnterFade) +
                                        scaleIn(foldScale, initialScale = 0.92f)) togetherWith
                                        (slideOutVertically(foldSlide) { it / 2 } +
                                            fadeOut(foldEnterFade) +
                                            scaleOut(foldScale, targetScale = 0.92f)) using
                                        SizeTransform(clip = false) { _, _ -> foldSize }
                                },
                                contentAlignment = Alignment.TopCenter,
                                label = "messageFold",
                            ) { shownMessageId ->
                                // 退出动画里的那一份要拿旧分支，不能跟着节点读当前消息，
                                // 否则两层画的是同一段正文，收放就看不见了
                                val shownNode = remember(node, shownMessageId) {
                                    node.selectingMessage(shownMessageId)
                                }
                                Box(modifier = Modifier.fillMaxWidth()) {
                                    ChatMessage(
                                        node = shownNode,
                                        // 确认导出后集合仍保留；退出多选就应立即恢复角色描边。
                                        selected = selectionState.selecting && node.id in selectedItems,
                                        avatarNavigationEnabled = !selectionState.selecting,
                                        // 每帧重新 snapshotModel 会造出一个新对象，ChatMessage 就没法跳过
                                        model = remember(shownNode) {
                                            shownNode.currentMessage.modelId?.let(modelById::get)
                                                ?: shownNode.currentMessage.snapshotModel()
                                        },
                                        assistant = assistant,
                                        // Bind generation to the actual reply, not the last list item.
                                        // Before first output and during branch exit, old replies stay idle.
                                        loading = isGeneratingReply(
                                            loading = loading,
                                            compressing = compressing,
                                            replyMessageId = replyMessageId,
                                            shownMessageId = shownMessageId,
                                            selectedMessageId = currentMessageId,
                                        ),
                                        allowRegenerate = !conversation.isArchived && conversation.config?.bridgeDelegation == null,
                                        onContinue = if (onContinue != null && !loading && !compressing &&
                                            index == lastMessageIndex && conversation.canContinueMessage(shownMessageId)
                                        ) {
                                            { onContinue(shownNode.currentMessage) }
                                        } else null,
                                        onRegenerate = {
                                            onRegenerate(shownNode.currentMessage)
                                        },
                                        onEdit = onEdit?.let { action ->
                                            { action(shownNode.currentMessage) }
                                        },
                                        onEditSubAgentNotice = onEditSubAgentNotice,
                                        onDeleteSubAgentNotice = onDeleteSubAgentNotice?.let { delete ->
                                            { delete(shownNode.currentMessage) }
                                        },
                                        onFork = onForkMessage?.let { action ->
                                            { action(shownNode.currentMessage) }
                                        },
                                        onDelete = onDelete?.let { action ->
                                            { action(shownNode.currentMessage) }
                                        },
                                        // 读 conversationUpdated 而不是捕获当前的会话对象：
                                        // 否则每来一个 token 这里都会换一个新 lambda，旧消息也跟着整条重组
                                        onShare = {
                                            val nodes = conversationUpdated.messageNodes
                                            val index = nodes.indexOfFirst { it.id == node.id }
                                            if (index >= 0) {
                                                onShareStart()
                                                selectionState.start(nodes.take(index + 1).map { it.id })
                                            }
                                        },
                                        onUpdate = {
                                            onUpdateMessage(it)
                                        },
                                        isFavorite = node.isFavorite,
                                        onToggleFavorite = onToggleFavorite?.let { toggle -> { toggle(node) } },
                                        onTranslate = onTranslate,
                                        onClearTranslation = onClearTranslation,
                                        onToolApproval = onToolApproval,
                                        onToolAnswer = onToolAnswer,
                                        onOpenAskUserSheet = onOpenAskUserSheet,
                                        hazeState = bubbleHazeState,
                                        conversationId = conversationId,
                                        lastMessage = index == lastMessageIndex,
                                        joinedToPrevious = joinedToPrevious,
                                        joinedToNext = joinedToNext,
                                    )
                                }
                            }
                        }
                        // 进度条和指标挂在生成区域（最后一条助手消息）末尾，由同一个容器粘性定位。
                        if (index == lastAssistantIndex && usageMeter != null) {
                            meterPlacement.SlotPlaceholder()
                        }
                        // 加载行计入内容高度，置顶所需的空白只补在它下面。
                        if (index == lastMessageIndex) {
                            ReplyLoadingRow(loading, processingStatus)
                        }
                    }
                }
            }

            // 聊天回复建议：最新消息下方，竖向排列成选择题样式
            if (chromeFraction > 0f && !conversation.isArchived && conversation.chatSuggestions.isNotEmpty()) {
                item(key = "ChatSuggestions") {
                    Column(Modifier.clipToBounds().readingBar(chromeFraction, top = false)) {
                        Spacer(Modifier.height(MESSAGE_GAP_ROLE_CHANGE))
                        ChatSuggestionsColumn(
                            suggestions = conversation.chatSuggestions,
                            onClickSuggestion = onClickSuggestion,
                        )
                    }
                }
            }

            if (chromeFraction > 0f && !loading && assistant?.allowConversationSystemPrompt == true && onConversationSystemPromptChange != null) {
                item(key = "ConversationSystemPrompt") {
                    Column(Modifier.clipToBounds().readingBar(chromeFraction, top = false)) {
                        Spacer(Modifier.height(MESSAGE_GAP_ROLE_CHANGE))
                        ConversationSystemPromptButton(
                            customSystemPrompt = conversation.customSystemPrompt,
                            onSystemPromptChange = onConversationSystemPromptChange,
                        )
                    }
                }
            }

            if (conversation.messageNodes.isEmpty()) {
                item(LoadingIndicatorKey) {
                    ReplyLoadingRow(loading, processingStatus)
                }
            }

            // 没有可用模型就发不了消息，放在消息后面，空会话时在顶部、有消息时贴着输入框
            if (chromeFraction > 0f && needsSetup) {
                item(key = "QuickStartCard") {
                    QuickStartCard(modifier = Modifier.clipToBounds().readingBar(chromeFraction, top = false))
                }
            }

            // 为了能正确滚动到这
            item(ScrollBottomKey) {
                Spacer(
                    Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                )
            }
            }
            if (usageMeter != null && lastAssistantIndex >= 0) {
                val latestMessage = conversation.messageNodes[lastAssistantIndex].currentMessage
                val anchorNodeId = conversation.messageNodes[lastAssistantIndex].id
                val statsMessages = conversation.currentMessages
                Box(Modifier.fillMaxWidth().padding(horizontal = contentHorizontalPadding)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .offset {
                                val info = state.layoutInfo
                                val visible = info.visibleItemsInfo.any { it.key == anchorNodeId }
                                val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
                                meterPlacement.offset(
                                    dockInsetPx = dockInsetPx,
                                    anchorVisible = visible,
                                    anchorBelow = !visible && lastAssistantIndex > lastVisible,
                                )
                            }
                            .onSizeChanged { meterPlacement.contentHeight = it.height },
                    ) {
                        usageMeter(latestMessage, statsMessages)
                    }
                }
            }
        }

        if (chromeFraction > 0f) Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .graphicsLayer { translationY = size.height * (1f - chromeFraction) },
        ) {
            // 错误消息卡片
            ErrorCardsDisplay(
                errors = errors,
                onDismissError = onDismissError,
                onClearAllErrors = onClearAllErrors,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(5f)
            )

            // 完成选择
            ChatSelectionToolbar(
                state = selectionState,
                allIds = conversation.messageNodes.map { it.id },
                onConfirm = {
                    // 退出多选但保留选中项：导出表照着这份列表挑消息
                    selectionState.confirm()
                    if (conversation.messageNodes.any { it.id in selectedItems }) {
                        showExportSheet = true
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .offset(y = -(48).dp),
            )

            // 导出对话框
            ChatExportSheet(
                visible = showExportSheet,
                onDismissRequest = {
                    showExportSheet = false
                    // 导出表收掉，这次多选就结束了
                    selectionState.cancel()
                },
                conversation = conversation,
                selectedMessages = conversation.messageNodes.filter { it.id in selectedItems }
                    .map { it.currentMessage }
            )

            val captureProgress = LocalScrollCaptureInProgress.current

            // 消息快速跳转
            MessageJumper(
                show = isRecentScroll && !state.isScrollInProgress && settings.displaySetting.showMessageJumper && !captureProgress,
                onLeft = settings.displaySetting.messageJumperOnLeft,
                scope = scope,
                state = state
            )

            if (conversation.currentMessages.isEmpty() && emptyHero != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(bottom = 32.dp)
                ) {
                    emptyHero()
                }
            }

        }
        if (pullEnabled) {
            val trackColor = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.24f)
            val fillColor = MaterialTheme.colorScheme.onSecondaryContainer
            Surface(
                shape = CircleShape,
                // 拉满换色，明确告诉用户"现在松手就会新建"；
                // 底色跟「玻璃透明度」走，0.7 的下限保证压着消息正文时还认得出是一块胶囊
                color = glassOverlayColor(
                    base = if (pull.armed) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                    floor = 0.7f,
                ),
                tonalElevation = 3.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = innerPadding.calculateBottomPadding() + 24.dp)
                    .graphicsLayer {
                        // 在图层相位读拉伸量：只重绘这一层，不重组整个列表
                        val progress = sqrt(((pull.distance + returning) / createPullMax).coerceIn(0f, 1f))
                        alpha = progress
                        translationY = (1f - progress) * 24.dp.toPx()
                    },
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = if (pull.armed) stringResource(R.string.chat_page_pull_release_new_chat) else stringResource(R.string.chat_page_pull_keep_pulling),
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Canvas(
                        modifier = Modifier
                            .width(140.dp)
                            .height(4.dp),
                    ) {
                        // 同样在绘制阶段读 state，拖动时只重画这条进度条
                        val p = sqrt(((pull.distance + returning) / createPullMax).coerceIn(0f, 1f))
                        val corner = CornerRadius(size.height / 2f)
                        drawRoundRect(color = trackColor, cornerRadius = corner)
                        drawRoundRect(
                            color = fillColor,
                            size = Size(size.width * p, size.height),
                            cornerRadius = corner,
                        )
                    }
                }
            }
        }

    }
}
