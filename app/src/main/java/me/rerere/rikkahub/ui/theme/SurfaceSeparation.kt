package me.rerere.rikkahub.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.math.pow

/** 容器与页面底色的对比度达到这个比值时，纯靠色阶即可分开，不再叠加描边。 */
internal const val TONAL_SEPARATION_MIN = 1.20

/** 需要描边时，描边色与页面底色的对比度下限；低于它则换用更强的 border 槽。 */
internal const val BORDER_VISIBILITY_MIN = 1.35

/** sRGB 单通道线性化（WCAG 2.x）。 */
private fun srgbToLinear(channel: Float): Double {
    val c = channel.toDouble().coerceIn(0.0, 1.0)
    return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
}

/** WCAG 相对亮度（按不透明处理；半透明色先用 [compositeOver] 叠到背景上）。 */
internal fun relativeLuminance(color: Color): Double =
    0.2126 * srgbToLinear(color.red) +
        0.7152 * srgbToLinear(color.green) +
        0.0722 * srgbToLinear(color.blue)

/** 把 [foreground] 按 source-over 叠到 [background] 上，返回不透明颜色。 */
internal fun compositeOver(background: Color, foreground: Color): Color {
    val alpha = foreground.alpha.coerceIn(0f, 1f)
    if (alpha >= 1f) return foreground.copy(alpha = 1f)
    if (alpha <= 0f) return background.copy(alpha = 1f)
    val inv = 1f - alpha
    return Color(
        red = foreground.red * alpha + background.red * inv,
        green = foreground.green * alpha + background.green * inv,
        blue = foreground.blue * alpha + background.blue * inv,
        alpha = 1f,
    )
}

/** WCAG 对比度比值（1.0 表示同色）；半透明前景先叠到背景上再算。 */
internal fun contrastRatio(foreground: Color, background: Color): Double {
    val bg = background.copy(alpha = 1f)
    val fg = compositeOver(bg, foreground)
    val l1 = relativeLuminance(fg)
    val l2 = relativeLuminance(bg)
    return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
}

/**
 * 卡片 / 选项行与页面底的边界色决策：
 * 1. 容器与页面底色的色阶对比已达 [TONAL_SEPARATION_MIN]：不画描边，纯靠色阶分开；
 * 2. 色阶太弱或同色（含 AMOLED 全黑）：补描边，优先 outlineVariant，太浅再借位置槽 border（默认 outline）；
 * 3. 两个候选都低于 [BORDER_VISIBILITY_MIN] 时取其中与背景对比更强的一个，避免同色槽位画出隐形边。
 */
internal fun resolveSeparationBorderColor(
    container: Color,
    background: Color,
    outlineVariant: Color,
    borderSlot: Color,
): Color? {
    val bg = background.copy(alpha = 1f)
    val surface = compositeOver(bg, container)
    if (contrastRatio(surface, bg) >= TONAL_SEPARATION_MIN) return null

    val candidates = listOf(outlineVariant, borderSlot)
    for (candidate in candidates) {
        val opaque = compositeOver(bg, candidate)
        if (contrastRatio(opaque, bg) >= BORDER_VISIBILITY_MIN) return opaque
    }
    return candidates
        .map { compositeOver(bg, it) }
        .maxByOrNull { contrastRatio(it, bg) }
}

/** 读主题 outlineVariant 与位置槽 border（用户调色板覆盖仍生效），为 [containerColor] 计算自适应细描边。 */
@Composable
internal fun separationBorder(
    containerColor: Color,
    background: Color = LocalUiSlots.current.pageBackground,
): BorderStroke? {
    val outlineVariant = MaterialTheme.colorScheme.outlineVariant
    val borderSlot = LocalUiSlots.current.border
    return remember(containerColor, background, outlineVariant, borderSlot) {
        resolveSeparationBorderColor(containerColor, background, outlineVariant, borderSlot)
            ?.let { BorderStroke(width = 1.dp, color = it) }
    }
}
