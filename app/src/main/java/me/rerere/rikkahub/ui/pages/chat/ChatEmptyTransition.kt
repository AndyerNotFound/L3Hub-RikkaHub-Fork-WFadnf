package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import kotlin.math.roundToInt
import kotlin.uuid.Uuid
import me.rerere.rikkahub.ui.theme.rememberSlideSpec

// 0 = 空态，1 = 贴底。只在端点重组；中间帧留给测量和绘制阶段。
internal class ChatEmptyTransition(private val progress: State<Float>) {
    val fraction get() = progress.value
    val atBottom by derivedStateOf { fraction == 1f }
    val showLastFrame by derivedStateOf { fraction > 0.5f }
}

@Composable
internal fun rememberChatEmptyTransition(hasMessages: Boolean, animated: Boolean): ChatEmptyTransition {
    // 关闭动画时重置初值，不让旧进度再绘制一帧。反向时则从当前位置续播。
    return key(animated, !animated && hasMessages) {
        val progress = animateFloatAsState(
            targetValue = if (hasMessages) 1f else 0f,
            animationSpec = rememberSlideSpec(animated = animated, easing = FastOutSlowInEasing),
            label = "chatEmptyTransition",
        )
        remember(progress) { ChatEmptyTransition(progress) }
    }
}

internal fun inputLiftPx(emptyLift: Float, keyboardLift: Float, fraction: Float): Float {
    val start = minOf(emptyLift, keyboardLift)
    return (start + (keyboardLift - start) * fraction).roundToInt().toFloat()
}

// 删空立即卸载列表（包括手势、语义和副作用），只淡出同一会话最后一次绘制的图层。
@Composable
internal fun ChatMessageLayer(
    conversationId: Uuid,
    hasMessages: Boolean,
    transition: ChatEmptyTransition,
    animated: Boolean,
    content: @Composable () -> Unit,
) {
    if (!hasMessages && (!animated || !transition.showLastFrame)) return
    val layer = if (animated) key(conversationId) { rememberGraphicsLayer() } else null
    val modifier = if (layer == null) Modifier else Modifier.drawWithContent {
        if (hasMessages) layer.record { this@drawWithContent.drawContent() }
        layer.alpha = if (hasMessages) 1f else (transition.fraction * 2f - 1f).coerceIn(0f, 1f)
        drawLayer(layer)
    }
    Box(Modifier.fillMaxSize().then(modifier)) {
        if (hasMessages) content()
    }
}
