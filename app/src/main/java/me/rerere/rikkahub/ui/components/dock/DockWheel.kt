package me.rerere.rikkahub.ui.components.dock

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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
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
import dev.chrisbanes.haze.HazeState
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.ui.effectSurface
import me.rerere.rikkahub.ui.theme.rememberFixedSpec
import kotlin.math.roundToInt

/** 轮盘的开合和选中格：手势写入，宿主和侧键读，大家画在同一层坐标里。 */
@Stable
internal class FabWheelState {
    var open by mutableStateOf(false)
    // 录音回调可能晚一帧。成功接管手势后，直到松手都保持圆形。
    var voiceHeld by mutableStateOf(false)
    var selected by mutableStateOf<Int?>(null)
}

/** The original pointer stays on the FAB. The host draws the wheel in the same layer. */
@Composable
internal fun fabWheelGesture(
    owner: Any?,
    items: List<DockAction>,
    radius: Dp,
    voiceLabel: String,
    tap: () -> Unit,
    startVoice: StartFabVoice?,
    wheel: FabWheelState,
    recording: Boolean = false,
): Modifier {
    val onTap by rememberUpdatedState(tap)
    val onVoice by rememberUpdatedState(startVoice)
    val latestItems by rememberUpdatedState(items)
    val isRecording by rememberUpdatedState(recording)
    val haptic = LocalHapticFeedback.current
    val pixels = with(LocalDensity.current) { radius.toPx() }
    val centers = remember(items.size, pixels) { wheelCenters(items.size, pixels) }
    val actions = if (recording) emptyList() else items.map { item ->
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
        if (startVoice != null && !recording) onLongClick(voiceLabel) {
            // 无障碍操作没有按住/松手事件，再点一次 FAB 停止。
            onVoice?.invoke() != null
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
                up?.id == down.id
            }
            if (early != null) {
                if (early) onTap()
                return@awaitEachGesture
            }
            if (isRecording) return@awaitEachGesture
            wheel.open = centers.isNotEmpty()
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            var stopVoice: (() -> Unit)? = null
            // 单行栏的按下位置可能已经落在最外侧格子里。没有滑动就松手应当取消。
            var moved = size.width <= size.height
            try {
                while (true) {
                    val change = awaitPointerEvent().changes.singleOrNull() ?: break
                    if (change.id != down.id || change.isConsumed) break
                    change.consume()
                    // 一旦进入语音，仍用原指针等松手，划回菜单也不会误选或重复启动。
                    if (stopVoice != null) {
                        if (!change.pressed) break
                        continue
                    }
                    if (!moved) {
                        moved = (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                        if (!moved) {
                            if (!change.pressed) break
                            continue
                        }
                    }
                    val point = change.position - Offset(size.width / 2f, size.height / 2f)
                    val start = onVoice
                    if (start != null && isVoiceTarget(point, pixels, centers.isNotEmpty())) {
                        wheel.open = false
                        wheel.selected = null
                        if (!change.pressed) break
                        stopVoice = start() ?: break
                        wheel.voiceHeld = true
                        haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                        continue
                    }
                    val index = wheelTarget(centers, point, pixels)
                    if (index != wheel.selected && index != null) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    wheel.selected = index
                    if (!change.pressed) {
                        if (index != null) {
                            latestItems.getOrNull(index)?.onClick?.invoke()
                        }
                        break
                    }
                }
            } finally {
                wheel.open = false
                wheel.selected = null
                wheel.voiceHeld = false
                stopVoice?.invoke()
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
    items: List<DockAction>,
    centers: List<Offset>,
    fabCenter: Offset,
    diameter: Dp,
    selected: Int?,
    progress: Float,
    skip: Set<Int>,
    backdrop: HazeState?,
    showVoiceHint: Boolean,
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
                    backdrop = backdrop,
                )
            }
        }
        val label = selected?.let { items.getOrNull(it)?.label }
            ?: if (showVoiceHint) stringResource(R.string.fab_wheel_voice_hint) else null
        var lastLabel by remember { mutableStateOf<String?>(null) }
        if (label != null && label != lastLabel) SideEffect { lastLabel = label }
        val labelAlpha by animateFloatAsState(
            if (label != null) 1f else 0f, rememberFixedSpec(100), label = "wheelLabel",
        )
        val shownLabel = label ?: lastLabel
        if (shownLabel != null && labelAlpha > 0f) {
            val top = centers.minOf { it.y } - diameterPx / 2f
            Box(
                Modifier
                    .fillMaxWidth()
                    .layout { measurable, limits ->
                        val placeable = measurable.measure(limits)
                        val y = (fabCenter.y + top - 8.dp.toPx() - placeable.height).roundToInt().coerceAtLeast(0)
                        layout(placeable.width, placeable.height) {
                            placeable.place(0, y)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                val colors = MaterialTheme.colorScheme
                // 透出页面后用同主题的前景色，避免浅色页面上的反色白字消失。
                val pane = if (backdrop == null) Modifier else {
                    Modifier.effectSurface(CircleShape, colors.surfaceContainerHigh, backdrop)
                }
                Surface(
                    modifier = Modifier.graphicsLayer { alpha = labelAlpha * progress }.then(pane),
                    shape = CircleShape,
                    color = if (backdrop == null) colors.inverseSurface else Color.Transparent,
                    contentColor = if (backdrop == null) colors.inverseOnSurface else colors.onSurface,
                ) {
                    Text(
                        shownLabel, Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

