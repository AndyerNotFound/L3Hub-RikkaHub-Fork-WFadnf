package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal class EditorEdgeDrag(private val threshold: Float) {
    private var distance = 0f
    private var triggered = false

    fun reset() {
        distance = 0f
        triggered = false
    }

    fun drag(delta: Float, atEdge: Boolean, fullscreen: Boolean): Boolean {
        if (triggered) return false
        val pull = if (fullscreen) delta else -delta
        distance = if (atEdge && pull > 0f) distance + pull else 0f
        triggered = distance >= threshold
        return triggered
    }
}

// Only count the part of a finger drag the text itself could not scroll.
@Composable
internal fun Modifier.editorEdgeDrag(
    scroll: ScrollState,
    fullscreen: Boolean,
    change: (Boolean) -> Unit,
): Modifier {
    val full by rememberUpdatedState(fullscreen)
    val switch by rememberUpdatedState(change)
    val threshold = with(LocalDensity.current) { 48.dp.toPx() }
    val drag = remember(scroll, threshold) { EditorEdgeDrag(threshold) }
    val connection = remember(drag) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                val edge = if (full) !scroll.canScrollBackward else !scroll.canScrollForward
                if (drag.drag(available.y, edge, full)) switch(!full)
                return Offset.Zero
            }
        }
    }
    return pointerInput(drag) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            drag.reset()
        }
    }.nestedScroll(connection)
}

private class FieldBounds(var height: Int = 0)

@Composable
internal fun Modifier.editorBounds(scroll: ScrollState, progress: Float): Modifier {
    val bounds = remember(scroll) { FieldBounds() }
    return layout { measurable, constraints ->
        val limit = if (constraints.hasBoundedHeight) constraints.maxHeight else 200.dp.roundToPx().coerceAtLeast(constraints.minHeight)
        val compact = minOf(limit, 200.dp.roundToPx())
        val from = bounds.height.takeIf { it > 0 }?.coerceAtMost(limit) ?: compact
        val height = (from + (limit - from) * progress).roundToInt().coerceIn(constraints.minHeight, limit)
        val child = measurable.measure(if (progress == 0f) {
            constraints.copy(maxHeight = compact.coerceAtLeast(constraints.minHeight))
        } else constraints.copy(minHeight = height, maxHeight = height))
        if (progress == 0f) bounds.height = child.height
        layout(child.width, child.height) { child.placeRelative(0, 0) }
    }
}
