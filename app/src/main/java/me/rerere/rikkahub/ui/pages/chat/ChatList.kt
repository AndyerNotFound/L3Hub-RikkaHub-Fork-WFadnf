package me.rerere.rikkahub.ui.pages.chat

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyListItemInfo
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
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
import androidx.compose.ui.unit.Velocity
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
import me.rerere.rikkahub.ui.components.ai.GenerationSpeed
import me.rerere.rikkahub.ui.components.ai.tokenSpeedRatioColor
import me.rerere.rikkahub.ui.components.message.ChatMessage
import me.rerere.rikkahub.ui.components.ui.ErrorCardsDisplay
import me.rerere.rikkahub.ui.components.ui.glassOverlayColor
import me.rerere.rikkahub.ui.components.ui.shadow.FilledIconButton
import me.rerere.rikkahub.ui.hooks.ImeLazyListAutoScroller
import me.rerere.rikkahub.ui.modifier.MotionExpandCollapse
import me.rerere.rikkahub.ui.modifier.rememberMotionBlurSteps
import me.rerere.rikkahub.ui.modifier.scrollMotionBlur
import me.rerere.rikkahub.ui.pages.quickstart.QuickStartCard
import me.rerere.rikkahub.ui.style.IconButton
import me.rerere.rikkahub.ui.theme.ChatFontProvider
import me.rerere.rikkahub.ui.theme.adaptiveHorizontalPadding
import me.rerere.rikkahub.ui.theme.adaptiveHorizontalPaddingValue
import me.rerere.rikkahub.ui.theme.fullWidthHorizontalInset
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberSpatialSpec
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
fun ChatList(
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
    generationSpeed: GenerationSpeed,
    compressing: Boolean = false,
    processingStatus: String? = null,
    previewMode: Boolean,
    onPreviewModeChange: (Boolean) -> Unit,
    settings: Settings,
    bubbleHazeState: HazeState? = null,
    // 输入区与旧版浮层可取样消息列表，气泡本身只使用背景源。
    contentSource: HazeState? = null,
    errors: List<ChatError> = emptyList(),
    onDismissError: (Uuid) -> Unit = {},
    onClearAllErrors: () -> Unit = {},
    onRegenerate: (UIMessage) -> Unit = {},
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
    onShowConversationUsage: (() -> Unit)? = null,
) {
    // 概览页按手势进度平移：聊天页向左滑出，概览页从右侧跟进。
    // 顶栏按钮切换时进度动画到目标；手指拖动时由 previewSwipeGesture 直接驱动。
    val previewProgress = rememberPreviewSwipeProgress(previewMode)
    val scope = rememberCoroutineScope()
    val currentPreviewMode by rememberUpdatedState(previewMode)
    val currentOnPreviewModeChange by rememberUpdatedState(onPreviewModeChange)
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
    // 概览页只在露出来的时候组合，平时不占资源
    val showPreview by remember { derivedStateOf { previewProgress.value > 0f } }
    val showNormal by remember { derivedStateOf { previewProgress.value < 1f } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .previewSwipeGesture(
                progress = previewProgress,
                scope = scope,
                layoutDirection = layoutDirection,
                // 关掉左滑进入后，从菜单打开的对话地图仍然可以右滑返回
                canEnterPreview = {
                    swipeToConversationMap && currentConversationState.value.messageNodes.isNotEmpty()
                },
                isPreviewMode = { currentPreviewMode },
                onPreviewModeChange = { currentOnPreviewModeChange(it) },
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = previewProgress.value
                    translationX = -p * size.width * layoutDirectionSign
                    alpha = if (showNormal) 1f - p * 0.4f else 0f
                },
        ) {
            ChatListNormal(
                innerPadding = innerPadding,
                conversationState = displayedState,
                state = state,
                scrollAnchor = scrollAnchor,
                loading = loading,
                replyMessageId = replyMessageId,
                generationSpeed = generationSpeed,
                compressing = compressing,
                processingStatus = processingStatus,
                settings = settings,
                bubbleHazeState = bubbleHazeState,
                contentSource = contentSource.takeUnless { showPreview },
                errors = errors,
                onDismissError = onDismissError,
                onClearAllErrors = onClearAllErrors,
                onRegenerate = onRegenerate,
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
                onShowConversationUsage = onShowConversationUsage,
                selectionState = selectionState,
                enteringMessageIds = enteringMessageIds,
                onMessageEnterFinished = onMessageEnterFinished,
            )
        }

        if (showPreview) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = previewProgress.value
                        translationX = (1f - p) * size.width * layoutDirectionSign
                        alpha = 0.4f + p * 0.6f
                    },
            ) {
                ChatListPreview(
                    innerPadding = innerPadding,
                    conversation = displayedState.value,
                    chatListState = state,
                    listState = previewListState,
                    settings = settings,
                    onJumpToMessage = onJumpToMessage,
                )
            }
        }
    }
}

