package me.rerere.rikkahub

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.IntOffset
import androidx.navigation3.ui.NavDisplay
import me.rerere.rikkahub.ui.pages.setting.isSettingsSidebarDestination
import me.rerere.rikkahub.ui.pages.setting.settingsSidebarSwitchForward
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberOffsetSpec
import me.rerere.rikkahub.ui.theme.rememberSlideSpec
import me.rerere.rikkahub.ui.theme.rememberSpatialSpec

/** 页面转场取用的三档 spec：在组合层读好，转场 lambda 里只搬结果。 */
internal data class RouteMotionSpecs(
    val effects: FiniteAnimationSpec<Float>,
    val offset: FiniteAnimationSpec<IntOffset>,
    val spatial: FiniteAnimationSpec<Float>,
)

@Composable
internal fun rememberRouteMotionSpecs(): RouteMotionSpecs {
    val effects = rememberEffectsSpec<Float>()
    val offset = rememberOffsetSpec()
    val spatial = rememberSpatialSpec<Float>()
    return remember(effects, offset, spatial) { RouteMotionSpecs(effects, offset, spatial) }
}

internal fun routeFade(specs: RouteMotionSpecs): ContentTransform =
    fadeIn(specs.effects) togetherWith fadeOut(specs.effects)

// 只共享配置，每次创建独立的 ContentTransform，避免跨转场共享可变的层级和尺寸配置。
internal fun chatRouteTransitions(specs: RouteMotionSpecs): Map<String, Any> {
    fun fade(): ContentTransform = routeFade(specs)
    return NavDisplay.transitionSpec { fade() } +
        NavDisplay.popTransitionSpec { fade() } +
        NavDisplay.predictivePopTransitionSpec { fade() }
}

@Composable
internal fun rememberChatRouteTransitions(): Map<String, Any> {
    val specs = rememberRouteMotionSpecs()
    return remember(specs) { chatRouteTransitions(specs) }
}

internal fun routeEnter(isRoot: Boolean, specs: RouteMotionSpecs): ContentTransform = if (isRoot) {
    routeFade(specs)
} else {
    slideInHorizontally(specs.offset) { it } togetherWith
        (slideOutHorizontally(specs.offset) { -it / 2 } +
            scaleOut(specs.spatial, targetScale = 0.7f) +
            fadeOut(specs.effects))
}

internal fun routeReturn(specs: RouteMotionSpecs): ContentTransform =
    (slideInHorizontally(specs.offset) { -it / 2 } +
        scaleIn(specs.spatial, initialScale = 0.7f) +
        fadeIn(specs.effects)) togetherWith
        slideOutHorizontally(specs.offset) { it }

private val SettingsPagePushEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/** 推页不用会过冲的默认空间弹簧；沿用动画档位时长与「关闭动效即 snap」策略。 */
@Composable
internal fun rememberSettingsPagePushSpec(): FiniteAnimationSpec<IntOffset> =
    rememberSlideSpec(easing = SettingsPagePushEasing)

/**
 * OpenAGW 侧边栏切页：两页同时纵向推换，往下切向上推、往上切向下推；不做两阶段空场，也不叠大小动画。
 */
internal fun settingsPagePush(
    forward: Boolean,
    offset: FiniteAnimationSpec<IntOffset>,
): ContentTransform = slideInVertically(offset) { full -> if (forward) full else -full } togetherWith
    slideOutVertically(offset) { full -> if (forward) -full else full }

/**
 * 只有「栈底被替换为侧边栏直达页」（targetHasPreviousEntries=false）才算侧边栏切页；
 * 普通下钻和返回仍走原有水平转场。纯函数，供 NavDisplay 一次转场里的多次 spec 查询安全复用。
 */
internal fun settingsSidebarSceneSwitchForward(
    fromKey: Any?,
    toKey: Any?,
    targetHasPreviousEntries: Boolean,
): Boolean? {
    if (targetHasPreviousEntries) return null
    val from = fromKey as? Screen ?: return null
    val to = toKey as? Screen ?: return null
    if (from == to || !isSettingsSidebarDestination(to)) return null
    return settingsSidebarSwitchForward(from, to)
}
