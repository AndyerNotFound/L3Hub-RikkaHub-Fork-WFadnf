package me.rerere.rikkahub.ui.pages.home

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import me.rerere.rikkahub.ui.components.dock.DockScaffold as Scaffold
import me.rerere.rikkahub.ui.components.dock.HomeDockClearance
import me.rerere.rikkahub.ui.components.dock.HomeDockSpec
import me.rerere.rikkahub.ui.components.dock.FloatingBarContent
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.moriafly.salt.ui.sheet.SheetDetent
import java.time.ZonedDateTime
import kotlin.math.absoluteValue
import kotlin.uuid.Uuid
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Brain02
import me.rerere.hugeicons.stroke.BubbleChat
import me.rerere.hugeicons.stroke.ChartColumn
import me.rerere.hugeicons.stroke.ImageToVideo
import me.rerere.hugeicons.stroke.LanguageCircle
import me.rerere.hugeicons.stroke.MessageAdd01
import me.rerere.hugeicons.stroke.Search01
import me.rerere.hugeicons.stroke.UserCircle
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.ui.activity.LocalFabLauncher
import me.rerere.hugeicons.stroke.Download04
import me.rerere.hugeicons.stroke.File02
import me.rerere.hugeicons.stroke.Filter
import me.rerere.hugeicons.stroke.Image02
import me.rerere.rikkahub.ui.components.dock.DockSideAction
import me.rerere.rikkahub.ui.components.dock.DockAction
import me.rerere.rikkahub.ui.components.dock.ProvideDock
import me.rerere.rikkahub.ui.components.dock.SpectrumColors
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.context.HomeRequest
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.pages.chat.ChatFolderPickerContent
import me.rerere.rikkahub.ui.pages.chat.ChatFolderPickerState
import me.rerere.rikkahub.ui.pages.chat.ConversationDialogs
import me.rerere.rikkahub.ui.pages.chat.ConversationSelection
import me.rerere.rikkahub.ui.pages.chat.ConversationSelectionBar
import me.rerere.rikkahub.ui.pages.stats.StatsExportFormat
import me.rerere.rikkahub.ui.pages.stats.StatsPage
import me.rerere.rikkahub.ui.pages.stats.rememberStatsExportController
import me.rerere.rikkahub.ui.theme.LocalUiSlots
import me.rerere.rikkahub.ui.theme.motionAnimationsEnabled
import me.rerere.rikkahub.ui.theme.rememberContentTransition
import me.rerere.rikkahub.ui.theme.rememberSlideSpec
import me.rerere.ui.components.SaltModalSheet
import org.koin.androidx.compose.koinViewModel
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

// 首页 Pager 与下排导航共用固定顺序。上排中央只做当前页的主操作。
internal enum class HomeTab(
    @StringRes val labelRes: Int,
    val icon: ImageVector,
    val spectrumIndex: Int,
) {
    Conversations(R.string.home_page_tab_conversations, HugeIcons.BubbleChat, 1),
    Stats(R.string.stats_page_title, HugeIcons.ChartColumn, 0),
    Profile(R.string.home_page_tab_mine, HugeIcons.UserCircle, 6),
}

internal enum class HomeCenterAction { NewChat, StatsExport }

/** 中央 FAB 只绑真实动作，绝不拿「滚到当前页」当点击行为（那等于按了没反应）。 */
internal fun homeCenterAction(tab: HomeTab): HomeCenterAction = when (tab) {
    HomeTab.Stats -> HomeCenterAction.StatsExport
    HomeTab.Conversations, HomeTab.Profile -> HomeCenterAction.NewChat
}