@Composable
private fun ChatListNormal(
    innerPadding: PaddingValues,
    conversationState: State<Conversation>,
    state: LazyListState,
    scrollAnchor: ChatScrollAnchorState,
    loading: Boolean,
    replyMessageId: Uuid?,
    generationSpeed: GenerationSpeed,
    compressing: Boolean,
    processingStatus: String? = null,
    settings: Settings,
    bubbleHazeState: HazeState? = null,
    contentSource: HazeState? = null,
    errors: List<ChatError>,
    onDismissError: (Uuid) -> Unit,
    onClearAllErrors: () -> Unit,
    onRegenerate: (UIMessage) -> Unit,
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
    onShowConversationUsage: (() -> Unit)?,
) {
    val conversation = conversationState.value
    val scope = rememberCoroutineScope()
    val loadingState by rememberUpdatedState(loading)
    // 加载图标的颜色跟着本轮生成速度走；采样挂在页面层，输入区的表盘共用同一份
    var isRecentScroll by remember { mutableStateOf(false) }
    val conversationUpdated by rememberUpdatedState(conversation)
    val density = LocalDensity.current
    val activity = LocalActivity.current as? me.rerere.rikkahub.RouteActivity
    // 监听器只注册一次，设置和内边距要实时读：首次组合时设置可能还是 Settings.dummy()
    val currentDisplaySetting by rememberUpdatedState(settings.displaySetting)
    val currentInnerPadding by rememberUpdatedState(innerPadding)

    DisposableEffect(Unit) {
        val listener: (Boolean) -> Boolean = { isVolumeUp ->
            val displaySetting = currentDisplaySetting
            if (displaySetting.enableVolumeKeyScroll) {
                // 列表视口包含标题栏和输入区遮住的部分，翻页时只按可见区域计算
                val padding = currentInnerPadding
                val coveredPx = with(density) {
                    (padding.calculateTopPadding() + 32.dp + padding.calculateBottomPadding()).toPx()
                }
                val scrollAmount = (state.layoutInfo.viewportSize.height - coveredPx) *
                    displaySetting.volumeKeyScrollRatio
                scope.launch { state.scrollBy(if (isVolumeUp) -scrollAmount else scrollAmount) }
                true
            } else false
        }
        activity?.volumeKeyListeners?.add(listener)
        onDispose {
            activity?.volumeKeyListeners?.remove(listener)
        }
    }

    fun List<LazyListItemInfo>.isAtBottom(): Boolean {
        // 还没布局出任何 item（新会话第一条消息刚进来）也算在底部
        val lastItem = lastOrNull() ?: return true
        val inputBarHeight = with(density) { innerPadding.calculateBottomPadding().toPx() }
        val lastPos = lastItem.offset + lastItem.size
        val inputPos = (state.layoutInfo.viewportEndOffset - inputBarHeight.roundToInt())
        return lastPos <= inputPos - 8
    }

    // 生成中列表每帧都在贴底补位，这是程序驱动的滚动，不是用户在看内容移动。
    // 滚动模糊本来就是给手指滚动用的：再给每一帧补位糊一层整屏 RenderEffect，
    // 等于生成期间整块正文一直挂在离屏层里，120Hz 下很难跟上。
    // 用户自己往回翻（不贴底）时照常保留模糊。
    val followScrollBlurPaused by remember(
        state,
        loading,
        innerPadding,
        density,
        scrollAnchor.nodeId,
    ) {
        derivedStateOf {
            if (!loading || scrollAnchor.nodeId != null) {
                false
            } else {
                !state.isScrollInProgress && state.layoutInfo.visibleItemsInfo.isAtBottom()
            }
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
    // 捕获这个值而不是整份会话，消息条的 lambda 才能跨 chunk 复用
    val conversationId = conversation.id

    // 同一条节点里切换分支（编辑后重发、重新生成、点分支箭头）时，
    // 旧的正文向下滑走、新的从下方滑入，两层都带模糊；流式输出 id 不变，不会走这里。
    // 滑入 / 缩放走 ImageToolbox 同一条曲线（FancyTransitionEasing，尾段 3% 过冲），
    // 与页面转场同档位；fade 仍走 effects 档。三者同时开始、同时结束，进出共用同一组参数
    val foldEnterSize = rememberSpatialSpec<IntSize>()
    val foldSize = rememberSpatialSpec<IntSize>()
    val foldEnterFade = rememberEffectsSpec<Float>()
    val foldSlide = rememberSlideSpec<IntOffset>()
    val foldScale = rememberSlideSpec<Float>()

    // 跟踪器在 ChatPage 里（空会话时它也在），这里只负责把结果交给每条消息
    // 滚到最底部以后继续上拉：拉满才认。
    // available 沿用原始手势符号（手指上滑是负值），到底以后列表吃不下，多出来的这段就是拉伸量。
    // 300dp 接近半屏，而且进度按开方衰减：前面涨得快、越往后越慢，最后那一段要实打实拉上去。
    val createPullMax = with(LocalDensity.current) { 300.dp.toPx() }
    var createPull by remember { mutableFloatStateOf(0f) }
    var createPullArmed by remember { mutableStateOf(false) }
    // 回调每次重组都是新实例，当 remember 的 key 用会让连接对象每帧重建
    val createNewChat = rememberUpdatedState(onCreateNewChat)
    // 松手没拉满时，让进度条顺着原路退回去，而不是凭空消失
    val createPullSettleSpec = remember { tween<Float>(durationMillis = 240, easing = FastOutSlowInEasing) }
    val createPullConnection = remember(state, createPullMax) {
        object : NestedScrollConnection {
            private var settleJob: Job? = null

            // 手势重新接管：正在进行的回退立刻停手，交给下面的手写数值
            private fun takeOverPull() {
                settleJob?.cancel()
                settleJob = null
            }

            // 顺着原路退回 0。带一段短动画，松手时胶囊是缩回去的，不是一下消失
            private fun settlePullBack() {
                createPullArmed = false
                if (createPull <= 0f) {
                    createPull = 0f
                    return
                }
                if (settleJob?.isActive == true) return
                val start = createPull
                settleJob = scope.launch {
                    animate(
                        initialValue = start,
                        targetValue = 0f,
                        animationSpec = createPullSettleSpec,
                    ) { value, _ ->
                        createPull = value
                    }
                    createPull = 0f
                }
            }

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) {
                    return Offset.Zero
                }
                // 手指往反方向走（往下）：先把已经拉开的那段按位移收回去，列表先不动。
                // 收完了才轮到列表往下滚，所以进度条是一点点退回去的，不会一碰就清零。
                if (available.y > 0f && createPull > 0f) {
                    // 这里没有上拉新建、或者已经离开底部：进度条不该再挂着，
                    // 直接作废，别让它静静吃掉一段向下滚动
                    if (createNewChat.value == null || state.canScrollForward) {
                        takeOverPull()
                        createPull = 0f
                        createPullArmed = false
                        return Offset.Zero
                    }
                    val retract = minOf(createPull, available.y)
                    takeOverPull()
                    createPull -= retract
                    createPullArmed = createPull >= createPullMax
                    return Offset(0f, retract)
                }
                // 内容不足一屏时列表两个方向都滚不动，onPostScroll 那条路不一定轮得到，
                // 这里先把上拉这段收下来
                if (available.y < 0f &&
                    createNewChat.value != null &&
                    conversationUpdated.messageNodes.isNotEmpty() &&
                    !state.canScrollForward &&
                    !state.canScrollBackward
                ) {
                    takeOverPull()
                    createPull = (createPull - available.y).coerceAtMost(createPullMax)
                    createPullArmed = createPull >= createPullMax
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (createNewChat.value == null || source != NestedScrollSource.UserInput) {
                    return Offset.Zero
                }
                // 到底了就算：能往下滚说明有内容且滚到了末尾；两个方向都滚不动说明内容不足一屏，
                // 这种短会话以前被排除在外，上拉一直没反应
                if (available.y < 0f &&
                    !state.canScrollForward &&
                    conversationUpdated.messageNodes.isNotEmpty()
                ) {
                    takeOverPull()
                    createPull = (createPull - available.y).coerceAtMost(createPullMax)
                    createPullArmed = createPull >= createPullMax
                    return Offset(0f, available.y)
                }
                // 已经离开底部（往回滚了，或者内容变长），残留的拉伸量顺着原路退回去
                if (createPull > 0f && state.canScrollForward) {
                    settlePullBack()
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (createPullArmed) {
                    createNewChat.value?.invoke()
                    takeOverPull()
                    createPull = 0f
                    createPullArmed = false
                } else {
                    // 没拉满就松手：胶囊原路弹回，而不是直接消失
                    settlePullBack()
                }
                return Velocity.Zero
            }
        }
    }

    // 流式输出时会频繁重组，只在相关配置变了才重新查找模型
    val needsSetup = remember(settings.init, settings.providers, settings.chatModelId, settings.assistants, conversation.assistantId, conversation.config) {
        !settings.init && settings.getChatModelOf(conversation) == null
    }

    Box(
        modifier = Modifier
            .fillMaxSize(),
    ) {
        // 新消息追加：用短动画滚过去，不要一瞬间闪现。
        // 用户自己发的消息由 ChatPage 在发送后滚动，这里只认助手新开的那条，
        // 否则同一次发送会排出两条动画，滚到位以后再补一小段。
        // 流式 token 的小步增长不算追加，仍走下面那条每帧跟随。
        var lastNodeCount by remember(conversation.id) {
            mutableIntStateOf(conversation.messageNodes.size)
        }
        LaunchedEffect(conversation.messageNodes.size) {
            val grew = conversation.messageNodes.size > lastNodeCount
            lastNodeCount = conversation.messageNodes.size
            if (!grew || !loadingState || state.isScrollInProgress) return@LaunchedEffect
            // 置顶模式（有锚点）时不跟到底部，回复在锚点下面展开
            if (scrollAnchor.nodeId != null) return@LaunchedEffect
            if (conversation.messageNodes.lastOrNull()?.role != MessageRole.ASSISTANT) return@LaunchedEffect
            if (!state.layoutInfo.visibleItemsInfo.isAtBottom()) return@LaunchedEffect
            // 等新 item 完成布局再算目标，否则拿到的还是追加前的位置
            withFrameNanos { }
            state.animateScrollToItem((state.layoutInfo.totalItemsCount - 1).coerceAtLeast(0))
            // 动画期间内容还在长的话，收尾再追一次，
            // 免得动画一停就把增长的那一截交给每帧跟随去瞬跳
            withFrameNanos { }
            if (state.canScrollForward) {
                state.animateScrollToItem((state.layoutInfo.totalItemsCount - 1).coerceAtLeast(0))
            }
        }

        // 顶部留白放进 contentPadding，让消息可以滚动到透明标题栏下面
        // 全宽组件：左右不再留白，气泡/卡片的边缘直接对齐屏幕；
        // 刘海和侧边系统栏的安全区照样让出来
        val listContentPadding = PaddingValues(
            horizontal = adaptiveHorizontalPaddingValue(ChatMessageMargin) + fullWidthHorizontalInset(),
            vertical = 16.dp,
        ) + PaddingValues(
            top = innerPadding.calculateTopPadding(),
            bottom = 32.dp + innerPadding.calculateBottomPadding(),
        )

        // 自动滚动到底部：只补最后一项到视口底部之间差的那一段。
        // 原来每次都 requestScrollToItem 一把贴底，内容每长一截就跳一次，流式输出看着是一格一格地窜；
        // 按缺口逐帧补，每帧只挪内容真正长出来的那几像素，位移才连得起来，滚动模糊也才有东西可跟。
        if (scrollAnchor.nodeId == null) {
            // 滚到底时最后一项的底边停在 contentPadding 的上沿，这里取同一份额度
            val bottomPadding = with(LocalDensity.current) {
                listContentPadding.calculateBottomPadding().toPx().roundToInt()
            }
            LaunchedEffect(state, bottomPadding) {
                snapshotFlow { state.layoutInfo.visibleItemsInfo }.collect { visibleItemsInfo ->
                    if (state.isScrollInProgress || !loadingState) return@collect
                    // 用户往回翻过就不再跟随，和跳转按钮用的是同一条「在底部」判定
                    if (!visibleItemsInfo.isAtBottom()) return@collect
                    val lastItem = visibleItemsInfo.lastOrNull() ?: return@collect
                    // 滚到底时最后一项的底边正好停在 contentPadding 的上沿
                    val gap = lastItem.offset + lastItem.size -
                        (state.layoutInfo.viewportEndOffset - bottomPadding)
                    // 两个方向都要补：内容变长要贴底，缩短（卡片收放、折叠收起）时多出来的
                    // 位移也得退回去。只补正的话每次回摆都留下一点误差，看起来就是内容一路
                    // 往上爬、底边离输入框越来越远
                    if (gap > 1) {
                        state.scrollBy(gap.toFloat())
                    } else if (gap < -1 && state.canScrollBackward) {
                        state.scrollBy(gap.toFloat())
                    }
                }
            }
        }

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
                    // 滚动模糊放在渐隐带外面：模糊的是整块列表，上下边缘的渐隐也在里面
                    .scrollMotionBlur(
                        state = state,
                        enabled = !settings.displaySetting.disableAnimations &&
                            settings.displaySetting.motionBlur.scrollBlur &&
                            !followScrollBlurPaused,
                    )
                    // Record the faded list above the wallpaper, without sampling scroll-motion blur.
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
                    .topFadingEdge(
                        height = minOf(innerPadding.calculateTopPadding() + 24.dp, 160.dp),
                    )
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
                                val blurSteps = rememberMotionBlurSteps(maxRadius = 6.dp)
                                val blurAmount by transition.animateFloat(
                                    transitionSpec = { foldEnterFade },
                                    label = "messageFoldBlur",
                                ) { state ->
                                    if (state == EnterExitState.Visible) 0f else 1f
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .graphicsLayer {
                                            renderEffect = blurSteps.at(blurAmount)
                                        },
                                ) {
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
                                        onShowConversationUsage = onShowConversationUsage,
                                        hazeState = bubbleHazeState,
                                        conversationId = conversationId,
                                        lastMessage = index == lastMessageIndex,
                                        joinedToPrevious = joinedToPrevious,
                                        joinedToNext = joinedToNext,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 聊天回复建议：最新消息下方，竖向排列成选择题样式
            if (!conversation.isArchived && conversation.chatSuggestions.isNotEmpty()) {
                item(key = "ChatSuggestions") {
                    Column {
                        Spacer(Modifier.height(MESSAGE_GAP_ROLE_CHANGE))
                        ChatSuggestionsColumn(
                            suggestions = conversation.chatSuggestions,
                            onClickSuggestion = onClickSuggestion,
                        )
                    }
                }
            }

            if (!loading && assistant?.allowConversationSystemPrompt == true && onConversationSystemPromptChange != null) {
                item(key = "ConversationSystemPrompt") {
                    Column {
                        Spacer(Modifier.height(MESSAGE_GAP_ROLE_CHANGE))
                        ConversationSystemPromptButton(
                            customSystemPrompt = conversation.customSystemPrompt,
                            onSystemPromptChange = onConversationSystemPromptChange,
                        )
                    }
                }
            }

            // 压缩时也用这一行，processingStatus 显示的是压缩中。
            // item 常驻、只收放内容：开始时图标带模糊渐显并把行高撑开；
            // 结束时行高跟着动画收回，列表贴着底部会把多出来的这段一点点退回去，
            // 正文是滑回原位，不会在图标消失的那一帧整体瞬移。
            item(LoadingIndicatorKey) {
                // 采样是 100ms 一次的台阶，颜色的变化交给动画补齐，档位之间看起来是连续的；
                // 档位与配色跟上下文预警里的速度圆点共用一套，只是这里按本轮峰值归一化
                val speedRatio by animateFloatAsState(
                    targetValue = generationSpeed.peakRatio,
                    animationSpec = rememberSpatialSpec(),
                    label = "loadingIndicatorSpeed",
                )
                MotionExpandCollapse(
                    visible = loading,
                    maxBlurRadius = 6.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(
                            start = 8.dp,
                            end = 8.dp,
                            bottom = 8.dp,
                            top = MESSAGE_GAP_ROLE_CHANGE,
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // 停住或极慢是灰，中等冰蓝，摸到本轮最高速转红
                        ContainedLoadingIndicator(
                            modifier = Modifier.size(28.dp),
                            indicatorColor = tokenSpeedRatioColor(speedRatio),
                        )
                        MotionExpandCollapse(
                            visible = processingStatus != null,
                            maxBlurRadius = 4.dp,
                        ) {
                            Text(
                                text = processingStatus ?: "",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // 没有可用模型就发不了消息，放在消息后面，空会话时在顶部、有消息时贴着输入框
            if (needsSetup) {
                item(key = "QuickStartCard") {
                    QuickStartCard(modifier = Modifier.animateItem())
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
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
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
        if (onCreateNewChat != null) {
            val trackColor = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.24f)
            val fillColor = MaterialTheme.colorScheme.onSecondaryContainer
            Surface(
                shape = CircleShape,
                // 拉满换色，明确告诉用户"现在松手就会新建"；
                // 底色跟「玻璃透明度」走，0.7 的下限保证压着消息正文时还认得出是一块胶囊
                color = glassOverlayColor(
                    base = if (createPullArmed) {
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
                        val progress = sqrt((createPull / createPullMax).coerceIn(0f, 1f))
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
                        text = if (createPullArmed) stringResource(R.string.chat_page_pull_release_new_chat) else stringResource(R.string.chat_page_pull_keep_pulling),
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Canvas(
                        modifier = Modifier
                            .width(140.dp)
                            .height(4.dp),
                    ) {
                        // 同样在绘制阶段读 state，拖动时只重画这条进度条
                        val p = sqrt((createPull / createPullMax).coerceIn(0f, 1f))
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
