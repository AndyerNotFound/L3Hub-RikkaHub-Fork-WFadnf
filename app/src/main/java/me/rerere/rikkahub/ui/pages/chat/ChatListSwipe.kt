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

internal enum class ChatPageView {
    Messages, Reading, Map, TaskTree;

    val showsPreview: Boolean get() = this == Map || this == TaskTree

    fun back(): ChatPageView = when (this) {
        TaskTree -> Map
        Map, Reading, Messages -> Messages
    }

    fun forLayout(threePane: Boolean): ChatPageView =
        if (threePane && this == TaskTree) Map else this
}

// 输入栏和消息必须使用同一个图层变换，不能各自启动动画。
internal fun Modifier.messagePageMotion(progress: Animatable<Float, *>, direction: LayoutDirection) =
    graphicsLayer {
        val p = progress.value.coerceIn(0f, 1f)
        translationX = p * size.width * if (direction == LayoutDirection.Rtl) 1f else -1f
        alpha = if (p == 1f) 0f else 1f - p * 0.4f
    }

private val PreviewSwipeSpec = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 500f)

/**
 * 概览页露出的比例，0 是聊天页，1 是概览页。
 * 页面切换时动画过去；拖动进度由页面视图切换驱动。
 */
@Composable
internal fun rememberPreviewSwipeProgress(previewMode: Boolean): Animatable<Float, *> {
    val progress = remember { Animatable(if (previewMode) 1f else 0f) }
    LaunchedEffect(previewMode) {
        val target = if (previewMode) 1f else 0f
        // 松手时手势已经带着速度动画到目标了，这里不要再打断它
        if (progress.targetValue != target || (!progress.isRunning && progress.value != target)) {
            progress.animateTo(target, PreviewSwipeSpec)
        }
    }
    return progress
}
