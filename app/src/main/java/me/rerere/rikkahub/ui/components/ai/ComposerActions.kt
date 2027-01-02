package me.rerere.rikkahub.ui.components.ai

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowUp02
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.MessageAdd01
import me.rerere.hugeicons.stroke.Voice
import me.rerere.hugeicons.stroke.Tick01
import dev.chrisbanes.haze.HazeState
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.BackgroundEffectType
import me.rerere.rikkahub.data.datastore.effectiveBackgroundEffect
import me.rerere.rikkahub.ui.components.dock.DockDimensions
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.theme.motionColorAsState
import me.rerere.rikkahub.ui.theme.motionDpAsState
import me.rerere.rikkahub.ui.theme.motionFloatAsState
import me.rerere.rikkahub.ui.theme.rememberOffsetSpec
import me.rerere.rikkahub.ui.theme.rememberFixedSpec

internal val CompactComposerHeight = DockDimensions.Height
internal val ComposerButtonSize = DockDimensions.ButtonSize
internal val ComposerButtonIconSize = DockDimensions.IconSize
internal val ComposerCornerRadius = DockDimensions.CornerRadius
internal val ComposerButtonMargin = DockDimensions.Margin

/** 模型槽基准占两个按钮位；推理档位显示时再加一格给推理图标。 */
internal fun composerModelButtonsWidth(unit: Dp = ComposerButtonSize, hasReasoning: Boolean = false): Dp =
    (unit + ComposerButtonMargin + unit) + if (hasReasoning) unit + ComposerButtonMargin else 0.dp

internal fun composerLeftButtonsWidth(
    unit: Dp = ComposerButtonSize,
    hasReasoning: Boolean = false,
): Dp = unit + ComposerButtonMargin + composerModelButtonsWidth(unit, hasReasoning)

internal fun composerRightButtonsWidth(unit: Dp = ComposerButtonSize, extras: Float): Dp =
    unit + (ComposerButtonMargin + unit) * extras

@Composable
internal fun composerExpansionProgress(lift: Boolean): State<Float> = animateFloatAsState(
    if (lift) 1f else 0f,
    rememberFixedSpec(if (lift) 280 else 240),
    label = "singleLineExpansion",
)

internal data class SingleLineExpansion(val progress: Float, val start: Dp, val end: Dp)

internal data class ComposerActions(
    val running: Boolean,
    val draft: Boolean,
    val queueCount: Int,
    val queueEnabled: Boolean,
    val editingQueue: Boolean = false,
) {
    val queued = queueCount > 0
    val stop = running && !editingQueue && !(queueEnabled && draft)
    val tapSends = draft && !stop
    val send = stop || tapSends
    val interject = queued || (running && draft && !editingQueue)
}

@Composable
internal fun JoinedAction(
    width: Dp,
    first: Boolean,
    last: Boolean,
    click: () -> Unit,
    modifier: Modifier = Modifier,
    hold: (() -> Unit)? = null,
    enabled: Boolean = true,
    toggled: Boolean? = null,
    stop: Boolean = false,
    primary: Boolean = false,
    effectHazeState: HazeState? = null,
    content: @Composable () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    // A ripple can emit Press and Release within a single frame on a quick tap.
    var down by remember { mutableStateOf(false) }
    LaunchedEffect(source) {
        source.interactions.filterIsInstance<PressInteraction>().collectLatest { event ->
            when (event) {
                is PressInteraction.Press -> down = true
                is PressInteraction.Release -> {
                    delay(90)
                    down = false
                }
                is PressInteraction.Cancel -> down = false
                else -> Unit
            }
        }
    }
    val start by motionDpAsState(
        if (first || down) DockDimensions.ButtonRadius else ComposerButtonMargin,
        label = "joinedStart",
    )
    val end by motionDpAsState(
        if (last || down) DockDimensions.ButtonRadius else ComposerButtonMargin,
        label = "joinedEnd",
    )
    val colors = MaterialTheme.colorScheme
    val defaultContent = LocalContentColor.current
    // primary（发送/中止）默认保留不透明底与原前景色；独立按钮传 effectHazeState 时按全局特效着色。
    val bg = when {
        primary -> if (stop) colors.error else colors.primary
        else -> Color.Transparent
    }
    val fg = when {
        primary -> if (stop) colors.onError else colors.onPrimary
        !enabled -> defaultContent.copy(alpha = 0.38f)
        toggled == true -> colors.primary
        else -> defaultContent
    }
    val background by motionColorAsState(bg, label = "joinedBackground")
    val foreground by motionColorAsState(fg, label = "joinedForeground")
    val shape = RoundedCornerShape(start, end, end, start)
    val surface = if (effectHazeState != null) {
        val displaySetting = LocalSettings.current.displaySetting
        if (displaySetting.effectiveBackgroundEffect == BackgroundEffectType.OFF) {
            Modifier.background(background)
        } else {
            Modifier.chatInputHaze(effectHazeState, displaySetting, background, shape)
        }
    } else {
        Modifier.background(background)
    }
    Box(
        modifier.width(width).height(ComposerButtonSize)
            .clip(shape)
            .then(surface)
            .semantics { if (toggled != null) selected = toggled }
            .combinedClickable(
                interactionSource = source, indication = ripple(), enabled = enabled,
                role = Role.Button, onLongClick = hold, onClick = click,
            ),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides foreground) { content() }
    }
}

