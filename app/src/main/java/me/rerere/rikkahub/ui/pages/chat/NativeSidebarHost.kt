package me.rerere.rikkahub.ui.pages.chat

import android.graphics.Rect
import android.view.View
import androidx.activity.ComponentActivity
import androidx.core.app.ActivityOptionsCompat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.CheckmarkCircle02
import me.rerere.hugeicons.stroke.Codesandbox
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.PencilEdit01
import me.rerere.hugeicons.stroke.Pin
import me.rerere.hugeicons.stroke.Refresh01
import me.rerere.hugeicons.stroke.TransactionHistory
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.Folder
import me.rerere.rikkahub.ui.components.ai.AssistantPicker
import me.rerere.rikkahub.ui.components.ui.BackupReminderCard
import me.rerere.rikkahub.ui.components.ui.UIAvatar
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import me.rerere.rikkahub.ui.theme.slideDurationMillis
import me.rerere.rikkahub.ui.views.chat.NativeNicknameSheet
import me.rerere.rikkahub.ui.views.chat.NativeSidebar
import me.rerere.rikkahub.ui.views.chat.SidebarRow
import me.rerere.rikkahub.ui.views.chat.SidebarRowComposer
import me.rerere.rikkahub.ui.views.chat.rememberNativeChatContext
import me.rerere.rikkahub.ui.views.chat.nativeChatTheme
import me.rerere.rikkahub.ui.activity.SettingsActivity
import me.rerere.rikkahub.utils.getActivity
import me.rerere.rikkahub.utils.navigateToChatPage
import me.rerere.ui.components.AnimatedAlertDialog
import me.rerere.ui.toast.ToastType
import org.koin.androidx.compose.koinViewModel
import kotlin.uuid.Uuid

/**
 * 侧边栏的 Compose 入口。
 *
 * 布局本体是 Java（[NativeSidebar]）：外壳、快捷入口、文件夹条、底部按钮、会话列表
 * 全在 View 体系里。这个文件只做三件事：
 *
 * 1. **数据摊平** —— 把 VM 的 [SidebarHistory] 变成 Tab 和 [SidebarRow] 推给 Java；
 * 2. **图标** —— HugeIcons 的 pathData 是编译后的 `ImageVector.Builder` 字节码，
 *    Java 侧取不到，所以图标一律用 `ComposeView` 渲染；
 * 3. **整块 Compose 组件** —— 备份卡、头像、问候语、助手选择器要读 koin 与
 *    CompositionLocal，整块嵌进去比在 Java 里重建依赖链省事。
 */
