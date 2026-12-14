package me.rerere.rikkahub.ui.components.message

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEachIndexed
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.datetime.toJavaLocalDateTime
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Copy01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.Edit01
import me.rerere.hugeicons.stroke.FavouriteCircle
import me.rerere.hugeicons.stroke.GitFork
import me.rerere.hugeicons.stroke.MoreVertical
import me.rerere.hugeicons.stroke.Play
import me.rerere.hugeicons.stroke.Refresh03
import me.rerere.hugeicons.stroke.Share04
import me.rerere.hugeicons.stroke.StopCircle
import me.rerere.hugeicons.stroke.TextSelection
import me.rerere.hugeicons.stroke.Translate
import me.rerere.hugeicons.stroke.VolumeHigh
import me.rerere.hugeicons.stroke.WebDesign01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalTTSState
import me.rerere.rikkahub.ui.style.IconButton
import me.rerere.rikkahub.utils.copyMessageToClipboard
import me.rerere.rikkahub.utils.extractQuotedContentAsText
import me.rerere.rikkahub.utils.removeBracketedContent
import me.rerere.rikkahub.utils.toLocalString
import me.rerere.rikkahub.utils.toMessageTimeString
import me.rerere.ui.components.RikkaConfirmDialog
import me.rerere.rikkahub.ui.components.ui.AnchoredActionMenu
import me.rerere.rikkahub.ui.components.ui.ActionMenuItem

// 间距随按钮一起收放，避免退出结束时相邻按钮再跳 4dp。
@Composable
private fun ActionSlot(visible: Boolean, content: @Composable () -> Unit) {
    val motion = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(motion.fastEffectsSpec()) +
            expandHorizontally(motion.fastSpatialSpec(), expandFrom = Alignment.Start),
        exit = fadeOut(motion.fastEffectsSpec()) +
            shrinkHorizontally(motion.fastSpatialSpec(), shrinkTowards = Alignment.Start),
    ) {
        Box(Modifier.padding(start = 4.dp)) { content() }
    }
}

