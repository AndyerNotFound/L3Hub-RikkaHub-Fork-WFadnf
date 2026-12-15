package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.ui.draw.rotate
import me.rerere.rikkahub.ui.theme.motionFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowUp01
import me.rerere.hugeicons.stroke.Pin
import me.rerere.rikkahub.ui.modifier.MotionExpandCollapse
import android.content.Context
import androidx.paging.PagingData
import androidx.paging.insertSeparators
import androidx.paging.map
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.ConversationSortOrder
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.ui.components.ui.glassColor
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.rikkahub.ui.theme.rememberFixedSpec
import me.rerere.ui.components.AnimatedAlertDialog
import me.rerere.ui.components.rememberDialogDismiss
import me.rerere.rikkahub.utils.toLocalString
import java.time.LocalDate
import java.time.ZoneId
import kotlin.uuid.Uuid

/**
 * Represents different types of items in the conversation list
 */
sealed class ConversationListItem {
    data class DateHeader(
        val date: LocalDate,
        val label: String,
        val sortOrder: ConversationSortOrder = ConversationSortOrder.UPDATE_TIME,
    ) : ConversationListItem()
    data object PinnedHeader : ConversationListItem()
    // 未归类和归档都没有可编辑的文件夹实体，折叠和列表复用按独立的 sectionKey 区分。
    data class FolderHeader(
        val folderId: Uuid?,
        val label: String,
        val count: Int,
        val archiveOf: Uuid? = null,
    ) : ConversationListItem() {
        val sectionKey = archiveOf?.let { "archive_$it" } ?: folderId?.toString() ?: "unfiled"
    }
    data class Item(
        val conversation: Conversation
    ) : ConversationListItem()
}

/** 会话在列表里归入哪一天：按创建时间排序时以创建日期分组，否则以更新日期分组 */
fun Conversation.sortDate(sortOrder: ConversationSortOrder): LocalDate {
    val instant = when (sortOrder) {
        ConversationSortOrder.UPDATE_TIME -> updateAt
        ConversationSortOrder.CREATE_TIME -> createAt
    }
    return instant.atZone(ZoneId.systemDefault()).toLocalDate()
}

/** 日期分组标题：今天、昨天，更早的显示日期（跨年时带年份） */
fun Context.conversationDateLabel(date: LocalDate): String {
    val today = LocalDate.now()
    return when (date) {
        today -> getString(R.string.chat_page_today)
        today.minusDays(1) -> getString(R.string.chat_page_yesterday)
        else -> date.toLocalString(date.year != today.year)
    }
}

/** 给按「置顶优先、再按时间」排好序的会话插入置顶标题和日期分组标题 */
fun PagingData<Conversation>.withConversationHeaders(
    sortOrder: ConversationSortOrder,
    dateLabel: (LocalDate) -> String,
): PagingData<ConversationListItem> = map { ConversationListItem.Item(it) }
    .insertSeparators<ConversationListItem.Item, ConversationListItem> { before, after ->
        when {
            after == null -> null
            after.conversation.isPinned -> {
                if (before == null) ConversationListItem.PinnedHeader else null
            }

            else -> {
                val afterDate = after.conversation.sortDate(sortOrder)
                val sameGroup = before != null &&
                    !before.conversation.isPinned &&
                    before.conversation.sortDate(sortOrder) == afterDate
                if (sameGroup) {
                    null
                } else {
                    ConversationListItem.DateHeader(
                        date = afterDate,
                        label = dateLabel(afterDate),
                        sortOrder = sortOrder,
                    )
                }
            }
        }
    }

// 分组收起的时长：短到跟手，长到看得见高度在收
private const val SECTION_TOGGLE_DURATION_MS = 220

/**
 * 分组折叠时条目在这一层收放。
 *
 * LazyColumn 里把条目从数据里删掉只会淡出，没有高度变化；把条目留在列表里，
 * 交给 [expandVertically] / [shrinkVertically] 收放，才有展开与收起的过程。
 * 收起完成后条目高度为 0，仍然留在列表里，滚动与下标定位因此不受影响。
 */
