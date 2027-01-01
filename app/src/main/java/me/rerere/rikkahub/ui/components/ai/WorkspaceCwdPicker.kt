package me.rerere.rikkahub.ui.components.ai

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.moriafly.salt.ui.sheet.SheetDetent
import com.moriafly.salt.ui.sheet.SheetDisplayMode
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.WorkspaceCwd
import me.rerere.rikkahub.data.model.WorkspaceFolderBinding
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.ui.components.ui.shadow.FilledTonalButton
import me.rerere.rikkahub.ui.pages.extensions.workspace.WorkspaceAreaSelector
import me.rerere.rikkahub.ui.pages.extensions.workspace.WorkspaceBrowserEntryIcon
import me.rerere.rikkahub.ui.pages.extensions.workspace.WorkspaceBrowserEntryRow
import me.rerere.rikkahub.ui.pages.extensions.workspace.WorkspacePathBar
import me.rerere.rikkahub.ui.style.Checkbox
import me.rerere.rikkahub.ui.style.HorizontalDivider
import me.rerere.rikkahub.ui.style.RadioButton
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.ui.components.SaltModalSheet
import me.rerere.workspace.WorkspaceFileEntry
import me.rerere.workspace.WorkspacePaths
import me.rerere.workspace.WorkspaceShellStatus
import me.rerere.workspace.WorkspaceStorageArea
import org.koin.compose.koinInject

/** 跟随会话绑定顺序（主工作区在前），避免工作区更新时间变化时点错行。 */
@Composable
internal fun rememberCwdWorkspaces(assistant: Assistant, workspaces: List<WorkspaceEntity>): List<WorkspaceEntity> {
    val ids = assistant.allWorkspaceIds.map { it.toString() }
    return remember(workspaces, ids) {
        if (ids.isEmpty()) return@remember emptyList()
        val byId = workspaces.associateBy { it.id }
        ids.mapNotNull { id -> byId[id]?.takeIf { it.shellStatus == WorkspaceShellStatus.READY.name } }
    }
}

