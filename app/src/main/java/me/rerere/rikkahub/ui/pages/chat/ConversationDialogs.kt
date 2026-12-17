package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.Flow
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.Folder
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.ui.components.AnimatedAlertDialog
import me.rerere.ui.components.rememberDialogDismiss

@Composable
internal fun ConversationDialogs(
    selection: ConversationSelection,
    foldersOfAssistant: (Uuid) -> Flow<List<Folder>>,
    onRename: (Conversation, String) -> Unit,
    onDelete: (List<Conversation>) -> Unit,
    onMove: (List<Conversation>, Uuid, Uuid?, String?) -> Unit,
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

    val batch = selection.pending?.takeIf { it.action == ConversationRequest.Folder }?.batch
    ChatFolderPickerSheet(
        state = selection.folderPicker,
        assistants = settings.assistants,
        currentAssistantId = batch?.rows?.first()?.assistantId ?: settings.assistantId,
        selectedAssistantId = batch?.commonLocation?.assistantId,
        currentFolderId = batch?.commonLocation?.folderId,
        foldersOfAssistant = foldersOfAssistant,
        onDismiss = selection::dismiss,
        onSelectFolder = { assistantId, folderId ->
            onMove(rows, assistantId, folderId, null)
            selection.clear()
        },
        onCreateFolder = { assistantId, name ->
            onMove(rows, assistantId, null, name)
            selection.clear()
        },
    )
}
