package me.rerere.rikkahub.ui.pages.assistant

import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigation3.ui.NavDisplay
import me.rerere.rikkahub.ui.context.LocalSharedTransitionScope
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberSpatialSpec

internal val AssistantCardCorner = 20.dp

/** 仅由 IM 卡片的编辑按钮进入时使用，兼容首页与聊天并排的场景。 */
@Composable
internal fun rememberAssistantDetailTransitions(): Map<String, Any> {
    val effects = rememberEffectsSpec<Float>()
    return remember(effects) {
        fun transform() = fadeIn(effects) togetherWith fadeOut(effects)
        NavDisplay.transitionSpec { transform() } +
            NavDisplay.popTransitionSpec { transform() } +
            NavDisplay.predictivePopTransitionSpec { transform() }
    }
}

/** 卡片和详情页整体配对，不另建窗口或为头像注册第二个共享元素。 */
@Composable
internal fun Modifier.assistantCardBounds(id: String): Modifier {
    if (!LocalAnimationsEnabled.current) return this
    val spatial = rememberSpatialSpec<Rect>()
    val effects = rememberEffectsSpec<Float>()
    return with(LocalSharedTransitionScope.current) {
        sharedBounds(
            sharedContentState = rememberSharedContentState("assistant.card.$id"),
            animatedVisibilityScope = LocalNavAnimatedContentScope.current,
            enter = fadeIn(effects),
            exit = fadeOut(effects),
            boundsTransform = BoundsTransform { _, _ -> spatial },
            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.Crop),
            clipInOverlayDuringTransition = OverlayClip(RoundedCornerShape(AssistantCardCorner)),
        )
    }
}
