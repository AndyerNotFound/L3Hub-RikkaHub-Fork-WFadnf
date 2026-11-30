package me.rerere.rikkahub.ui.pages.chat

import android.graphics.Rect
import android.view.View
import androidx.activity.ComponentActivity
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
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.savedstate.compose.LocalSavedStateRegistryOwner
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Archive02
import me.rerere.hugeicons.stroke.CheckmarkCircle02
import me.rerere.hugeicons.stroke.Codesandbox
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.PencilEdit01
import me.rerere.hugeicons.stroke.Pin
import me.rerere.hugeicons.stroke.Refresh01
import me.rerere.hugeicons.stroke.TransactionHistory
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.datastore.ConversationSortOrder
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
import me.rerere.rikkahub.ui.views.chat.NativeComposeHost
import me.rerere.rikkahub.ui.views.chat.NativeNicknameSheet
import me.rerere.rikkahub.ui.views.chat.NativeHome
import me.rerere.rikkahub.ui.views.chat.HomeRow
import me.rerere.rikkahub.ui.views.chat.HomeRowComposer
import me.rerere.rikkahub.ui.views.chat.rememberNativeChatContext
import me.rerere.rikkahub.ui.views.chat.nativeChatTheme
import me.rerere.rikkahub.ui.activity.ChatActivity
import me.rerere.rikkahub.ui.activity.DestinationActivity
import me.rerere.rikkahub.ui.activity.SettingsActivity
import me.rerere.ui.components.AnimatedAlertDialog
import me.rerere.ui.toast.ToastType
import org.koin.androidx.compose.koinViewModel
import kotlin.uuid.Uuid

/**
 * 侧边栏的 Compose 入口。
 *
 * 布局本体是纯 View（[NativeHome]）：外壳、快捷入口、文件夹条、底部按钮、会话列表
 * 全在 View 体系里。这个文件只做三件事：
 *
 * 1. **数据摊平** —— 把 VM 的 [HomeHistory] 变成 Tab 和 [HomeRow] 推给 Java；
 * 2. **图标** —— HugeIcons 的 pathData 是编译后的 `ImageVector.Builder` 字节码，
 *    Java 侧取不到，所以图标一律用 `ComposeView` 渲染；
 * 3. **整块 Compose 组件** —— 备份卡、头像、问候语、助手选择器要读 koin 与
 *    CompositionLocal，整块嵌进去比在 Java 里重建依赖链省事。
 */
