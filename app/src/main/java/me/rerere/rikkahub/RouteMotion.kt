package me.rerere.rikkahub

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.navigation3.ui.NavDisplay

private fun routeFade() = fadeIn() togetherWith fadeOut()

// 只共享配置，每次创建独立的 ContentTransform，避免跨转场共享可变的层级和尺寸配置。
internal val chatRouteTransitions = NavDisplay.transitionSpec { routeFade() } +
    NavDisplay.popTransitionSpec { routeFade() } +
    NavDisplay.predictivePopTransitionSpec { routeFade() }

internal fun routeEnter(isRoot: Boolean): ContentTransform = if (isRoot) {
    routeFade()
} else {
    slideInHorizontally { it } togetherWith
        slideOutHorizontally { -it / 2 } + scaleOut(targetScale = 0.7f) + fadeOut()
}

internal fun routeReturn(): ContentTransform =
    slideInHorizontally { -it / 2 } + scaleIn(initialScale = 0.7f) + fadeIn() togetherWith
        slideOutHorizontally { it }
