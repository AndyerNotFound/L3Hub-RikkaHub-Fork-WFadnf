package me.rerere.rikkahub.ui.views.chat

import android.content.res.ColorStateList
import android.graphics.Color
import com.google.android.material.button.MaterialButton
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * Immutable colours supplied by the existing Kotlin theme, not a second preference store.
 * Material Views and the remaining Compose content must render the same active palette.
 *
 * 字段一律 `@JvmField`：读它的还有一批 Java View（[NativeChatComposer]、
 * [NativeHomeAdapter] 等）。那批迁回 Kotlin 之后可以改成普通 `val`。
 */
class NativeChatTheme(
    @JvmField val primary: Int,
    @JvmField val onPrimary: Int,
    @JvmField val primaryContainer: Int,
    @JvmField val onPrimaryContainer: Int,
    @JvmField val secondaryContainer: Int,
    @JvmField val onSecondaryContainer: Int,
    @JvmField val tertiaryContainer: Int,
    @JvmField val onTertiaryContainer: Int,
    @JvmField val surface: Int,
    @JvmField val onSurface: Int,
    @JvmField val onSurfaceVariant: Int,
    @JvmField val surfaceContainer: Int,
    @JvmField val surfaceContainerLow: Int,
    @JvmField val surfaceContainerHigh: Int,
    @JvmField val surfaceContainerHighest: Int,
    @JvmField val outline: Int,
    @JvmField val outlineVariant: Int,
    @JvmField val error: Int,
    @JvmField val errorContainer: Int,
    @JvmField val onErrorContainer: Int,
    /**
     * 抬升色的基色。[surfaceAtElevation] 就是拿它按透明度压到 surface 上。
     *
     * 原版侧栏的「当前会话」高亮不是 surfaceContainerHigh，而是
     * `surfaceColorAtElevation(8.dp)` —— 两者在自定义调色板下差别明显，
     * 所以这里要把 tint 一起带过来自己算。
     */
    @JvmField val surfaceTint: Int,
    /**
     * 「这条会话正在跑」的小圆点。
     *
     * 原版取 `MaterialTheme.extendColors.green6`，不在 colorScheme 里，
     * 所以单独带一份进来。
     */
    @JvmField val runningIndicator: Int,
) {

    /**
     * 抬升后的表面色，对齐 Compose 的 `ColorScheme.surfaceColorAtElevation`。
     *
     * 公式来自 M3：`alpha = (4.5 * ln(elevation + 1) + 2) / 100`，
     * 再把 surfaceTint 以这个透明度叠到 surface 上。原版侧栏的选中高亮用的是 8dp，
     * 算出来约 11.9% —— 比 surfaceContainerHigh 更淡，而且跟着用户的主色走。
     */
    fun surfaceAtElevation(elevationDp: Float): Int {
        if (elevationDp <= 0f) return surface
        val alpha = (4.5 * ln(elevationDp + 1.0) + 2.0) / 100.0
        return compositeOver(surfaceTint, alpha, surface)
    }

    /**
     * 把 XML 主题里的 `?attr/colorXxx` 映射到运行期调色板。
     *
     * 原生 View 是用 `Theme.L3Hub.NativeChat` 这个静态主题 inflate 的，那套配色是
     * Material3 的 baseline 紫灰，跟用户在 Compose 里选的 palette 无关。所以凡是读
     * `?attr/color*` 的地方都要经过这里换一遍，否则同一个界面里会出现两套颜色。
     *
     * 不认识的 attr 返回 [fallback]，调用方拿它当「回落到静态主题」的出口。
     */
    fun colorFor(attr: Int, fallback: Int): Int = when (attr) {
        // colorPrimary 是 appcompat 定义的 attr，Material 库没有自己的一份
        androidx.appcompat.R.attr.colorPrimary -> primary
        com.google.android.material.R.attr.colorOnPrimary -> onPrimary
        com.google.android.material.R.attr.colorPrimaryContainer -> primaryContainer
        com.google.android.material.R.attr.colorOnPrimaryContainer -> onPrimaryContainer
        com.google.android.material.R.attr.colorSecondaryContainer -> secondaryContainer
        com.google.android.material.R.attr.colorOnSecondaryContainer -> onSecondaryContainer
        com.google.android.material.R.attr.colorTertiaryContainer -> tertiaryContainer
        com.google.android.material.R.attr.colorOnTertiaryContainer -> onTertiaryContainer
        com.google.android.material.R.attr.colorSurface -> surface
        com.google.android.material.R.attr.colorOnSurface -> onSurface
        com.google.android.material.R.attr.colorOnSurfaceVariant -> onSurfaceVariant
        com.google.android.material.R.attr.colorSurfaceContainer -> surfaceContainer
        com.google.android.material.R.attr.colorSurfaceContainerLow -> surfaceContainerLow
        com.google.android.material.R.attr.colorSurfaceContainerHigh -> surfaceContainerHigh
        com.google.android.material.R.attr.colorSurfaceContainerHighest -> surfaceContainerHighest
        com.google.android.material.R.attr.colorOutline -> outline
        com.google.android.material.R.attr.colorOutlineVariant -> outlineVariant
        androidx.appcompat.R.attr.colorError -> error
        com.google.android.material.R.attr.colorErrorContainer -> errorContainer
        com.google.android.material.R.attr.colorOnErrorContainer -> onErrorContainer
        else -> fallback
    }

    fun tintIconButton(button: MaterialButton) = tint(button, Color.TRANSPARENT, onSurfaceVariant)

    fun tintFilledButton(button: MaterialButton) = tint(button, primary, onPrimary)

    fun tintTonalButton(button: MaterialButton) = tint(button, primaryContainer, onPrimaryContainer)

    private fun tint(button: MaterialButton, container: Int, content: Int) {
        button.backgroundTintList = states(container, withAlpha(onSurface, 0.12f))
        val foreground = states(content, withAlpha(onSurface, 0.38f))
        button.setTextColor(foreground)
        button.iconTint = foreground
        button.rippleColor = ColorStateList.valueOf(withAlpha(content, 0.12f))
    }

    private companion object {

        /** [foreground] 以 alpha 叠在 [background] 上（背景不透明）。 */
        fun compositeOver(foreground: Int, alpha: Double, background: Int): Int {
            val r = (channel(foreground, 16) * alpha + channel(background, 16) * (1 - alpha)).roundToInt()
            val g = (channel(foreground, 8) * alpha + channel(background, 8) * (1 - alpha)).roundToInt()
            val b = (channel(foreground, 0) * alpha + channel(background, 0) * (1 - alpha)).roundToInt()
            return 0xFF000000.toInt() or (clamp(r) shl 16) or (clamp(g) shl 8) or clamp(b)
        }

        fun channel(color: Int, shift: Int): Int = (color shr shift) and 0xFF

        fun clamp(value: Int): Int = value.coerceIn(0, 255)

        fun states(enabled: Int, disabled: Int): ColorStateList = ColorStateList(
            arrayOf(
                intArrayOf(-android.R.attr.state_enabled),
                intArrayOf(),
            ),
            intArrayOf(disabled, enabled),
        )

        fun withAlpha(color: Int, alpha: Float): Int =
            (color and 0x00ffffff) or ((Color.alpha(color) * alpha).roundToInt() shl 24)
    }
}
