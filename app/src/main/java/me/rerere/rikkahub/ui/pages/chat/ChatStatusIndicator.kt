package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.uuid.Uuid
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Alert02
import me.rerere.hugeicons.stroke.Notification01
import me.rerere.hugeicons.stroke.Tick01
import me.rerere.hugeicons.stroke.Undo
import me.rerere.rikkahub.R
import me.rerere.rikkahub.service.ChatError
import me.rerere.rikkahub.ui.theme.extendColors

internal enum class ChatStatus { Running, Done, Failed, Archived, Awaiting }

@Composable
internal fun noticeBlue() = if (MaterialTheme.colorScheme.surface.luminance() > 0.5f) {
    Color(0xFF1565C0)
} else Color(0xFF90CAF9)

// 错误卡片也会显示全局错误，状态灯只认当前会话、本轮开始以后的错误。
internal fun chatStatus(
    conversationId: Uuid,
    archived: Boolean,
    running: Boolean,
    generationStartedAt: Long?,
    errors: List<ChatError>,
    subAgentFailed: Boolean,
): ChatStatus = when {
    archived -> ChatStatus.Archived
    running -> ChatStatus.Running
    subAgentFailed || errors.any {
        it.conversationId == conversationId && (generationStartedAt == null || it.timestamp >= generationStartedAt)
    } -> ChatStatus.Failed
    else -> ChatStatus.Done
}

@Composable
internal fun ChatStatusIndicator(status: ChatStatus, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.extendColors
    val iconSize = modifier.size(16.dp)
    when (status) {
        ChatStatus.Awaiting -> Icon(
            HugeIcons.Notification01, stringResource(R.string.approval_notices), iconSize, noticeBlue(),
        )
        ChatStatus.Running -> {
            val label = stringResource(R.string.conversation_list_generating)
            CircularProgressIndicator(
                modifier = iconSize.semantics { contentDescription = label },
                color = colors.green6,
                strokeWidth = 2.dp,
            )
        }
        ChatStatus.Done -> Icon(
            HugeIcons.Tick01, stringResource(R.string.floating_chat_status_done), iconSize, colors.gray6,
        )
        ChatStatus.Failed -> Icon(
            HugeIcons.Alert02, stringResource(R.string.floating_chat_status_failed), iconSize, colors.red6,
        )
        ChatStatus.Archived -> Icon(
            painter = painterResource(R.drawable.ic_chat_archive),
            contentDescription = stringResource(R.string.chat_archived_read_only),
            modifier = iconSize,
            tint = if (MaterialTheme.colorScheme.surface.luminance() > 0.5f) Color(0xFFAD8000) else Color(0xFFFFD54F),
        )
    }
}

internal fun archiveActionLabel(archived: Boolean, running: Boolean): Int = when {
    archived -> R.string.chat_unarchive
    running -> R.string.chat_archive_stop_first
    else -> R.string.chat_archive
}

@Composable
internal fun ArchiveMenuIcon(archived: Boolean) {
    if (archived) {
        Icon(HugeIcons.Undo, null)
    } else {
        Icon(painterResource(R.drawable.ic_chat_archive), null)
    }
}
