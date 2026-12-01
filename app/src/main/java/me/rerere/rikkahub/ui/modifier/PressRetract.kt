package me.rerere.rikkahub.ui.modifier

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Interpolatable
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.datastore.AnimationSpeed
import me.rerere.rikkahub.ui.theme.LocalAnimationSpeed
import me.rerere.rikkahub.ui.theme.motionAnimationsEnabled

/**
 * 「圆角缩回」的弹性曲线：按住时圆角往回缩，松手弹回原位。
 *
 * 阻尼压到 0.5 以下，回弹时会越过目标值再回来 —— 这一下是这条曲线的全部意义。
 * 和三档动画速度同源，关掉动效时直接 snap。曲线不走 `MotionScheme`：
 * 主题层为了保证页面转场「到位就停」，把 scheme 换成了纯 tween，取到的是没有回弹的那条。
 */
@Composable
fun rememberElasticCornerSpec(): FiniteAnimationSpec<Float> {
    if (!motionAnimationsEnabled()) return snap()
    return when (LocalAnimationSpeed.current) {
        AnimationSpeed.SYSTEM -> spring(dampingRatio = 0.42f, stiffness = 640f)
        AnimationSpeed.FAST -> spring(dampingRatio = 0.5f, stiffness = 1100f)
        AnimationSpeed.GENTLE -> spring(dampingRatio = 0.38f, stiffness = 380f)
    }
}

/**
 * 按下时在 [restShape] 与 [pressedShape] 之间做逐角插值，松手弹回。
 *
 * 与同目录另外两个按压件的分工：
 * - [pressScale] 走 `graphicsLayer`，缩放与轮廓都靠图层裁剪；
 * - [rememberShapeByInteraction] 在组合期算出一个 `Shape` 交给调用方画；
 * - 这个直接交出「自己会动的 `Shape`」，交给组件自己的底与裁剪用（`Surface(shape = ...)`、
 *   `ListItemShapes(shape = ...)`）。底是组件按这个形状画的，所以缩回真的看得见 ——
 *   只叠一层裁剪看不出来：圆角变小意味着面积变大，裁不出任何变化。
 *
 * 进度在 [Shape.createOutline] 里读：那一趟在绘制期，数值一变只重画这一层，不重组。
 * 过冲是允许的（`Interpolatable` 的 t 可以越过 0..1），圆角负值由 `RoundedCornerShape.lerp`
 * 夹回 0，不会画出反向圆角。
 *
 * 不做「边角动画节流」：那是给选中 / 悬停这类会连点的轮廓用的，按下与松手是一对，
 * 掐掉松手那一下会让按钮停在缩回状态。
 */
@Composable
fun rememberPressRetractShape(
    restShape: CornerBasedShape,
    pressedShape: CornerBasedShape,
    interactionSource: InteractionSource?,
    enabled: Boolean = true,
): Shape {
    if (!enabled || interactionSource == null) return restShape
    val spec = rememberElasticCornerSpec()
    val progress = remember { Animatable(0f) }

    LaunchedEffect(interactionSource, spec) {
        coroutineScope {
            val presses = mutableSetOf<PressInteraction.Press>()
            interactionSource.interactions.collect { interaction ->
                val changed = when (interaction) {
                    is PressInteraction.Press -> presses.add(interaction)
                    is PressInteraction.Release -> presses.remove(interaction.press)
                    is PressInteraction.Cancel -> presses.remove(interaction.press)
                    else -> false
                }
                // 每次变化都重新起一段：新的一段会接管旧的那条动画
                if (changed) {
                    launch { progress.animateTo(if (presses.isEmpty()) 0f else 1f, spec) }
                }
            }
        }
    }

    return remember(restShape, pressedShape, progress) {
        RetractShape(restShape, pressedShape, progress)
    }
}

/** [restShape] 与 [pressedShape] 按 [progress] 逐角插值出来的形状。 */
private class RetractShape(
    private val restShape: CornerBasedShape,
    private val pressedShape: CornerBasedShape,
    private val progress: Animatable<Float, *>,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val t = progress.value
        if (t == 0f) return restShape.createOutline(size, layoutDirection, density)
        // 弹过头时 t 会越过 1，这里照样让它过 —— 越过去的那一下才是回弹
        val morphed = Interpolatable.lerp(restShape, pressedShape, t) as? CornerBasedShape
            ?: return restShape.createOutline(size, layoutDirection, density)
        return morphed.createOutline(size, layoutDirection, density)
    }
}
