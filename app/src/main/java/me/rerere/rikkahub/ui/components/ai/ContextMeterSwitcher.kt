package me.rerere.rikkahub.ui.components.ai

import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.clearAndSetSemantics
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.datastore.ContextMeterStyle
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import me.rerere.rikkahub.ui.theme.rememberFastSpatialSpec

// 沿用原版的物理方向和阈值（px、px/s），快速反甩优先于累计位移。
internal fun settleContextMeter(start: ContextMeterStyle, distance: Float, velocity: Float): ContextMeterStyle = when {
    velocity <= -900f -> ContextMeterStyle.BAR
    velocity >= 900f -> ContextMeterStyle.RING
    distance <= -60f -> ContextMeterStyle.BAR
    distance >= 60f -> ContextMeterStyle.RING
    else -> start
}

private fun meterStyle(position: Float) = if (position >= 0.5f) ContextMeterStyle.RING else ContextMeterStyle.BAR
private val ContextMeterStyle.position get() = if (this == ContextMeterStyle.RING) 1f else 0f

/** 两层同宽共用最大高度，切换图形时看板内的滚动位置不变。 */
@Composable
internal fun ContextMeterSwitcher(
    style: ContextMeterStyle,
    onStyleChange: (ContextMeterStyle) -> Unit,
    modifier: Modifier = Modifier,
    bars: @Composable (visible: Boolean) -> Unit,
    rings: @Composable () -> Unit,
) {
    val progress = remember(style) { mutableFloatStateOf(style.position) }
    val width = remember { mutableIntStateOf(0) }
    val ringSelected by remember(progress) { derivedStateOf { progress.floatValue >= 0.5f } }
    val barsVisible by remember(progress) { derivedStateOf { progress.floatValue < 1f } }
    val save by rememberUpdatedState(onStyleChange)
    val slideSpec = rememberFastSpatialSpec<Float>()
    val animated = LocalAnimationsEnabled.current
    val swipe = Modifier
        .pointerInput(progress, animated) {
            coroutineScope {
                var settle: Job? = null
                var last = meterStyle(progress.floatValue)
                var start = last
                var distance = 0f
                val tracker = VelocityTracker()
                fun settleTo(target: ContextMeterStyle, commit: Boolean) {
                    settle?.cancel()
                    settle = launch {
                        if (animated && progress.floatValue != target.position) {
                            animate(progress.floatValue, target.position, animationSpec = slideSpec) { value, _ ->
                                progress.floatValue = value.coerceIn(0f, 1f)
                            }
                        }
                        progress.floatValue = target.position
                        if (commit && target != last) {
                            last = target
                            save(target)
                        }
                    }
                }
                detectHorizontalDragGestures(
                    onDragStart = {
                        settle?.cancel()
                        start = meterStyle(progress.floatValue)
                        distance = 0f
                        tracker.resetTracking()
                    },
                    onHorizontalDrag = { change, dx ->
                        tracker.addPointerInputChange(change)
                        val pixels = width.intValue
                        if (pixels > 0) {
                            distance += dx
                            progress.floatValue = (progress.floatValue + dx / pixels).coerceIn(0f, 1f)
                        }
                    },
                    onDragEnd = {
                        settleTo(settleContextMeter(start, distance, tracker.calculateVelocity().x), commit = true)
                    },
                    onDragCancel = { settleTo(last, commit = false) },
                )
            }
        }
    Box(
        modifier = modifier.fillMaxWidth().then(swipe).onSizeChanged { width.intValue = it.width }.clipToBounds(),
        contentAlignment = Alignment.Center,
    ) {
        // 仅当前一层参与读屏；绘制阶段读连续位移，拖动不触发整页重组。
        Box(Modifier.fillMaxWidth().graphicsLayer {
            translationX = (progress.floatValue - 1f) * size.width
        }.then(if (ringSelected) Modifier else Modifier.clearAndSetSemantics {})) {
            rings()
        }
        Box(Modifier.fillMaxWidth().graphicsLayer {
            translationX = progress.floatValue * size.width
        }.then(if (ringSelected) Modifier.clearAndSetSemantics {} else Modifier)) {
            bars(barsVisible)
        }
    }
}
