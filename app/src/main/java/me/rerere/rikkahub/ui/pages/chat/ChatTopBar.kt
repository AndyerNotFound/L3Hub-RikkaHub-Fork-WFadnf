package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowLeft01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.Flowchart01
import me.rerere.hugeicons.stroke.Layers01
import me.rerere.hugeicons.stroke.LeftToRightListBullet
import me.rerere.hugeicons.stroke.Menu03
import me.rerere.hugeicons.stroke.MoreVertical
import me.rerere.hugeicons.stroke.PencilEdit01
import me.rerere.hugeicons.stroke.Share04
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.BackgroundEffectType
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.effectiveBackgroundEffect
import me.rerere.rikkahub.ui.components.ai.chatInputHaze
import me.rerere.rikkahub.ui.modifier.rememberShapeByInteraction
import me.rerere.rikkahub.ui.style.TopAppBar
import me.rerere.rikkahub.ui.theme.LocalFullWidthComponents
import me.rerere.rikkahub.ui.theme.adaptiveHorizontalPaddingValue
import me.rerere.rikkahub.ui.theme.appButtonShadow
import me.rerere.ui.components.SeparateWindowContent

// 顶栏按钮统一尺寸：45dp 的按钮配 22.5dp 的图标（原来是 40dp/20dp，等比放大 12.5%），
// 按钮和图标保持 2:1；分段圆角、间距由下面的联结按钮参数统一控制。
private val TopBarButtonSize = 45.dp
private val TopBarButtonIconSize = 22.5.dp
internal val TopBarConnectedButtonSpacing = 2.dp
internal val TopBarConnectedButtonInnerCorner = 4.dp
private val TopBarTitleSlotStartSpacing = 4.dp

internal enum class TopBarButtonPosition {
    Leading,
    Middle,
    Trailing,
}

/**
 * Creates a connected-button segment. Neighboring corners stay at 4dp; the exposed end is
 * pill-shaped at rest and tightens to 4dp while pressed. Full-width mode has square outer edges at rest.
 */
internal fun topBarButtonShape(
    position: TopBarButtonPosition,
    fullWidth: Boolean,
    pressed: Boolean,
): RoundedCornerShape {
    val outerCorner = when {
        pressed -> TopBarConnectedButtonInnerCorner
        fullWidth -> 0.dp
        else -> TopBarButtonSize / 2
    }
    val startCorner = if (position == TopBarButtonPosition.Leading) {
        outerCorner
    } else {
        TopBarConnectedButtonInnerCorner
    }
    val endCorner = if (position == TopBarButtonPosition.Trailing) {
        outerCorner
    } else {
        TopBarConnectedButtonInnerCorner
    }
    return RoundedCornerShape(
        topStart = startCorner,
        topEnd = endCorner,
        bottomEnd = endCorner,
        bottomStart = startCorner,
    )
}

@Composable
private fun rememberTopBarButtonShape(
    position: TopBarButtonPosition,
    interactionSource: MutableInteractionSource,
    enabled: Boolean = true,
): Shape {
    val fullWidth = LocalFullWidthComponents.current
    return rememberShapeByInteraction(
        shape = topBarButtonShape(position, fullWidth, pressed = false),
        pressedShape = topBarButtonShape(position, fullWidth, pressed = true),
        interactionSource = interactionSource,
        enabled = enabled,
    )
}

@Composable
private fun Modifier.topBarButtonDecoration(
    settings: Settings,
    hazeState: HazeState,
    shape: Shape,
    border: BorderStroke,
): Modifier {
    val effect = settings.displaySetting.effectiveBackgroundEffect
    val containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    return this
        .appButtonShadow(shape, 2.dp)
        .clip(shape)
        .background(if (effect == BackgroundEffectType.OFF) containerColor else Color.Transparent)
        .chatInputHaze(
            hazeState = hazeState,
            displaySetting = settings.displaySetting,
            containerColor = containerColor,
            shape = shape,
        )
        // 描边放在模糊层之后，避免被模糊效果盖住
        .border(border, shape)
}

