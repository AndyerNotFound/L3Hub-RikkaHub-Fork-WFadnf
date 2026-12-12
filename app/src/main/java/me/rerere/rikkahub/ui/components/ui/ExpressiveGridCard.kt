package me.rerere.rikkahub.ui.components.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.unit.dp

internal val GridCardMinWidth = 156.dp
internal val GridCardCorner = 32.dp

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

/** IM 助手与设置入口共用卡片轮廓和按压反馈。 */
@Composable
internal fun ExpressiveGridCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    border: BorderStroke? = null,
    content: @Composable () -> Unit,
) {
    // 按下时圆角收紧，松手弹回
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val corner by animateDpAsState(
        targetValue = if (pressed) 16.dp else GridCardCorner,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
    )

    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(corner),
        border = border,
        color = MaterialTheme.colorScheme.surfaceContainer,
        interactionSource = interactionSource,
    ) {
        content()
    }
}
