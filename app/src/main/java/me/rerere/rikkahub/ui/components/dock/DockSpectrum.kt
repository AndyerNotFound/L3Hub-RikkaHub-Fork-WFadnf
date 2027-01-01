package me.rerere.rikkahub.ui.components.dock

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.lerp

/** 月之暗面那束白光散开的七色，按弧线上从左到右的顺序：首红尾紫。 */
internal val SpectrumColors: List<Color> = listOf(
    Color(0xFFFF5252),
    Color(0xFFFF9100),
    Color(0xFFFFEA00),
    Color(0xFF69F077),
    Color(0xFF18E5E5),
    Color(0xFF448AFF),
    Color(0xFFB388FF),
)

/** 0 是红，1 是紫，中间沿七色线性过渡；整排按钮按位置取色就用它。 */
internal fun spectrumColor(position: Float): Color {
    val scaled = position.coerceIn(0f, 1f) * SpectrumColors.lastIndex
    val index = scaled.toInt().coerceAtMost(SpectrumColors.lastIndex - 1)
    return lerp(SpectrumColors[index], SpectrumColors[index + 1], scaled - index)
}

/** 只画光谱环，露出下层的实色或玻璃圆面。外缘固定，选中时向内填满。 */
internal fun Modifier.spectrumFill(accent: Color, progress: Float): Modifier = drawBehind {
    val outer = size.minDimension / 2f
    val inner = (outer - 2.dp.toPx()) * (1f - progress.coerceIn(0f, 1f))
    if (inner <= 0f) {
        drawCircle(accent)
    } else {
        drawCircle(accent, radius = (outer + inner) / 2f, style = Stroke(outer - inner))
    }
}

@Composable
internal fun spectrumIcon(accent: Color, progress: Float): Color =
    if (progress < 0.65f) MaterialTheme.colorScheme.onSurfaceVariant
    else if (accent.luminance() > 0.179f) Color.Black else Color.White
