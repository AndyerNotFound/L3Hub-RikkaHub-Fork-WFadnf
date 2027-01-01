package me.rerere.rikkahub.ui.components.ai

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import dev.chrisbanes.haze.HazeState
import me.rerere.rikkahub.data.model.QuickMessage
import me.rerere.rikkahub.ui.components.ui.ActionMenuItem
import me.rerere.rikkahub.ui.components.ui.ActionMenuSurface
import me.rerere.rikkahub.ui.components.ui.MessageMenuMargin
import me.rerere.rikkahub.ui.components.ui.MessageMenuMaxWidth
import me.rerere.rikkahub.ui.theme.fixedMotionSpec
import me.rerere.rikkahub.ui.theme.motionAnimationsEnabled
import kotlin.math.abs
import kotlin.math.roundToInt

/** 线性时间轴只走剩余路程，曲线在读取时应用，中途反向不重启整段缓动。 */
internal const val ComposerMenuDurationMillis = 280

@androidx.compose.runtime.Stable
internal class ComposerOverlayState {
    var panel by mutableStateOf<ComposerMenuPanel?>(null)
        private set

    fun show(next: ComposerMenuPanel) {
        val previous = panel
        if (previous === next) return
        panel = next
        previous?.onClosed?.invoke(null)
    }

    fun release(owner: ComposerMenuPanel) {
        if (panel === owner) panel = null
    }
}

internal val LocalComposerOverlay = compositionLocalOf<ComposerOverlayState?> { null }

@androidx.compose.runtime.Stable
internal class ComposerMenuPanel(
    val progress: Animatable<Float, AnimationVector1D>,
) {
    // 同一进度同时控制原按钮、菜单整体和容器尺寸，反向时不切换动画。
    val shown: Float get() = FastOutSlowInEasing.transform(progress.value.coerceIn(0f, 1f))

    var onClosed: ((() -> Unit)?) -> Unit = {}
    var content: @Composable (runAfterClose: (() -> Unit) -> Unit) -> Unit = {}
    var buttonRect by mutableStateOf<Rect?>(null)
}

@Composable
internal fun PresetMenuGroup(
    messages: List<QuickMessage>,
    onClick: (QuickMessage) -> Unit,
    onLongClick: ((QuickMessage) -> Unit)? = null,
) {
    messages.forEach { message ->
        ActionMenuItem(
            label = message.title,
            preview = message.content,
            onClick = { onClick(message) },
            onLongClick = if (onLongClick == null) null else ({ onLongClick(message) }),
        )
    }
}

/** 外壳尺寸已经随动画变化。按窗口中的实际位置固定按钮的左下角或右下角，碰到安全区才让位。 */
internal fun composerMenuOffset(button: IntRect, shell: IntSize, safe: IntRect): IntOffset {
    val left = if (button.center.x <= safe.center.x) button.left else button.right - shell.width
    return IntOffset(
        x = left.coerceIn(safe.left, (safe.right - shell.width).coerceAtLeast(safe.left)),
        y = (button.bottom - shell.height).coerceIn(safe.top, (safe.bottom - shell.height).coerceAtLeast(safe.top)),
    )
}

/** Dock 按钮共用一个覆盖层。仅在开关变化时交接，不在每帧重组时争抢面板。 */
@Composable
internal fun ComposerMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    button: @Composable () -> Unit,
    content: @Composable (runAfterClose: (() -> Unit) -> Unit) -> Unit,
) {
    val progress = remember { Animatable(0f).apply { updateBounds(0f, 1f) } }
    val overlay = LocalComposerOverlay.current
    val animated = motionAnimationsEnabled()
    val panel = remember { ComposerMenuPanel(progress) }
    val latestContent by androidx.compose.runtime.rememberUpdatedState(content)
    val latestDismiss by androidx.compose.runtime.rememberUpdatedState(onDismiss)
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    androidx.compose.runtime.SideEffect {
        panel.onClosed = { action ->
            if (expanded && pending == null) {
                pending = action
                latestDismiss()
            }
        }
        panel.content = { afterClose -> latestContent(afterClose) }
    }
    LaunchedEffect(expanded, overlay, animated) {
        if (expanded) {
            pending = null
            if (overlay == null) {
                latestDismiss()
                return@LaunchedEffect
            }
            overlay.show(panel)
        }
        val target = if (expanded) 1f else 0f
        if (target != progress.value) {
            val duration = (ComposerMenuDurationMillis * abs(target - progress.value)).roundToInt()
            progress.animateTo(target, fixedMotionSpec(animated, duration, LinearEasing))
        }
        if (!expanded) {
            overlay?.release(panel)
            val action = pending
            pending = null
            action?.invoke()
        }
    }
    androidx.compose.runtime.DisposableEffect(overlay, panel) {
        onDispose { overlay?.release(panel) }
    }
    Box(Modifier.layout { measurable, constraints ->
        val child = measurable.measure(constraints)
        layout(child.width, child.height) {
            // FAB 在键盘升降时只改变放置位置。覆盖层放置前就要能读到这一帧的按钮。
            coordinates?.let { panel.buttonRect = Rect(it.positionInWindow(), it.size.toSize()) }
            // 原按钮不换节点、不截图，也不为透明图标再合成一块离屏底板。
            child.placeWithLayer(0, 0) {
                compositingStrategy = CompositingStrategy.ModulateAlpha
                alpha = 1f - panel.shown
            }
        }
    }) { button() }
}

