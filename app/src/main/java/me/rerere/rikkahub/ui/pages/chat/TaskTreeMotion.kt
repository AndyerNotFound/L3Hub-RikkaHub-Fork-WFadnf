package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt

internal fun taskTreeZoom(current: Float, factor: Float): Float =
    if (factor.isFinite() && factor > 0f) (current * factor).coerceIn(0.65f, 2f) else current

internal fun Modifier.taskTreePinch(zoomKey: Any, onZoom: (Float) -> Unit): Modifier = pointerInput(zoomKey) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.count { it.pressed } >= 2) {
                onZoom(event.calculateZoom())
                event.changes.forEach { it.consume() }
            }
        } while (event.changes.any { it.pressed })
    }
}

// 横向滚动容器测量缩放后的宽度；列表按逆变换后的视口高度懒加载。
internal fun Modifier.taskTreeScale(scale: Float): Modifier = layout { measurable, constraints ->
    val height = (constraints.maxHeight / scale).roundToInt()
    val child = measurable.measure(Constraints(minHeight = height, maxHeight = height))
    layout((child.width * scale).roundToInt(), constraints.maxHeight) {
        child.placeWithLayer(0, 0) {
            transformOrigin = TransformOrigin(0f, 0f)
            scaleX = scale
            scaleY = scale
        }
    }
}

// 在测量阶段读取同一分支的进度，连线和行间距一起裁切，不再对兄弟行单独补位移。
internal fun Modifier.taskTreeReveal(progress: () -> Float): Modifier = clipToBounds().layout { measurable, constraints ->
    val child = measurable.measure(constraints)
    val fraction = progress().coerceIn(0f, 1f)
    layout(child.width, (child.height * fraction).roundToInt()) {
        if (fraction > 0f) child.place(0, 0)
    }
}
