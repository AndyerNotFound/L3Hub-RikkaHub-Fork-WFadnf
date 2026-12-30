package me.rerere.rikkahub.ui.pages.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.uuid.Uuid
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.BubbleChat
import me.rerere.hugeicons.stroke.Pin
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.ConversationSortOrder
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.getAssistantById
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.ui.components.ai.SubAgentBadge
import me.rerere.rikkahub.ui.pages.chat.ConversationMenu
import me.rerere.rikkahub.ui.pages.chat.ConversationSelection
import me.rerere.rikkahub.ui.pages.chat.ChatStatus
import me.rerere.rikkahub.ui.pages.chat.ConversationBadgeIcon
import me.rerere.rikkahub.ui.pages.chat.ConversationListItem
import me.rerere.rikkahub.ui.pages.chat.conversationBadge
import me.rerere.rikkahub.ui.theme.motionColorAsState
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberOffsetSpec
import me.rerere.rikkahub.ui.theme.rememberSlideSpec
import me.rerere.rikkahub.utils.toLocalString

/** 会话 tab：全部会话平铺成 IM 式的行，按置顶 / 日期加小标题 */
@Composable
internal fun ConversationsTab(
    conversations: LazyPagingItems<ConversationListItem>,
    filtered: Boolean,
    onLoadMore: (() -> Unit)?,
    generatingIds: Set<Uuid>,
    selectedId: String?,
    settings: Settings,
    listState: LazyListState,
    contentPadding: PaddingValues,
    onClick: (Conversation) -> Unit,
    onTogglePinned: (Conversation) -> Unit,
    onToggleArchive: (Conversation) -> Unit,
    onRegenerateTitle: (Conversation) -> Unit,
    selection: ConversationSelection,
) {
    val itemFadeSpec = rememberEffectsSpec<Float>()
    val itemPlacementSpec = rememberOffsetSpec()
    // One clock for the whole list, including rows that scroll into view mid-transition.
    val selectionProgress = animateFloatAsState(
        targetValue = if (selection.active) 1f else 0f,
        animationSpec = rememberSlideSpec(),
        label = "homeSelectionSlide",
    )
    if (selection.active) {
        val snapshot = conversations.itemSnapshotList
        LaunchedEffect(snapshot) {
            // 分页刷新时只更新已加载项，不把暂时离开窗口的会话当作取消选中。
            selection.refresh(snapshot.items)
        }
    }
    // 首次加载完成前不显示空状态，避免一闪而过
    if (conversations.itemCount == 0 && conversations.loadState.refresh is LoadState.NotLoading) {
        EmptyConversations(contentPadding, filtered, onLoadMore)
        return
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
    ) {
        items(
            count = conversations.itemCount,
            key = conversations.itemKey { item ->
                when (item) {
                    is ConversationListItem.DateHeader -> "date_${item.sortOrder}_${item.date}"
                    is ConversationListItem.PinnedHeader -> "pinned_header"
                    is ConversationListItem.FolderHeader -> "folder_${item.sectionKey}"
                    is ConversationListItem.Item -> item.conversation.id.toString()
                }
            },
            contentType = conversations.itemContentType { it::class },
        ) { index ->
            val itemModifier = Modifier.animateItem(
                fadeInSpec = itemFadeSpec,
                placementSpec = itemPlacementSpec,
                fadeOutSpec = itemFadeSpec,
            )
            when (val item = conversations[index]) {
                is ConversationListItem.PinnedHeader -> GroupHeader(
                    label = stringResource(R.string.pinned_chats),
                    icon = HugeIcons.Pin,
                    first = index == 0,
                    modifier = itemModifier,
                )

                is ConversationListItem.FolderHeader -> GroupHeader(
                    label = item.label,
                    first = index == 0,
                    modifier = itemModifier,
                )

                is ConversationListItem.DateHeader -> GroupHeader(
                    label = item.label,
                    first = index == 0,
                    modifier = itemModifier,
                )

                is ConversationListItem.Item -> {
                    HomeConversationRow(
                        conversation = item.conversation,
                        settings = settings,
                        generating = item.conversation.id in generatingIds,
                        badge = conversationBadge(item.conversation, item.conversation.id in generatingIds),
                        selected = item.conversation.id.toString() == selectedId,
                        onOpen = { onClick(item.conversation) },
                        selection = selection,
                        selectionProgress = selectionProgress,
                        onTogglePinned = onTogglePinned,
                        onToggleArchive = onToggleArchive,
                        onRegenerateTitle = onRegenerateTitle,
                        modifier = itemModifier,
                    )
                }

                null -> Unit
            }
        }
        if (onLoadMore != null && conversations.loadState.append.endOfPaginationReached) {
            item(key = "older_chats") {
                TextButton(onClick = onLoadMore, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.home_page_more))
                }
            }
        }
    }
}