@Composable
internal fun NativeSidebarHost(
    listVm: ConversationListVM,
    currentConversationId: Uuid?,
    onNewChat: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val navController = LocalNavController.current
    val settings = LocalSettings.current
    val appContext = LocalContext.current
    val themedContext = rememberNativeChatContext()
    // 运行期调色板：侧边栏是 Java View，颜色不走 Compose，得显式喂进去
    val theme = nativeChatTheme()
    // ChatDrawerVM 要 SavedStateHandle（记滚动位置），
    // 而 SavedStateHandle 只有能提供 SavedStateRegistry 的 owner 才给得出来。
    // 用默认 owner 会抛 InstanceCreationException: Could not create instance for ChatDrawerVM。
    // 这里钉到 Activity：它一定是 ComponentActivity，注册表齐全。
    val activity = appContext as ComponentActivity
    val drawerVm: ChatDrawerVM = koinViewModel(viewModelStoreOwner = activity)
    val scope = rememberCoroutineScope()
    val hostView = LocalView.current

    val historyState = drawerVm.sidebarHistory.collectAsStateWithLifecycle()
    val history = historyState.value
    val collapsedSections by drawerVm.collapsedSections.collectAsStateWithLifecycle()
    val conversationJobs by listVm.conversationJobs.collectAsStateWithLifecycle(
        initialValue = emptyMap(),
    )

    val animationsEnabled = LocalAnimationsEnabled.current
    val duration = slideDurationMillis()

    // null 表示「聊天」全量视图。文件夹消失时，指示条和列表在同一轮更新里回退。
    var requestedFolderId by remember { mutableStateOf<Uuid?>(null) }
    val requestedId = requestedFolderId
    val selectedFolderId = history.resolveFolderId(requestedId)
    LaunchedEffect(requestedId, selectedFolderId) {
        if (requestedId != selectedFolderId && requestedFolderId == requestedId) {
            requestedFolderId = selectedFolderId
        }
    }

    // 多选模式：进入后每行变成 Outline Toggle 按钮
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    // 操作菜单的状态独立于 RecyclerView 行的回收。
    var menuRow by remember { mutableStateOf<SidebarRow?>(null) }
    var menuAnchor by remember { mutableStateOf<Rect?>(null) }
    var renameTarget by remember { mutableStateOf<Conversation?>(null) }

    // 昵称/头像弹层。跟着 themedContext 重建（key(themedContext) 里重新 new），
    // 所以这里只是一个「当前那一份」的持有者 —— 用普通对象而不是 MutableState：
    // 它在 AndroidView 的 factory 里被赋值，而 factory 是在组合期间跑的，
    // 往 snapshot state 里写会白白触发一轮重组。
    val nicknameSheetHolder = remember(themedContext) { NativeNicknameSheetHolder() }
    DisposableEffect(themedContext) {
        onDispose { nicknameSheetHolder.sheet?.dismiss() }
    }

    // 长按文件夹 Tab 打开的编辑菜单。target 是那个文件夹，anchor 是 Tab 的窗口矩形。
    var folderMenuTarget by remember { mutableStateOf<Folder?>(null) }
    var folderMenuAnchor by remember { mutableStateOf<Rect?>(null) }
    // 改名 / 删除 / 绑工作区各自的对话框状态
    var folderRenameTarget by remember { mutableStateOf<Folder?>(null) }
    var folderDeleteTarget by remember { mutableStateOf<Folder?>(null) }
    var folderBindTarget by remember { mutableStateOf<Folder?>(null) }
    // 工作区列表只在要绑的时候才订阅
    val workspaces by drawerVm.workspaces.collectAsStateWithLifecycle()

    val rowsByKey = remember(
        history.sections,
        history.folders,
        collapsedSections,
        conversationJobs,
        selectedIds,
    ) {
        // 每一份都算出来一起推。切 Tab 于是变成纯本地动作：指示条与内容在同一个帧里换，
        // 不必等 Compose 绕一圈回来 —— 手快连点也不会再串到别的 Tab。
        val sections = buildSidebarSections(
            sections = history.sections,
            collapsedSections = collapsedSections,
            runningIds = conversationJobs.keys.map { it.toString() }.toSet(),
            checkedIds = selectedIds,
            defaultLabel = appContext.getString(R.string.chat_page_folder_default),
            pinnedLabel = appContext.getString(R.string.pinned_chats),
        )
        buildMap<String, List<SidebarRow>> {
            put(SidebarRowComposer.ALL_CHATS_KEY, SidebarRowComposer.allChats(sections))
            for (folder in history.folders) {
                put(
                    folder.id.toString(),
                    SidebarRowComposer.folderTab(sections, folder.id.toString()),
                )
            }
        }
    }

    // XML 依赖 Material/AppCompat 主题；深色模式或缩放变化时同步重建 View。
    key(themedContext) {
        AndroidView(
            modifier = modifier,
            factory = {
                // 昵称/头像弹层跟着侧栏走：同一份主题 Context，颜色才一致
                val sheet = NativeNicknameSheet(themedContext).apply {
                    setTheme(theme)
                    setAvatarBinder { container ->
                        container.addView(
                            ComposeView(container.context).apply {
                                hostView.findViewTreeLifecycleOwner()?.let(::setViewTreeLifecycleOwner)
                                hostView.findViewTreeSavedStateRegistryOwner()
                                    ?.let(::setViewTreeSavedStateRegistryOwner)
                                hostView.findViewTreeViewModelStoreOwner()
                                    ?.let(::setViewTreeViewModelStoreOwner)
                                setContent {
                                    UIAvatar(
                                        name = settings.displaySetting.userNickname
                                            .ifBlank { appContext.getString(R.string.user_default_name) },
                                        value = settings.displaySetting.userAvatar,
                                        avatarSize = 88.dp,
                                        videoPlayback = true,
                                        onUpdate = { avatar ->
                                            scope.launch {
                                                listVm.updateSettings {
                                                    it.copy(
                                                        displaySetting = it.displaySetting.copy(
                                                            userAvatar = avatar
                                                        )
                                                    )
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        )
                    }
                    setListener(object : NativeNicknameSheet.Listener {
                        override fun onSave(nickname: String) {
                            scope.launch {
                                listVm.updateSettings {
                                    it.copy(displaySetting = it.displaySetting.copy(userNickname = nickname))
                                }
                            }
                        }
                    })
                }
                nicknameSheetHolder.sheet = sheet

                NativeSidebar(themedContext).apply {
                    // 强调色跟界面其余部分走同一份运行期调色板
                    setTheme(theme)

                    setIconBinder { container, iconKey, tint ->
                        container.addView(
                            ComposeView(container.context).apply {
                                // 图标这个 ComposeView 是本层 new 出来的，还没进视图树，
                                // 光靠向上找 owner 会在挂窗口那一拍拿不到 Recomposer，
                                // 所以跟插槽一样显式把宿主那套搬进来
                                hostView.findViewTreeLifecycleOwner()?.let(::setViewTreeLifecycleOwner)
                                hostView.findViewTreeSavedStateRegistryOwner()
                                    ?.let(::setViewTreeSavedStateRegistryOwner)
                                setContent {
                                    Icon(
                                        imageVector = sidebarIcon(iconKey),
                                        contentDescription = null,
                                        tint = Color(tint),
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(1.dp),
                                    )
                                }
                            }
                        )
                    }

                    setSlotBinder { container, slot ->
                        container.addView(
                            ComposeView(container.context).apply {
                                // 整块组件要读 koin 与 CompositionLocal，把宿主那套搬进来
                                hostView.findViewTreeLifecycleOwner()?.let(::setViewTreeLifecycleOwner)
                                hostView.findViewTreeSavedStateRegistryOwner()
                                    ?.let(::setViewTreeSavedStateRegistryOwner)
                                hostView.findViewTreeViewModelStoreOwner()
                                    ?.let(::setViewTreeViewModelStoreOwner)
                                setContent {
                                    SidebarSlot(
                                        slot = slot,
                                        listVm = listVm,
                                        onNavigateSettings = onOpenSettings,
                                    )
                                }
                            }
                        )
                    }

                    setConversationListListener(object : NativeSidebar.ConversationListListener {
                        override fun onConversationClick(conversationId: String) {
                            val id = NativeSidebar.toUuid(conversationId) ?: return
                            navigateToChatPage(navController, Uuid.parse(id.toString()))
                        }

                        override fun onConversationLongClick(rowView: View, row: SidebarRow) {
                            menuRow = row
                            menuAnchor = rowView.windowRect()
                        }

                        override fun onConversationToggle(
                            conversationId: String,
                            checked: Boolean,
                        ) {
                            selectedIds = if (checked) selectedIds + conversationId
                            else selectedIds - conversationId
                        }

                        override fun onHeaderClick(row: SidebarRow) {
                            if (row.isCollapsible) drawerVm.toggleSectionCollapsed(row.key)
                        }

                        override fun onFolderHeaderLongClick(rowView: View, row: SidebarRow) {
                            // 文件夹的编辑菜单暂时不开：它要改名 / 删除 / 绑工作区三件事，
                            // 与已完成的 NativeSelectMenu 结构一致，但回调还没接过来
                        }
                    })

                    setListener(object : NativeSidebar.Listener {
                        override fun onNewChat() = onNewChat()
                        override fun onOpenSettings(anchor: View) {
                            // 走独立窗口：容器变换跨不过 Activity 边界，只有两个真实窗口
                            // 才能让「这颗按钮长成设置页」成立。
                            // 拿不到宿主 Activity 时退回普通启动 —— 少一段动画，
                            // 总比为了动画把设置打不开好
                            val host = appContext.getActivity()
                            val intent = SettingsActivity.intent(appContext)
                            if (host == null) {
                                appContext.startActivity(intent)
                            } else {
                                // 名字先写在这颗按钮上：两个窗口里的 View 靠同一个
                                // transitionName 配对，只靠 makeSceneTransitionAnimation
                                // 的入参不保证对方窗口能认出来
                                anchor.transitionName = SettingsActivity.SHARED_ELEMENT_NAME
                                appContext.startActivity(
                                    intent,
                                    ActivityOptionsCompat.makeSceneTransitionAnimation(
                                        host,
                                        anchor,
                                        SettingsActivity.SHARED_ELEMENT_NAME,
                                    ).toBundle(),
                                )
                            }
                        }
                        override fun onOpenAssistant() = navController.navigate(Screen.Assistant)
                        override fun onOpenImageGen() = navController.navigate(Screen.ImageGen)
                        override fun onOpenFavorite() = navController.navigate(Screen.Favorite)
                        override fun onOpenStats() = navController.navigate(Screen.Stats)
                        override fun onOpenHistory() = navController.navigate(Screen.History)
                        override fun onOpenMessageSearch() =
                            navController.navigate(Screen.MessageSearch)

                        override fun onOpenMediaCreation() =
                            navController.navigate(Screen.MediaCreationSessions)

                        override fun onOpenTranslator() = navController.navigate(Screen.Translator)

                        override fun onEditNickname() {
                            nicknameSheetHolder.sheet?.show(
                                settings.displaySetting.userNickname
                                    .ifBlank { appContext.getString(R.string.user_default_name) }
                            )
                        }
                        override fun onSelectFolder(folderId: String?) {
                            requestedFolderId = folderId?.let { Uuid.parse(it) }
                        }
                        override fun onCreateFolder() = Unit
                        override fun onFolderLongClick(folderId: String, anchor: View) {
                            // 「聊天」那个 Tab 不带 folderId，不会走到这里
                            folderMenuTarget = history.folders.firstOrNull {
                                it.id.toString() == folderId
                            }
                            folderMenuAnchor = anchor.windowRect()
                        }
                        override fun onRenameFolder(folderId: String) = Unit
                        override fun onDeleteFolder(folderId: String) = Unit
                        override fun onSortClick(anchorView: View) = Unit
                        override fun onAssistantPickerClick(anchorView: View) = Unit

                        override fun onExitSelection() {
                            selectionMode = false
                            selectedIds = emptySet()
                        }

                        override fun onDeleteSelected(conversationIds: List<String>) {
                            if (conversationIds.isEmpty()) return
                            scope.launch {
                                conversationIds.forEach { id ->
                                    val conversation = historyState.value.findConversation(id)
                                    if (conversation != null) {
                                        listVm.deleteConversation(conversation).join()
                                    }
                                }
                                selectionMode = false
                                selectedIds = emptySet()
                                if (conversationIds.any { it == currentConversationId?.toString() }) {
                                    navigateToChatPage(navController)
                                }
                            }
                        }

                        override fun onAssistantSettingClick() {
                            navController.navigate(
                                Screen.AssistantDetail(id = settings.assistantId.toString())
                            )
                        }
                    })
                }
            },
            update = { sidebar ->
                // 换配色时 factory 不会重跑，这里每次都推一遍
                sidebar.setTheme(theme)
                // 弹层只在打开时读配色，但主题变了它得跟上（比如用户切了调色板）
                nicknameSheetHolder.sheet?.setTheme(theme)
                sidebar.setAnimationsEnabled(animationsEnabled)
                sidebar.setTransformDuration(duration)
                sidebar.setSelectionMode(selectionMode)
                sidebar.updateSelectionCount(selectedIds.size)
                sidebar.setCurrentConversationId(currentConversationId?.toString())
                sidebar.setUser(
                    settings.displaySetting.userNickname
                        .ifBlank { appContext.getString(R.string.user_default_name) },
                    "",
                )
                sidebar.setHistory(
                    history.folders.map { it.id.toString() },
                    history.folders.map { it.name },
                    selectedFolderId?.toString(),
                    rowsByKey,
                )
            },
        )
    }

    // 会话操作菜单
    val target = menuRow
    if (target != null) {
        val conversation = history.findConversation(target.conversationId)

        if (conversation == null) {
            menuRow = null
        } else {
            val labels = SidebarMenuLabels(
                selectMultiple = appContext.getString(R.string.chat_page_select_multiple),
                pin = appContext.getString(
                    if (conversation.isPinned) R.string.unpin_chat else R.string.pin_chat
                ),
                rename = appContext.getString(R.string.chat_page_rename),
                regenerate = appContext.getString(R.string.chat_page_regenerate_title),
                delete = appContext.getString(R.string.chat_page_delete),
            )
            rememberNativeSelectMenu(
                expanded = true,
                onDismiss = { menuRow = null },
                anchorBounds = menuAnchor,
                icons = listOf(
                    HugeIcons.CheckmarkCircle02,
                    HugeIcons.Pin,
                    HugeIcons.PencilEdit01,
                    HugeIcons.Refresh01,
                    HugeIcons.TransactionHistory,
                ),
            ) {
                // 进多选：把这一条勾上，整张列表换成 toggle 行
                addItem(labels.selectMultiple, null, false) {
                    selectionMode = true
                    selectedIds = setOf(target.conversationId)
                }
                addItem(labels.pin, null, false) { listVm.updatePinnedStatus(conversation) }
                addItem(labels.rename, null, false) { renameTarget = conversation }
                addItem(labels.regenerate, null, false) { listVm.generateTitle(conversation, true) }
                addDivider()
                addItem(labels.delete, null, false, true, true) {
                    scope.launch {
                        listVm.deleteConversation(conversation).join()
                        if (conversation.id == currentConversationId) {
                            navigateToChatPage(navController)
                        }
                    }
                }
            }
        }
    }

    // 重命名对话框：沿用 Compose 那份，不必在 View 里重写一遍
    renameTarget?.let { conversation ->
        RenameConversationDialog(
            initialTitle = conversation.title,
            onDismissRequest = { renameTarget = null },
            onConfirm = { title ->
                listVm.updateTitle(conversation.id, title)
                renameTarget = null
            },
        )
    }

    // 长按文件夹 Tab 的编辑菜单：改名 / 绑工作区 / 删除
    folderMenuTarget?.let { folder ->
        val labels = FolderMenuLabels(
            rename = appContext.getString(R.string.chat_page_rename),
            bindWorkspace = appContext.getString(R.string.chat_page_folder_bind_workspace),
            delete = appContext.getString(R.string.chat_page_delete),
        )
        rememberNativeSelectMenu(
            expanded = true,
            onDismiss = { folderMenuTarget = null },
            anchorBounds = folderMenuAnchor,
            icons = listOf(HugeIcons.PencilEdit01, HugeIcons.Codesandbox, HugeIcons.Delete01),
        ) {
            addItem(labels.rename, null, false) { folderRenameTarget = folder }
            addItem(labels.bindWorkspace, null, false) { folderBindTarget = folder }
            addDivider()
            addItem(labels.delete, null, false, true, true) { folderDeleteTarget = folder }
        }
    }

    // 文件夹改名：复用会话改名那套对话框，只换标题与占位文案
    folderRenameTarget?.let { folder ->
        RenameConversationDialog(
            initialTitle = folder.name,
            onDismissRequest = { folderRenameTarget = null },
            onConfirm = { name ->
                drawerVm.renameFolder(folder.id, name)
                folderRenameTarget = null
            },
            heading = appContext.getString(R.string.chat_page_rename_folder),
            placeholder = appContext.getString(R.string.chat_page_folder_name_hint),
        )
    }

    // 删除文件夹：确认之后交给 VM。里面有正在生成的会话时 VM 会拒绝，这里给个提示
    folderDeleteTarget?.let { folder ->
        val toaster = LocalToaster.current
        AnimatedAlertDialog(
            onDismissRequest = { folderDeleteTarget = null },
            title = { Text(stringResource(R.string.chat_page_delete_folder)) },
            text = {
                Text(
                    stringResource(R.string.chat_page_delete_folder_confirm, folder.name)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (!drawerVm.deleteFolder(folder.id)) {
                        toaster.show(
                            message = appContext.getString(
                                R.string.chat_page_delete_folder_generating
                            ),
                            type = ToastType.Error,
                        )
                    }
                    folderDeleteTarget = null
                }) {
                    Text(stringResource(R.string.chat_page_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { folderDeleteTarget = null }) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
            },
        )
    }

    // 绑定工作区：多选，勾完一次性写回。走 VM 的串行化写，连点不会丢勾选。
    folderBindTarget?.let { folder ->
        val current = folder.allWorkspaceIds
        val selected = remember(folder.id, current) { mutableStateOf(current) }
        AnimatedAlertDialog(
            onDismissRequest = { folderBindTarget = null },
            title = { Text(stringResource(R.string.chat_page_folder_bind_workspace)) },
            text = {
                if (workspaces.isEmpty()) {
                    Text(stringResource(R.string.chat_page_folder_bind_workspace_empty))
                } else {
                    Column {
                        workspaces.forEach { workspace ->
                            val checked = workspace.id in selected.value.map { it.toString() }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val id = workspace.id
                                        selected.value = if (checked) {
                                            selected.value.filterNot { it.toString() == id }.toSet()
                                        } else {
                                            selected.value + Uuid.parse(id)
                                        }
                                    }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = checked, onCheckedChange = null)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = workspace.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = workspaces.isNotEmpty(),
                    onClick = {
                        drawerVm.updateFolderWorkspaces(folder.id, selected.value)
                        folderBindTarget = null
                    },
                ) {
                    Text(stringResource(R.string.chat_page_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { folderBindTarget = null }) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
            },
        )
    }
}

/** 文件夹菜单的文案，一次读齐（content lambda 在 LaunchedEffect 里跑，没有 Composition）。 */
private data class FolderMenuLabels(
    val rename: String,
    val bindWorkspace: String,
    val delete: String,
)

/** 菜单文案一次读齐：content lambda 在 LaunchedEffect 里跑，那里没有 Composition。 */
private data class SidebarMenuLabels(
    val selectMultiple: String,
    val pin: String,
    val rename: String,
    val regenerate: String,
    val delete: String,
)

/**
 * 持有当前这一份昵称弹层。
 *
 * <p>用普通对象而不是 {@code MutableState}：它在 {@code AndroidView} 的 factory 里被赋值，
 * 而 factory 是在组合期间跑的 —— 往 snapshot state 里写会白触发一轮重组，
 * 这里要的只是「从回调里拿到那一份」，不需要观察。
 */
private class NativeNicknameSheetHolder {
    var sheet: NativeNicknameSheet? = null
}

/** 侧栏里那几块「整块交给 Compose」的组件。 */
@Composable
private fun SidebarSlot(
    slot: String,
    listVm: ConversationListVM,
    onNavigateSettings: () -> Unit,
) {
    val settings = LocalSettings.current
    val scope = rememberCoroutineScope()
    val appContext = LocalContext.current

    when (slot) {
        NativeSidebar.SLOT_BACKUP_CARD -> BackupReminderCard(
            settings = settings,
            onClick = onNavigateSettings,
        )

        NativeSidebar.SLOT_USER_AVATAR -> UIAvatar(
            name = settings.displaySetting.userNickname
                .ifBlank { appContext.getString(R.string.user_default_name) },
            value = settings.displaySetting.userAvatar,
            avatarSize = 50.dp,
            videoPlayback = true,
            onUpdate = { avatar ->
                scope.launch {
                    listVm.updateSettings {
                        it.copy(
                            displaySetting = it.displaySetting.copy(userAvatar = avatar)
                        )
                    }
                }
            },
        )

        NativeSidebar.SLOT_ASSISTANT_PICKER -> AssistantPicker(
            settings = settings,
            onSelectAssistant = { assistant ->
                scope.launch {
                    listVm.updateSettings { it.copy(assistantId = assistant.id) }.join()
                }
            },
            modifier = Modifier,
            onClickSetting = onNavigateSettings,
        )

        else -> Unit
    }
}
