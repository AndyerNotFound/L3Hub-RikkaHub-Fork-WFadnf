package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.uuid.Uuid
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.Folder
import me.rerere.rikkahub.ui.components.ui.UIAvatar
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.ui.components.AnimatedAlertDialog
import me.rerere.ui.components.SaltModalSheet
import me.rerere.ui.components.rememberDialogDismiss

@Composable
internal fun ConversationDialogs(
    selection: ConversationSelection,
    folders: List<Folder>,
    folderSettings: FolderSettingsState,
    onRename: (Conversation, String) -> Unit,
    onDelete: (List<Conversation>) -> Unit,
    onMoveAssistant: (Conversation, Uuid) -> Unit,
    onMoveFolder: (Conversation, Uuid?) -> Unit,
) {
    val settings = LocalSettings.current
    val request = selection.pending?.action
    val rows = selection.pending?.batch?.rows.orEmpty()
    if (request == ConversationRequest.Rename) {
        val row = rows.single()
        RenameConversationDialog(row.title, { onRename(row, it) }, selection::dismiss)
    }
    if (request == ConversationRequest.Delete) {
        AnimatedAlertDialog(
            onDismissRequest = selection::dismiss,
            title = { Text(stringResource(R.string.confirm_delete)) },
            text = { Text(stringResource(R.string.history_page_delete_selected_text, rows.size)) },
            confirmButton = {
                val dismissThen = rememberDialogDismiss()
                TextButton(onClick = {
                    dismissThen {
                        selection.clear()
                        onDelete(rows)
                    }
                }) { Text(stringResource(R.string.chat_page_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                val dismissThen = rememberDialogDismiss()
                TextButton(onClick = { dismissThen { selection.dismiss() } }) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
            },
        )
    }

    fun doMove(folderId: Uuid?) {
        rows.filter { it.folderId != folderId }.forEach { onMoveFolder(it, folderId) }
        selection.clear()
    }
    SaltModalSheet(
        visible = request == ConversationRequest.Folder,
        onDismissRequest = selection::dismiss,
        title = stringResource(R.string.chat_page_move_to_folder),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 400.dp)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {

            // 移出文件夹（未归类）
            Surface(
                onClick = { doMove(null) },
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = if (rows.all { it.folderId == null }) {
                    MaterialTheme.colorScheme.surfaceVariant
                } else {
                    MaterialTheme.colorScheme.surface
                },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(HugeIcons.Folder01, null)
                    Text(
                        text = stringResource(R.string.chat_page_remove_from_folder),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(folders, key = { it.id.toString() }) { folder ->
                    val isCurrent = rows.all { it.folderId == folder.id }
                    FolderSettingsAnchor(folder, folderSettings) { onLongClick ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = if (isCurrent) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
                            tonalElevation = if (isCurrent) 2.dp else 0.dp,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(onClick = { doMove(folder.id) }, onLongClick = onLongClick)
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(HugeIcons.Folder01, null)
                                Text(
                                    text = folder.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    SaltModalSheet(
        visible = request == ConversationRequest.Assistant,
        onDismissRequest = selection::dismiss,
        title = stringResource(R.string.chat_page_move_to_assistant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 400.dp)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(settings.assistants) { assistant ->
                    AssistantItem(
                        assistant = assistant,
                        isCurrentAssistant = rows.all { it.assistantId == assistant.id },
                        onClick = {
                            // 同助手的会话保留原有文件夹。
                            rows.filter { it.assistantId != assistant.id }.forEach { onMoveAssistant(it, assistant.id) }
                            selection.clear()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun AssistantItem(
    assistant: Assistant,
    isCurrentAssistant: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = if (isCurrentAssistant) {
            MaterialTheme.colorScheme.surfaceVariant
        } else {
            MaterialTheme.colorScheme.surface
        },
        tonalElevation = if (isCurrentAssistant) 2.dp else 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            UIAvatar(
                name = assistant.name,
                value = assistant.avatar,
                onUpdate = {},
                modifier = Modifier.size(40.dp),
            )
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = assistant.name.ifBlank { stringResource(R.string.assistant_page_default_assistant) },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isCurrentAssistant) {
                    Text(
                        text = stringResource(R.string.assistant_page_current_assistant),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
