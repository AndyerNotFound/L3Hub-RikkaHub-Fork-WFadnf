package me.rerere.rikkahub.ui.pages.home

import androidx.annotation.StringRes
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import com.moriafly.salt.ui.sheet.SheetDetent
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.BubbleChat
import me.rerere.hugeicons.stroke.LookTop
import me.rerere.hugeicons.stroke.MessageAdd01
import me.rerere.hugeicons.stroke.Search01
import me.rerere.hugeicons.stroke.UserSettings01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.components.ui.UIAvatar
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.pages.chat.ChatFolderPickerContent
import me.rerere.rikkahub.ui.pages.chat.ChatFolderPickerState
import me.rerere.rikkahub.utils.navigateToChatPage
import me.rerere.rikkahub.utils.plus
import me.rerere.ui.components.SaltModalSheet
import org.koin.androidx.compose.koinViewModel

private enum class HomeTab(@StringRes val labelRes: Int, val icon: ImageVector) {
    Conversations(R.string.home_page_tab_conversations, HugeIcons.BubbleChat),
    Assistants(R.string.home_page_tab_assistants, HugeIcons.LookTop),
}

// 内容底部给悬浮工具栏留出的高度，最后一行不会被挡住
private val ToolbarClearance = 96.dp

@Composable
fun HomePage(vm: HomeVM = koinViewModel()) {
    val navController = LocalNavController.current
    val settings = LocalSettings.current
    val pager = rememberPagerState { HomeTab.entries.size }
    val tab = HomeTab.entries[pager.currentPage]
    val scope = rememberCoroutineScope()
    var showAssistantPicker by rememberSaveable { mutableStateOf(false) }
    val generatingIds by vm.generatingIds.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val unreadCount by vm.unreadCount.collectAsStateWithLifecycle()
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
    // 宽屏并排时高亮右侧正在显示的会话
    val selectedId = if (isHomeTwoPane()) navController.currentChat?.id else null

    // 每个 tab 各自记住滚动位置
    val conversationListState = rememberLazyListState()
    val assistantGridState = rememberLazyGridState()

    fun applyFilter(next: HomeFilter) {
        if (next == filter) return
        conversationListState.requestScrollToItem(0)
        vm.setFilter(next)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            Column(modifier = Modifier.statusBarsPadding()) {
                HomeSearchBar(
                    settings = settings,
                    onSearch = { navController.navigate(Screen.MessageSearch) },
                    onProfile = { navController.navigate(Screen.Profile) },
                )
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
        },
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize()) {
            val contentPadding = innerPadding + PaddingValues(bottom = ToolbarClearance)
            HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
                when (HomeTab.entries[page]) {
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
                        onClick = { navigateToChatPage(navController, chatId = it.id) },
                        onTogglePinned = vm::togglePinned,
                        onToggleArchive = vm::toggleArchive,
                        onRegenerateTitle = vm::regenerateTitle,
                        onDelete = vm::deleteConversation,
                    )

                    HomeTab.Assistants -> AssistantsTab(
                        settings = settings,
                        gridState = assistantGridState,
                        contentPadding = contentPadding,
                        onStartChat = { assistant ->
                            navigateToChatPage(navController, assistantId = assistant.id)
                        },
                        onEdit = { assistant, fromHomeCard ->
                            navController.navigate(Screen.AssistantDetail(assistant.id.toString(), fromHomeCard))
                        },
                        onMove = vm::moveAssistant,
                    )
                }
            }

            val surface = MaterialTheme.colorScheme.surface
            val clear = surface.copy(alpha = 0f)
            Spacer(
                Modifier.fillMaxWidth().height(innerPadding.calculateTopPadding() + 12.dp)
                    .background(Brush.verticalGradient(0f to surface, 0.75f to surface, 1f to clear)),
            )
            Spacer(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .height(innerPadding.calculateBottomPadding() + ToolbarClearance)
                    .background(Brush.verticalGradient(0f to clear, 0.7f to surface.copy(alpha = 0.9f), 1f to surface)),
            )
            HomeToolbar(
                pager = pager,
                unreadCount = unreadCount,
                onSelect = { item ->
                    scope.launch { pager.animateScrollToPage(item.ordinal) }
                },
                // 会话不按助手区分，新建前先选助手；只有一个助手时不用选
                onNewChat = {
                    val only = settings.assistants.singleOrNull()
                    if (only != null) {
                        navigateToChatPage(navController, assistantId = only.id)
                    } else {
                        showAssistantPicker = true
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = innerPadding.calculateBottomPadding() + FloatingToolbarDefaults.ScreenOffset),
            )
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

// 顶部的搜索栏：点击进入消息搜索页，右侧头像进入个人页
@Composable
private fun HomeSearchBar(
    settings: Settings,
    onSearch: () -> Unit,
    onProfile: () -> Unit,
) {
    val nickname = settings.displaySetting.userNickname.ifBlank { stringResource(R.string.user_default_name) }
    Surface(
        onClick = onSearch,
        shape = SearchBarDefaults.inputFieldShape,
        color = SearchBarDefaults.colors().containerColor,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .height(SearchBarDefaults.InputFieldHeight),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = HugeIcons.Search01,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(16.dp))
            Text(
                text = stringResource(R.string.chat_page_search_chats),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            UIAvatar(
                name = nickname,
                value = settings.displaySetting.userAvatar,
                onClick = onProfile,
                modifier = Modifier.size(36.dp),
            )
        }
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

// 悬浮工具栏：只放 tab 图标，选中的图标底下是圆形高亮；新会话 FAB 挨在右边
@Composable
private fun HomeToolbar(
    pager: PagerState,
    unreadCount: Int,
    onSelect: (HomeTab) -> Unit,
    onNewChat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    HorizontalFloatingToolbar(
        expanded = true,
        modifier = modifier,
        // 默认的 surfaceContainer 在深色模式下和背景几乎分不开，提高一档；
        // 颜色从弱到强：工具栏中性色 → 选中 tab 用 primaryContainer → FAB 用 primary
        colors = FloatingToolbarDefaults.standardFloatingToolbarColors(
            toolbarContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            fabContainerColor = MaterialTheme.colorScheme.primary,
            fabContentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        floatingActionButton = {
            val source = remember { MutableInteractionSource() }
            FloatingActionButton(
                onClick = onNewChat,
                interactionSource = source,
                shape = pressShape(source),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) {
                Icon(HugeIcons.MessageAdd01, stringResource(R.string.history_page_new_conversation))
            }
        },
    ) {
        HomeTabStrip(pager, unreadCount, onSelect)
    }
}

private val TabSize = 48.dp

@Composable
private fun HomeTabStrip(pager: PagerState, unreadCount: Int, onSelect: (HomeTab) -> Unit) {
    val sources = remember { HomeTab.entries.map { MutableInteractionSource() } }
    val shape = pressShape(*sources.toTypedArray())
    val colors = MaterialTheme.colorScheme
    Box {
        Spacer(
            Modifier.size(TabSize)
                .offset { IntOffset((TabSize.roundToPx() * pager.tabPosition).roundToInt(), 0) }
                .background(colors.primaryContainer, shape),
        )
        Row(Modifier.selectableGroup()) {
            HomeTab.entries.forEach { item ->
                val source = sources[item.ordinal]
                Box(
                    modifier = Modifier.size(TabSize).clip(pressShape(source)).selectable(
                        selected = pager.currentPage == item.ordinal,
                        interactionSource = source,
                        indication = ripple(),
                        role = Role.Tab,
                        onClick = { onSelect(item) },
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    BadgedBox(
                        badge = {
                            if (item == HomeTab.Conversations && unreadCount > 0) {
                                Badge { Text(unreadCount.toString()) }
                            }
                        },
                    ) {
                        val weight = 1f - abs(pager.tabPosition - item.ordinal).coerceIn(0f, 1f)
                        Icon(
                            item.icon,
                            contentDescription = stringResource(item.labelRes),
                            tint = lerp(colors.onSurfaceVariant, colors.onPrimaryContainer, weight),
                        )
                    }
                }
            }
        }
    }
}

private val PagerState.tabPosition: Float
    get() = homeTabPosition(currentPage, currentPageOffsetFraction)

// 跨过中点时页码和偏移量同时变化，合起来才是连续的位置。
internal fun homeTabPosition(page: Int, offset: Float): Float =
    (page + offset).coerceIn(0f, HomeTab.entries.lastIndex.toFloat())

@Composable
private fun pressShape(vararg sources: MutableInteractionSource): RoundedCornerShape {
    var pressed = false
    for (source in sources) {
        pressed = pressed or source.collectIsPressedAsState().value
    }
    val radius by animateDpAsState(
        targetValue = if (pressed) 14.dp else 28.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "home_button_corner",
    )
    return RoundedCornerShape(radius)
}