@Composable
fun ColumnScope.ChatMessageActionButtons(
    message: UIMessage,
    node: MessageNode,
    onUpdate: (MessageNode) -> Unit,
    onRegenerate: () -> Unit,
    onContinue: (() -> Unit)?,
    onOpenActionsMenu: () -> Unit,
    actionsMenu: @Composable () -> Unit,
    allowRegenerate: Boolean = true,
    onTranslate: ((UIMessage, Locale) -> Unit)? = null,
    onClearTranslation: (UIMessage) -> Unit = {},
) {
    val context = LocalContext.current
    val settings = LocalSettings.current
    var isPendingDelete by remember { mutableStateOf(false) }
    var showTranslateDialog by remember(onTranslate != null) { mutableStateOf(false) }
    var showRegenerateConfirm by remember(allowRegenerate) { mutableStateOf(false) }

    LaunchedEffect(isPendingDelete) {
        if (isPendingDelete) {
            delay(3000) // 3秒后自动取消
            isPendingDelete = false
        }
    }

    FlowRow(
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        ChatMessageActionButton(
            icon = HugeIcons.Copy01,
            contentDescription = stringResource(R.string.copy),
            onClick = { context.copyMessageToClipboard(message) },
        )

        ActionSlot(allowRegenerate) {
            ChatMessageActionButton(
                icon = HugeIcons.Refresh03,
                enabled = allowRegenerate,
                contentDescription = stringResource(R.string.regenerate),
                onClick = {
                    if (message.role == MessageRole.USER) {
                        showRegenerateConfirm = true
                    } else {
                        onRegenerate()
                    }
                },
            )
        }

        if (message.role == MessageRole.ASSISTANT) {
            ActionSlot(onContinue != null) {
                ChatMessageActionButton(
                    icon = HugeIcons.Play,
                    contentDescription = stringResource(R.string.continue_generation),
                    enabled = onContinue != null,
                    onClick = { onContinue?.invoke() },
                )
            }

            val tts = LocalTTSState.current
            val isSpeaking by tts.isSpeaking.collectAsState()
            val isAvailable by tts.isAvailable.collectAsState()
            // 朗读中换成带底色的方角按钮
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                IconToggleButton(
                    checked = isSpeaking,
                    onCheckedChange = { speak ->
                        if (speak) {
                            val text = message.toText()
                            var textToSpeak = text
                            if (settings.displaySetting.ttsOnlyReadQuoted) {
                                textToSpeak = textToSpeak.extractQuotedContentAsText() ?: textToSpeak
                            }
                            if (settings.displaySetting.ttsOnlyReadOutsideBrackets) {
                                textToSpeak = textToSpeak.removeBracketedContent() ?: textToSpeak
                            }
                            tts.speak(textToSpeak)
                        } else {
                            tts.stop()
                        }
                    },
                    shapes = IconButtonDefaults.toggleableShapes(),
                    modifier = Modifier.padding(start = 4.dp).size(IconButtonDefaults.extraSmallContainerSize()),
                    enabled = isAvailable,
                    colors = IconButtonDefaults.iconToggleButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ),
                ) {
                    Crossfade(
                        targetState = isSpeaking,
                        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                        label = "messageTtsIcon",
                    ) { speaking ->
                        Icon(
                            imageVector = if (speaking) HugeIcons.StopCircle else HugeIcons.VolumeHigh,
                            contentDescription = stringResource(R.string.tts),
                            modifier = Modifier.size(ActionIconSize),
                        )
                    }
                }
            }

            // Translation button
            ActionSlot(onTranslate != null) {
                ChatMessageActionButton(
                    icon = HugeIcons.Translate,
                    enabled = onTranslate != null,
                    contentDescription = stringResource(R.string.translate),
                    onClick = { showTranslateDialog = true },
                )
            }
        }

        Box(Modifier.padding(start = 4.dp)) {
            ChatMessageActionButton(
                icon = HugeIcons.MoreVertical,
                contentDescription = stringResource(R.string.more_options),
                onClick = onOpenActionsMenu,
            )
            actionsMenu()
        }

        ChatMessageBranchSelector(
            node = node,
            modifier = Modifier.padding(start = 4.dp),
            onUpdate = onUpdate,
        )

        ActionSlot(settings.displaySetting.showDateTimeInMessage) {
            Text(
                text = message.createdAt.toJavaLocalDateTime().toMessageTimeString(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }

    // Translation dialog。可见性交给 sheet 自己：收起时先播完退场再拆窗口
    LanguageSelectionDialog(
        visible = showTranslateDialog,
        onLanguageSelected = { language ->
            showTranslateDialog = false
            onTranslate?.invoke(message, language)
        },
            onClearTranslation = {
                showTranslateDialog = false
                onClearTranslation(message)
            },
        onDismissRequest = {
            showTranslateDialog = false
        },
    )

    // Regenerate confirmation dialog
    RikkaConfirmDialog(
        show = showRegenerateConfirm,
        title = stringResource(R.string.regenerate),
        confirmText = stringResource(R.string.confirm),
        dismissText = stringResource(R.string.cancel),
        onConfirm = {
            showRegenerateConfirm = false
            onRegenerate()
        },
        onDismiss = { showRegenerateConfirm = false },
        text = { Text(stringResource(R.string.regenerate_confirm_message)) }
    )
}

private val ActionIconSize = 18.dp

// 消息下方的小号图标按钮，按下时圆形收成方角
@Composable
internal fun ChatMessageActionButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    // 按钮排得密，不让 48dp 的最小触控尺寸把间距撑开
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        IconButton(
            onClick = onClick,
            shapes = IconButtonDefaults.shapes(),
            modifier = modifier.size(IconButtonDefaults.extraSmallContainerSize()),
            enabled = enabled,
            colors = IconButtonDefaults.iconButtonColors(
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(ActionIconSize),
            )
        }
    }
}

