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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced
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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.theme.rememberFixedSpec
import kotlin.math.roundToInt

/** 只在命中时保存离场画面。不能把旧页操作、手势或 LayoutCoordinates 带进下一页。 */
internal class FabWheelExit(
    spec: AppFabSpec,
    val picked: Int,
    val fraction: Float,
    val density: Density,
    val width: Int,
    val noticeCount: Int,
) {
    val face = spec.copy(
        onClick = NoFabAction,
        sides = spec.sides.map { it.copy(onClick = NoFabAction) },
        wheel = spec.wheel.map { it.copy(onClick = NoFabAction) },
    )
}

/** 轮盘的开合和选中格：手势写入，宿主和侧键读，大家画在同一层坐标里。 */
@Stable
internal class FabWheelState {
    var open by mutableStateOf(false)
    // 录音回调可能晚一帧。成功接管手势后，直到松手都保持圆形。
    var voiceHeld by mutableStateOf(false)
    var selected by mutableStateOf<Int?>(null)
    private val cells = mutableMapOf<Int, LayoutCoordinates>()

    fun cell(index: Int, coordinates: LayoutCoordinates) { cells[index] = coordinates }

    fun source(index: Int, item: AppFabWheelItem): FabSource? {
        val bounds = cells[index]?.takeIf { it.isAttached }?.boundsInWindow() ?: return null
        if (bounds.isEmpty) return null
        return FabSource(bounds, minOf(bounds.width, bounds.height) / 2f, item.color)
    }
}

/** The original pointer stays on the FAB. The host draws the wheel in the same layer. */
@Composable
internal fun fabWheelGesture(
    owner: Any?,
    items: List<AppFabWheelItem>,
    radius: Dp,
    voiceLabel: String,
    tap: () -> Unit,
    startVoice: StartFabVoice?,
    wheel: FabWheelState,
    onPick: (Int) -> Unit = {},
    onPickEnd: () -> Unit = {},
    recording: Boolean = false,
): Modifier {
    val onTap by rememberUpdatedState(tap)
    val onVoice by rememberUpdatedState(startVoice)
    val latestItems by rememberUpdatedState(items)
    val pick by rememberUpdatedState(onPick)
    val pickEnd by rememberUpdatedState(onPickEnd)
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
                            pick(index)
                            try {
                                latestItems.getOrNull(index)?.onClick?.invoke()
                            } finally {
                                pickEnd()
                            }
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
    items: List<AppFabWheelItem>,
    centers: List<Offset>,
    fabCenter: Offset,
    diameter: Dp,
    selected: Int?,
    progress: Float,
    departure: FabWheelExit?,
    skip: Set<Int>,
    showVoiceHint: Boolean,
    wheel: FabWheelState,
) {
    val density = LocalDensity.current
    val diameterPx = with(density) { diameter.toPx() }
    Box(Modifier.fillMaxSize()) {
        items.forEachIndexed { index, item ->
            if (index in skip) return@forEachIndexed
            val at = centers.getOrNull(index) ?: return@forEachIndexed
            val active = selected == index
            // 命中的格子在原地交给页面，不能跟着其他图标一起飞回 FAB。
            val position = if (departure != null && active) departure.fraction else progress
            val emphasis by animateFloatAsState(if (active) 1f else 0f, rememberFixedSpec(90), label = "wheelTarget")
            Box(
                Modifier
                    .offset {
                        IntOffset(
                            (fabCenter.x + at.x * position - diameterPx / 2f).roundToInt(),
                            (fabCenter.y + at.y * position - diameterPx / 2f).roundToInt(),
                        )
                    }
                    .size(diameter)
                    .graphicsLayer {
                        alpha = position
                        val scale = position * (1f + emphasis * 0.18f)
                        scaleX = scale
                        scaleY = scale
                    },
            ) {
                FabSpectrumButton(
                    icon = item.icon,
                    label = item.label,
                    accent = item.color,
                    emphasis = emphasis,
                    // 子节点的窗口坐标包含外层位移、展开进度和选中放大。
                    modifier = Modifier.onPlaced { wheel.cell(index, it) },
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
                Surface(
                    modifier = Modifier.graphicsLayer { alpha = labelAlpha * progress },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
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