@Composable
internal fun NativeHomeHost(
    listVm: ConversationListVM,
    currentConversationId: Uuid?,
    onOpenSettings: () -> Unit,
    /**
     * 开新会话。
     *
     * <p>两个宿主给的实现不一样，因为「新会话」在两种形态里的落点本来就不同：
     * 竖屏首页是独立窗口 + 容器变换（会话从那一行长出来，返回收回那一行）；
     * 横屏左栏常驻、会话在右列，新会话是原地换掉右列那一条
     * （没有「返回上一页会话」这回事，也就不需要窗口）。
     *
     * <p>但同一个宿主里，它与「点一行会话」必须走同一条路 —— 同一页只有一种返回语义。
     *
     * @param anchor 触发的那一行。竖屏拿它当容器变换的起点；横屏不用。
     */
    onNewChat: (View) -> Unit,
    modifier: Modifier = Modifier,
) {
    val navController = LocalNavController.current
    val settings = LocalSettings.current
    val appContext = LocalContext.current
    val themedContext = rememberNativeChatContext()
    // 运行期调色板：侧边栏是 Java View，颜色不走 Compose，得显式喂进去
    val theme = nativeChatTheme()
    // HomeVM 要 SavedStateHandle（记滚动位置），
    // 而 SavedStateHandle 只有能提供 SavedStateRegistry 的 owner 才给得出来。
    // 用默认 owner 会抛 InstanceCreationException: Could not create instance for HomeVM。
    // 这里钉到 Activity：它一定是 ComponentActivity，注册表齐全。
    val activity = appContext as ComponentActivity
    val homeVm: HomeVM = koinViewModel(viewModelStoreOwner = activity)
    val scope = rememberCoroutineScope()
    // 侧栏里那几段 Compose 挂在 Java 造的视图里，不在 AndroidView 的组合树下。
    // 不把宿主这一段组合交出去，它们会各自起一段孤立组合 —— 应用下发的 provider 一个都不继承，
    // 头像进组合读 LocalToaster 就抛 "Not provided"。挂载与清理都在 NativeComposeHost。
    val parentComposition = rememberCompositionContext()
    val hostLifecycleOwner = LocalLifecycleOwner.current
    val hostSavedStateOwner = LocalSavedStateRegistryOwner.current
    val hostViewModelStoreOwner = LocalViewModelStoreOwner.current
    val composeEnv = remember(
        parentComposition, hostLifecycleOwner, hostSavedStateOwner, hostViewModelStoreOwner,
    ) {
        NativeComposeHost.Env(
            parentComposition,
            hostLifecycleOwner,
            hostSavedStateOwner,
            hostViewModelStoreOwner,
        )
    }

    val historyState = homeVm.homeHistory.collectAsStateWithLifecycle()
    val history = historyState.value
    val collapsedSections by homeVm.collapsedSections.collectAsStateWithLifecycle()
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
    var menuRow by remember { mutableStateOf<HomeRow?>(null) }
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
    // 当前那一份侧栏本体。排序菜单换完之后要让它滚回顶部 ——
    // 旧下标在新排序下指向别的会话，停在原处看着像是列表跳了。
    // 用普通对象而不是 MutableState：只在回调里读，不需要观察。
    val homeHolder = remember(themedContext) { NativeHomeHolder() }

    // 长按文件夹 Tab 打开的编辑菜单。target 是那个文件夹，anchor 是 Tab 的窗口矩形。
    var folderMenuTarget by remember { mutableStateOf<Folder?>(null) }
    var folderMenuAnchor by remember { mutableStateOf<Rect?>(null) }
    // 排序方式菜单。anchor 是排序那颗按钮的窗口矩形，菜单从它长出来。
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var sortMenuAnchor by remember { mutableStateOf<Rect?>(null) }
    // 改名 / 删除 / 绑工作区各自的对话框状态
    var folderRenameTarget by remember { mutableStateOf<Folder?>(null) }
    var folderDeleteTarget by remember { mutableStateOf<Folder?>(null) }
    var folderBindTarget by remember { mutableStateOf<Folder?>(null) }
    // 工作区列表只在要绑的时候才订阅
    val workspaces by homeVm.workspaces.collectAsStateWithLifecycle()

    val rowsByKey = remember(
        history.allChats,
        history.sections,
        history.folders,
        collapsedSections,
        conversationJobs,
        selectedIds,
    ) {
        // 每一份都算出来一起推。切 Tab 于是变成纯本地动作：指示条与内容在同一个帧里换，
        // 不必等 Compose 绕一圈回来 —— 手快连点也不会再串到别的 Tab。
        val runningIds = conversationJobs.keys.map { it.toString() }.toSet()
        val defaultLabel = appContext.getString(R.string.chat_page_folder_default)
        val pinnedLabel = appContext.getString(R.string.pinned_chats)
        val folderSections = buildHomeSections(
            sections = history.sections,
            collapsedSections = collapsedSections,
            runningIds = runningIds,
            checkedIds = selectedIds,
            defaultLabel = defaultLabel,
            pinnedLabel = pinnedLabel,
        )
        // 「聊天」Tab 与文件夹 Tab 同构：同一套摊平规则、同一套缩进，
        // 区别只剩「没有文件夹那一层」。这一份在 Kotlin 侧已经按当前排序摊好，
        // 这里只是把它变成行并按文件夹 Tab 的层级 rebase
        val allChatsRows = history.allChats?.let { section ->
            HomeRowComposer.allChats(
                buildHomeSections(
                    sections = listOf(section),
                    collapsedSections = collapsedSections,
                    runningIds = runningIds,
                    checkedIds = selectedIds,
                    defaultLabel = defaultLabel,
                    pinnedLabel = pinnedLabel,
                )
            )
        }.orEmpty()
        buildMap<String, List<HomeRow>> {
            put(HomeRowComposer.ALL_CHATS_KEY, allChatsRows)
            for (folder in history.folders) {
                put(
                    folder.id.toString(),
                    HomeRowComposer.folderTab(folderSections, folder.id.toString()),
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
                        NativeComposeHost.mount(container, composeEnv) { view ->
                            view.setContent {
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

                NativeHome(themedContext).apply {
                    // 强调色跟界面其余部分走同一份运行期调色板
                    setTheme(theme)
                    // 排序菜单换完之后要滚回顶部
                    homeHolder.view = this

                    setIconBinder { container, iconKey, tint ->
                        NativeComposeHost.mount(container, composeEnv) { view ->
                            view.setContent {
                                Icon(
                                    imageVector = homeIcon(iconKey),
                                    contentDescription = null,
                                    tint = Color(tint),
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(1.dp),
                                )
                            }
                        }
                    }

                    setSlotBinder { container, slot ->
                        NativeComposeHost.mount(container, composeEnv) { view ->
                            view.setContent {
                                HomeSlot(
                                    slot = slot,
                                    listVm = listVm,
                                    onNavigateSettings = onOpenSettings,
                                )
                            }
                        }
                    }

                    setConversationListListener(object : NativeHome.ConversationListListener {
                        override fun onConversationClick(conversationId: String, rowView: View) {
                            val id = NativeHome.toUuid(conversationId) ?: return
                            // 开独立窗口，起点是这一行 —— 容器变换跨不过 Activity 边界，
                            // 只有两个真实窗口才能让「这一行长成会话页、返回时收回这一行」成立。
                            // 代价：返回是关窗口而不是弹栈，首页与聊天页不在同一条栈上
                            ChatActivity.launch(
                                appContext,
                                Screen.Chat(id = id.toString()),
                                rowView,
                            )
                        }

                        override fun onConversationLongClick(rowView: View, row: HomeRow) {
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

                        override fun onHeaderClick(row: HomeRow) {
                            if (row.isCollapsible) homeVm.toggleSectionCollapsed(row.key)
                        }

                        override fun onFolderHeaderLongClick(rowView: View, row: HomeRow) {
                            // 文件夹的编辑菜单暂时不开：它要改名 / 删除 / 绑工作区三件事，
                            // 与已完成的 NativeSelectMenu 结构一致，但回调还没接过来
                        }
                    })

                    setListener(object : NativeHome.Listener {
                        // 新会话与点一行会话走同一条栈：首页之上压一页，返回落回首页。
                        // 同一页只有一种返回语义 —— 不因为它是「新建的」就另开窗口
                        override fun onNewChat(anchor: View) = onNewChat(anchor)

                        override fun onOpenSettings(anchor: View) =
                            SettingsActivity.launch(appContext, anchor)
                        // 下面这八个都开独立窗口：容器变换跨不过 Activity 边界，
                        // 只有两个真实窗口才能让「这一行长成那一页」成立。
                        // anchor 是那一行在窗口里的 View，系统拿它当变换的起点
                        override fun onOpenAssistant(anchor: View) =
                            DestinationActivity.launch(appContext, Screen.Assistant, anchor)

                        override fun onOpenImageGen(anchor: View) =
                            DestinationActivity.launch(appContext, Screen.ImageGen, anchor)

                        override fun onOpenFavorite(anchor: View) =
                            DestinationActivity.launch(appContext, Screen.Favorite, anchor)

                        override fun onOpenStats(anchor: View) =
                            DestinationActivity.launch(appContext, Screen.Stats, anchor)

                        override fun onOpenHistory(anchor: View) =
                            DestinationActivity.launch(appContext, Screen.History, anchor)

                        override fun onOpenMessageSearch(anchor: View) =
                            DestinationActivity.launch(appContext, Screen.MessageSearch, anchor)

                        override fun onOpenMediaCreation(anchor: View) =
                            DestinationActivity.launch(appContext, Screen.MediaCreationSessions, anchor)

                        override fun onOpenTranslator(anchor: View) =
                            DestinationActivity.launch(appContext, Screen.Translator, anchor)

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
                            // 「聊天」那个 Tab 不带 folderId，不会走到这里。
                            //
                            // 从 historyState 现取，不能用 factory 里捕获的 history：
                            // 这个 listener 是在 AndroidView.factory 里建的，只跑过一次，
                            // 捕获的是那一刻的快照 —— 首次组合时 history 还是空的，
                            // 于是每次长按都在空列表里找不到 folder，menuTarget 一直是 null，
                            // 菜单就永远不弹出。
                            folderMenuTarget = historyState.value.folders.firstOrNull {
                                it.id.toString() == folderId
                            }
                            folderMenuAnchor = anchor.windowRect()
                        }
                        override fun onRenameFolder(folderId: String) = Unit
                        override fun onDeleteFolder(folderId: String) = Unit
                        override fun onSortClick(anchorView: View) {
                            // 菜单从这颗按钮长出来，起点就是它的窗口矩形
                            sortMenuAnchor = anchorView.windowRect()
                            sortMenuExpanded = true
                        }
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
                                    // 删掉的正是当前这条：开一个新会话窗口。
                                    // 往本窗口栈里塞会话页不行 —— 这里是首页，
                                    // 会话该在它自己那一层（容器变换要两个真实窗口）
                                    ChatActivity.launch(
                                        appContext,
                                        Screen.Chat(id = Uuid.random().toString()),
                                    )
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
            update = { home ->
                // 换配色时 factory 不会重跑，这里每次都推一遍
                home.setTheme(theme)
                // 弹层只在打开时读配色，但主题变了它得跟上（比如用户切了调色板）
                nicknameSheetHolder.sheet?.setTheme(theme)
                home.setAnimationsEnabled(animationsEnabled)
                home.setTransformDuration(duration)
                home.setSelectionMode(selectionMode)
                home.updateSelectionCount(selectedIds.size)
                home.setCurrentConversationId(currentConversationId?.toString())
                home.setUser(
                    settings.displaySetting.userNickname
                        .ifBlank { appContext.getString(R.string.user_default_name) },
                )
                home.setHistory(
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
            val labels = HomeMenuLabels(
                selectMultiple = appContext.getString(R.string.chat_page_select_multiple),
                pin = appContext.getString(
                    if (conversation.isPinned) R.string.unpin_chat else R.string.pin_chat
                ),
                archive = appContext.getString(
                    if (conversation.isArchived) R.string.unarchive_chat else R.string.archive_chat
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
                    HugeIcons.Archive02,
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
                addItem(labels.archive, null, false) {
                    listVm.updateArchivedStatus(conversation)
                }
                addItem(labels.rename, null, false) { renameTarget = conversation }
                addItem(labels.regenerate, null, false) { listVm.generateTitle(conversation, true) }
                addDivider()
                addItem(labels.delete, null, false, true, true) {
                    scope.launch {
                        listVm.deleteConversation(conversation).join()
                        if (conversation.id == currentConversationId) {
                            ChatActivity.launch(
                                appContext,
                                Screen.Chat(id = Uuid.random().toString()),
                            )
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

    // 排序方式菜单：从「排序」那颗 Standard 按钮长出来
    if (sortMenuExpanded) {
        val currentSort = settings.displaySetting.conversationSortOrder
        val descending = settings.displaySetting.conversationSortDescending
        val sortLabels = SortMenuLabels(
            updateTime = appContext.getString(R.string.chat_page_sort_by_update_time),
            createTime = appContext.getString(R.string.chat_page_sort_by_create_time),
            title = appContext.getString(R.string.chat_page_sort_by_title),
            descending = appContext.getString(R.string.chat_page_sort_descending),
            ascending = appContext.getString(R.string.chat_page_sort_ascending),
        )
        // 换完排序要滚回顶部：旧下标在新顺序下指向的是另一条会话，
        // 停在原处看着像是列表自己跳了一下。不能当场滚 —— 换排序是
        // 「写设置 → 仓库重查 → 新行推回来」三段异步，当场滚完之后
        // submitList 又会按 item id 把位置迁回去。requestScrollToTop()
        // 记一个待办，等新行填进适配器之后再兑现
        val applySort: (ConversationSortOrder) -> Unit = { order ->
            if (order != currentSort) {
                scope.launch {
                    listVm.updateSettings {
                        it.copy(
                            displaySetting = it.displaySetting.copy(
                                conversationSortOrder = order
                            )
                        )
                    }.join()
                    homeHolder.view?.requestScrollToTop()
                }
            }
        }
        // 方向是同一份设置里的另一半：点一下翻转，不换规则
        val applyDescending: (Boolean) -> Unit = { value ->
            if (value != descending) {
                scope.launch {
                    listVm.updateSettings {
                        it.copy(
                            displaySetting = it.displaySetting.copy(
                                conversationSortDescending = value
                            )
                        )
                    }.join()
                    homeHolder.view?.requestScrollToTop()
                }
            }
        }
        rememberNativeSelectMenu(
            expanded = true,
            onDismiss = { sortMenuExpanded = false },
            anchorBounds = sortMenuAnchor,
        ) {
            // 三档规则，不加分组标题：那颗按钮的 contentDescription 已经说明它是排序。
            // 打勾走 addItem 的 selected，与原版 DropdownMenuItem 的 trailingIcon 一致
            addItem(
                sortLabels.updateTime,
                null,
                currentSort == ConversationSortOrder.UPDATE_TIME,
            ) { applySort(ConversationSortOrder.UPDATE_TIME) }
            addItem(
                sortLabels.createTime,
                null,
                currentSort == ConversationSortOrder.CREATE_TIME,
            ) { applySort(ConversationSortOrder.CREATE_TIME) }
            addItem(
                sortLabels.title,
                null,
                currentSort == ConversationSortOrder.TITLE,
            ) { applySort(ConversationSortOrder.TITLE) }
            addDivider()
            // 方向单独一项：文案就是当前方向，勾着表示正在生效 ——
            // 与上面三档同一套读法，一眼扫下来勾在哪就是哪种排序
            addItem(
                if (descending) sortLabels.descending else sortLabels.ascending,
                null,
                true,
            ) { applyDescending(!descending) }
        }
    }

    // 文件夹改名：复用会话改名那套对话框，只换标题与占位文案
    folderRenameTarget?.let { folder ->
        RenameConversationDialog(
            initialTitle = folder.name,
            onDismissRequest = { folderRenameTarget = null },
            onConfirm = { name ->
                homeVm.renameFolder(folder.id, name)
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
                    if (!homeVm.deleteFolder(folder.id)) {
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
                        homeVm.updateFolderWorkspaces(folder.id, selected.value)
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

/** 排序菜单的文案，一次读齐（content lambda 在 LaunchedEffect 里跑，没有 Composition）。 */
private data class SortMenuLabels(
    val updateTime: String,
    val createTime: String,
    val title: String,
    /** 倒序。菜单里按当前方向二选一显示。 */
    val descending: String,
    /** 正序。 */
    val ascending: String,
)

/** 菜单文案一次读齐：content lambda 在 LaunchedEffect 里跑，那里没有 Composition。 */
private data class HomeMenuLabels(
    val selectMultiple: String,
    val pin: String,
    val archive: String,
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

/**
 * 持有当前这一份首页本体。
 *
 * 与上面那个同理：只在回调里读它（排序菜单选完之后要滚回顶部），不需要观察。
 * `AndroidView` 的 factory 换一份新的时会覆盖掉旧引用。
 */
private class NativeHomeHolder {
    var view: NativeHome? = null
}

/** 首页里那几块「整块交给 Compose」的组件。 */
@Composable
private fun HomeSlot(
    slot: String,
    listVm: ConversationListVM,
    onNavigateSettings: () -> Unit,
) {
    val settings = LocalSettings.current
    val scope = rememberCoroutineScope()
    val appContext = LocalContext.current

    when (slot) {
        NativeHome.SLOT_BACKUP_CARD -> BackupReminderCard(
            settings = settings,
            onClick = onNavigateSettings,
        )

        NativeHome.SLOT_USER_AVATAR -> UIAvatar(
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

        NativeHome.SLOT_ASSISTANT_PICKER -> AssistantPicker(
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