private class MessageMenuAction(
    val icon: ImageVector,
    val label: String,
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

@Composable
private fun ChatMessageActionList(
    message: UIMessage,
    model: Model?,
    onEdit: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    onShare: () -> Unit,
    onFork: (() -> Unit)?,
    onSelectAndCopy: () -> Unit,
    isFavorite: Boolean,
    onToggleFavorite: (() -> Unit)?,
    onWebViewPreview: () -> Unit,
    onRunAction: (() -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    quickActions: (@Composable () -> Unit)? = null,
) {
    val hasTextContent = message.parts.filterIsInstance<UIMessagePart.Text>()
        .any { it.text.isNotBlank() }
    val actions = buildList {
        add(MessageMenuAction(HugeIcons.TextSelection, stringResource(R.string.select_and_copy), onClick = onSelectAndCopy))
        if (hasTextContent) {
            add(MessageMenuAction(HugeIcons.WebDesign01, stringResource(R.string.message_preview_title), onClick = onWebViewPreview))
        }
        if (onEdit != null) {
            add(MessageMenuAction(HugeIcons.Edit01, stringResource(R.string.edit), onClick = onEdit))
        }
        add(MessageMenuAction(HugeIcons.Share04, stringResource(R.string.share), onClick = onShare))
        if (onFork != null) {
            add(MessageMenuAction(HugeIcons.GitFork, stringResource(R.string.create_fork), onClick = onFork))
        }
        if (onToggleFavorite != null) {
            add(
                MessageMenuAction(
                    icon = HugeIcons.FavouriteCircle,
                    label = stringResource(
                        if (isFavorite) R.string.chat_message_remove_favorite
                        else R.string.chat_message_add_favorite
                    ),
                    onClick = onToggleFavorite,
                )
            )
        }
        if (onDelete != null) {
            add(MessageMenuAction(HugeIcons.Delete01, stringResource(R.string.delete), destructive = true, onClick = onDelete))
        }
    }

    Column(
        // 顺序不能反：内边距要在滚动里面，否则条目会滚到圆角外面被裁掉
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .then(modifier),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (quickActions != null) {
            quickActions()
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            actions.fastForEachIndexed { index, action ->
                ActionMenuItem(
                    index = index,
                    count = actions.size,
                    label = action.label,
                    icon = action.icon,
                    destructive = action.destructive,
                    onClick = { onRunAction(action.onClick) },
                )
            }
        }

        // Message Info
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            ProvideTextStyle(MaterialTheme.typography.labelSmall) {
                Text(message.createdAt.toJavaLocalDateTime().toLocalString())
                if (model != null) {
                    Text(model.displayName)
                }
            }
        }
    }
}

/**
 * 用户消息长按菜单顶部那排快捷操作。
 *
 * 这几个按钮原来常驻在气泡下方，收进菜单之后气泡只剩内容，同一条消息也不再占两行高度；
 * 分支切换和时间跟按钮排在同一颗胶囊里，宽度够时一行放得下。
 *
 * 重新生成只把「要确认」这件事交出去，确认框由调用方在菜单外渲染：
 * 菜单本身是个 Popup 窗口，框弹在它上面时这一下算点到菜单外，菜单会先把自己关掉。
 */
@Composable
internal fun UserMessageMenuQuickActions(
    message: UIMessage,
    node: MessageNode,
    onRegenerateRequest: () -> Unit,
    onUpdate: (MessageNode) -> Unit,
    allowRegenerate: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val settings = LocalSettings.current

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(percent = 50),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            ChatMessageActionButton(
                icon = HugeIcons.Copy01,
                contentDescription = stringResource(R.string.copy),
                onClick = { context.copyMessageToClipboard(message) },
            )
            if (allowRegenerate) {
                ChatMessageActionButton(
                    icon = HugeIcons.Refresh03,
                    contentDescription = stringResource(R.string.regenerate),
                    onClick = onRegenerateRequest,
                )
            }
            ChatMessageBranchSelector(
                node = node,
                onUpdate = onUpdate,
            )
            if (settings.displaySetting.showDateTimeInMessage) {
                Text(
                    text = message.createdAt.toJavaLocalDateTime().toMessageTimeString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

/** 用户气泡和助手「更多」共用锚点菜单，退场结束后再执行所选操作。 */
@Composable
internal fun MessageActionsMenu(
    message: UIMessage,
    model: Model?,
    onEdit: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    onShare: () -> Unit,
    onFork: (() -> Unit)?,
    onSelectAndCopy: () -> Unit,
    isFavorite: Boolean,
    onToggleFavorite: (() -> Unit)?,
    onWebViewPreview: () -> Unit,
    quickActions: (@Composable () -> Unit)?,
    onDismissRequest: () -> Unit,
) {
    AnchoredActionMenu(onDismissRequest) { dismissAfter ->
        ChatMessageActionList(
            message = message,
            model = model,
            onEdit = onEdit,
            onDelete = onDelete,
            onShare = onShare,
            onFork = onFork,
            onSelectAndCopy = onSelectAndCopy,
            isFavorite = isFavorite,
            onToggleFavorite = onToggleFavorite,
            onWebViewPreview = onWebViewPreview,
            onRunAction = dismissAfter,
            modifier = Modifier.verticalScroll(rememberScrollState()),
            quickActions = quickActions,
        )
    }
}
