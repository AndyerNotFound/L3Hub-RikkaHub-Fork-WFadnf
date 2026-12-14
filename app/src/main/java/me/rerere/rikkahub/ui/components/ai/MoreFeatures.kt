package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.Book03
import me.rerere.hugeicons.stroke.BubbleChat
import me.rerere.hugeicons.stroke.ChartColumn
import me.rerere.hugeicons.stroke.ComputerTerminal01
import me.rerere.hugeicons.stroke.FolderCode
import me.rerere.hugeicons.stroke.Image02
import me.rerere.hugeicons.stroke.ImageToVideo
import me.rerere.hugeicons.stroke.InLove
import me.rerere.hugeicons.stroke.InformationCircle
import me.rerere.hugeicons.stroke.LanguageCircle
import me.rerere.hugeicons.stroke.LookTop
import me.rerere.hugeicons.stroke.McpServer
import me.rerere.hugeicons.stroke.MessageAdd01
import me.rerere.hugeicons.stroke.Search01
import me.rerere.hugeicons.stroke.ServerStack01
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.TransactionHistory
import me.rerere.hugeicons.stroke.Zap
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.model.FloatingBarItem
import me.rerere.rikkahub.ui.components.ui.ActionMenuItem
import me.rerere.rikkahub.ui.theme.LocalFullWidthComponents

@Composable
internal fun AttachmentButton(
    onClick: () -> Unit,
    items: List<FloatingBarItem>,
    onSelect: (FloatingBarItem) -> Unit,
    header: (@Composable ((() -> Unit) -> Unit) -> Unit)?,
    joinedWidth: Dp? = null,
) {
    var expanded by remember(header != null) { mutableStateOf(false) }
    val hold: (() -> Unit)? = if (header == null) null else ({ expanded = true })
    val icon: @Composable () -> Unit = {
        Icon(HugeIcons.Add01, stringResource(R.string.more_options))
    }
    Box {
        if (joinedWidth != null) {
            JoinedAction(joinedWidth, true, false, click = onClick, hold = hold, content = icon)
        } else {
            ActionIconButton(onClick = onClick, onLongClick = hold, content = icon)
        }
        if (expanded) {
            ComposerMenu(
                joinedEnd = joinedWidth != null,
                square = joinedWidth == null && LocalFullWidthComponents.current,
                onDismiss = { expanded = false },
                header = header,
            ) { afterClose ->
                if (items.isEmpty()) return@ComposerMenu
                Column(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                ) {
                    items.forEachIndexed { index, item ->
                        ActionMenuItem(
                            index = index,
                            count = items.size,
                            label = item.label(),
                            icon = item.icon,
                            onClick = { afterClose { onSelect(item) } },
                        )
                    }
                }
            }
        }
    }
}

internal val FloatingBarItem.icon: ImageVector
    get() = when (this) {
        FloatingBarItem.CHAT -> HugeIcons.BubbleChat
        FloatingBarItem.MEDIA_CREATION -> HugeIcons.ImageToVideo
        FloatingBarItem.TRANSLATOR -> HugeIcons.LanguageCircle
        FloatingBarItem.ASSISTANT -> HugeIcons.LookTop
        FloatingBarItem.FAVORITE -> HugeIcons.InLove
        FloatingBarItem.HISTORY -> HugeIcons.TransactionHistory
        FloatingBarItem.STATS -> HugeIcons.ChartColumn
        FloatingBarItem.IMAGE_GEN -> HugeIcons.Image02
        FloatingBarItem.WORKSPACES -> HugeIcons.FolderCode
        FloatingBarItem.TERMINAL -> HugeIcons.ComputerTerminal01
        FloatingBarItem.SEARCH -> HugeIcons.Search01
        FloatingBarItem.SETTINGS -> HugeIcons.Settings03
        FloatingBarItem.NEW_CHAT -> HugeIcons.MessageAdd01
        FloatingBarItem.DETAILS -> HugeIcons.InformationCircle
        FloatingBarItem.PROMPTS -> HugeIcons.Book03
        FloatingBarItem.QUICK_MESSAGES -> HugeIcons.Zap
        FloatingBarItem.PROVIDERS -> HugeIcons.ServerStack01
        FloatingBarItem.MCP -> HugeIcons.McpServer
    }

@Composable
internal fun FloatingBarItem.label(): String = stringResource(
    when (this) {
        FloatingBarItem.CHAT -> R.string.floating_bar_item_chat
        FloatingBarItem.MEDIA_CREATION -> R.string.floating_bar_item_media_creation
        FloatingBarItem.TRANSLATOR -> R.string.floating_bar_item_translator
        FloatingBarItem.ASSISTANT -> R.string.floating_bar_item_assistant
        FloatingBarItem.FAVORITE -> R.string.floating_bar_item_favorite
        FloatingBarItem.HISTORY -> R.string.floating_bar_item_history
        FloatingBarItem.STATS -> R.string.floating_bar_item_stats
        FloatingBarItem.IMAGE_GEN -> R.string.floating_bar_item_image_gen
        FloatingBarItem.WORKSPACES -> R.string.floating_bar_item_workspaces
        FloatingBarItem.TERMINAL -> R.string.floating_bar_item_terminal
        FloatingBarItem.SEARCH -> R.string.floating_bar_item_search
        FloatingBarItem.SETTINGS -> R.string.floating_bar_item_settings
        FloatingBarItem.NEW_CHAT -> R.string.chat_page_new_conversation
        FloatingBarItem.DETAILS -> R.string.chat_page_details_title
        FloatingBarItem.PROMPTS -> R.string.extensions_page_prompts
        FloatingBarItem.QUICK_MESSAGES -> R.string.manage_quick_messages
        FloatingBarItem.PROVIDERS -> R.string.setting_page_providers
        FloatingBarItem.MCP -> R.string.setting_page_mcp
    }
)
