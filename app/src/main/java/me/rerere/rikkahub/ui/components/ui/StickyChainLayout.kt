package me.rerere.rikkahub.ui.components.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.HorizontalRuler
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.constrainHeight
import kotlin.math.roundToInt

// 由聊天视口提供，Compose 在放置时转成每组自己的坐标。无需逐帧回传窗口位置。
private val ChainStickyTop = HorizontalRuler()

internal fun Modifier.chainStickyTop(top: Density.() -> Float): Modifier = layout { measurable, constraints ->
    val child = measurable.measure(constraints)
    layout(child.width, child.height, rulers = { ChainStickyTop provides top() }) {
        child.place(0, 0)
    }
}

/** 只移动原来的开关，触摸和无障碍位置一起移动；组尾经过吸顶线时把开关一起带走。 */
@Composable
internal fun StickyChainLayout(
    enabled: Boolean,
    header: @Composable () -> Unit,
    steps: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val background = MaterialTheme.colorScheme.surfaceContainerHigh
    var pinned by remember { mutableStateOf(false) }
    Layout(
        modifier = modifier,
        content = {
            Box(Modifier.drawBehind { if (pinned) drawRect(background) }) { header() }
            Box { steps() }
        },
    ) { children, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val control = children[0].measure(loose)
        val body = children[1].measure(loose)
        val width = maxOf(control.width, body.width, constraints.minWidth)
        val height = constraints.constrainHeight(control.height + body.height)
        layout(width, height) {
            // 不修改组高和正文位置。导出和预览没有吸顶线，默认偏移为零。
            val shift = if (enabled) {
                // 只读标尺时，列表滚动但标尺没动，Compose 可能跳过放置。读取本组位置来跟踪祖先位移。
                coordinates?.positionInParent()
                ChainStickyTop.current(0f).roundToInt().coerceIn(0, (height - control.height).coerceAtLeast(0))
            } else 0
            pinned = shift > 0
            body.placeRelative(0, control.height)
            control.placeRelative(0, shift, zIndex = 1f)
        }
    }
}
