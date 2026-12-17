package me.rerere.rikkahub.ui.pages.stats

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberOffsetSpec

/**
 * 数值原地滚动到新值，卡片本身不换位、不重建。
 * 第一次组合直接落在目标值上，之后数据变化才从当前值缓动过去。
 */
@Composable
internal fun AnimatedCounterText(
    value: Float,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    maxLines: Int = 1,
    format: (Float) -> String,
) {
    val animated = remember { Animatable(value) }
    var initialized by remember { mutableStateOf(false) }
    LaunchedEffect(value) {
        if (!initialized) {
            initialized = true
            animated.snapTo(value)
        } else {
            animated.animateTo(
                targetValue = value,
                animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
            )
        }
    }
    Text(
        text = format(animated.value),
        modifier = modifier,
        style = style,
        color = color,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/** 非数值文本的刷新过渡：旧文本向上退出，新文本从下方滚入。 */
@Composable
internal fun AnimatedRefreshText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Ellipsis,
) {
    val offsetSpec = rememberOffsetSpec()
    val effectsSpec = rememberEffectsSpec<Float>()
    AnimatedContent(
        targetState = text,
        modifier = modifier,
        transitionSpec = {
            (slideInVertically(offsetSpec) { it / 4 } + fadeIn(effectsSpec)) togetherWith
                (slideOutVertically(offsetSpec) { -it / 4 } + fadeOut(effectsSpec))
        },
        label = "statTextRefresh",
    ) { current ->
        Text(
            text = current,
            style = style,
            color = color,
            maxLines = maxLines,
            overflow = overflow,
        )
    }
}
