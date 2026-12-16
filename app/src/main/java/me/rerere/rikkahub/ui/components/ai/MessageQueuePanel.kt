package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.uuid.Uuid
import kotlinx.coroutines.launch
import me.rerere.ai.ui.UIMessagePart
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.Menu03
import me.rerere.hugeicons.stroke.Notification01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.service.InboxState
import me.rerere.rikkahub.service.QueuedNotice
import me.rerere.rikkahub.ui.components.ui.longPressReorder
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MessageQueueSheet(
    state: InboxState,
    onDismiss: () -> Unit,
    onRemove: (Uuid) -> Unit,
    onMove: (Uuid, Uuid) -> Unit,
    onEdit: (Uuid) -> Unit,
    onResume: () -> Unit,
) {
    // 收起动画期间消息可能已经被删除或编辑完，用最后一份非空内容把退场演完
    var shownState by remember { mutableStateOf(state) }
    LaunchedEffect(state) {
        if (state.userMessages.isNotEmpty()) shownState = state
    }
    val messages = shownState.userMessages
    val editing = messages.any { it.isEditing }
    if (messages.isEmpty()) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val sheetState = rememberModalBottomSheetState()
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    val hideThen: ((() -> Unit)?) -> Unit = { action ->
        if (!closing) {
            closing = true
            scope.launch {
                sheetState.hide()
                action?.invoke()
                onDismiss()
            }
        }
    }
    LaunchedEffect(state.userMessages.isEmpty()) {
        if (state.userMessages.isEmpty()) hideThen(null)
    }
    val list = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(list) { from, to ->
        val source = from.key as? Uuid ?: return@rememberReorderableLazyListState
        val target = to.key as? Uuid ?: return@rememberReorderableLazyListState
        onMove(source, target)
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("chat_message_queue")) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(
                        if (shownState.paused) R.string.chat_page_queue_paused_count else R.string.chat_page_queue_pending_count,
                        messages.size,
                    ),
                    Modifier.weight(1f).padding(vertical = 12.dp),
                    style = MaterialTheme.typography.titleMedium,
                )
                if (shownState.paused) {
                    TextButton(onClick = onResume) { Text(stringResource(R.string.chat_page_queue_resume)) }
                }
            }
            val image = stringResource(R.string.chat_page_queue_image)
            val file = stringResource(R.string.chat_page_queue_file)
            val audio = stringResource(R.string.chat_page_queue_audio)
            val video = stringResource(R.string.chat_page_queue_video)
            LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(messages, key = { _, message -> message.id }) { index, message ->
                    ReorderableItem(state = reorder, key = message.id) { dragging ->
                        val handle = longPressReorder(dragging, enabled = !editing)
                        val swipe = rememberSwipeToDismissBoxState()
                        LaunchedEffect(swipe.settledValue) {
                            if (swipe.settledValue != SwipeToDismissBoxValue.Settled) {
                                if (!message.isEditing) onRemove(message.id) else swipe.reset()
                            }
                        }
                        SwipeToDismissBox(
                            state = swipe,
                            enableDismissFromStartToEnd = !message.isEditing && !dragging,
                            enableDismissFromEndToStart = !message.isEditing && !dragging,
                            backgroundContent = {
                                Box(
                                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer)
                                        .padding(horizontal = 16.dp),
                                    contentAlignment = if (swipe.dismissDirection == SwipeToDismissBoxValue.StartToEnd)
                                        Alignment.CenterStart else Alignment.CenterEnd,
                                ) {
                                    Icon(HugeIcons.Delete01, stringResource(R.string.chat_page_queue_remove))
                                }
                            },
                        ) {
                            Row(
                                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .padding(end = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    HugeIcons.Menu03, null,
                                    handle.padding(14.dp).size(20.dp),
                                )
                                Text(
                                    text = "${index + 1}. " + message.parts.joinToString(" ") {
                                        when (it) {
                                            is UIMessagePart.Text -> it.text
                                            is UIMessagePart.Image -> image
                                            is UIMessagePart.Document -> file
                                            is UIMessagePart.Audio -> audio
                                            is UIMessagePart.Video -> video
                                            else -> ""
                                        }
                                    },
                                    modifier = Modifier.weight(1f).clickable(enabled = !editing) {
                                        hideThen { onEdit(message.id) }
                                    }.padding(vertical = 16.dp),
                                    maxLines = 3, overflow = TextOverflow.Ellipsis,
                                )
                                if (message.isEditing) Text(stringResource(R.string.chat_page_queue_editing))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun QueuedNoticeOverlay(
    notices: List<QueuedNotice>,
    paused: Boolean,
    onRemove: (Uuid) -> Unit,
    onResume: () -> Unit,
) {
    if (notices.isEmpty()) return
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp).testTag("chat_notice_overlay"),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        LazyColumn(Modifier.heightIn(max = 144.dp).padding(horizontal = 12.dp)) {
            items(notices, key = { it.id }) { item ->
                Row(
                    modifier = if (LocalAnimationsEnabled.current) Modifier.animateItem() else Modifier,
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = HugeIcons.Notification01,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = item.notice.title,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (paused && item.id == notices.first().id) {
                        TextButton(onClick = onResume) { Text(stringResource(R.string.chat_page_queue_resume)) }
                    }
                    TextButton(onClick = { onRemove(item.id) }) {
                        Text(stringResource(R.string.chat_page_queue_remove))
                    }
                }
            }
        }
    }
}
