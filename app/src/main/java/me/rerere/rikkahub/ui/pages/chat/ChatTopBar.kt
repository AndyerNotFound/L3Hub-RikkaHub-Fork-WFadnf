package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.ripple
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
import me.rerere.rikkahub.ui.theme.rememberContentTransition
import me.rerere.rikkahub.ui.theme.rememberFixedSpec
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
internal fun TopBar(
    conversationTitle: String,
    subtitle: String,
    status: ChatStatus,
    hasMessages: Boolean,
    threePane: Boolean,
    onRename: () -> Unit,
    onShowFolderPicker: () -> Unit,
    onShowOverview: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
    onToggleDetails: () -> Unit,
) {
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
        title = {
            // 标题槽维持整行对齐；菜单锚点和手势只跟随内部标题的可见宽度。
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                ChatPageMenu(
                    enabled = hasMessages,
                    onToggleDetails = onToggleDetails.takeUnless { threePane },
                    onShowOverview = onShowOverview,
                    onExport = onExport,
                    onDelete = onDelete.takeUnless { status == ChatStatus.Archived },
                ) { openMenu ->
                    ChatTitlePill(
                        conversationTitle = conversationTitle,
                        subtitle = subtitle,
                        status = status,
                        onClick = if (status == ChatStatus.Archived) openMenu else onRename,
                        onLongClick = if (status == ChatStatus.Archived) openMenu else onShowFolderPicker,
                        onDoubleClick = openMenu,
                    )
                }
            }
        },
    )
}

@Composable
private fun ChatTitlePill(
    conversationTitle: String,
    subtitle: String,
    status: ChatStatus,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDoubleClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                role = Role.Button,
                onDoubleClick = onDoubleClick,
                onClickLabel = stringResource(if (status == ChatStatus.Archived) R.string.more_options else R.string.chat_page_edit_title),
                onLongClickLabel = stringResource(if (status == ChatStatus.Archived) R.string.more_options else R.string.chat_page_folder_pill),
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .animateContentSize(rememberFixedSpec(180), alignment = Alignment.CenterStart)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val statusTransition = rememberContentTransition()
        AnimatedContent(targetState = status, transitionSpec = { statusTransition }, label = "ChatStatus") { ChatStatusIndicator(it) }
        Spacer(Modifier.width(4.dp))
        androidx.compose.foundation.layout.Column(Modifier.weight(1f, fill = false)) {
            val motion = MaterialTheme.motionScheme
            AnimatedContent(
                targetState = conversationTitle.ifBlank { stringResource(R.string.chat_page_new_message) },
                contentAlignment = Alignment.CenterStart,
                transitionSpec = {
                    val enter = slideInVertically(motion.defaultEffectsSpec()) { it }
                    val exit = slideOutVertically(motion.defaultEffectsSpec()) { -it }
                    // 标题槽逐帧撑开外层按钮，文字按各自的目标宽度排版。
                    (enter togetherWith exit).using(
                        SizeTransform(clip = true) { _, _ -> motion.defaultEffectsSpec() },
                    )
                },
                label = "ChatTitle",
            ) { title ->
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            AnimatedContent(
                targetState = subtitle,
                transitionSpec = { statusTransition },
                contentAlignment = Alignment.CenterStart,
                label = "ChatSubtitle",
            ) { line ->
                Text(
                    text = line,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ChatPageMenu(
    enabled: Boolean,
    onToggleDetails: (() -> Unit)?,
    onShowOverview: () -> Unit,
    onExport: () -> Unit,
    onDelete: (() -> Unit)?,
    title: @Composable (() -> Unit) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }

    @Composable
    fun MenuItem(
        text: String,
        icon: ImageVector,
        index: Int,
        count: Int,
        itemEnabled: Boolean = enabled,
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
            enabled = itemEnabled,
            colors = if (destructive) {
                val errorColor = MaterialTheme.colorScheme.error
                MenuDefaults.itemColors(textColor = errorColor, leadingIconColor = errorColor)
            } else {
                MenuDefaults.itemColors()
            },
        )
    }

    Box {
        title { expanded = true }
        DropdownMenuPopup(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {

            val color = MenuDefaults.groupStandardContainerColor
            SeparateWindowContent {
                DropdownMenuGroup(
                    shadowElevation = 0.dp,
                    shapes = MenuDefaults.groupShape(index = 0, count = if (onDelete == null) 1 else 2),
                    containerColor = color,

                ) {
                    val count = if (onToggleDetails == null) 2 else 3
                    if (onToggleDetails != null) {
                        MenuItem(
                            text = stringResource(R.string.chat_page_details_button),
                            icon = HugeIcons.Layers01,
                            index = 0,
                            count = count,
                            itemEnabled = true,
                            onClick = onToggleDetails,
                        )
                    }
                    MenuItem(
                        text = stringResource(R.string.chat_page_conversation_map),
                        icon = HugeIcons.LeftToRightListBullet,
                        index = count - 2,
                        count = count,
                        onClick = onShowOverview,
                    )
                    MenuItem(
                        text = stringResource(R.string.export_title),
                        icon = HugeIcons.Share04,
                        index = count - 1,
                        count = count,
                        onClick = onExport,
                    )
                }
                if (onDelete != null) {
                    Spacer(Modifier.height(MenuDefaults.GroupSpacing))
                    DropdownMenuGroup(
                        shadowElevation = 0.dp,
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