@Composable
internal fun composerReveal(visible: Boolean): Float {
    val fraction by motionFloatAsState(
        if (visible) 1f else 0f, 200, label = "composerReveal",
    )
    return fraction
}

@Composable
internal fun ComposerRow(
    actions: ComposerActions,
    ready: Boolean,
    expanded: Boolean,
    compactHit: Modifier,
    mic: Boolean,
    recording: Boolean,
    audioInput: Boolean,
    toggleMic: () -> Unit,
    cancel: () -> Unit,
    send: () -> Unit,
    holdSend: () -> Unit,
    interject: () -> Unit,
    openQueue: () -> Unit,
    more: @Composable (Dp) -> Unit,
    tapModel: () -> Unit,
    holdModel: () -> Unit,
    hasReasoning: Boolean,
    model: @Composable (Float) -> Unit,
    quick: @Composable (Dp, Boolean) -> Unit,
    field: @Composable (SingleLineExpansion) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val sending = composerReveal(actions.send && !recording)
        val recordingSlot = composerReveal(mic)
        val interrupt = composerReveal(actions.interject && !recording)
        val extras = sending + recordingSlot + interrupt
        val unit = ComposerButtonSize
        val modelBase = composerModelButtonsWidth(unit, hasReasoning)
        val left = composerLeftButtonsWidth(unit, hasReasoning)
        val right = composerRightButtonsWidth(unit, extras)
        val iconSlideSpec = rememberOffsetSpec()
        val availableWidth = maxWidth
        val rowWidth = maxOf(availableWidth, left + right)
        val spare = rowWidth - left - right
        // 窄屏或队列按钮挤满底行时把文字抬到上面，不能把编辑区压成零宽。
        val lift = expanded || spare < 50.dp
        val progress by composerExpansionProgress(lift)
        // 四边留白统一为 ComposerButtonMargin，外壳圆角 22dp 与按钮端头 18dp 同心。
        Box(Modifier.fillMaxWidth().padding(vertical = ComposerButtonMargin)) {
            field(SingleLineExpansion(progress, left, right))
            // 后绘制的按钮优先命中；中间留白才接管轻点聚焦、长按轮盘和上划语音。
            if (!expanded) Box(Modifier.matchParentSize().then(compactHit))
            val overflow = if (rowWidth > availableWidth) {
                Modifier.horizontalScroll(rememberScrollState(), reverseScrolling = true)
            } else Modifier
            Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().then(overflow).width(rowWidth).height(ComposerButtonSize)) {
                more(unit)
                Spacer(Modifier.width(ComposerButtonMargin))
                JoinedAction(
                    modelBase + spare * progress, false, true,
                    click = tapModel, hold = holdModel,
                ) {
                    model(progress)
                }
                Spacer(Modifier.weight(1f))
                quick(unit, extras == 0f)
                if (interrupt > 0f) {
                    Spacer(Modifier.width(ComposerButtonMargin * interrupt))
                    InterjectAction(actions, unit * interrupt, recordingSlot + sending == 0f, interject, openQueue)
                }
                if (recordingSlot > 0f) {
                    Spacer(Modifier.width(ComposerButtonMargin * recordingSlot))
                    JoinedAction(
                        unit * recordingSlot, false, sending == 0f, toggleMic,
                        hold = toggleMic, enabled = mic, toggled = recording,
                    ) { Icon(HugeIcons.Voice, stringResource(if (audioInput) R.string.chat_record_audio else R.string.asr_button_content_description)) }
                }
                if (sending > 0f) {
                    Spacer(Modifier.width(ComposerButtonMargin * sending))
                    JoinedAction(
                        unit * sending, true, true, click = if (actions.stop) cancel else send,
                        modifier = Modifier.testTag("chat_send_button"),
                        hold = if (actions.stop) null else holdSend,
                        enabled = actions.send && (!actions.stop || ready), primary = true, stop = actions.stop,
                    ) {
                        AnimatedContent(actions.stop to actions.editingQueue, transitionSpec = {
                            slideInVertically(iconSlideSpec) { it } togetherWith slideOutVertically(iconSlideSpec) { -it }
                        }) { (stopping, saving) ->
                            when {
                                saving -> Icon(HugeIcons.Tick01, stringResource(R.string.chat_page_save))
                                stopping -> Icon(HugeIcons.Cancel01, stringResource(R.string.stop))
                                else -> Icon(HugeIcons.ArrowUp02, stringResource(R.string.send))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun InterjectAction(
    actions: ComposerActions,
    width: Dp,
    last: Boolean,
    interject: () -> Unit,
    openQueue: () -> Unit,
) {
    Box {
        JoinedAction(
            width, false, last,
            click = if (actions.draft && !actions.editingQueue) interject else openQueue,
            hold = if (actions.queued) openQueue else null,
            enabled = actions.interject,
            toggled = if (actions.queued) true else null,
        ) { Icon(HugeIcons.MessageAdd01, stringResource(R.string.chat_page_interject)) }
        if (actions.queued) {
            Badge(Modifier.align(Alignment.TopEnd)) { Text(actions.queueCount.toString()) }
        }
    }
}
