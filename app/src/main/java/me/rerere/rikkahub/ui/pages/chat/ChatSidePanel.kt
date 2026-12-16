package me.rerere.rikkahub.ui.pages.chat

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.AiBrain01
import me.rerere.hugeicons.stroke.BubbleChat
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.ChartColumn
import me.rerere.hugeicons.stroke.CheckList
import me.rerere.hugeicons.stroke.Clock01
import me.rerere.hugeicons.stroke.ComputerTerminal01
import me.rerere.hugeicons.stroke.File02
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.hugeicons.stroke.GitFork
import me.rerere.hugeicons.stroke.Tick01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.ui.TopTab
import me.rerere.rikkahub.ui.components.ui.TopTabRow
import me.rerere.rikkahub.ui.components.ui.glassSurface
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.style.DropdownMenu
import me.rerere.rikkahub.ui.theme.appButtonShadow
import me.rerere.rikkahub.ui.theme.motionAnimationsEnabled
import me.rerere.rikkahub.ui.theme.rememberContentTransition
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberSlideSpec

/**
 * 横屏三栏时右侧栏里的看板，一个看板就是一个标签页。
 *
 * 这些内容原来都是盖在屏幕下半截的 [androidx.compose.material3.ModalBottomSheet]，
 * 或者顶栏底下拉开的详情页。横屏时屏幕只有 400dp 出头的高度，弹层一开聊天区就没了，
 * 所以改成固定的一列：标签条切换看板，聊天区始终留在中间。
 */
internal enum class ChatSidePane(
    // 标签页上的名字。看板自己不再画标题行，标题归标签条
    @StringRes val titleRes: Int,
    val icon: ImageVector,
) {
    Details(R.string.chat_page_details_button, HugeIcons.BubbleChat),
    TaskTree(R.string.task_tree_title, HugeIcons.GitFork),
    Status(R.string.chat_page_side_panel_status, HugeIcons.CheckList),
    Usage(R.string.chat_message_usage_title, HugeIcons.ChartColumn),
    Files(R.string.chat_page_side_panel_files, HugeIcons.File02),
    Workspace(R.string.chat_page_side_panel_workspace, HugeIcons.Folder01),
    Terminal(R.string.chat_page_side_panel_terminal, HugeIcons.ComputerTerminal01),
    ModelPicker(R.string.chat_page_side_panel_model, HugeIcons.AiBrain01),
    BackgroundTasks(R.string.background_tasks_title, HugeIcons.Clock01),
}

internal val ReadOnlyChatPanes = listOf(ChatSidePane.Details, ChatSidePane.TaskTree, ChatSidePane.Usage)

/**
 * 右侧栏的宿主：一块玻璃底板，上面一条浏览器风格的标签条，下面放当前看板。
 *
 * 和上一版的浮窗不同，它不是模态的——不会盖住聊天区、点聊天区也不会收起来，
 * 收法只有两个：标签上的 ×，或者把最后一个标签关掉（退化成「新标签页」）。
 */