@Composable
internal fun CollapsibleSectionItem(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val sizeSpec = rememberFixedSpec<IntSize>(SECTION_TOGGLE_DURATION_MS)
    val fadeSpec = rememberFixedSpec<Float>(SECTION_TOGGLE_DURATION_MS / 2)
    MotionExpandCollapse(
        visible = visible,
        modifier = modifier,
        enter = expandVertically(animationSpec = sizeSpec, expandFrom = Alignment.Top) + fadeIn(animationSpec = fadeSpec),
        exit = shrinkVertically(animationSpec = sizeSpec, shrinkTowards = Alignment.Top) + fadeOut(animationSpec = fadeSpec),
    ) {
        content()
    }
}

@Composable
internal fun DateHeaderItem(
    label: String,
    collapsed: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            // 不再铺一条底色，只留可点区域；圆角让水波纹收在标题这一行里
            .padding(horizontal = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onToggle)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.weight(1f))
        val arrowRotation = motionFloatAsState(
            targetValue = if (collapsed) 0f else 180f,
            label = "conversationSectionArrow",
        ).value
        Icon(
            imageVector = HugeIcons.ArrowDown01,
            contentDescription = null,
            modifier = Modifier.size(16.dp).rotate(arrowRotation),
            tint = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
internal fun PinnedHeader(
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(glassColor(MaterialTheme.colorScheme.surfaceContainerLow))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = HugeIcons.Pin,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.size(8.dp))
        Text(
            text = stringResource(R.string.pinned_chats),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
internal fun ConversationItem(
    conversation: Conversation,
    selected: Boolean,
    loading: Boolean,
    selection: ConversationSelection,
    modifier: Modifier = Modifier,
    onRegenerateTitle: (Conversation) -> Unit = {},
    onPin: (Conversation) -> Unit = {},
    onToggleArchive: (Conversation) -> Unit,
    onClick: (Conversation) -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focusManager = LocalFocusManager.current
    // 选中态是玻璃高亮：颜色还是原来那个高亮色，只把不透明度交给玻璃设置。
    // 这里不挂 hazeSource —— 列表每项都糊一遍会掉帧，抽屉底板自己那层玻璃够了。
    val selectionMode = selection.active
    val checked = conversation.id in selection
    val backgroundColor = if (selectionMode && checked) {
        glassColor(MaterialTheme.colorScheme.secondaryContainer)
    } else if (!selectionMode && selected) {
        glassColor(MaterialTheme.colorScheme.surfaceColorAtElevation(8.dp))
    } else {
        Color.Transparent
    }
    var showDropdownMenu by remember {
        mutableStateOf(false)
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50f))
            .combinedClickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = {
                    if (selectionMode) selection.toggle(conversation) else onClick(conversation)
                },
                onLongClick = {
                    focusManager.clearFocus(force = true)
                    if (selectionMode) selection.toggle(conversation) else showDropdownMenu = true
                }
            )
            .background(backgroundColor),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MotionExpandCollapse(visible = selectionMode) {
                ConversationToggle(checked) { selection.toggle(conversation) }
            }
            val badge = conversationBadge(conversation, loading)
            ConversationBadgeIcon(badge, Modifier.padding(end = 6.dp))
            Text(
                text = conversation.title.ifBlank { stringResource(id = R.string.chat_page_new_message) },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.weight(1f))

            // 置顶图标
            MotionExpandCollapse(
                visible = conversation.isPinned,
            ) {
                Icon(
                    imageVector = HugeIcons.Pin,
                    contentDescription = stringResource(R.string.conversation_list_pinned),
                    modifier = Modifier.size(12.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            ConversationMenu(
                expanded = showDropdownMenu,
                conversation = conversation,
                generating = loading,
                selection = selection,
                onDismiss = { showDropdownMenu = false },
                onPin = onPin,
                onArchive = onToggleArchive,
                onRegenerate = onRegenerateTitle,
            )
        }
    }
}

@Composable
internal fun RenameConversationDialog(
    initialTitle: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by rememberSaveable { mutableStateOf(initialTitle) }
    AnimatedAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.chat_page_edit_title)) },
        text = {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
        },
        confirmButton = {
            val dismissThen = rememberDialogDismiss()
            TextButton(
                onClick = {
                    dismissThen {
                        onSave(title.trim())
                        onDismiss()
                    }
                },
            ) {
                Text(stringResource(R.string.chat_page_save))
            }
        },
        dismissButton = {
            val dismissThen = rememberDialogDismiss()
            TextButton(onClick = { dismissThen { onDismiss() } }) {
                Text(stringResource(R.string.chat_page_cancel))
            }
        },
    )
}
