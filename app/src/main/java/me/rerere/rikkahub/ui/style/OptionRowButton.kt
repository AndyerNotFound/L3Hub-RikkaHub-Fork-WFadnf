package me.rerere.rikkahub.ui.style

import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.ui.modifier.rememberPressRetractShape
import me.rerere.rikkahub.ui.theme.adaptiveCornerRadius
import me.rerere.rikkahub.ui.theme.adaptiveStyledShape

/** 选项列表首项顶角、末项底角的大圆角。 */
val OptionRowOuterCorner = 20.dp

/** 选项列表里相邻两项接缝处的小圆角。 */
val OptionRowInnerCorner = 4.dp

/** 按下时圆角缩到静止值的这个比例 —— 缩回一半，弹回来正好看得出「按进去了」。 */
private const val PressedCornerScale = 0.5f

/**
 * 选项行在组内的静止形状：第 [index] 项 / 共 [count] 项。
 *
 * 整组摞起来是一块：首项只把上面两个角做大，末项只把下面两个角做大，中间的接缝两边一律小圆角。
 * 只有一项时四个角都是大圆角。半径跟着「边角大小」缩放，全宽模式下收成直角。
 *
 * [pressed] 为 true 时返回同一组角、半径缩到一半的形状，交给按压动画插值。
 */
@Composable
@ReadOnlyComposable
fun optionRowShape(index: Int, count: Int, pressed: Boolean = false): CornerBasedShape {
    val scale = if (pressed) PressedCornerScale else 1f
    val top = adaptiveCornerRadius(if (index <= 0) OptionRowOuterCorner else OptionRowInnerCorner) * scale
    val bottom =
        adaptiveCornerRadius(if (index >= count - 1) OptionRowOuterCorner else OptionRowInnerCorner) * scale
    return adaptiveStyledShape(topRadius = top, bottomRadius = bottom)
}

/**
 * 选项行的按压形状：按下时圆角带弹性缩回，松手弹回原位。
 *
 * [interactionSource] 要和这个按钮自己的交互源是同一个，否则收不到按下 / 松手。
 */
@Composable
fun rememberOptionRowShape(
    index: Int,
    count: Int,
    interactionSource: InteractionSource?,
): Shape = rememberPressRetractShape(
    restShape = optionRowShape(index, count),
    pressedShape = optionRowShape(index, count, pressed = true),
    interactionSource = interactionSource,
)

/**
 * 交给 `SegmentedListItem(shapes = ...)` 用的一组形状。
 *
 * 六个状态槽放同一个形状：Material 自己的按压变形（按住时圆角反而张到 16dp）会盖掉缩回，
 * 而且它读的是主题那套「到位就停」的曲线。这里把变形整个接管，让上面的 [Shape] 自己动。
 */
@Composable
fun optionRowItemShapes(
    index: Int,
    count: Int,
    interactionSource: InteractionSource?,
): ListItemShapes {
    val shape = rememberOptionRowShape(index = index, count = count, interactionSource = interactionSource)
    return remember(shape) {
        ListItemShapes(
            shape = shape,
            selectedShape = shape,
            pressedShape = shape,
            focusedShape = shape,
            hoveredShape = shape,
            draggedShape = shape,
        )
    }
}

/**
 * 选项列表里的一个按钮：整行可点，形状按组内位置给，点按时圆角弹性缩回。
 *
 * 颜色不在这里定死，调用方给什么用什么 —— 设置页的列表项底、面板里的 emphasized 底各有各的取法。
 */
@Composable
fun OptionRowButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    index: Int = 0,
    count: Int = 1,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = contentColorFor(containerColor),
    textStyle: TextStyle = MaterialTheme.typography.titleMediumEmphasized,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    headlineContent: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = rememberOptionRowShape(index = index, count = count, interactionSource = interactionSource),
        color = containerColor,
        contentColor = contentColor,
        interactionSource = interactionSource,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leadingContent?.invoke()
            HeadlineSlot(textStyle = textStyle, content = headlineContent)
            trailingContent?.invoke()
        }
    }
}

/** 标题那一格吃掉中间剩下的宽度；`weight` 要 RowScope，所以单独拆出来。 */
@Composable
private fun RowScope.HeadlineSlot(
    textStyle: TextStyle,
    content: @Composable () -> Unit,
) {
    ProvideTextStyle(textStyle) {
        Box(modifier = Modifier.weight(1f)) {
            content()
        }
    }
}