@Composable
internal fun ChatSidePanelColumn(
    availablePanes: List<ChatSidePane>,
    panes: List<ChatSidePane>,
    selected: ChatSidePane?,
    onSelect: (ChatSidePane) -> Unit,
    onOpen: (ChatSidePane) -> Unit,
    onClose: (ChatSidePane) -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    content: @Composable (ChatSidePane) -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    val settings = LocalSettings.current
    val scheme = MaterialTheme.colorScheme
    val containerColor = scheme.surfaceContainerLow
    // 选中的标签被关掉、或恢复出来的选中项已经不在标签里时，退到第一个，别让内容区空着
    val active = selected?.takeIf { it in panes } ?: panes.firstOrNull()

    val panel = Modifier.glassSurface(shape, containerColor, hazeState, minAlpha = .5f)
    Surface(
        modifier = modifier
            .fillMaxHeight()
            .appButtonShadow(shape, 6.dp)
            .then(panel),
        shape = shape,
        color = if (settings.displaySetting.enableBlurEffect) {
            Color.Transparent
        } else {
            containerColor
        },
        contentColor = scheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            val panelTransition = rememberContentTransition()
            AnimatedContent(
                targetState = panes.isNotEmpty(),
                transitionSpec = {
                    panelTransition.using(SizeTransform(clip = false))
                },
                modifier = Modifier.fillMaxSize(),
                label = "sidePanelBody",
            ) { hasPanes ->
                if (!hasPanes) {
                    EmptyTabPage(
                        availablePanes = availablePanes,
                        onOpen = onOpen,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        ChatSidePanelTabStrip(
                            availablePanes = availablePanes,
                            panes = panes,
                            selected = active,
                            onSelect = onSelect,
                            onOpen = onOpen,
                            onClose = onClose,
                        )
                        // 看板切换：旧的滑向右侧、新的从右侧滑入，fade+scale 一起收；
                        // 进出共用同一组参数，同参同档
                        val paneSlideSpec = rememberSlideSpec<IntOffset>()
                        val paneScaleSpec = rememberSlideSpec<Float>()
                        val paneFadeSpec = rememberEffectsSpec<Float>()
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                        ) {
                            // 容器常驻：最后一个标签关闭时让旧看板的退场动画播完，只在内容侧判空。
                            AnimatedContent(
                                targetState = active,
                                contentKey = { it },
                                transitionSpec = {
                                    (slideInHorizontally(paneSlideSpec) { it } +
                                        fadeIn(paneFadeSpec) +
                                        scaleIn(paneScaleSpec, initialScale = 0.97f)) togetherWith
                                        (slideOutHorizontally(paneSlideSpec) { it } +
                                            fadeOut(paneFadeSpec) +
                                            scaleOut(paneScaleSpec, targetScale = 0.97f))
                                },
                                label = "sidePaneSwitch",
                            ) { pane ->
                                // 归档时退出动画仍持有旧标签，不能再挂载它的编辑控件。
                                if (pane != null && pane in availablePanes) content(pane)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 可关闭的顶部标签 + 末尾的「新建标签页」。 */
@Composable
private fun ChatSidePanelTabStrip(
    availablePanes: List<ChatSidePane>,
    panes: List<ChatSidePane>,
    selected: ChatSidePane?,
    onSelect: (ChatSidePane) -> Unit,
    onOpen: (ChatSidePane) -> Unit,
    onClose: (ChatSidePane) -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val animated = motionAnimationsEnabled()
    var retained by remember { mutableStateOf(panes) }
    val order = if (animated) sidePanelTabOrder(retained, panes) else panes
    val selectedIndex = order.indexOf(selected).coerceAtLeast(0)
    val tabFade = rememberEffectsSpec<Float>()
    val tabScale = rememberSlideSpec<Float>()
    val tabEnter = fadeIn(tabFade) + scaleIn(tabScale, initialScale = 0.92f)
    val tabExit = fadeOut(tabFade) + scaleOut(tabScale, targetScale = 0.92f)
    val next = mutableListOf<ChatSidePane>()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 4.dp, top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TopTabRow(
            selectedIndex = selectedIndex,
            modifier = Modifier.weight(1f),
            minTabWidth = 112.dp,
        ) {
            order.forEach { pane ->
                key(pane) {
                    val live = pane in panes
                    val visibility = remember(animated) {
                        MutableTransitionState(!animated || pane in retained)
                    }
                    visibility.targetState = live
                    if (live || !visibility.isIdle || visibility.currentState) {
                        next.add(pane)
                        AnimatedVisibility(
                            visibleState = visibility,
                            enter = tabEnter,
                            exit = tabExit,
                        ) {
                            TopTab(
                                selected = pane == selected,
                                onClick = { onSelect(pane) },
                                label = stringResource(pane.titleRes),
                                icon = pane.icon,
                                trailingAction = {
                                    IconButton(onClick = { onClose(pane) }, modifier = Modifier.size(48.dp)) {
                                        Icon(
                                            imageVector = HugeIcons.Cancel01,
                                            contentDescription = stringResource(R.string.chat_page_side_panel_close_tab),
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }

        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = HugeIcons.Add01,
                    contentDescription = stringResource(R.string.chat_page_side_panel_new_tab),
                    modifier = Modifier.size(20.dp),
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
            ) {
                availablePanes.forEach { pane ->
                    DropdownMenuItem(
                        text = { Text(stringResource(pane.titleRes)) },
                        onClick = {
                            menuExpanded = false
                            onOpen(pane)
                        },
                        // 已经开着的看板打勾，点了等于切过去
                        trailingIcon = if (pane in panes) {
                            {
                                Icon(
                                    imageVector = HugeIcons.Tick01,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }
    SideEffect { retained = next }
}

private fun sidePanelTabOrder(
    previous: List<ChatSidePane>,
    current: List<ChatSidePane>,
): List<ChatSidePane> {
    val result = current.toMutableList()
    previous.forEachIndexed { index, pane ->
        if (pane !in current) result.add(index.coerceAtMost(result.size), pane)
    }
    return result
}

/** 一个标签都不剩时的「新标签页」：把能开的看板直接列出来，点一下就开 */
@Composable
private fun EmptyTabPage(
    availablePanes: List<ChatSidePane>,
    onOpen: (ChatSidePane) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.chat_page_side_panel_new_tab),
            style = MaterialTheme.typography.titleSmallEmphasized,
        )
        Text(
            text = stringResource(R.string.chat_page_side_panel_empty),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        availablePanes.forEach { pane ->
            Surface(
                onClick = { onOpen(pane) },
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(pane.titleRes),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }
    }
}