@Composable
internal fun TopBar(
    hazeState: HazeState,
    settings: Settings,
    folderName: String?,
    status: ChatStatus,
    hasMessages: Boolean,
    threePane: Boolean,
    sidebarOpen: Boolean,
    imMode: Boolean,
    onOpenSidebar: () -> Unit,
    onNewChat: () -> Unit,
    onShowTaskTree: () -> Unit,
    onRename: () -> Unit,
    onShowFolderPicker: () -> Unit,
    onShowOverview: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
    detailsExpanded: Boolean,
    onToggleDetails: () -> Unit,
) {
    // 分段顶栏按钮在所有特效档位都保留 2dp 内描边，不占用额外布局空间。
    val topBarBorder = BorderStroke(
        2.dp,
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
    )

    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
        title = {
            // 横屏三栏的顶栏只留菜单、新建和会话菜单：文件夹在左栏管理，
            // 详情和任务树在右栏标签页里。胶囊放在标题位，文件夹名按剩余宽度截断，
            // 放在导航位则会顶到右边的按钮上。
            if (!threePane) {
                ChatFolderPill(
                    settings = settings,
                    folderName = folderName,
                    status = status,
                    onClick = onRename,
                    onLongClick = onShowFolderPicker,
                    hazeState = hazeState,
                    border = topBarBorder,
                    // M3 标题槽默认从导航图标后留 4dp；抵消其中 2dp，实测按钮间距为 2dp。
                    modifier = Modifier.offset(
                        x = TopBarConnectedButtonSpacing - TopBarTitleSlotStartSpacing,
                    ),
                )
            }
        },
        navigationIcon = {
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                Row(
                    // 全宽模式下顶栏两侧不再留白，仍然保留状态栏与刘海的 inset
                    modifier = Modifier.padding(start = adaptiveHorizontalPaddingValue(12.dp)),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val navInteractionSource = remember { MutableInteractionSource() }
                    val navShape = rememberTopBarButtonShape(
                        position = TopBarButtonPosition.Leading,
                        interactionSource = navInteractionSource,
                    )
                    // 横屏三栏里这是左栏的开合，竖屏还是把抽屉拉出来
                    Surface(
                        onClick = onOpenSidebar,
                        modifier = Modifier
                            .size(TopBarButtonSize)
                            .topBarButtonDecoration(settings, hazeState, navShape, topBarBorder),
                        shape = navShape,
                        color = Color.Transparent,
                        interactionSource = navInteractionSource,
                    ) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(
                                if (imMode) HugeIcons.ArrowLeft01 else HugeIcons.Menu03,
                                stringResource(
                                    if (imMode) R.string.back else R.string.chat_page_open_conversation_list,
                                ),
                                modifier = Modifier.size(TopBarButtonIconSize),
                                // 左栏展开时按钮提亮，和详情按钮同一套反馈
                                tint = if (threePane && sidebarOpen) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    LocalContentColor.current
                                },
                            )
                        }
                    }
                }
            }
        },
        actions = {
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                Row(
                    modifier = Modifier.padding(end = adaptiveHorizontalPaddingValue(8.dp)),
                    horizontalArrangement = Arrangement.spacedBy(TopBarConnectedButtonSpacing),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 详情和任务树在横屏是右栏的标签页，顶栏不再重复两个入口。
                    if (!threePane) {
                        TopBarConnectedIconButton(
                            onClick = onToggleDetails,
                            position = TopBarButtonPosition.Leading,
                            settings = settings,
                            hazeState = hazeState,
                            border = topBarBorder,
                        ) {
                            Icon(
                                HugeIcons.Layers01,
                                stringResource(R.string.chat_page_details_button),
                                modifier = Modifier.size(TopBarButtonIconSize),
                                // 展开时按钮跟着提亮，顶栏一眼能看出详情面板是开着的
                                tint = if (detailsExpanded) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    LocalContentColor.current
                                },
                            )
                        }

                        TopBarConnectedIconButton(
                            onClick = onShowTaskTree,
                            position = TopBarButtonPosition.Middle,
                            settings = settings,
                            hazeState = hazeState,
                            border = topBarBorder,
                        ) {
                            Icon(
                                HugeIcons.Flowchart01,
                                stringResource(R.string.chat_task_tree_button),
                                modifier = Modifier.size(TopBarButtonIconSize),
                            )
                        }
                    }

                    TopBarConnectedIconButton(
                        onClick = onNewChat,
                        position = if (threePane) {
                            TopBarButtonPosition.Leading
                        } else {
                            TopBarButtonPosition.Middle
                        },
                        settings = settings,
                        hazeState = hazeState,
                        border = topBarBorder,
                    ) {
                        Icon(
                            HugeIcons.PencilEdit01,
                            stringResource(R.string.chat_page_new_conversation),
                            modifier = Modifier.size(TopBarButtonIconSize),
                        )
                    }

                    ChatPageMenu(
                        enabled = hasMessages,
                        onShowOverview = onShowOverview,
                        onExport = onExport,
                        onDelete = onDelete.takeUnless { status == ChatStatus.Archived },
                        settings = settings,
                        hazeState = hazeState,
                        border = topBarBorder,
                    )
                }
            }
        },
    )
}

