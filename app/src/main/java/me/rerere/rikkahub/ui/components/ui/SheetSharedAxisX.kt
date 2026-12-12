package me.rerere.rikkahub.ui.components.ui

import android.content.Context
import android.view.ContextThemeWrapper
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Easing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import com.google.android.material.motion.MotionUtils
import me.rerere.rikkahub.ui.theme.rememberSlideSpec
import com.google.android.material.R as MaterialR

// MaterialSharedAxis 默认距离为 30dp；库里的同名 dimen 是私有资源，不能直接引用。
private val SharedAxisDistance = 30.dp
private const val FadeThroughThreshold = 0.35f

internal fun sharedAxisXEasing(context: Context): Easing {
    val interpolator = MotionUtils.resolveThemeInterpolator(
        ContextThemeWrapper(context, MaterialR.style.Theme_Material3_DayNight_NoActionBar),
        MaterialR.attr.motionEasingEmphasizedInterpolator,
        FastOutSlowInInterpolator(),
    )
    return Easing { interpolator.getInterpolation(it) }
}

internal fun sharedAxisXEnterEasing(easing: Easing): Easing = Easing { fraction ->
    ((easing.transform(fraction) - FadeThroughThreshold) / (1f - FadeThroughThreshold))
        .coerceIn(0f, 1f)
}

internal fun sharedAxisXExitEasing(easing: Easing): Easing = Easing { fraction ->
    (easing.transform(fraction) / FadeThroughThreshold).coerceIn(0f, 1f)
}

/**
 * 固定视口内的 Material X 同轴转场，不是整页横滑。
 *
 * 位移距离、强调曲线与淡入淡出分界沿用 MaterialSharedAxis / FadeThroughProvider，
 * 时长和关闭动效沿用应用设置。新旧内容沿同一方向短移，先退后入，避免文字叠在一起。
 * 调用方用 [indexOf] 指明顺序，并保证内容填满同一视口；尺寸不参与转场。
 */
@Composable
internal fun <T> SheetSharedAxisX(
    page: T,
    indexOf: (T) -> Int,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit,
) {
    val context = LocalContext.current
    val easing = remember(context) { sharedAxisXEasing(context) }
    val enterEasing = remember(easing) { sharedAxisXEnterEasing(easing) }
    val exitEasing = remember(easing) { sharedAxisXExitEasing(easing) }
    val distancePx = with(LocalDensity.current) { SharedAxisDistance.roundToPx() }
    val layoutDirection = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val slideSpec = rememberSlideSpec<IntOffset>(easing = easing)
    val enterSpec = rememberSlideSpec<Float>(easing = enterEasing)
    val exitSpec = rememberSlideSpec<Float>(easing = exitEasing)

    AnimatedContent(
        targetState = page,
        modifier = modifier.clipToBounds(),
        contentAlignment = Alignment.TopStart,
        transitionSpec = {
            val direction = if (indexOf(targetState) > indexOf(initialState)) 1 else -1
            val offset = distancePx * direction * layoutDirection
            ((slideInHorizontally(slideSpec) { offset } + fadeIn(enterSpec)) togetherWith
                (slideOutHorizontally(slideSpec) { -offset } + fadeOut(exitSpec)))
                .using(null)
        },
        label = "SheetSharedAxisX",
    ) { current ->
        content(current)
    }
}
