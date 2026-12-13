package me.rerere.rikkahub.ui.components.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.LocalSettingsCards

internal val GridCardMinWidth = 156.dp
internal val GridCardCorner = 32.dp
internal val GridCardGap = 8.dp
internal val GridCardShape = RoundedCornerShape(GridCardCorner)
internal val GridCardPressedCorner = 16.dp

private val GridIconShapes = listOf(
    MaterialShapes.Cookie9Sided,
    MaterialShapes.Clover4Leaf,
    MaterialShapes.Sunny,
    MaterialShapes.Cookie7Sided,
    MaterialShapes.Flower,
    MaterialShapes.Puffy,
    MaterialShapes.SoftBurst,
    MaterialShapes.Gem,
)

internal fun gridIconShape(index: Int) = GridIconShapes[(index and Int.MAX_VALUE) % GridIconShapes.size]

/** 纯黑等配色下，卡片与页面同色时仍保留边界。 */
@Composable
internal fun settingsCardBorder(): BorderStroke? {
    val scheme = MaterialTheme.colorScheme
    return if (scheme.surface == scheme.surfaceContainer) BorderStroke(1.dp, scheme.outlineVariant) else null
}

@Composable
internal fun subpageCardBorder(): BorderStroke? = if (LocalSettingsCards.current) settingsCardBorder() else null

@Composable
internal fun subpageCardShape(original: Shape): Shape = if (LocalSettingsCards.current) GridCardShape else original

@Composable
internal fun pressedGridCardShape(
    interactionSource: MutableInteractionSource,
    restingCorner: Dp = GridCardCorner,
): RoundedCornerShape {
    val pressed by interactionSource.collectIsPressedAsState()
    val corner by animateDpAsState(
        targetValue = if (pressed) GridCardPressedCorner else restingCorner,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
    )
    return RoundedCornerShape(corner.coerceAtLeast(0.dp))
}

/** 自绘的主题色块、列表行保留自身的布局与点击区域。 */
@Composable
internal fun Modifier.subpageCardFrame(original: Shape): Modifier {
    val shape = subpageCardShape(original)
    val stroke = subpageCardBorder()
    return if (stroke == null) clip(shape) else border(stroke, shape).clip(shape)
}

/** 用于原本直接画在 Surface 上的扩展项；不再在外层叠一张可点击的卡片。 */
@Composable
internal fun SettingsItemSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    listShape: Shape = RoundedCornerShape(20.dp),
    listColor: Color = CustomColors.listItemColors.containerColor,
    content: @Composable () -> Unit,
) {
    if (LocalSettingsCards.current) {
        ExpressiveGridCard(onClick, modifier, settingsCardBorder(), content = content)
    } else {
        Surface(onClick = onClick, modifier = modifier, shape = listShape, color = listColor, content = content)
    }
}

/** IM 助手与设置入口共用卡片轮廓和按压反馈。 */
@Composable
internal fun ExpressiveGridCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    border: BorderStroke? = null,
    restingCorner: Dp = GridCardCorner,
    content: @Composable () -> Unit,
) {
    // 按下时圆角收紧，松手弹回
    val interactionSource = remember { MutableInteractionSource() }

    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = pressedGridCardShape(interactionSource, restingCorner),
        border = border,
        color = MaterialTheme.colorScheme.surfaceContainer,
        interactionSource = interactionSource,
    ) {
        content()
    }
}