@Composable
private fun GroupHeader(
    label: String,
    first: Boolean,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    Row(
        modifier = modifier.padding(start = 16.dp, top = if (first) 4.dp else 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun HomeConversationRow(
    conversation: Conversation,
    settings: Settings,
    generating: Boolean,
    badge: ChatStatus,
    selected: Boolean,
    onOpen: () -> Unit,
    selection: ConversationSelection,
    selectionProgress: State<Float>,
    onTogglePinned: (Conversation) -> Unit,
    onToggleArchive: (Conversation) -> Unit,
    onRegenerateTitle: (Conversation) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showMenu by remember { mutableStateOf(false) }
    val assistant = settings.getAssistantById(conversation.assistantId)
    val assistantName = assistant?.name?.ifBlank { null }
        ?: stringResource(R.string.assistant_page_default_assistant)

    val selecting = selection.active
    val checked = conversation.id in selection
    val toggle = { selection.toggle(conversation) }
    val highlighted = if (selecting) checked else selected
    val color by motionColorAsState(
        if (highlighted) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        label = "homeRowHighlight",
    )
    val progress = selectionProgress.value
    Box(modifier = modifier.clipToBounds()) {
        // No leading slot: its built-in spacing would jump on the first and last frame.
        // Only the start inset moves; the timestamp and the full-row hit target stay put.
        val contentPadding = ListItemDefaults.ContentPadding + PaddingValues(start = 40.dp * progress)
        val colors = ListItemDefaults.colors(containerColor = color)
        val supporting: @Composable () -> Unit = {
            // 「助手名: 最后一条消息」；正在回复时消息换成提示，还没有消息时只显示助手名
            val nameColor = MaterialTheme.colorScheme.onSurface
            val generatingColor = MaterialTheme.colorScheme.primary
            val replyingText = stringResource(R.string.home_page_replying)
            val text = remember(assistantName, conversation.preview, generating, replyingText, nameColor, generatingColor) {
                buildAnnotatedString {
                    val message = if (generating) replyingText else conversation.preview
                    if (message.isEmpty()) {
                        append(assistantName)
                        return@buildAnnotatedString
                    }
                    withStyle(SpanStyle(color = nameColor, fontWeight = FontWeight.Medium)) {
                        append(assistantName)
                        append(": ")
                    }
                    if (generating) {
                        withStyle(SpanStyle(color = generatingColor)) { append(message) }
                    } else {
                        append(message)
                    }
                }
            }
            Text(
                text = text,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val trailing: @Composable () -> Unit = {
            Text(
                // 和分组依据保持一致：按创建时间排序时显示创建时间
                text = when (settings.displaySetting.conversationSortOrder) {
                    ConversationSortOrder.CREATE_TIME -> conversation.createAt
                    ConversationSortOrder.UPDATE_TIME -> conversation.updateAt
                }.toConversationTime(conversation.isPinned),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val content: @Composable () -> Unit = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ConversationBadgeIcon(
                    badge, Modifier.padding(end = 6.dp),
                )
                if (conversation.parentConversationId != null) SubAgentBadge()
                Text(
                    text = conversation.title.ifBlank { stringResource(R.string.chat_page_new_message) },
                    style = MaterialTheme.typography.titleMedium,
                    // 正在回复的会话加粗，相当于 IM 里的未读
                    fontWeight = if (generating) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.testTag("homeConversationTitle"),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selecting) {
            ListItem(
                checked = checked,
                onCheckedChange = { toggle() },
                onLongClick = toggle,
                modifier = Modifier.testTag("homeConversationRow"),
                contentPadding = contentPadding,
                colors = colors,
                supportingContent = supporting,
                trailingContent = trailing,
                content = content,
            )
        } else {
            ListItem(
                selected = selected,
                onClick = onOpen,
                onLongClick = { showMenu = true },
                modifier = Modifier.testTag("homeConversationRow"),
                contentPadding = contentPadding,
                colors = colors,
                supportingContent = supporting,
                trailingContent = trailing,
                content = content,
            )
        }

        if (progress > 0f) {
            // The row owns the gesture and announces one checkbox, not two separate controls.
            Checkbox(
                checked = checked,
                onCheckedChange = null,
                modifier = Modifier.align(Alignment.CenterStart)
                    .offset(x = 14.dp - 40.dp * (1f - progress))
                    .graphicsLayer { alpha = progress }
                    .testTag("homeConversationCheckbox")
                    .clearAndSetSemantics {},
            )
        }

        ConversationMenu(
            expanded = showMenu,
            conversation = conversation,
            generating = generating,
            selection = selection,
            onDismiss = { showMenu = false },
            onPin = onTogglePinned,
            onArchive = onToggleArchive,
            onRegenerate = onRegenerateTitle,
        )
    }
}

@Composable
private fun EmptyConversations(contentPadding: PaddingValues, filtered: Boolean, onLoadMore: (() -> Unit)?) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(144.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, MaterialShapes.Cookie9Sided.toShape()),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = HugeIcons.BubbleChat,
                    contentDescription = null,
                    modifier = Modifier.size(56.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Text(
                text = stringResource(R.string.chat_page_no_conversations),
                style = MaterialTheme.typography.headlineSmallEmphasized,
            )
            if (onLoadMore != null) {
                TextButton(onClick = onLoadMore) { Text(stringResource(R.string.home_page_more)) }
            } else Text(
                text = stringResource(if (filtered) R.string.home_page_filter_empty else R.string.home_page_empty_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

// 日期分组里日期已经在标题上了，行尾只显示时间；置顶分组不按日期分，不是今天的显示日期
private fun Instant.toConversationTime(pinned: Boolean): String {
    val dateTime = atZone(ZoneId.systemDefault())
    val date = dateTime.toLocalDate()
    val today = LocalDate.now()
    return if (pinned && date != today) {
        date.toLocalString(includeYear = date.year != today.year)
    } else {
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.getDefault()).format(dateTime)
    }
}
