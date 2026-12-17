package me.rerere.rikkahub.ui.pages.home

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import com.moriafly.salt.ui.sheet.SheetDetent
import java.time.ZonedDateTime
import kotlin.uuid.Uuid
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.BubbleChat
import me.rerere.hugeicons.stroke.ChartColumn
import me.rerere.hugeicons.stroke.ImageToVideo
import me.rerere.hugeicons.stroke.LanguageCircle
import me.rerere.hugeicons.stroke.LookTop
import me.rerere.hugeicons.stroke.MessageAdd01
import me.rerere.hugeicons.stroke.Search01
import me.rerere.hugeicons.stroke.UserCircle
import me.rerere.hugeicons.stroke.UserSettings01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.components.fab.AppFabSide
import me.rerere.rikkahub.ui.components.fab.AppFabWheelItem
import me.rerere.rikkahub.ui.components.fab.ProvideAppFab
import me.rerere.rikkahub.ui.components.fab.LocalAppFab
import me.rerere.rikkahub.ui.components.ai.LocalNewChatReveal
import me.rerere.rikkahub.ui.components.fab.SpectrumColors
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.pages.chat.ChatFolderPickerContent
import me.rerere.rikkahub.ui.pages.chat.ChatFolderPickerState
import me.rerere.rikkahub.ui.pages.chat.ConversationDialogs
import me.rerere.rikkahub.ui.pages.chat.ConversationRequest
import me.rerere.rikkahub.ui.pages.chat.ConversationSelection
import me.rerere.rikkahub.ui.pages.chat.ConversationSelectionBar
import me.rerere.rikkahub.ui.pages.chat.FolderSettingsDialogs
import me.rerere.rikkahub.ui.pages.chat.FolderSettingsState
import me.rerere.rikkahub.ui.pages.stats.StatsPage
import me.rerere.rikkahub.utils.navigateToChatPage
import me.rerere.rikkahub.utils.plus
import me.rerere.ui.components.SaltModalSheet
import org.koin.androidx.compose.koinViewModel

// 四个页面从左到右的顺序，就是 FAB 左右那四个按钮的顺序
private enum class HomeTab(@StringRes val labelRes: Int, val icon: ImageVector) {
    Stats(R.string.stats_page_title, HugeIcons.ChartColumn),
    Conversations(R.string.home_page_tab_conversations, HugeIcons.BubbleChat),
    Assistants(R.string.home_page_tab_assistants, HugeIcons.LookTop),
    Profile(R.string.home_page_tab_mine, HugeIcons.UserCircle),
}

