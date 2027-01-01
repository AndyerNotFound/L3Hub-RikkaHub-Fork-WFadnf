package me.rerere.rikkahub.ui.components.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntRect
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.ui.components.LocalSeparateWindow

/** 每个窗口自持一份；页面和 Sheet 不共享采样源，也不共享当前锚点。 */
internal val LocalActionMenuHost = staticCompositionLocalOf<ActionMenuHostState?> { null }

@Stable
internal class ActionMenuHostState(val backdrop: HazeState) {
    var menu by mutableStateOf<AnchoredMenuEntry?>(null)
    var wheelVisible by mutableStateOf(false)
}

internal class AnchoredMenuEntry(
    val onDismiss: () -> Unit,
    val content: @Composable (runAfterDismiss: (() -> Unit) -> Unit) -> Unit,
) {
    var anchor by mutableStateOf<IntRect?>(null)
}

@Composable
internal fun rememberActionMenuHost(): ActionMenuHostState {
    val backdrop = rememberHazeState()
    return remember(backdrop) { ActionMenuHostState(backdrop) }
}

/** 只录制菜单下方的内容；正常滚动、逐字生成和关闭特效时不额外挂整页源。 */
@Composable
internal fun Modifier.actionMenuBackdrop(host: ActionMenuHostState): Modifier {
    if (host.menu == null && !host.wheelVisible) return this
    if (!LocalSettings.current.displaySetting.supportsPaneEffect) return this
    return hazeSource(host.backdrop)
}

/** 轮盘退场期间侧键仍在返回原位，最后一帧后才释放源。 */
@Composable
internal fun rememberWheelBackdrop(visible: Boolean): HazeState? {
    val host = LocalActionMenuHost.current ?: return null
    if (!visible || !canGlassPane(host.backdrop)) return null
    DisposableEffect(host) {
        host.wheelVisible = true
        onDispose { host.wheelVisible = false }
    }
    return host.backdrop
}

@Composable
internal fun ActionMenuOverlay(host: ActionMenuHostState, modifier: Modifier = Modifier) {
    val entry = host.menu ?: return
    key(entry) {
        // Sheet 相对主页面是独立窗口，但这里的源和浮层都是该 Sheet 内的兄弟节点。
        // 只在绘制菜单时使用自己的源，不让面板内的其他控件误用主窗口的源。
        CompositionLocalProvider(LocalSeparateWindow provides false) {
            AnchoredMenuLayer(entry, host.backdrop, modifier)
        }
    }
}