/** 只改变外壳的尺寸。菜单项按最终宽度排版一次，由 Surface 的当帧轮廓裁剪。 */
private fun Modifier.revealMenu(button: Rect, shown: Float) = layout { measurable, constraints ->
    val content = measurable.measure(constraints)
    val width = lerp(button.width, content.width.toFloat(), shown).roundToInt().coerceAtMost(constraints.maxWidth)
    val height = lerp(button.height, content.height.toFloat(), shown).roundToInt().coerceAtMost(constraints.maxHeight)
    layout(width, height) {
        content.place((width - content.width) / 2, 0)
    }
}

private fun Modifier.placeMenuSurface(
    panel: ComposerMenuPanel,
    window: IntSize,
    insets: WindowInsets,
) = layout { measurable, limits ->
    val margin = MessageMenuMargin.roundToPx()
    val safe = IntRect(
        insets.getLeft(this, layoutDirection) + margin, insets.getTop(this) + margin,
        window.width - insets.getRight(this, layoutDirection) - margin,
        window.height - insets.getBottom(this) - margin,
    )
    // 宽模型胶囊可以比菜单更宽；仅限制最终内容宽度，外壳从按钮的实测尺寸开始。
    val width = minOf(safe.width, limits.maxWidth).coerceAtLeast(0)
    val bottom = panel.buttonRect?.bottom?.roundToInt() ?: safe.bottom
    val available = minOf(bottom, safe.bottom) - safe.top
    // 空间不足时改为内部滚动；极小分屏至少留一行可操作内容。
    val height = minOf(
        (window.height * 0.6f).roundToInt(), safe.height, limits.maxHeight,
        available.coerceAtLeast(80.dp.roundToPx()),
    ).coerceAtLeast(0)
    val shell = measurable.measure(Constraints(maxWidth = width, maxHeight = height))
    layout(limits.maxWidth, limits.maxHeight) placeMenu@{
        val origin = coordinates?.positionInWindow() ?: return@placeMenu
        val source = panel.buttonRect ?: return@placeMenu
        // 放置时读取同帧按钮位置，避免键盘升降时落后一帧。place 使用物理坐标，RTL 不再镜像。
        val offset = composerMenuOffset(source.roundToIntRect(), IntSize(shell.width, shell.height), safe)
        shell.place((offset.x - origin.x).roundToInt(), (offset.y - origin.y).roundToInt())
    }
}

@Composable
internal fun ComposerMenuLayer(panel: ComposerMenuPanel, hazeState: HazeState?) {
    BackHandler { panel.onClosed(null) }
    val button = panel.buttonRect?.takeUnless { it.isEmpty } ?: return
    val window = LocalWindowInfo.current.containerSize
    val insets = WindowInsets.safeDrawing
    val shown = panel.shown
    Box(Modifier.fillMaxSize()) {
        // 从首帧起隔离外部点击，但不请求焦点或收起软键盘。
        Box(Modifier.fillMaxSize().pointerInput(panel) {
            detectTapGestures { panel.onClosed(null) }
        })
        ActionMenuSurface(
            hazeState = hazeState,
            modifier = Modifier.placeMenuSurface(panel, window, insets)
                .testTag("composer_menu_surface")
                .graphicsLayer { alpha = shown },
        ) {
            Column(
                modifier = Modifier.revealMenu(button, shown)
                    .widthIn(max = MessageMenuMaxWidth)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                panel.content { action -> panel.onClosed(action) }
            }
        }
    }
}
