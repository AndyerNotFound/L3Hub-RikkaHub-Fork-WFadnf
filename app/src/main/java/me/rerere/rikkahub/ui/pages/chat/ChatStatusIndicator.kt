package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.animation.AnimatedContent
import androidx.compose.runtime.key
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.hugeicons.stroke.PencilEdit01
import me.rerere.rikkahub.data.ai.subagent.SUB_AGENT_STATE_FAILED
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.files.ChatDraftStore
import me.rerere.rikkahub.service.ChatService
import org.koin.compose.koinInject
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
import me.rerere.rikkahub.ui.theme.rememberContentTransition

internal enum class ChatStatus { Running, Done, Failed, Archived, Awaiting, Editing }

internal fun ChatStatus.forDisplay(awaiting: Boolean, editing: Boolean): ChatStatus = when {
    this == ChatStatus.Archived -> this
    awaiting -> ChatStatus.Awaiting
    editing -> ChatStatus.Editing
    else -> this
}

@Composable
internal fun conversationBadge(chat: Conversation, running: Boolean): ChatStatus {
    val id = chat.id
    if (chat.isArchived) return ChatStatus.Archived
    val store = koinInject<ChatDraftStore>()
    val service = koinInject<ChatService>()
    val errors by service.errors.collectAsStateWithLifecycle()
    val pending by service.approvals.pending.collectAsStateWithLifecycle()
    val editing by key(id) {
        remember(store, id) { store.observeEditing(id) }
            .collectAsStateWithLifecycle(initialValue = false)
    }
    return chatStatus(
        conversationId = id,
        archived = chat.isArchived,
        running = running,
        generationStartedAt = service.generationStartIfLoaded(id),
        errors = errors,
        subAgentFailed = chat.subAgentState == SUB_AGENT_STATE_FAILED,
    ).forDisplay(pending.any { it.conversationId == id }, editing)
}

@Composable
internal fun ConversationBadgeIcon(badge: ChatStatus, modifier: Modifier = Modifier) {
    val contentTransition = rememberContentTransition()
    AnimatedContent(targetState = badge, transitionSpec = { contentTransition }, label = "ConversationBadge") { status ->
        ChatStatusIndicator(status, modifier)
    }
}

@Composable
internal fun editingOrange() = if (MaterialTheme.colorScheme.surface.luminance() > 0.5f) Color(0xFFE66A00) else Color(0xFFFFA64D)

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
        ChatStatus.Editing -> Icon(
            HugeIcons.PencilEdit01, stringResource(R.string.editing), iconSize,
            editingOrange(),
        )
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
