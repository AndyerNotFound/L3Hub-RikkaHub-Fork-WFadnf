package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import kotlin.math.roundToInt

// Slide 曲线可能过冲；尺寸不能为负，也不能把系统栏挤掉。
internal fun readingExtent(full: Int, fraction: Float, inset: Int = 0): Int =
    inset + ((full - inset) * fraction.coerceIn(0f, 1f)).roundToInt()

// 子项按原尺寸测量，只移动它并改变向父布局报告的占位。Scaffold 同帧更新列表留白。
internal fun Modifier.readingBar(fraction: Float, top: Boolean, inset: Int = 0) =
    layout { measurable, constraints ->
        val child = measurable.measure(constraints)
        val height = readingExtent(child.height, fraction, inset)
        val visible = readingExtent(child.height, fraction)
        layout(child.width, height) {
            child.placeRelative(0, if (top) visible - child.height else height - visible)
        }
    }

internal fun Modifier.readingPane(fraction: Float, start: Boolean) =
    clipToBounds().layout { measurable, constraints ->
        val child = measurable.measure(constraints)
        val width = readingExtent(child.width, fraction)
        layout(width, child.height) {
            child.placeRelative(if (start) width - child.width else 0, 0)
        }
    }
