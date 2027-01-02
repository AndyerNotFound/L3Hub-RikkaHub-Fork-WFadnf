package me.rerere.rikkahub.ui.components.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.HorizontalRuler
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.constrainHeight
import kotlin.math.roundToInt

// 由聊天视口提供，Compose 在放置时转成每组自己的坐标。无需逐帧回传窗口位置。
private val ChainStickyTop = HorizontalRuler()

/** 开关吸在 [shift] 时，正文局部坐标下被它盖住的闭区间；等值时无需裁切。 */
internal fun stickyObscuredRange(shift: Int, headerHeight: Int, bodyHeight: Int): IntRange =
    (shift - headerHeight).coerceAtLeast(0)..shift.coerceAtMost(bodyHeight)

internal fun Modifier.chainStickyTop(top: Density.() -> Float): Modifier = layout { measurable, constraints ->
    val child = measurable.measure(constraints)
    layout(child.width, child.height, rulers = { ChainStickyTop provides top() }) {
        child.place(0, 0)
    }
}

/**
 * 只移动原来的开关，触摸和无障碍位置一起移动；组尾经过吸顶线时把开关一起带走。
 * 正文被开关盖住的那一段用裁切藏起来，不在开关上垫底、描边或改变圆角。
 */
@Composable
internal fun StickyChainLayout(
    enabled: Boolean,
    header: @Composable () -> Unit,
    steps: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val obscuredStart = remember { mutableIntStateOf(0) }
    val obscuredEnd = remember { mutableIntStateOf(0) }
    val obscuredPath = remember { Path() }
    Layout(
        modifier = modifier,
        content = {
            Box { header() }
            Box(
                Modifier.drawWithContent {
                    val start = obscuredStart.intValue
                    val end = obscuredEnd.intValue
                    if (start < end) {
                        // 只挡住正文与开关重叠的那一条带，正文其余部分仍按原位置绘制。
                        obscuredPath.reset()
                        obscuredPath.addRect(Rect(0f, start.toFloat(), size.width, end.toFloat()))
                        clipPath(obscuredPath, ClipOp.Difference) { this@drawWithContent.drawContent() }
                    } else {
                        drawContent()
                    }
                },
            ) { steps() }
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
            // 开关在父坐标中占 [shift, shift + 控制条高度)；正文从控制条高度处起，
            // 因此被盖住的是正文局部坐标 [shift - 控制条高度, shift)。只写到绘制阶段读取的状态。
            val obscured = stickyObscuredRange(shift, control.height, body.height)
            obscuredStart.intValue = obscured.first
            obscuredEnd.intValue = obscured.last
            body.placeRelative(0, control.height)
            control.placeRelative(0, shift, zIndex = 1f)
        }
    }
}
