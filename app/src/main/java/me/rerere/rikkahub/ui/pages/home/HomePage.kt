package me.rerere.rikkahub.ui.pages.home

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import me.rerere.rikkahub.ui.components.fab.FabScaffold as Scaffold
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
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
import me.rerere.hugeicons.stroke.ArrowLeft01
import me.rerere.hugeicons.stroke.ArrowRight01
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
import me.rerere.rikkahub.ui.components.fab.AppFabSide
import me.rerere.rikkahub.ui.components.fab.AppFabWheelItem
import me.rerere.rikkahub.ui.components.fab.ProvideAppFab
import me.rerere.rikkahub.ui.components.fab.LocalAppFab
import me.rerere.rikkahub.ui.components.ai.LocalNewChatReveal
import me.rerere.rikkahub.ui.components.fab.SpectrumColors
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.pages.chat.ChatFolderPickerContent
import me.rerere.rikkahub.ui.pages.chat.ChatFolderPickerState
import me.rerere.rikkahub.ui.pages.chat.ConversationDialogs
import me.rerere.rikkahub.ui.pages.chat.ConversationSelection
import me.rerere.rikkahub.ui.pages.chat.ConversationSelectionBar
import me.rerere.rikkahub.ui.pages.stats.StatsPage
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.motionAnimationsEnabled
import me.rerere.rikkahub.ui.theme.rememberContentTransition
import me.rerere.rikkahub.ui.theme.rememberSlideSpec
import me.rerere.rikkahub.utils.navigateToChatPage
import me.rerere.ui.components.SaltModalSheet
import org.koin.androidx.compose.koinViewModel

// 首页 Pager：统计 → 会话 → 我的；会话页内部由 Telegram 双列布局承载助手列表。
private enum class HomeTab(@StringRes val labelRes: Int) {
    Stats(R.string.stats_page_title),
    Conversations(R.string.home_page_tab_conversations),
    Profile(R.string.home_page_tab_mine),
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
    val filteredAssistants = remember(settings.assistants, filter.assistantTagIds) {
        settings.assistants.filterByTags(filter.assistantTagIds.map { it.toString() })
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

    val fabReveal = LocalNewChatReveal.current
    val appFab = LocalAppFab.current
    // 只取松手时命中的轮盘格。
    fun openFromFab(screen: Screen) {
        fabReveal.start(screen, appFab.takeTransitionSource())
        navController.navigate(screen)
    }

    fun newConversation(fromMainButton: Boolean = true) {
        if (selectedAssistantId == null) {
            toaster.show(noAssistant)
            return
        }
        val chatId = Uuid.random()
        fabReveal.start(chatId, if (fromMainButton) appFab.mainSource else null)
        navigateToChatPage(navController, chatId, assistantId = selectedAssistantId)
    }

    LaunchedEffect(appFab.homeTabRequest) {
        val index = appFab.homeTabRequest ?: return@LaunchedEffect
        appFab.clearHomeTabRequest()
        showTab(HomeTab.entries[index.coerceIn(0, HomeTab.entries.lastIndex)])
    }
    LaunchedEffect(appFab.newChatRequest) {
        if (!appFab.newChatRequest) return@LaunchedEffect
        appFab.clearNewChatRequest()
        newConversation(fromMainButton = false)
    }

    val fabIcon = when (tab) {
        HomeTab.Stats -> HugeIcons.ArrowRight01
        HomeTab.Conversations -> HugeIcons.MessageAdd01
        HomeTab.Profile -> HugeIcons.ArrowLeft01
    }
    val highlight = homeFabPosition(pager.currentPage, pager.currentPageOffsetFraction)
    ProvideAppFab(
        icon = fabIcon,
        label = stringResource(
            if (tab == HomeTab.Conversations) R.string.history_page_new_conversation
            else R.string.home_page_tab_conversations,
        ),
        onClick = {
            if (tab == HomeTab.Conversations) newConversation()
            else showTab(HomeTab.Conversations)
        },
        sides = listOf(
            AppFabSide(HugeIcons.ChartColumn, stringResource(R.string.stats_page_title), SpectrumColors[0]) {
                showTab(HomeTab.Stats)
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
            AppFabWheelItem(HugeIcons.Brain02, stringResource(R.string.setting_page_providers), SpectrumColors[5]) {
                openFromFab(Screen.SettingProvider)
            },
            AppFabWheelItem(HugeIcons.UserCircle, stringResource(R.string.home_page_tab_mine), SpectrumColors[6]) {
                showTab(HomeTab.Profile)
            },
        ),
    )

    val surface = MaterialTheme.colorScheme.surface
    val sideSurface = CustomColors.topBarColors.containerColor
    val animated = motionAnimationsEnabled()
    // 分页和顶栏遮罩在绘制时读同一进度，拖到一半反向时也不会换底色。
    val backgroundColor = remember(pager, surface, sideSurface) {
        { lerp(surface, sideSurface, pager.distanceFrom(HomeTab.Conversations.ordinal)) }
    }
    HorizontalPager(
        state = pager,
        userScrollEnabled = !selecting,
        modifier = Modifier.fillMaxSize().drawBehind { drawRect(backgroundColor()) },
        beyondViewportPageCount = 1,
    ) { page ->
        Box(Modifier.fillMaxSize().homePageMotion(pager, page, animated)) {
            when (HomeTab.entries[page]) {
                HomeTab.Stats -> StatsPage(embedded = true)

                // 顶栏与渐变随会话页一起滑动，拖过半页时不改变列表的顶部留白。
                HomeTab.Conversations -> Scaffold(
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
                                navController.navigate(Screen.AssistantDetail(assistant.id.toString()))
                            },
                            onOpenAssistantManagement = { navController.navigate(Screen.Assistant) },
                            onTogglePinned = vm::togglePinned,
                            onToggleArchive = vm::toggleArchive,
                            onRegenerateTitle = vm::regenerateTitle,
                        )
                        Spacer(
                            Modifier.fillMaxWidth().height(innerPadding.calculateTopPadding() + 12.dp)
                                .drawBehind {
                                    val color = backgroundColor()
                                    drawRect(Brush.verticalGradient(0.75f to color, 1f to color.copy(alpha = 0f)))
                                },
                        )
                    }
                }

                HomeTab.Profile -> ProfilePage(embedded = true)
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
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(HomeTab.Conversations.labelRes),
                        style = MaterialTheme.typography.titleLargeEmphasized,
                        modifier = Modifier.weight(1f),
                    )
                    HomeSortButton(filter, onFilterChange)
                    HomeFilterChip(
                        selected = filter.unreadOnly,
                        label = stringResource(R.string.home_page_unread),
                        onClick = { onFilterChange(filter.copy(unreadOnly = !filter.unreadOnly)) },
                    )
                    Spacer(Modifier.width(8.dp))
                    HomeFilterChip(
                        selected = filter.filtered,
                        label = stringResource(R.string.home_page_filter),
                        onClick = onOpenFilter,
                    )
                }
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

// 两侧按钮分别是统计与我的；会话页位于两者中间，位置随 Pager 连续插值。
internal fun homeFabPosition(page: Int, offset: Float): Float =
    (page + offset).coerceIn(0f, HomeTab.entries.lastIndex.toFloat()) / HomeTab.entries.lastIndex.toFloat()
