package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.moriafly.salt.ui.sheet.SheetDetent
import kotlinx.coroutines.flow.Flow
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.hugeicons.stroke.FolderAdd
import me.rerere.hugeicons.stroke.Tick02
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Folder
import me.rerere.rikkahub.ui.components.ui.ActionMenuOverlay
import me.rerere.rikkahub.ui.components.ui.LocalActionMenuHost
import me.rerere.rikkahub.ui.components.ui.actionMenuBackdrop
import me.rerere.rikkahub.ui.components.ui.rememberActionMenuHost
import me.rerere.rikkahub.ui.components.ui.TopTab
import me.rerere.rikkahub.ui.components.ui.TopTabRow
import me.rerere.ui.components.SaltModalSheet
import kotlin.uuid.Uuid

@Stable
internal class ChatFolderPickerState {
    var visible by mutableStateOf(false)
        private set
    var browsingAssistantId by mutableStateOf<Uuid?>(null)
    var settings by mutableStateOf(FolderSettingsState())
        private set
    var creatingFor by mutableStateOf<Uuid?>(null)

    fun open() {
        // 退场动画期间保留原来的 Tab，下次打开才重新跟随会话。
        browsingAssistantId = null
        settings = FolderSettingsState()
        visible = true
    }

    fun selectedIndex(assistants: List<Assistant>, currentAssistantId: Uuid): Int {
        val target = browsingAssistantId ?: currentAssistantId
        val index = assistants.indexOfFirst { it.id == target }
        if (index >= 0) return index
        return assistants.indexOfFirst { it.id == currentAssistantId }.coerceAtLeast(0)
    }

    fun dismiss() {
        visible = false
        creatingFor = null
    }

    fun commit(action: () -> Unit) {
        if (!visible) return
        dismiss()
        action()
    }
}

@Composable
internal fun ChatFolderPickerSheet(
    state: ChatFolderPickerState,
    assistants: List<Assistant>,
    currentAssistantId: Uuid,
    currentFolderId: Uuid?,
    foldersOfAssistant: (Uuid) -> Flow<List<Folder>>,
    onSelectFolder: (Uuid, Uuid?) -> Unit,
    onCreateFolder: (Uuid, String) -> Unit,
    selectedAssistantId: Uuid? = currentAssistantId,
    onDismiss: () -> Unit = state::dismiss,
    onSaveTitle: (() -> Unit)? = null,
    headerContent: @Composable () -> Unit = {},
) {
    SaltModalSheet(
        visible = state.visible,
        onDismissRequest = onDismiss,
        title = stringResource(R.string.chat_page_move_to_folder),
        // 切助手时不随列表长度移动 Tab；小屏由 Salt 限制到安全区内。
        detents = listOf(SheetDetent.Height(480.dp), SheetDetent.Large),
        actions = {
            val createFolder = {
                val index = state.selectedIndex(assistants, currentAssistantId)
                state.creatingFor = assistants.getOrNull(index)?.id
            }
            if (onSaveTitle != null) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                ) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.chat_page_cancel)) }
                    TextButton(onClick = { state.commit(onSaveTitle) }) { Text(stringResource(R.string.chat_page_save)) }
                    if (assistants.isNotEmpty()) {
                        Button(onClick = createFolder, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
                            CreateFolderLabel()
                        }
                    }
                }
            } else if (assistants.isNotEmpty()) {
                TextButton(onClick = createFolder) { CreateFolderLabel() }
            }
        },
    ) {
        ChatFolderPickerContent(
            state = state,
            assistants = assistants,
            currentAssistantId = currentAssistantId,
            selectedAssistantId = selectedAssistantId,
            currentFolderId = currentFolderId,
            foldersOfAssistant = foldersOfAssistant,
            onSelectFolder = onSelectFolder,
            headerContent = headerContent,
        )
    }

    if (state.visible) FolderSettingsDialogs(state.settings)

    state.creatingFor?.let { assistantId ->
        CreateChatFolderDialog(
            onDismissRequest = { state.creatingFor = null },
            onCreate = { name -> state.commit { onCreateFolder(assistantId, name) } },
        )
    }
}

@Composable
private fun CreateFolderLabel() {
    Icon(HugeIcons.FolderAdd, contentDescription = null, modifier = Modifier.size(20.dp))
    Spacer(Modifier.width(8.dp))
    Text(stringResource(R.string.chat_page_create_folder))
}

