package me.rerere.rikkahub.ui.pages.chat

import android.content.Context
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.paging.PagingData
import androidx.paging.insertSeparators
import androidx.paging.map
import java.time.LocalDate
import java.time.ZoneId
import kotlin.uuid.Uuid
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.ConversationSortOrder
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.rikkahub.utils.toLocalString
import me.rerere.ui.components.AnimatedAlertDialog
import me.rerere.ui.components.rememberDialogDismiss

/**
 * 会话列表的公共条目模型：首页平铺列表与文件夹选择器共用。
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
