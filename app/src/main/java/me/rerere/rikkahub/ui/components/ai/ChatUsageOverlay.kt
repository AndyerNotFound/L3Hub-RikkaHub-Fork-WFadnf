package me.rerere.rikkahub.ui.components.ai

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import me.rerere.rikkahub.ui.components.fab.FabDockOffset
import me.rerere.rikkahub.ui.components.fab.LocalAppFab
import me.rerere.rikkahub.ui.components.fab.LocalFabRoute
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import me.rerere.rikkahub.ui.theme.rememberFixedSpec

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
    val appFab = LocalAppFab.current
    val route = LocalFabRoute.current
    val composer = if (appFab.isCurrentRoute(route)) appFab.active?.composer else null
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    // PAUSE 时从当前帧淡出。STOP 后系统可能在半途冻结帧时钟，返回不能沿用旧帧的透明度。
    var generation by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { generation++ }
    val reveal = LocalNewChatReveal.current
    val visible = usage != null && lifecycle == Lifecycle.State.RESUMED &&
        composer?.expanded == false && reveal.current == null
    val opacity = rememberUsageAlpha(visible, generation)
    val mounted by remember(opacity) { derivedStateOf { opacity.value > 0f } }
    if (!visible && !mounted) return

    // 淡出时保留最后一份读数；禁用点击和无障碍入口，透明后一起释放。
    val last = remember { arrayOfNulls<FabUsage>(1) }
    if (visible && usage != null) SideEffect { last[0] = usage }
    val shown = if (visible) usage else last[0]
    if (shown == null) return
    val settled by remember(opacity) { derivedStateOf { opacity.value >= 1f } }
    val interactive = visible && settled && appFab.active?.anchor?.expansion == 0f
    // 贴在收起态 FAB 两侧，避开手势导航栏和横屏刘海，不随输入区或 IME 改高度。
    Box(
        modifier.fillMaxWidth().navigationBarsPadding()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = 8.dp).padding(bottom = FabDockOffset - 32.dp)
            .height(64.dp).graphicsLayer { alpha = opacity.value }
            .then(if (interactive) Modifier else Modifier.clearAndSetSemantics {}),
    ) {
        ContextUsageMeter(shown, interactive = interactive)
    }
}
