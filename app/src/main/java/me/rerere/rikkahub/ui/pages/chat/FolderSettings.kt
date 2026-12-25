package me.rerere.rikkahub.ui.pages.chat

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.uuid.Uuid
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Codesandbox
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.PencilEdit01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.model.Folder
import me.rerere.rikkahub.ui.components.ai.WorkspaceSelectSheet
import me.rerere.rikkahub.ui.components.ui.ActionMenuItem
import me.rerere.rikkahub.ui.components.ui.AnchoredActionMenu
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.ui.components.AnimatedAlertDialog
import me.rerere.ui.components.rememberDialogDismiss
import me.rerere.ui.toast.ToastType
import org.koin.androidx.compose.koinViewModel

@Stable
internal class FolderSettingsState {
    var rename by mutableStateOf<Folder?>(null)
    var delete by mutableStateOf<Folder?>(null)
    var bind by mutableStateOf<Folder?>(null)
}

@Composable
internal fun FolderSettingsAnchor(
    folder: Folder,
    settings: FolderSettingsState,
    content: @Composable (onLongClick: () -> Unit) -> Unit,
) {
    var expanded by remember(folder.id) { mutableStateOf(false) }
    Box {
        content { expanded = true }
        if (expanded) {
            AnchoredActionMenu(onDismissRequest = { expanded = false }) { runAfterDismiss ->
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                ) {
                    ActionMenuItem(0, 3, stringResource(R.string.chat_page_rename), HugeIcons.PencilEdit01) {
                        runAfterDismiss { settings.rename = folder }
                    }
                    ActionMenuItem(1, 3, stringResource(R.string.chat_page_folder_bind_workspace), HugeIcons.Codesandbox) {
                        runAfterDismiss { settings.bind = folder }
                    }
                    ActionMenuItem(2, 3, stringResource(R.string.chat_page_delete), HugeIcons.Delete01, destructive = true) {
                        runAfterDismiss { settings.delete = folder }
                    }
                }
            }
        }
    }
}

@Composable
internal fun FolderSettingsDialogs(settings: FolderSettingsState) {
    val folderSettingsVm: FolderSettingsVM = koinViewModel(viewModelStoreOwner = LocalActivity.current as ComponentActivity)
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val navController = LocalNavController.current
    val bindableWorkspaces by folderSettingsVm.workspaces.collectAsStateWithLifecycle()
    // 重命名文件夹对话框
    settings.rename?.let { folder ->
        var name by remember(folder.id) { mutableStateOf(folder.name) }
        AnimatedAlertDialog(
            onDismissRequest = { settings.rename = null },
            title = { Text(stringResource(R.string.chat_page_rename_folder)) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            },
            confirmButton = {
                val dismissThen = rememberDialogDismiss()
                TextButton(
                    onClick = {
                        dismissThen {
                            folderSettingsVm.renameFolder(folder.id, name)
                            settings.rename = null
                        }
                    },
                    enabled = name.isNotBlank()
                ) { Text(stringResource(R.string.chat_page_save)) }
            },
            dismissButton = {
                val dismissThen = rememberDialogDismiss()
                TextButton(onClick = { dismissThen { settings.rename = null } }) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
            }
        )
    }

    // 删除文件夹确认
    settings.delete?.let { folder ->
        AnimatedAlertDialog(
            onDismissRequest = { settings.delete = null },
            title = { Text(stringResource(R.string.chat_page_delete_folder)) },
            text = { Text(stringResource(R.string.chat_page_delete_folder_confirm, folder.name)) },
            confirmButton = {
                val dismissThen = rememberDialogDismiss()
                TextButton(
                    onClick = {
                        if (folderSettingsVm.deleteFolder(folder.id)) {
                            dismissThen { settings.delete = null }
                        } else {
                            toaster.show(context.getString(R.string.chat_page_delete_folder_generating), type = ToastType.Warning)
                        }
                    }
                ) { Text(stringResource(R.string.chat_page_delete)) }
            },
            dismissButton = {
                val dismissThen = rememberDialogDismiss()
                TextButton(onClick = { dismissThen { settings.delete = null } }) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
            }
        )
    }

    // 文件夹绑定工作区：这个分组里的会话共用这组工作区。
    // 可见性交给 sheet 自己：收起时先播完退场再拆窗口，不在外面用 if 包着
    val binding = settings.bind
    var folderWorkspaceDraft by remember(binding?.id) { mutableStateOf(binding?.allWorkspaceIds.orEmpty()) }
    WorkspaceSelectSheet(
        visible = binding != null,
        boundIds = folderWorkspaceDraft,
        workspaces = bindableWorkspaces,
        supportingText = stringResource(R.string.chat_page_folder_workspace_hint),
        onSelect = { ids ->
            val parsed = ids.mapNotNull { runCatching { Uuid.parse(it) }.getOrNull() }.toSet()
            folderWorkspaceDraft = parsed
            binding?.let { folder -> folderSettingsVm.updateFolderWorkspaces(folder.id, parsed) }
        },
        onManage = {
            settings.bind = null
            navController.navigate(Screen.Workspaces)
        },
        onDismiss = { settings.bind = null },
    )
}