/** Dock 与附件面板使用同一份会话目录和同一条保存路径。 */
@Composable
internal fun ConversationCwdPickerSheet(
    workspaceId: String?,
    workspaces: List<WorkspaceEntity>,
    effectiveCwds: Map<String, String>,
    folderBindings: Map<String, Set<String>>,
    onUpdateWorkspaceFolders: (Uuid, Set<String>, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val workspace = workspaceId?.let { id -> workspaces.find { it.id == id } }
    if (workspaceId != null && workspace == null) {
        // 解绑或失去就绪状态后清除请求，避免工作区恢复时自动重开。
        LaunchedEffect(workspaceId) { onDismiss() }
    }
    WorkspaceCwdPickerSheet(
        visible = workspace != null,
        workspaceId = workspace?.id.orEmpty(),
        workspaceDir = workspace?.workspaceDir().orEmpty(),
        displayWorkspaceDir = workspace?.displayWorkspaceDir().orEmpty(),
        currentCwd = workspace?.let { effectiveCwds[it.id] },
        pathMaskEnabled = workspace?.pathMaskEnabled == true,
        selectedFolders = workspace?.let { folderBindings[it.id] }.orEmpty(),
        onSelectFolders = { folders, defaultAbsoluteFolder ->
            if (workspace != null) {
                val relative = WorkspaceFolderBinding.defaultCwdRelative(
                    workspace.workspaceDir(),
                    defaultAbsoluteFolder,
                )
                onUpdateWorkspaceFolders(Uuid.parse(workspace.id), folders, relative)
            }
        },
        onDismiss = onDismiss,
    )
}

/**
 * 会话工作区目录选择器。
 *
 * 浏览区、路径栏与文件行均复用环境设置的现有实现；[area] 区分 FILES 与 Rootfs/远端根目录。
 * 绑定集合始终是环境内绝对路径，普通单击只进入目录，长按才进入多选；单选时不会悄悄改默认目录。
 */
@Composable
fun WorkspaceCwdPickerSheet(
    visible: Boolean,
    workspaceId: String,
    workspaceDir: String,
    displayWorkspaceDir: String = workspaceDir,
    currentCwd: String?,
    pathMaskEnabled: Boolean = false,
    selectedFolders: Set<String> = emptySet(),
    onSelectFolders: (Set<String>, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val workspaceRepository: WorkspaceRepository = koinInject()
    val initialCwdAbsolute = remember(workspaceId, workspaceDir, currentCwd) {
        WorkspaceCwd.absolute(workspaceDir, WorkspaceCwd.normalize(workspaceDir, currentCwd))
    }
    val initialFolders = remember(workspaceId, selectedFolders) {
        WorkspaceFolderBinding.normalizeSet(selectedFolders)
    }
    val initialArea = remember(workspaceId, workspaceDir, initialFolders) {
        if (initialFolders.any { !WorkspacePaths.contains(workspaceDir, it) }) {
            WorkspaceStorageArea.LINUX
        } else {
            WorkspaceStorageArea.FILES
        }
    }

    var area by remember(workspaceId, initialArea) { mutableStateOf(initialArea) }
    var path by remember(workspaceId, initialArea) { mutableStateOf("") }
    var selectedPaths by remember(workspaceId, initialFolders) { mutableStateOf(initialFolders) }
    var defaultFolder by remember(workspaceId, currentCwd) { mutableStateOf<String?>(initialCwdAbsolute) }
    var selecting by remember(workspaceId) { mutableStateOf(false) }
    var entries by remember(workspaceId) { mutableStateOf<List<WorkspaceFileEntry>>(emptyList()) }
    var loading by remember(workspaceId) { mutableStateOf(true) }
    var loadFailed by remember(workspaceId) { mutableStateOf(false) }
    var truncated by remember(workspaceId) { mutableStateOf(false) }
    BackHandler(enabled = visible && selecting) { selecting = false }

    fun areaFolderPath(entryPath: String): String =
        when (area) {
            WorkspaceStorageArea.FILES -> WorkspaceCwd.absolute(workspaceDir, entryPath)
            WorkspaceStorageArea.LINUX -> WorkspacePaths.join("/", entryPath) ?: "/"
        }

    fun goUp() {
        path = path.substringBeforeLast('/', missingDelimiterValue = "")
        entries = emptyList()
    }

    fun selectArea(nextArea: WorkspaceStorageArea) {
        area = nextArea
        path = ""
        entries = emptyList()
    }

    fun toggleFolder(folder: String) {
        val next = if (folder in selectedPaths) selectedPaths - folder else selectedPaths + folder
        selectedPaths = next
        if (folder !in next && defaultFolder == folder) {
            defaultFolder = next.firstOrNull()
        }
    }

    fun startSelecting(folder: String) {
        selecting = true
        selectedPaths = selectedPaths + folder
    }

    LaunchedEffect(visible, workspaceId, area, path) {
        if (!visible) return@LaunchedEffect
        loading = true
        loadFailed = false
        truncated = false
        entries = emptyList()
        try {
            val result = withContext(Dispatchers.IO) {
                workspaceRepository.listFiles(workspaceId, area, path)
            }
            val sorted = result.sortedWith(
                compareByDescending<WorkspaceFileEntry> { it.isDirectory }.thenBy { it.name }
            )
            truncated = sorted.count { it.isDirectory } > MAX_VISIBLE_ENTRIES
            entries = sorted.take(MAX_VISIBLE_ENTRIES)
            loading = false
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            entries = emptyList()
            loadFailed = true
            loading = false
        }
    }

    val directories = remember(entries) { entries.filter { it.isDirectory } }

    SaltModalSheet(
        visible = visible,
        onDismissRequest = onDismiss,
        title = stringResource(R.string.workspace_cwd_select_directory),
        displayMode = SheetDisplayMode.Bottom,
        // Large 由 Salt 限制在系统栏、挖孔和底部手势区形成的可用视口中。
        detents = listOf(SheetDetent.Large),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(
                    R.string.workspace_cwd_default_folder,
                    defaultFolder?.let { WorkspaceFolderBinding.displayPath(workspaceDir, it, pathMaskEnabled) }
                        ?: stringResource(R.string.workspace_cwd_no_default),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            WorkspaceAreaSelector(
                selected = area,
                hasRootfs = true,
                onSelected = ::selectArea,
            )
            WorkspacePathBar(
                path = path,
                canGoUp = path.isNotBlank(),
                onGoUp = ::goUp,
                onCreateFolder = null,
                trailing = if (selecting) {
                    {
                        TextButton(onClick = {
                            selecting = false
                            selectedPaths = emptySet()
                        }) {
                            Text(stringResource(R.string.workspace_cwd_reset))
                        }
                    }
                } else null,
            )

            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                item(key = "current-area-root") {
                    val rootFolder = when (area) {
                        WorkspaceStorageArea.FILES -> workspaceDir
                        WorkspaceStorageArea.LINUX -> "/"
                    }
                    WorkspaceFolderRow(
                        title = stringResource(R.string.workspace_cwd_root),
                        subtitle = when (area) {
                            WorkspaceStorageArea.FILES -> displayWorkspaceDir
                            WorkspaceStorageArea.LINUX -> "/"
                        },
                        selecting = selecting,
                        selected = rootFolder in selectedPaths,
                        isDefault = defaultFolder == rootFolder && rootFolder in selectedPaths,
                        onClick = {
                            if (selecting) toggleFolder(rootFolder) else path = ""
                        },
                        onLongClick = {
                            startSelecting(rootFolder)
                        },
                        onSetDefault = { defaultFolder = rootFolder },
                    )
                }

                items(directories, key = { "${area.name}:$it" }) { entry ->
                    val folder = areaFolderPath(entry.path)
                    WorkspaceFolderRow(
                        title = entry.name,
                        subtitle = WorkspaceFolderBinding.displayPath(workspaceDir, folder, pathMaskEnabled),
                        selecting = selecting,
                        selected = folder in selectedPaths,
                        isDefault = defaultFolder == folder && folder in selectedPaths,
                        onClick = {
                            if (selecting) toggleFolder(folder) else path = entry.path
                        },
                        onLongClick = { startSelecting(folder) },
                        onSetDefault = { defaultFolder = folder },
                    )
                }

                if (loading) {
                    item(key = "loading") {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
                        }
                    }
                } else if (loadFailed) {
                    item(key = "load-failed") {
                        Text(
                            text = stringResource(R.string.workspace_cwd_load_failed),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else if (directories.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            text = stringResource(R.string.workspace_cwd_no_subdirectories),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                if (!loading && !loadFailed && truncated) {
                    item(key = "truncated") {
                        Text(
                            text = stringResource(R.string.workspace_cwd_truncated, MAX_VISIBLE_ENTRIES),
                            modifier = Modifier.padding(vertical = 8.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            HorizontalDivider()
            if (selectedPaths.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.workspace_cwd_selected_count, selectedPaths.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = {
                    onSelectFolders(emptySet(), null)
                    onDismiss()
                }) {
                    Text(stringResource(R.string.workspace_cwd_reset))
                }
                FilledTonalButton(onClick = {
                    val currentAbsolute = WorkspaceCwd.absolute(
                        workspaceDir,
                        WorkspaceCwd.normalize(workspaceDir, currentCwd),
                    )
                    // 只有用户显式点默认单选钮或长按的目录才写 workspaceCwds；普通浏览不改变 CWD。
                    // currentCwd 非 null 时，即使它不在本次新选择的集合里，也保留已有 CWD。
                    val normalizedDefault = WorkspaceFolderBinding.normalizeAbsolute(defaultFolder)
                        ?.takeIf { it in selectedPaths }
                    val nextDefault = normalizedDefault
                        ?: if (currentCwd == null) null else currentAbsolute
                    onSelectFolders(selectedPaths, nextDefault)
                    onDismiss()
                }) {
                    Text(stringResource(R.string.workspace_cwd_set))
                }
            }
        }
    }
}

@Composable
private fun WorkspaceFolderRow(
    title: String,
    subtitle: String,
    selecting: Boolean,
    selected: Boolean,
    isDefault: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onSetDefault: () -> Unit,
) {
    WorkspaceBrowserEntryRow(
        title = title,
        subtitle = subtitle,
        selected = selected,
        onClick = onClick,
        onLongClick = onLongClick,
        onLongClickLabel = stringResource(R.string.workspace_detail_select_file),
        leading = { WorkspaceBrowserEntryIcon(isDirectory = true, selected = selected) },
        trailing = if (selecting) {
            {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = isDefault, onClick = onSetDefault)
                    Checkbox(checked = selected, onCheckedChange = null)
                }
            }
        } else null,
    )
}

private const val MAX_VISIBLE_ENTRIES = 500