/**
 * 顶栏的会话文件夹胶囊，点按编辑标题，长按打开文件夹选择抽屉。
 *
 * 标题位只拿到菜单与右侧按钮之间的剩余宽度，文件夹名过长时按这份宽度截断。
 */
@Composable
private fun ChatFolderPill(
    settings: Settings,
    folderName: String?,
    status: ChatStatus,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    hazeState: HazeState,
    border: BorderStroke,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val enabled = status != ChatStatus.Archived
    val shape = rememberTopBarButtonShape(
        position = TopBarButtonPosition.Trailing,
        interactionSource = interactionSource,
        enabled = enabled,
    )

    Row(
        modifier = modifier
            .height(TopBarButtonSize)
            .topBarButtonDecoration(settings, hazeState, shape, border)
            .combinedClickable(
                interactionSource = interactionSource,
                enabled = enabled,
                role = Role.Button,
                onClickLabel = stringResource(R.string.chat_page_edit_title),
                onLongClickLabel = stringResource(R.string.chat_page_folder_pill),
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChatStatusIndicator(status)
        Spacer(Modifier.width(4.dp))
        Text(
            text = folderName ?: stringResource(R.string.chat_page_folder_unfiled),
            modifier = Modifier.weight(1f, fill = false),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TopBarConnectedIconButton(
    onClick: () -> Unit,
    position: TopBarButtonPosition,
    settings: Settings,
    hazeState: HazeState,
    border: BorderStroke,
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val shape = rememberTopBarButtonShape(position, interactionSource)

    Surface(
        onClick = onClick,
        modifier = Modifier
            .size(TopBarButtonSize)
            .topBarButtonDecoration(settings, hazeState, shape, border),
        shape = shape,
        color = Color.Transparent,
        interactionSource = interactionSource,
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            content()
        }
    }
}

// 顶栏右侧的会话菜单；空对话没有内容可概览、导出或删除，菜单项全部置灰
@Composable
private fun ChatPageMenu(
    enabled: Boolean,
    onShowOverview: () -> Unit,
    onExport: () -> Unit,
    onDelete: (() -> Unit)?,
    settings: Settings,
    hazeState: HazeState,
    border: BorderStroke,
) {
    var expanded by remember { mutableStateOf(false) }

    @Composable
    fun MenuItem(
        text: String,
        icon: ImageVector,
        index: Int,
        count: Int,
        destructive: Boolean = false,
        onClick: () -> Unit,
    ) {
        DropdownMenuItem(
            text = { Text(text) },
            onClick = {
                expanded = false
                onClick()
            },
            shape = MenuDefaults.itemShape(index = index, count = count).shape,
            leadingIcon = { Icon(icon, contentDescription = null) },
            enabled = enabled,
            colors = if (destructive) {
                val errorColor = MaterialTheme.colorScheme.error
                MenuDefaults.itemColors(textColor = errorColor, leadingIconColor = errorColor)
            } else {
                MenuDefaults.itemColors()
            },
        )
    }

    Box {
        TopBarConnectedIconButton(
            onClick = { expanded = true },
            position = TopBarButtonPosition.Trailing,
            settings = settings,
            hazeState = hazeState,
            border = border,
        ) {
            Icon(
                HugeIcons.MoreVertical,
                stringResource(R.string.more_options),
                modifier = Modifier.size(TopBarButtonIconSize),
            )
        }
        DropdownMenuPopup(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {

            val color = MenuDefaults.groupStandardContainerColor
            SeparateWindowContent {
                DropdownMenuGroup(
                    shapes = MenuDefaults.groupShape(index = 0, count = if (onDelete == null) 1 else 2),
                    containerColor = color,

                ) {
                    MenuItem(
                        text = stringResource(R.string.chat_page_conversation_map),
                        icon = HugeIcons.LeftToRightListBullet,
                        index = 0,
                        count = 2,
                        onClick = onShowOverview,
                    )
                    MenuItem(
                        text = stringResource(R.string.export_title),
                        icon = HugeIcons.Share04,
                        index = 1,
                        count = 2,
                        onClick = onExport,
                    )
                }
                if (onDelete != null) {
                    Spacer(Modifier.height(MenuDefaults.GroupSpacing))
                    DropdownMenuGroup(
                        shapes = MenuDefaults.groupShape(index = 1, count = 2),
                        containerColor = color,
                    ) {
                        MenuItem(
                            text = stringResource(R.string.delete),
                            icon = HugeIcons.Delete01,
                            index = 0,
                            count = 1,
                            destructive = true,
                            onClick = onDelete,
                        )
                    }
                }
            }
        }
    }
}
