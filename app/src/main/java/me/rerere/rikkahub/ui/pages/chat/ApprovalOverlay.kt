package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import kotlin.uuid.Uuid
import kotlinx.coroutines.delay
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.tools.local.ASK_USER_TOOL_NAME
import me.rerere.rikkahub.service.ApprovalNotice
import me.rerere.rikkahub.service.NoticeKind
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberOffsetSpec

@Composable
internal fun ApprovalOverlay(
    notices: List<ApprovalNotice>,
    currentId: Uuid,
    expanded: Boolean,
    onClose: () -> Unit,
    onDismiss: (Set<String>) -> Unit,
    onOpen: (ApprovalNotice) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Existing notices belong in the sheet, not a fresh banner on every navigation.
    val keys = remember(notices) { notices.mapTo(mutableSetOf()) { it.key } }
    var previous by remember(currentId) { mutableStateOf(keys) }
    var queue by remember(currentId) { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(keys, expanded) {
        val added = notices.filter { it.key !in previous && it.conversationId != currentId }
        previous = keys
        queue = if (expanded) emptyList() else queue.filter { it in keys } + added.map { it.key }
    }
    val head = queue.firstOrNull()
    LaunchedEffect(head) {
        if (head != null) {
            delay(5000)
            queue = queue - head
        }
    }
    val banner = notices.firstOrNull { it.key == head }
    val bannerSlideSpec = rememberOffsetSpec()
    AnimatedVisibility(
        visible = banner != null && !expanded,
        modifier = modifier.statusBarsPadding().displayCutoutPadding().padding(horizontal = 12.dp, vertical = 8.dp),
        enter = slideInVertically(bannerSlideSpec) { -it },
        exit = slideOutVertically(bannerSlideSpec) { -it },
    ) {
        val item = banner ?: return@AnimatedVisibility
        Surface(shape = MaterialTheme.shapes.large, shadowElevation = 6.dp, tonalElevation = 4.dp) {
            NoticeRow(item, { onOpen(item) }, { queue = queue - item.key })
        }
    }
    ConversationDetailsTopSheet(visible = expanded, onDismiss = onClose) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.chat_notice_list), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                if (notices.isNotEmpty()) {
                    TextButton(onClick = { onDismiss(keys) }) { Text(stringResource(R.string.approval_clear)) }
                }
                IconButton(onClick = onClose) {
                    Icon(HugeIcons.Cancel01, stringResource(R.string.chat_page_details_collapse))
                }
            }
            NoticeList(notices, onOpen, onDismiss)
        }
    }
}

@Composable
internal fun NoticeList(
    notices: List<ApprovalNotice>,
    onOpen: (ApprovalNotice) -> Unit,
    onDismiss: (Set<String>) -> Unit,
) {
    val fade = rememberEffectsSpec<Float>()
    val placement = rememberOffsetSpec()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // 清空时保留列表宿主，让最后一批条目的退场动画播完。
        LazyColumn(Modifier.fillMaxSize()) {
            items(notices, key = { it.key }) { item ->
                NoticeRow(
                    item = item,
                    onClick = { onOpen(item) },
                    onDismiss = { onDismiss(setOf(item.key)) },
                    modifier = Modifier.animateItem(
                        fadeInSpec = fade,
                        placementSpec = placement,
                        fadeOutSpec = fade,
                    ),
                )
            }
        }
        AnimatedVisibility(visible = notices.isEmpty(), enter = fadeIn(fade), exit = fadeOut(fade)) {
            Text(stringResource(R.string.approval_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun NoticeRow(
    item: ApprovalNotice,
    onClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ChatStatusIndicator(
            when (item.kind) {
                NoticeKind.Approval -> ChatStatus.Awaiting
                NoticeKind.Completed -> ChatStatus.Done
                NoticeKind.Failed, NoticeKind.Truncated, NoticeKind.StepLimit -> ChatStatus.Failed
            }
        )
        Column(Modifier.weight(1f)) {
            Text(item.title.ifBlank { stringResource(R.string.chat_page_new_message) },
                maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            val summary = when (item.kind) {
                NoticeKind.Approval -> if (item.tool == ASK_USER_TOOL_NAME) {
                    stringResource(R.string.approval_question)
                } else stringResource(R.string.approval_tool, item.tool)
                NoticeKind.Completed -> stringResource(R.string.floating_chat_status_done)
                NoticeKind.Failed -> stringResource(R.string.floating_chat_status_failed)
                NoticeKind.Truncated -> stringResource(R.string.chat_notice_truncated)
                NoticeKind.StepLimit -> stringResource(R.string.chat_notice_step_limit)
            }
            val time = remember(item.receivedAt) { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(item.receivedAt)) }
            Text("$time · $summary", maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onDismiss) {
            Icon(HugeIcons.Cancel01, stringResource(R.string.approval_dismiss))
        }
    }
}