@Composable
fun HomePage(vm: HomeVM = koinViewModel()) {
    val navController = LocalNavController.current
    val settings = LocalSettings.current
    val pager = rememberPagerState(initialPage = HomeTab.Conversations.ordinal) { HomeTab.entries.size }
    val tab = HomeTab.entries[pager.currentPage]
    val scope = rememberCoroutineScope()
    var showAssistantPicker by rememberSaveable { mutableStateOf(false) }
    val generatingIds by vm.generatingIds.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val hasOlder by vm.hasOlder.collectAsStateWithLifecycle()
    var showDates by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(vm) {
        val job = scope.launch {
            while (true) {
                vm.refreshDay()
                val now = ZonedDateTime.now()
                val tomorrow = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
                delay(tomorrow.toInstant().toEpochMilli() - now.toInstant().toEpochMilli())
            }
        }
        onPauseOrDispose { job.cancel() }
    }
    val picker = remember { ChatFolderPickerState() }
    val selection = remember { ConversationSelection() }
    val selecting = selection.active
    val folderSettings = remember { FolderSettingsState() }
    val folderOwner = selection.pending?.takeIf { it.action == ConversationRequest.Folder }?.batch?.folderOwner
    val moveFolders = if (folderOwner != null) {
        remember(folderOwner) { vm.foldersOfAssistant(folderOwner) }
            .collectAsStateWithLifecycle(initialValue = emptyList()).value
    } else emptyList()
    if (folderOwner != null) FolderSettingsDialogs(folderSettings)
    ConversationDialogs(
        selection = selection,
        folders = moveFolders,
        folderSettings = folderSettings,
        onRename = vm::renameConversation,
        onDelete = vm::deleteConversations,
        onMoveAssistant = vm::moveConversationToAssistant,
        onMoveFolder = vm::moveConversationToFolder,
    )
    // 宽屏并排时高亮右侧正在显示的会话
    val twoPane = isHomeTwoPane()
    val selectedId = if (twoPane) navController.currentChat?.id else null

    // 每个 tab 各自记住滚动位置
    val conversationListState = rememberLazyListState()
    val assistantGridState = rememberLazyGridState()

    fun applyFilter(next: HomeFilter) {
        if (next == filter) return
        conversationListState.requestScrollToItem(0)
        vm.setFilter(next)
    }

    fun showTab(target: HomeTab) {
        scope.launch { pager.animateScrollToPage(target.ordinal) }
    }

    val fabReveal = LocalNewChatReveal.current
    val appFab = LocalAppFab.current
    // 从 FAB 轮盘打开的页面从 FAB 的矩形展开，不用硬切
    fun openFromFab(screen: Screen) {
        fabReveal.start(screen, appFab.wheelPick ?: appFab.fabBounds)
        navController.navigate(screen)
    }

    fun newConversation() {
        val only = settings.assistants.singleOrNull()
        if (only != null) {
            navigateToChatPage(navController, assistantId = only.id)
        } else {
            showAssistantPicker = true
        }
    }

    LaunchedEffect(appFab.homeTabRequest) {
        val index = appFab.homeTabRequest ?: return@LaunchedEffect
        appFab.clearHomeTabRequest()
        showTab(HomeTab.entries[index.coerceIn(0, HomeTab.entries.lastIndex)])
    }
    LaunchedEffect(appFab.newChatRequest) {
        if (!appFab.newChatRequest) return@LaunchedEffect
        appFab.clearNewChatRequest()
        newConversation()
    }

    val highlight = homeTabPosition(pager.currentPage, pager.currentPageOffsetFraction)
    ProvideAppFab(
        icon = HugeIcons.MessageAdd01,
        label = stringResource(R.string.history_page_new_conversation),
        onClick = { newConversation() },
        sides = listOf(
            AppFabSide(HugeIcons.ChartColumn, stringResource(R.string.stats_page_title), SpectrumColors[0]) {
                showTab(HomeTab.Stats)
            },
            AppFabSide(HugeIcons.BubbleChat, stringResource(R.string.home_page_tab_conversations), SpectrumColors[1]) {
                showTab(HomeTab.Conversations)
            },
            AppFabSide(HugeIcons.LookTop, stringResource(R.string.home_page_tab_assistants), SpectrumColors[5]) {
                showTab(HomeTab.Assistants)
            },
            AppFabSide(HugeIcons.UserCircle, stringResource(R.string.home_page_tab_mine), SpectrumColors[6]) {
                showTab(HomeTab.Profile)
            },
        ),
        highlight = highlight,
        wheel = listOf(
            AppFabWheelItem(HugeIcons.ChartColumn, stringResource(R.string.stats_page_title), SpectrumColors[0]) {
                showTab(HomeTab.Stats)
            },
            AppFabWheelItem(HugeIcons.BubbleChat, stringResource(R.string.home_page_tab_conversations), SpectrumColors[1]) {
                showTab(HomeTab.Conversations)
            },
            AppFabWheelItem(HugeIcons.LanguageCircle, stringResource(R.string.floating_bar_item_translator), SpectrumColors[2]) {
                openFromFab(Screen.Translator)
            },
            AppFabWheelItem(HugeIcons.ImageToVideo, stringResource(R.string.floating_bar_item_media_creation), SpectrumColors[3]) {
                openFromFab(Screen.MediaCreationSessions)
            },
            AppFabWheelItem(HugeIcons.Search01, stringResource(R.string.floating_bar_item_search), SpectrumColors[4]) {
                openFromFab(Screen.MessageSearch)
            },
            AppFabWheelItem(HugeIcons.LookTop, stringResource(R.string.home_page_tab_assistants), SpectrumColors[5]) {
                showTab(HomeTab.Assistants)
            },
            AppFabWheelItem(HugeIcons.UserCircle, stringResource(R.string.home_page_tab_mine), SpectrumColors[6]) {
                showTab(HomeTab.Profile)
            },
        ),
    )

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            Column(modifier = Modifier.statusBarsPadding()) {
                if (selecting) {
                    ConversationSelectionBar(selection, generatingIds, vm::togglePinned, vm::toggleArchive)
                } else if (tab == HomeTab.Conversations || tab == HomeTab.Assistants) {
                    SectionHeader(
                        title = stringResource(tab.labelRes),
                        actions = {
                            if (tab == HomeTab.Conversations) {
                                HomeSortButton(filter, vm::setFilter)
                                FilterChip(
                                    selected = filter.unreadOnly,
                                    onClick = { applyFilter(filter.copy(unreadOnly = !filter.unreadOnly)) },
                                    label = { Text(stringResource(R.string.home_page_unread)) },
                                )
                                Spacer(Modifier.width(8.dp))
                                FilterChip(
                                    selected = filter.assistantId != null || filter.dates != null,
                                    onClick = picker::open,
                                    label = { Text(stringResource(R.string.home_page_filter)) },
                                )
                            }
                            // 新建、复制和删除保留在助手管理页
                            if (tab == HomeTab.Assistants) {
                                IconButton(onClick = { navController.navigate(Screen.Assistant) }) {
                                    Icon(HugeIcons.UserSettings01, stringResource(R.string.assistant_page_title))
                                }
                            }
                        },
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize()) {
            val contentPadding = innerPadding + PaddingValues(bottom = 96.dp)
            HorizontalPager(
                state = pager,
                userScrollEnabled = !selecting,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = 1,
            ) { page ->
                when (HomeTab.entries[page]) {
                    HomeTab.Stats -> StatsPage(embedded = true)

                    HomeTab.Conversations -> ConversationsTab(
                        conversations = vm.conversations.collectAsLazyPagingItems(),
                        filtered = filter.filtered,
                        onLoadMore = if (filter.recentOnly && hasOlder) {
                            { vm.setFilter(filter.copy(history = true)) }
                        } else null,
                        generatingIds = generatingIds,
                        selectedId = selectedId,
                        settings = settings,
                        listState = conversationListState,
                        contentPadding = contentPadding,
                        onClick = { row -> navController.navigateToChat(Screen.Chat(row.id.toString())) },
                        onTogglePinned = vm::togglePinned,
                        onToggleArchive = vm::toggleArchive,
                        onRegenerateTitle = vm::regenerateTitle,
                        selection = selection,
                    )

                    HomeTab.Assistants -> AssistantsTab(
                        settings = settings,
                        gridState = assistantGridState,
                        contentPadding = contentPadding,
                        onStartChat = { assistant ->
                            navController.navigateToChat(Screen.Chat(Uuid.random().toString(), assistantId = assistant.id.toString()))
                        },
                        onEdit = { assistant ->
                            navController.navigate(Screen.AssistantDetail(assistant.id.toString()))
                        },
                        onMove = vm::moveAssistant,
                    )

                    HomeTab.Profile -> ProfilePage(embedded = true)
                }
            }

            // 搜索栏下面那截内容往上滚时淡出去
            if (tab == HomeTab.Conversations || tab == HomeTab.Assistants) {
                val surface = MaterialTheme.colorScheme.surface
                val clear = surface.copy(alpha = 0f)
                Spacer(
                    Modifier.fillMaxWidth().height(innerPadding.calculateTopPadding() + 12.dp)
                        .background(Brush.verticalGradient(0f to surface, 0.75f to surface, 1f to clear)),
                )
            }
        }
    }

    SaltModalSheet(
        visible = picker.visible,
        onDismissRequest = picker::dismiss,
        title = stringResource(R.string.home_page_filter),
        detents = listOf(SheetDetent.Height(480.dp), SheetDetent.Large),
        actions = {
            TextButton(onClick = { showDates = true }) { Text(stringResource(R.string.home_page_range)) }
            TextButton(onClick = {
                picker.commit {
                    applyFilter(HomeFilter(unreadOnly = filter.unreadOnly, byFolder = filter.byFolder, ascending = filter.ascending))
                }
            }) { Text(stringResource(R.string.clear)) }
        },
    ) {
        ChatFolderPickerContent(
            state = picker,
            assistants = settings.assistants,
            currentAssistantId = filter.assistantId ?: settings.assistantId,
            selectedAssistantId = filter.assistantId,
            currentFolderId = filter.folderId,
            allFolders = filter.folderId == null && !filter.unfiledOnly,
            foldersOfAssistant = vm::foldersOfAssistant,
            onSelectAssistant = { id ->
                applyFilter(filter.copy(assistantId = id, folderId = null, unfiledOnly = false))
            },
            onSelectFolder = { id, folder ->
                applyFilter(filter.copy(assistantId = id, folderId = folder, unfiledOnly = folder == null))
            },
        )
    }

    if (showDates) {
        HomeDateDialog(filter.dates, onDismiss = { showDates = false }) { dates ->
            showDates = false
            picker.dismiss()
            applyFilter(filter.copy(dates = dates, history = false))
        }
    }
    if (showAssistantPicker) {
        NewChatAssistantSheet(
            settings = settings,
            onSelect = { assistant ->
                showAssistantPicker = false
                navigateToChatPage(navController, assistantId = assistant.id)
            },
            onDismiss = { showAssistantPicker = false },
        )
    }
}

@Composable
private fun SectionHeader(
    title: String,
    actions: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLargeEmphasized,
            modifier = Modifier.weight(1f),
        )
        actions()
    }
}

// 跨过中点时页码和偏移量同时变化，合起来才是连续的位置。
internal fun homeTabPosition(page: Int, offset: Float): Float =
    (page + offset).coerceIn(0f, HomeTab.entries.lastIndex.toFloat())