@Composable
fun HomePage(vm: HomeVM = koinViewModel()) {
    val navController = LocalNavController.current
    val settings = LocalSettings.current
    val pager = rememberPagerState(initialPage = HomeTab.Conversations.ordinal) { HomeTab.entries.size }
    val tab = HomeTab.entries[pager.currentPage]
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val noAssistant = stringResource(R.string.chat_page_details_no_assistant)
    val generatingIds by vm.generatingIds.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val defaultAssistantId by vm.defaultAssistantId.collectAsStateWithLifecycle()
    val assistantOrder by vm.assistantOrder.collectAsStateWithLifecycle()
    val filteredAssistants = remember(settings.assistants, filter.assistantTagIds, assistantOrder) {
        sortAssistantsByConversationOrder(
            settings.assistants.filterByTags(filter.assistantTagIds.map { it.toString() }),
            assistantOrder,
        )
    }
    val preferredAssistantId = filter.assistantId ?: defaultAssistantId ?: settings.assistantId
    val selectedAssistantId = filteredAssistants.firstOrNull { it.id == preferredAssistantId }?.id
        ?: filteredAssistants.firstOrNull()?.id
    LaunchedEffect(selectedAssistantId, filter.assistantId) {
        if (selectedAssistantId != filter.assistantId) vm.setFilter(filter.copy(assistantId = selectedAssistantId))
    }
    LaunchedEffect(settings.assistantTags, settings.init, filter.assistantTagIds) {
        if (!settings.init) {
            val validTagIds = settings.assistantTags.mapTo(mutableSetOf()) { it.id }
            val retained = filter.assistantTagIds.intersect(validTagIds)
            if (retained != filter.assistantTagIds) vm.setFilter(filter.copy(assistantTagIds = retained))
        }
    }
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
    ConversationDialogs(
        selection = selection,
        foldersOfAssistant = vm::foldersOfAssistant,
        onRename = vm::renameConversation,
        onDelete = vm::deleteConversations,
        onMove = vm::moveConversations,
    )
    // 宽屏并排时高亮右侧正在显示的会话
    val twoPane = isHomeTwoPane()
    val selectedId = if (twoPane) navController.currentChat?.id else null

    fun applyFilter(next: HomeFilter) {
        if (next != filter) vm.setFilter(next)
    }

    val tabSlideSpec = rememberSlideSpec<Float>()
    fun showTab(target: HomeTab) {
        scope.launch { pager.animateScrollToPage(target.ordinal, animationSpec = tabSlideSpec) }
    }

    val openFromFab = LocalFabLauncher.current
    fun newConversation() {
        if (selectedAssistantId == null) {
            toaster.show(noAssistant)
            return
        }
        openFromFab(Screen.Chat(Uuid.random().toString(), assistantId = selectedAssistantId.toString()))
    }

    // Activity 结果可能早于 RESUME，等首页可交互再消费一次。
    LifecycleResumeEffect(navController.homeRequest) {
        when (navController.consumeHomeRequest()) {
            HomeRequest.Stats -> showTab(HomeTab.Stats)
            HomeRequest.Conversations -> showTab(HomeTab.Conversations)
            HomeRequest.Profile -> showTab(HomeTab.Profile)
            HomeRequest.NewChat -> newConversation()
            null -> Unit
        }
        onPauseOrDispose { }
    }

    val statsExport = rememberStatsExportController()
    val centerAction = homeCenterAction(tab)
    val exportOnStats = centerAction == HomeCenterAction.StatsExport
    val onFabClick: () -> Unit = when (centerAction) {
        HomeCenterAction.StatsExport -> ({ statsExport.requestExport() })
        HomeCenterAction.NewChat -> ({ newConversation() })
    }
    val search = DockAction(HugeIcons.Search01, stringResource(R.string.floating_bar_item_search), SpectrumColors[4]) {
        openFromFab(Screen.MessageSearch)
    }
    val providers = DockAction(HugeIcons.Brain02, stringResource(R.string.setting_page_providers), SpectrumColors[5]) {
        openFromFab(Screen.SettingProvider)
    }
    val newConversationAction = DockAction(
        HugeIcons.MessageAdd01,
        stringResource(R.string.history_page_new_conversation),
        SpectrumColors[1],
        onClick = ::newConversation,
    )
    val viewConversationsAction = DockAction(
        HugeIcons.Filter,
        stringResource(R.string.home_page_filter),
        SpectrumColors[0],
        onClick = picker::open,
    )
    val statsImageAction = DockAction(
        HugeIcons.Image02,
        stringResource(R.string.stats_page_export_image),
        SpectrumColors[2],
    ) { statsExport.requestExport(StatsExportFormat.Image) }
    val statsPdfAction = DockAction(
        HugeIcons.File02,
        stringResource(R.string.stats_page_export_pdf),
        SpectrumColors[3],
    ) { statsExport.requestExport(StatsExportFormat.Pdf) }
    val topActions = when (tab) {
        HomeTab.Conversations -> listOf(search, newConversationAction, viewConversationsAction)
        HomeTab.Stats -> listOf(statsImageAction, statsPdfAction)
        HomeTab.Profile -> emptyList()
    }
    ProvideDock(
        icon = if (exportOnStats) HugeIcons.Download04 else HugeIcons.MessageAdd01,
        label = stringResource(
            if (exportOnStats) R.string.stats_page_export else R.string.history_page_new_conversation,
        ),
        onClick = onFabClick,
        loading = exportOnStats && statsExport.exporting,
        content = FloatingBarContent.HomeNavigation(
            HomeDockSpec(
                topActions = topActions,
                position = { pager.currentPage + pager.currentPageOffsetFraction },
                tabs = HomeTab.entries.map { target ->
                    DockSideAction(
                        icon = target.icon,
                        label = stringResource(target.labelRes),
                        color = SpectrumColors[target.spectrumIndex],
                        onClick = { showTab(target) },
                    )
                },
            ),
        ),
        // 轮盘保持原七格七色；新建会话在会话/我的页的中央 FAB，不再塞进末格撞绿色。
        wheel = listOf(
            DockAction(HugeIcons.ChartColumn, stringResource(R.string.stats_page_title), SpectrumColors[0]) {
                showTab(HomeTab.Stats)
            },
            DockAction(HugeIcons.BubbleChat, stringResource(R.string.home_page_tab_conversations), SpectrumColors[1]) {
                showTab(HomeTab.Conversations)
            },
            DockAction(HugeIcons.LanguageCircle, stringResource(R.string.floating_bar_item_translator), SpectrumColors[2]) {
                openFromFab(Screen.Translator)
            },
            DockAction(HugeIcons.ImageToVideo, stringResource(R.string.floating_bar_item_media_creation), SpectrumColors[3]) {
                openFromFab(Screen.MediaCreationSessions)
            },
            search,
            providers,
            DockAction(HugeIcons.UserCircle, stringResource(R.string.home_page_tab_mine), SpectrumColors[6]) {
                showTab(HomeTab.Profile)
            },
        ),
    )

    val pageBackground = LocalUiSlots.current.pageBackground
    val animated = motionAnimationsEnabled()
    HorizontalPager(
        state = pager,
        userScrollEnabled = !selecting,
        modifier = Modifier.fillMaxSize().drawBehind { drawRect(pageBackground) },
        beyondViewportPageCount = 1,
    ) { page ->
        Box(Modifier.fillMaxSize().homePageMotion(pager, page, animated)) {
            when (HomeTab.entries[page]) {
                // 顶栏与渐变随会话页一起滑动，拖过半页时不改变列表的顶部留白。
                HomeTab.Conversations -> Scaffold(
                    fabClearance = HomeDockClearance,
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    topBar = {
                        HomeConversationHeader(
                            selection = selection,
                            generatingIds = generatingIds,
                            onPin = vm::togglePinned,
                            onArchive = vm::toggleArchive,
                            filter = filter,
                            onFilterChange = ::applyFilter,
                            onOpenFilter = picker::open,
                        )
                    },
                ) { innerPadding ->
                    Box(Modifier.fillMaxSize()) {
                        val contentPadding = innerPadding
                        HomeConversationColumn(
                            vm = vm,
                            settings = settings,
                            assistants = filteredAssistants,
                            selectedAssistantId = selectedAssistantId,
                            filter = filter,
                            generatingIds = generatingIds,
                            hasOlder = hasOlder,
                            selectedConversationId = selectedId,
                            selection = selection,
                            contentPadding = contentPadding,
                            onFilterChange = ::applyFilter,
                            onOpenConversation = { row -> navController.navigateToChat(Screen.Chat(row.id.toString())) },
                            onOpenAssistantSettings = { assistant ->
                                navController.navigate(Screen.AssistantSettings(assistant.id.toString()))
                            },
                            onOpenAssistantManagement = { navController.navigate(Screen.Assistant) },
                            onTogglePinned = vm::togglePinned,
                            onToggleArchive = vm::toggleArchive,
                            onRegenerateTitle = vm::regenerateTitle,
                        )
                        HomeHeaderScrim(
                            color = pageBackground,
                            height = innerPadding.calculateTopPadding() + 12.dp,
                        )
                    }
                }

                HomeTab.Stats -> StatsPage(embedded = true, exportController = statsExport)

                HomeTab.Profile -> ProfilePage(
                    embedded = true,
                    onOpenStats = { showTab(HomeTab.Stats) },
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
                    applyFilter(
                        filter.copy(
                            assistantId = selectedAssistantId,
                            assistantTagIds = emptySet(),
                            showSubAgentConversations = false,
                            folderId = null,
                            unfiledOnly = false,
                            dates = null,
                            history = false,
                        ),
                    )
                }
            }) { Text(stringResource(R.string.clear)) }
        },
    ) {
        ChatFolderPickerContent(
            state = picker,
            assistants = filteredAssistants,
            currentAssistantId = selectedAssistantId ?: settings.assistantId,
            selectedAssistantId = selectedAssistantId,
            currentFolderId = filter.folderId,
            allFolders = filter.folderId == null && !filter.unfiledOnly,
            foldersOfAssistant = vm::foldersOfAssistant,
            onSelectAssistant = { id ->
                applyFilter(filter.copy(assistantId = id, folderId = null, unfiledOnly = false))
            },
            onSelectFolder = { id, folder ->
                applyFilter(filter.copy(assistantId = id, folderId = folder, unfiledOnly = folder == null))
            },
            headerContent = {
                CardGroup(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    switchItem(
                        checked = filter.showSubAgentConversations,
                        onCheckedChange = { applyFilter(filter.copy(showSubAgentConversations = it)) },
                        headlineContent = { Text(stringResource(R.string.home_page_show_sub_agent_conversations)) },
                    )
                }
                if (settings.assistantTags.isNotEmpty()) {
                    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp)) {
                        Text(
                            text = stringResource(R.string.assistant_page_tags),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                        AssistantTagFilter(
                            settings = settings,
                            selectedTagIds = filter.assistantTagIds.map { it.toString() },
                            onChange = { ids ->
                                val selectedTags = ids.mapNotNull { Uuid.parseOrNull(it) }.toSet()
                                val matching = settings.assistants.filterByTags(ids)
                                val nextAssistantId = selectedAssistantId?.takeIf { current -> matching.any { it.id == current } }
                                    ?: matching.firstOrNull()?.id
                                applyFilter(
                                    filter.copy(
                                        assistantId = nextAssistantId,
                                        assistantTagIds = selectedTags,
                                        folderId = null,
                                        unfiledOnly = false,
                                    ),
                                )
                            },
                            contentPadding = PaddingValues(horizontal = 16.dp),
                        )
                    }
                }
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
}

@Composable
internal fun HomeConversationHeader(
    selection: ConversationSelection,
    generatingIds: Set<Uuid>,
    onPin: (Conversation) -> Unit,
    onArchive: (Conversation) -> Unit,
    filter: HomeFilter,
    onFilterChange: (HomeFilter) -> Unit,
    onOpenFilter: () -> Unit,
) {
    val transform = rememberContentTransition()
    AnimatedContent(
        targetState = selection.batch,
        // 只在进出多选时切换整栏，增减选项时原位更新。退场保留最后一批的图标。
        contentKey = { it != null },
        modifier = Modifier.statusBarsPadding(),
        contentAlignment = Alignment.Center,
        transitionSpec = { transform.using(null) },
        label = "homeConversationHeader",
    ) { batch ->
        val active = (batch != null) == selection.active
        val modifier = if (active) Modifier else Modifier.clearAndSetSemantics {}.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        }
        Box(modifier) {
            if (batch != null) {
                ConversationSelectionBar(selection, generatingIds, onPin, onArchive, batch)
            } else {
                HomeTabHeader(
                    title = stringResource(HomeTab.Conversations.labelRes),
                    actions = {
                        HomeSortButton(filter, onFilterChange)
                        HomeUnreadButton(
                            selected = filter.unreadOnly,
                            onClick = { onFilterChange(filter.copy(unreadOnly = !filter.unreadOnly)) },
                        )
                        HomeFilterButton(
                            selected = filter.filtered,
                            onClick = onOpenFilter,
                        )
                    },
                )
            }
        }
    }
}

private fun PagerState.distanceFrom(page: Int): Float =
    homePageDistance(currentPage, currentPageOffsetFraction, page)

internal fun homePageDistance(current: Int, offset: Float, page: Int): Float =
    (current - page + offset).absoluteValue.coerceAtMost(1f)

private fun Modifier.homePageMotion(pager: PagerState, page: Int, animated: Boolean): Modifier =
    if (!animated) this else graphicsLayer {
        // 保留 Pager 的原生位移；页面越靠近中心越清晰，半程时两侧都仍可读。
        val distance = pager.distanceFrom(page)
        alpha = 1f - distance * distance
        scaleX = 1f - 0.04f * distance
        scaleY = scaleX
    }