@Composable
internal fun ChatFolderPickerContent(
    state: ChatFolderPickerState,
    assistants: List<Assistant>,
    currentAssistantId: Uuid,
    currentFolderId: Uuid?,
    foldersOfAssistant: (Uuid) -> Flow<List<Folder>>,
    onSelectFolder: (Uuid, Uuid?) -> Unit,
    onSelectAssistant: ((Uuid) -> Unit)? = null,
    selectedAssistantId: Uuid? = currentAssistantId,
    allFolders: Boolean = false,
    headerContent: @Composable () -> Unit = {},
) {
    val selectedIndex = state.selectedIndex(assistants, currentAssistantId)
    val assistantId = assistants.getOrNull(selectedIndex)?.id
    if (assistantId == null) {
        Column(Modifier.fillMaxSize()) {
            headerContent()
            Text(
                text = stringResource(R.string.chat_page_details_no_assistant),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    FolderMenuHost {
        headerContent()
        TopTabRow(selectedIndex = selectedIndex, contentPadding = PaddingValues(horizontal = 16.dp)) {
            assistants.forEach { assistant ->
                key(assistant.id) {
                    TopTab(
                        selected = assistant.id == assistantId,
                        onClick = { state.browsingAssistantId = assistant.id },
                        label = assistant.name.ifBlank { stringResource(R.string.assistant_page_default_assistant) },
                        leadingIcon = {},
                    )
                }
            }
        }

        // 新查询返回前不能让上一个助手的文件夹留在新 Tab 下。
        key(assistantId) {
            val folderFlow = remember(foldersOfAssistant) { foldersOfAssistant(assistantId) }
            val folders by folderFlow.collectAsStateWithLifecycle(initialValue = null)
            ChatFolderPickerList(
                folders = folders,
                settings = state.settings,
                currentFolderId = currentFolderId,
                isCurrentAssistant = assistantId == selectedAssistantId,
                allFolders = allFolders,
                onSelectAssistant = onSelectAssistant?.let { select ->
                    { state.commit { select(assistantId) } }
                },
                onSelectFolder = { folderId -> state.commit { onSelectFolder(assistantId, folderId) } },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

// 选择器也用于首页筛选。两处都在 Sheet 内，只取当前面板的内容，不跨窗口取页面。
@Composable
private fun FolderMenuHost(content: @Composable ColumnScope.() -> Unit) {
    val host = rememberActionMenuHost()
    Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalActionMenuHost provides host) {
            Column(Modifier.fillMaxSize().actionMenuBackdrop(host), content = content)
        }
        ActionMenuOverlay(host)
    }
}

@Composable
private fun ChatFolderPickerList(
    folders: List<Folder>?,
    settings: FolderSettingsState,
    currentFolderId: Uuid?,
    isCurrentAssistant: Boolean,
    allFolders: Boolean,
    onSelectAssistant: (() -> Unit)?,
    onSelectFolder: (Uuid?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val folderList = folders.orEmpty()
    val offset = if (onSelectAssistant == null) 0 else 1
    val rowCount = folderList.size + offset + 1
    val listState = rememberLazyListState()
    // 只在首批数据到达时定位；文件夹增删或改名不打断用户滚动。
    LaunchedEffect(folders != null) {
        if (folders == null) return@LaunchedEffect
        val index = if (isCurrentAssistant && currentFolderId != null) {
            folderList.indexOfFirst { it.id == currentFolderId } + offset
        } else 0
        // 选中项上方留一行，筛选模式多一行「全部文件夹」。
        listState.scrollToItem(index.coerceAtLeast(0))
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth().selectableGroup(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        if (onSelectAssistant != null) {
            item(key = "all") {
                ChatFolderOption(
                    title = stringResource(R.string.home_page_all_folders),
                    selected = isCurrentAssistant && allFolders,
                    index = 0,
                    count = rowCount,
                    onClick = onSelectAssistant,
                )
            }
        }
        item(key = "unfiled") {
            ChatFolderOption(
                title = stringResource(R.string.chat_page_folder_unfiled),
                selected = isCurrentAssistant && !allFolders && currentFolderId == null,
                index = offset,
                count = rowCount,
                onClick = { onSelectFolder(null) },
            )
        }
        itemsIndexed(folderList, key = { _, folder -> folder.id.toString() }) { index, folder ->
            val option: @Composable ((() -> Unit)?) -> Unit = { onLongClick ->
                ChatFolderOption(
                    title = folder.name,
                    selected = isCurrentAssistant && folder.id == currentFolderId,
                    index = index + offset + 1,
                    count = rowCount,
                    onClick = { onSelectFolder(folder.id) },
                    onLongClick = onLongClick,
                )
            }
            Box(Modifier.animateItem()) {
                if (onSelectAssistant == null) {
                    FolderSettingsAnchor(folder, settings) { option(it) }
                } else {
                    option(null)
                }
            }
        }
        if (folders?.isEmpty() == true) {
            item(key = "empty") {
                Text(
                    text = stringResource(R.string.chat_page_folder_empty),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ChatFolderOption(
    title: String,
    selected: Boolean,
    index: Int,
    count: Int,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    ListItem(
        selected = selected,
        onClick = onClick,
        onLongClick = onLongClick,
        shapes = ListItemDefaults.segmentedShapes(index = index, count = count),
        colors = ListItemDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
        leadingContent = { Icon(HugeIcons.Folder01, contentDescription = null) },
        trailingContent = if (selected) {
            { Icon(HugeIcons.Tick02, contentDescription = null) }
        } else {
            null
        },
    ) {
        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
