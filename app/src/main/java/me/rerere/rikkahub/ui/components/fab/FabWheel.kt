package me.rerere.rikkahub.ui.components.fab

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.ui.theme.rememberFixedSpec
import kotlin.math.roundToInt

/** 轮盘的开合和选中格：手势写入，宿主和侧键读，大家画在同一层坐标里。 */
@Stable
internal class FabWheelState {
    var open by mutableStateOf(false)
    var selected by mutableStateOf<Int?>(null)
}

/** The original pointer stays on the FAB. The host draws the wheel in the same layer. */
@Composable
internal fun fabWheelGesture(
    owner: Any?,
    items: List<AppFabWheelItem>,
    buttonSize: Dp,
    radius: Dp,
    voiceLabel: String,
    tap: () -> Unit,
    voice: (() -> Unit)?,
    capture: (() -> (() -> Unit)?)?,
    holding: (Boolean) -> Unit,
    wheel: FabWheelState,
    onPick: (Offset) -> Unit = {},
    recording: Boolean = false,
): Modifier {
    val latestCapture by rememberUpdatedState(capture)
    val onTap by rememberUpdatedState(tap)
    val onVoice by rememberUpdatedState(voice)
    val latestItems by rememberUpdatedState(items)
    val onHolding by rememberUpdatedState(holding)
    val isRecording by rememberUpdatedState(recording)
    val haptic = LocalHapticFeedback.current
    val pixels = with(LocalDensity.current) { radius.toPx() }
    val centers = remember(items.size, pixels) { wheelCenters(items.size, pixels) }
    val actions = items.map { item ->
        CustomAccessibilityAction(item.label) {
            item.onClick()
            true
        }
    }
    return Modifier.semantics {
        role = Role.Button
        onClick {
            onTap()
            true
        }
        if (voice != null) onLongClick(voiceLabel) {
            onVoice?.invoke()
            true
        }
        customActions = actions
    }.pointerInput(owner, items.map { it.icon }, pixels) {
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            // Distinguish a cancelled press (false) from the timeout (null).
            val early = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                val up = waitForUpOrCancellation()
                up?.consume()
                up != null
            }
            if (early != null) {
                if (early) onTap()
                return@awaitEachGesture
            }
            if (isRecording) {
                // 已经在录：按住不弹轮盘也不重复触发，等松手时按普通点击收住
                while (true) {
                    val change = awaitPointerEvent().changes.singleOrNull() ?: break
                    if (change.id != down.id) break
                    change.consume()
                    if (!change.pressed) break
                }
                return@awaitEachGesture
            }
            if (onVoice != null) {
                // 长按后往上划触发语音，轮盘收起，松手停止
                wheel.open = false
                onHolding(true)
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                var started = false
                try {
                    while (true) {
                        val change = awaitPointerEvent().changes.singleOrNull() ?: break
                        if (change.id != down.id || change.isConsumed) break
                        val point = change.position - Offset(size.width / 2f, size.height / 2f)
                        if (!started && -point.y >= pixels * 0.9f) {
                            started = true
                            onVoice?.invoke()
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                        change.consume()
                        if (!change.pressed) break
                    }
                } finally {
                    if (started) onVoice?.invoke()
                    wheel.open = false
                    wheel.selected = null
                    onHolding(false)
                }
                return@awaitEachGesture
            }
            wheel.open = true
            onHolding(true)
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            var cancelCapture = if (onVoice != null) latestCapture?.invoke() else null
            try {
                while (true) {
                    val change = awaitPointerEvent().changes.singleOrNull() ?: break
                    if (change.id != down.id || change.isConsumed) break
                    val point = change.position - Offset(size.width / 2f, size.height / 2f)
                    if (point.getDistance() >= pixels * 0.45f) {
                        cancelCapture?.invoke()
                        cancelCapture = null
                    }
                    val index = wheelTarget(centers, point, pixels)
                    if (index != wheel.selected && index != null) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    wheel.selected = index
                    change.consume()
                    if (!change.pressed) {
                        if (index != null) {
                            onPick(centers[index])
                            latestItems.getOrNull(index)?.onClick?.invoke()
                        }
                        break
                    }
                }
            } finally {
                cancelCapture?.invoke()
                wheel.open = false
                wheel.selected = null
                onHolding(false)
            }
        }
    }
}

/**
 * 轮盘格子画在宿主自己这一层：以 FAB 中心为原点、按 [centers] 摆开。
 * [skip] 里的格子已经由侧键自己滑上去，这里不再重复画。
 */
@Composable
internal fun FabWheelTargets(
    items: List<AppFabWheelItem>,
    centers: List<Offset>,
    fabCenter: Offset,
    diameter: Dp,
    selected: Int?,
    progress: Float,
    skip: Set<Int>,
    buttonSize: Dp,
) {
    val density = LocalDensity.current
    val diameterPx = with(density) { diameter.toPx() }
    Box(Modifier.fillMaxSize()) {
        items.forEachIndexed { index, item ->
            if (index in skip) return@forEachIndexed
            val at = centers.getOrNull(index) ?: return@forEachIndexed
            val active = selected == index
            val emphasis by animateFloatAsState(if (active) 1f else 0f, rememberFixedSpec(90), label = "wheelTarget")
            Box(
                Modifier
                    .offset {
                        IntOffset(
                            (fabCenter.x + at.x * progress - diameterPx / 2f).roundToInt(),
                            (fabCenter.y + at.y * progress - diameterPx / 2f).roundToInt(),
                        )
                    }
                    .size(diameter)
                    .graphicsLayer {
                        alpha = progress
                        val scale = progress * (1f + emphasis * 0.18f)
                        scaleX = scale
                        scaleY = scale
                    },
            ) {
                FabSpectrumButton(
                    icon = item.icon,
                    label = item.label,
                    accent = item.color,
                    emphasis = emphasis,
                )
            }
        }
        selected?.let { items.getOrNull(it) }?.let { item ->
            val buttonPx = with(density) { buttonSize.toPx() }
            Box(
                Modifier
                    .fillMaxWidth()
                    .layout { measurable, limits ->
                        val placeable = measurable.measure(limits)
                        val y = (fabCenter.y - buttonPx / 2f - 8.dp.toPx() - placeable.height).roundToInt()
                        layout(placeable.width, placeable.height) {
                            placeable.place(0, y)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                ) {
                    Text(
                        item.label, Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

