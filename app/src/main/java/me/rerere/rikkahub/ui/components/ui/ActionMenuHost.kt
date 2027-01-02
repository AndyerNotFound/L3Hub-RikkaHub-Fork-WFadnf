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
    var dockNeedsBackdrop by mutableStateOf(false)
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

/** 菜单和 Dock 共用下方的页面源；聊天输入栏自带源，平时不额外录制整页。 */
@Composable
internal fun Modifier.actionMenuBackdrop(host: ActionMenuHostState): Modifier {
    if (host.menu == null && !host.dockNeedsBackdrop) return this
    if (!LocalSettings.current.displaySetting.supportsPaneEffect) return this
    return hazeSource(host.backdrop)
}

/** Dock 和长按轮盘只申请一次，避免轮盘退场时把仍在显示的 Dock 的源一并释放。 */
@Composable
internal fun rememberDockBackdrop(visible: Boolean): HazeState? {
    val host = LocalActionMenuHost.current ?: return null
    if (!visible || !canGlassPane(host.backdrop)) return null
    DisposableEffect(host) {
        host.dockNeedsBackdrop = true
        onDispose { host.dockNeedsBackdrop = false }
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
