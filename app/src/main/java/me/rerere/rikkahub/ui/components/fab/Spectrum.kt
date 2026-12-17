package me.rerere.rikkahub.ui.components.fab

import androidx.compose.ui.graphics.Color

/** 月之暗面那束白光散开的七色，按弧线上从左到右的顺序。 */
internal val SpectrumColors: List<Color> = listOf(
    Color(0xFFFF5252),
    Color(0xFFFF9100),
    Color(0xFFFFEA00),
    Color(0xFF69F077),
    Color(0xFF18E5E5),
    Color(0xFF448AFF),
    Color(0xFFB388FF),
)

/** 没点亮时描边都是白的，高亮才换成按钮自己的颜色。 */
internal val FabStrokeIdle: Color = Color.White
