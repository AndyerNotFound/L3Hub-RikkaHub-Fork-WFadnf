package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.uuid.Uuid
import me.rerere.rikkahub.ui.theme.LocalUiSlots
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.subagent.SUB_AGENT_STATE_COMPLETED
import me.rerere.rikkahub.data.ai.subagent.SUB_AGENT_STATE_FAILED
import me.rerere.rikkahub.data.ai.subagent.SUB_AGENT_STATE_QUEUED
import me.rerere.rikkahub.data.ai.subagent.SUB_AGENT_STATE_RUNNING
import me.rerere.rikkahub.data.ai.subagent.SUB_AGENT_STATE_WAITING
import me.rerere.rikkahub.data.ai.subagent.isSubAgentInProgress
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.service.ChatService
import me.rerere.rikkahub.ui.components.message.ChatMessage
import me.rerere.rikkahub.ui.hooks.VisibleLaunchedEffect
import me.rerere.rikkahub.ui.theme.rememberFixedSpec
import me.rerere.ui.components.AnimatedDialog
import org.koin.compose.koinInject

private const val PREVIEW_REFRESH_MS = 1200L
private const val EXIT_ANIMATION_MS = 180

/**
 * 从任务树点开的子代理会话小窗：从屏幕上方滑下，占半屏，只读。
 * 会话还在跑时按固定间隔刷新，跑完就停；要输入或审批可以点「打开完整会话」。
 */
@Composable
fun SubAgentConversationWindow(
    conversationId: Uuid,
    onDismiss: () -> Unit,
    onOpenFull: () -> Unit,
) {
    val chatService: ChatService = koinInject()
    val settingsStore: SettingsStore = koinInject()
    val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle()
    var conversation by remember(conversationId) { mutableStateOf<Conversation?>(null) }
    var loaded by remember(conversationId) { mutableStateOf(false) }
    var visible by remember { mutableStateOf(false) }
    var dismissing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // 先把小窗收上去再移除，不然退出动画永远看不见
    fun dismiss() {
        if (dismissing) return
        dismissing = true
        scope.launch {
            visible = false
            delay(EXIT_ANIMATION_MS.toLong())
            onDismiss()
        }
    }

    LaunchedEffect(conversationId) {
        visible = true
    }
    VisibleLaunchedEffect(conversationId, enabled = visible && !dismissing) {
        var attempts = 0
        while (true) {
            val fetched = try {
                chatService.getConversation(conversationId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            conversation = fetched
            attempts++
            if (fetched != null) loaded = true
            if (fetched?.subAgentState.isSubAgentInProgress() != true) {
                // 读失败先重试两次，别把瞬时失败当成「会话已不存在」
                if (fetched != null || attempts >= 3) {
                    loaded = true
                    break
                }
            }
            delay(PREVIEW_REFRESH_MS)
        }
    }

    AnimatedDialog(
        onDismissRequest = { dismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val screenHeight = LocalConfiguration.current.screenHeightDp.dp
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LocalUiSlots.current.scrim.copy(alpha = 0.32f))
                    .clickable(onClick = { dismiss() }),
            )
            AnimatedVisibility(
                visible = visible,
                enter = slideInVertically(
                    animationSpec = rememberFixedSpec<IntOffset>(EXIT_ANIMATION_MS),
                    initialOffsetY = { -it },
                ),
                exit = slideOutVertically(
                    animationSpec = rememberFixedSpec<IntOffset>(EXIT_ANIMATION_MS),
                    targetOffsetY = { -it },
                ),
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(0.62f),
                    shape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 3.dp,
                ) {
                    val current = conversation
                    if (current == null) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(
                                    if (loaded) R.string.task_tree_missing else R.string.task_tree_loading
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        // 窗口从屏幕顶部滑下，内容要避开状态栏
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .statusBarsPadding()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = current.title.ifBlank { current.subAgentTask.orEmpty() },
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                    )
                                    Text(
                                        text = stringResource(R.string.task_tree_open_full),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .clickable(onClick = onOpenFull)
                                            .padding(vertical = 2.dp),
                                    )
                                }
                                StateDot(current.subAgentState)
                                Icon(
                                    imageVector = HugeIcons.Cancel01,
                                    contentDescription = stringResource(R.string.close),
                                    modifier = Modifier
                                        .padding(start = 8.dp)
                                        .size(20.dp)
                                        .clickable(onClick = { dismiss() }),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .size(1.dp)
                                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                            )
                            MessagePreview(
                                conversation = current,
                                settings = settings,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
            // 高度不够时也能点空白处关闭
            if (screenHeight <= 0.dp) {
                Box(modifier = Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun MessagePreview(
    conversation: Conversation,
    settings: me.rerere.rikkahub.data.datastore.Settings,
    modifier: Modifier = Modifier,
) {
    val assistant = remember(conversation.assistantId, settings.assistants) {
        settings.assistants.firstOrNull { it.id == conversation.assistantId }
    }
    val listState = rememberLazyListState()
    val enterTracker = remember(conversation.id) { MessageEnterTracker() }
    val messageIds = remember(
        conversation.id,
        conversation.messageNodes.size,
        conversation.messageNodes.lastOrNull()?.id,
    ) {
        conversation.messageNodes.map { it.id }
    }
    val enteringMessageIds = enterTracker.track(messageIds)
    // 方法引用每次重组都是新实例，缓存一份，动画中的 item 才不会被父级重组带着跑
    val consumeEnter = remember(enterTracker) { enterTracker::consume }
    LaunchedEffect(conversation.messageNodes.size, conversation.subAgentState) {
        if (conversation.messageNodes.isNotEmpty()) {
            // 目标用数据下标：首帧列表可能还没测量完，layoutInfo.totalItemsCount 还是 0，
            // 拿它算出来的目标是 0，会把预览滚到顶部而不是最新一条
            withFrameNanos { }
            listState.animateScrollToItem(conversation.messageNodes.lastIndex)
        }
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        itemsIndexed(conversation.messageNodes, key = { _, node -> node.id }) { index, node ->
            MessageEnterSlide(
                messageId = node.id,
                animateEnter = node.id in enteringMessageIds,
                onEnterFinished = consumeEnter,
            ) {
                ChatMessage(
                    node = node,
                    loading = conversation.subAgentState == SUB_AGENT_STATE_RUNNING &&
                        index == conversation.messageNodes.lastIndex,
                    assistant = assistant,
                    conversationId = conversation.id,
                    allowRegenerate = false,
                    lastMessage = index == conversation.messageNodes.lastIndex,
                    onFork = null,
                    onRegenerate = {},
                    onEdit = null,
                    onShare = {},
                    onDelete = null,
                    onUpdate = {},
                )
            }
        }
    }
}

@Composable
private fun StateDot(state: String?) {
    val color = when (state) {
        SUB_AGENT_STATE_RUNNING -> MaterialTheme.colorScheme.tertiary
        SUB_AGENT_STATE_QUEUED -> MaterialTheme.colorScheme.secondary
        SUB_AGENT_STATE_WAITING -> MaterialTheme.colorScheme.tertiaryContainer
        SUB_AGENT_STATE_COMPLETED -> MaterialTheme.colorScheme.primary
        SUB_AGENT_STATE_FAILED -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.outline
    }
    Box(
        modifier = Modifier
            .size(8.dp)
            .background(color, CircleShape),
    )
}
