package me.rerere.rikkahub.ui.components.ai

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlin.math.roundToInt
import me.rerere.rikkahub.ui.components.dock.LocalDock
import me.rerere.rikkahub.ui.components.dock.LocalFabRoute
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import me.rerere.rikkahub.ui.theme.rememberFixedSpec

private class UsageFrame {
    var usage: FabUsage? = null
    var bounds = Rect.Zero
}

internal fun usageStripOffsetYPx(targetTopPx: Float, stripHeightPx: Int, containerOriginYPx: Float): Int =
    (targetTopPx - stripHeightPx - containerOriginYPx).roundToInt()

internal fun usageStripOffsetXPx(targetLeftPx: Float, containerOriginXPx: Float): Int =
    (targetLeftPx - containerOriginXPx).roundToInt()

internal fun FabUsage?.hasReadings() = this != null && (stats != null || fraction != null)

// 读数与进度条共享一个时钟。不能把编辑器动画前 40% 当成整段淡出，低帧率下可能只有两三帧。
@Composable
internal fun rememberUsageAlpha(visible: Boolean, generation: Int): State<Float> {
    val target = if (visible) 1f else 0f
    if (!LocalAnimationsEnabled.current) return rememberUpdatedState(target)
    val opacity = remember(generation) { Animatable(0f) }
    val spec = rememberFixedSpec<Float>(160, LinearEasing)
    LaunchedEffect(opacity, target) { opacity.animateTo(target, spec) }
    return opacity.asState()
}

@Composable
internal fun ChatUsageOverlay(modifier: Modifier = Modifier) {
    val usage = LocalFabUsage.current
    val appFab = LocalDock.current
    val route = LocalFabRoute.current
    val composer = if (appFab.isCurrentRoute(route)) appFab.active?.composer else null
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    // PAUSE 时从当前帧淡出。STOP 后系统可能在半途冻结帧时钟，返回不能沿用旧帧的透明度。
    var generation by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { generation++ }
    val anchor = appFab.active?.anchor
    val visible = usage.hasReadings() && lifecycle == Lifecycle.State.RESUMED &&
        composer?.expanded == false && anchor?.wheelActive == false
    val opacity = rememberUsageAlpha(visible, generation)
    val mounted by remember(opacity) { derivedStateOf { opacity.value > 0f } }
    if (!visible && !mounted) return

    // 淡出时保留最后一份读数；禁用点击和无障碍入口，透明后一起释放。
    val last = remember { UsageFrame() }
    if (visible && usage != null) SideEffect { last.usage = usage }
    val shown = if (visible) usage else last.usage
    if (shown == null) return
    val settled by remember(opacity) { derivedStateOf { opacity.value >= 1f } }
    val interactive = visible && settled && anchor?.expansion == 1f
    // 只在可见时跟随当前聊天的外壳，切页淡出时复用最后一帧，不能借用新页面的锚点。
    Box(
        modifier.fillMaxSize()
            .layout { measurable, constraints ->
                val current = if (visible) anchor?.surfaceBounds else null
                val bounds = current?.takeUnless { it.isEmpty } ?: last.bounds
                val width = bounds.width.roundToInt().coerceIn(0, constraints.maxWidth)
                // Dock 可能在预测量和实际测量之间才发布坐标。零宽时只跳过放置，
                // 不能漏测子树，否则实际放置会读取不存在的 Lookahead 测量结果。
                val strip = measurable.measure(
                    if (width == 0) Constraints.fixed(0, 0)
                    else constraints.copy(minWidth = width, maxWidth = width, minHeight = 0),
                )
                if (!isLookingAhead && visible && width > 0) {
                    last.bounds = bounds
                    anchor?.usageHeightPx = strip.height
                }
                layout(constraints.maxWidth, constraints.maxHeight) placeStrip@{
                    if (width == 0) return@placeStrip
                    // 两个原点都在窗口坐标系中；物理左边距无需在 RTL 下再镜像。
                    val origin = coordinates?.positionInWindow() ?: return@placeStrip
                    strip.place(
                        x = usageStripOffsetXPx(bounds.left, origin.x),
                        y = usageStripOffsetYPx(bounds.top, strip.height, origin.y),
                    )
                }
            }
            .graphicsLayer { alpha = opacity.value }
            .then(if (interactive) Modifier else Modifier.clearAndSetSemantics {})
            .padding(bottom = 8.dp),
    ) {
        ContextUsageMeter(shown, interactive = interactive)
    }
}
