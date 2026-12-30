package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.LayoutDirection

// 同一条横轴：右滑到地图，左滑到任务树，两边都直接返回消息。
internal enum class ChatPageView(val offset: Float = 0f) {
    Messages, Reading, Map(-1f), TaskTree(1f);

    val showsPreview: Boolean get() = offset != 0f

    fun back(): ChatPageView = Messages
}

// 输入栏和消息必须使用同一个图层变换，不能各自启动动画。
internal fun Modifier.messagePageMotion(progress: Animatable<Float, *>, direction: LayoutDirection) =
    graphicsLayer {
        val p = progress.value.coerceIn(-1f, 1f)
        translationX = p * size.width * if (direction == LayoutDirection.Rtl) 1f else -1f
        alpha = 1f - kotlin.math.abs(p) * 0.4f
    }

private val PreviewSwipeSpec = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 500f)

@Composable
internal fun rememberPreviewSwipeProgress(view: ChatPageView): Animatable<Float, *> {
    val progress = remember { Animatable(view.offset) }
    LaunchedEffect(view.offset) {
        if (progress.value != view.offset) progress.animateTo(view.offset, PreviewSwipeSpec)
    }
    return progress
}
