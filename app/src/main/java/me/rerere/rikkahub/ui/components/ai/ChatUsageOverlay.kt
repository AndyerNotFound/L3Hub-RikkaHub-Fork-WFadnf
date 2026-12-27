package me.rerere.rikkahub.ui.components.ai

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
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

internal val UsageStripHeight = 96.dp

internal fun usageStripOffsetYPx(targetTopPx: Float, stripHeightPx: Int, containerOriginYPx: Float): Int =
    (targetTopPx - stripHeightPx - containerOriginYPx).roundToInt()

internal fun usageStripOffsetXPx(targetLeftPx: Float, containerOriginXPx: Float): Int =
    (targetLeftPx - containerOriginXPx).roundToInt()

internal fun FabUsage?.hasReadings() = this != null && (stats != null || fraction != null)

// 两侧共享一个时钟。不能把编辑器动画前 40% 当成整段淡出，低帧率下可能只有两三帧。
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
    val last = remember { arrayOfNulls<FabUsage>(1) }
    if (visible && usage != null) SideEffect { last[0] = usage }
    val shown = if (visible) usage else last[0]
    if (shown == null) return
    val settled by remember(opacity) { derivedStateOf { opacity.value >= 1f } }
    val interactive = visible && settled && anchor?.expansion == 1f
    // 外框底边精确贴在实测外壳顶边，内部 bottom=8dp 留出与输入栏的净间距（总占位仍为 UsageStripHeight）。
    // 切页淡出时沿用最后一份外壳矩形，不跟随新页面锚点跳动。
    val density = LocalDensity.current
    var windowOrigin by remember { mutableStateOf(Offset.Zero) }
    var containerOrigin by remember { mutableStateOf(Offset.Zero) }
    val lastBounds = remember { FloatArray(4) }
    val stripHeightPx = with(density) { UsageStripHeight.roundToPx() }
    Box(modifier.fillMaxSize().onGloballyPositioned {
        windowOrigin = it.positionInWindow()
        containerOrigin = it.positionInRoot()
    }) {
        val cardMaxWidthPx = with(density) { 420.dp.roundToPx() }
        Box(
            Modifier
                .absoluteOffset {
                    val current = anchor?.surfaceBounds
                    if (visible && current != null && current.width > 0f) {
                        lastBounds[0] = current.left
                        lastBounds[1] = current.top
                        lastBounds[2] = current.width
                        lastBounds[3] = 1f
                    }
                    if (lastBounds[3] == 0f) return@absoluteOffset IntOffset.Zero
                    val cardWidth = lastBounds[2].roundToInt().coerceAtMost(cardMaxWidthPx)
                    val left = lastBounds[0] + (lastBounds[2] - cardWidth) / 2f
                    IntOffset(
                        x = usageStripOffsetXPx(left - windowOrigin.x, containerOrigin.x),
                        y = usageStripOffsetYPx(lastBounds[1] - windowOrigin.y, stripHeightPx, containerOrigin.y),
                    )
                }
                .layout { measurable, constraints ->
                    val w = lastBounds[2].roundToInt()
                        .coerceIn(0, constraints.maxWidth)
                        .coerceAtMost(cardMaxWidthPx)
                    val child = measurable.measure(
                        constraints.copy(minWidth = w, maxWidth = w, minHeight = stripHeightPx, maxHeight = stripHeightPx),
                    )
                    layout(w, stripHeightPx) { child.place((w - child.width) / 2, 0) }
                }
                .graphicsLayer { alpha = opacity.value }
                .then(if (interactive) Modifier else Modifier.clearAndSetSemantics {}),
        ) {
            Box(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp)) {
                ContextUsageMeter(shown, interactive = interactive)
            }
        }
    }
}
