package me.rerere.rikkahub.ui.components.ai

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.ArrowUp02
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.MessageAdd01
import me.rerere.hugeicons.stroke.Voice
import me.rerere.rikkahub.R

internal data class ComposerActions(val running: Boolean, val draft: Boolean, val queued: Boolean) {
    val send = running || draft
    val interject = queued || (running && draft)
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
    content: @Composable () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val start by androidx.compose.animation.core.animateDpAsState(if (first || down) 24.dp else 4.dp, tween(if (down) 90 else 180))
    val end by androidx.compose.animation.core.animateDpAsState(if (last || down) 24.dp else 4.dp, tween(if (down) 90 else 180))
    val colors = MaterialTheme.colorScheme
    val (bg, fg) = when {
        stop -> colors.error to colors.onError
        primary || toggled == true -> colors.primary to colors.onPrimary
        else -> colors.surfaceContainerHigh to colors.onSurface
    }
    val background by animateColorAsState(bg, tween(160))
    val foreground by animateColorAsState(fg, tween(160))
    Box(
        modifier.width(width).height(48.dp)
            .clip(RoundedCornerShape(start, end, end, start))
            .background(background)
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
private fun reveal(visible: Boolean): Float {
    val fraction by animateFloatAsState(if (visible) 1f else 0f, tween(if (visible) 220 else 180, easing = ChatInputExpandEasing))
    return fraction
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ComposerRow(
    actions: ComposerActions,
    progress: State<Float>,
    mic: Boolean,
    recording: Boolean,
    toggleMic: () -> Unit,
    cancel: () -> Unit,
    send: () -> Unit,
    holdSend: () -> Unit,
    interject: () -> Unit,
    resume: () -> Unit,
    more: () -> Unit,
    selectModel: () -> Unit,
    model: @Composable (Dp) -> Unit,
    quick: @Composable (Dp, Boolean) -> Unit,
    field: @Composable (Dp, Dp) -> Unit,
) {
    var sheet by remember { mutableStateOf<String?>(null) }
    sheet?.let { name ->
        ModalBottomSheet(onDismissRequest = { sheet = null }) {
            Text(name, Modifier.padding(24.dp))
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val sending = reveal(actions.send)
        val recordingSlot = reveal(mic)
        val interrupt = reveal(actions.interject)
        val extras = sending + recordingSlot + interrupt
        val rowWidth = maxOf(maxWidth, 48.dp * (3f + extras) + 2.dp * (2f + extras))
        val unit = 48.dp
        val right = unit + (unit + 2.dp) * extras
        val spare = (maxWidth - unit * 2 - right - 4.dp).coerceAtLeast(0.dp)
        field(unit * 2 + 4.dp, right + 2.dp)
        val overflow = if (rowWidth > maxWidth) {
            Modifier.horizontalScroll(rememberScrollState(), reverseScrolling = true)
        } else Modifier
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().then(overflow).width(rowWidth)) {
            JoinedAction(unit, true, false, { sheet = "Sheet A" }, hold = more) {
                Icon(HugeIcons.Add01, stringResource(R.string.more_options))
            }
            Spacer(Modifier.width(2.dp))
            JoinedAction(unit + spare * progress.value, false, true, { sheet = "Sheet B" }, hold = selectModel) {
                model(unit)
            }
            Spacer(Modifier.weight(1f))
            quick(unit, extras == 0f)
            if (interrupt > 0f) {
                Spacer(Modifier.width(2.dp * interrupt))
                JoinedAction(
                    unit * interrupt, false, recordingSlot + sending == 0f,
                    if (actions.draft) interject else resume,
                    enabled = actions.interject, toggled = if (actions.queued) true else null,
                ) { Icon(HugeIcons.MessageAdd01, stringResource(R.string.chat_page_interject)) }
            }
            if (recordingSlot > 0f) {
                Spacer(Modifier.width(2.dp * recordingSlot))
                JoinedAction(
                    unit * recordingSlot, false, sending == 0f, toggleMic,
                    hold = toggleMic, enabled = mic, toggled = recording,
                ) { Icon(HugeIcons.Voice, stringResource(R.string.asr_button_content_description)) }
            }
            if (sending > 0f) {
                Spacer(Modifier.width(2.dp * sending))
                JoinedAction(
                    unit * sending, false, true, if (actions.running) cancel else send,
                    Modifier.testTag("chat_send_button"), hold = if (actions.running) null else holdSend,
                    enabled = actions.send, primary = true, stop = actions.running,
                ) {
                    AnimatedContent(actions.running, transitionSpec = {
                        slideInVertically(tween(180)) { it } togetherWith slideOutVertically(tween(180)) { -it }
                    }) { stopping ->
                        Icon(
                            if (stopping) HugeIcons.Cancel01 else HugeIcons.ArrowUp02,
                            stringResource(if (stopping) R.string.stop else R.string.send),
                        )
                    }
                }
            }
        }
    }
}
