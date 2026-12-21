package me.rerere.rikkahub.ui.components.ai

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.PopupPositionProvider
import me.rerere.rikkahub.data.model.QuickMessage
import me.rerere.rikkahub.ui.components.ui.ActionMenuItem
import me.rerere.rikkahub.ui.components.ui.ActionMenuSurface
import me.rerere.rikkahub.ui.components.ui.MessageMenuMargin
import me.rerere.rikkahub.ui.components.ui.MessageMenuMaxWidth
import me.rerere.rikkahub.ui.theme.LocalUiSlots
import me.rerere.rikkahub.ui.theme.fixedMotionSpec
import me.rerere.rikkahub.ui.theme.motionAnimationsEnabled
import kotlin.math.abs
import kotlin.math.roundToInt

/** 线性时间轴只走剩余路程，曲线在读取时应用，中途反向不重启整段缓动。 */
internal const val ComposerMenuDurationMillis = 280

/** 内容在面板长到一定高度后才逐渐显形，和外壳共用一条时间线。 */
internal fun composerMenuContentAlpha(progress: Float): Float {
    val t = ((progress - 0.12f) / 0.88f).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** 外壳从第一帧就出现，不留一段空白壳子。 */
internal fun composerMenuSurfaceAlpha(progress: Float): Float =
    (progress / 0.18f).coerceIn(0f, 1f)

/** 输入框和按钮都使用窗口坐标，绘制时统一减去覆盖层原点。 */
internal class ComposerSurfaceBounds {
    var rect by mutableStateOf<Rect?>(null)
}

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
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        messages.forEachIndexed { index, message ->
            ActionMenuItem(
                index = index,
                count = messages.size,
                label = message.title,
                preview = message.content,
                onClick = { onClick(message) },
                onLongClick = if (onLongClick == null) null else ({ onLongClick(message) }),
            )
        }
    }
}

/**
 * 把菜单摆在输入容器上方：面板底边贴着容器顶边，水平方向以容器居中。
 * 没有容器信息时退回原来的按钮锚点行为。
 */
internal class ComposerMenuPosition(
    private val safe: IntRect,
    private val margin: Int,
    private val container: () -> IntRect? = { null },
    private val onAnchor: (IntRect) -> Unit,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val containerRect = container()
        val anchor = containerRect ?: anchorBounds
        val x = (anchor.center.x - popupContentSize.width / 2)
            .coerceIn(safe.left, (minOf(safe.right, windowSize.width) - popupContentSize.width).coerceAtLeast(safe.left))
        val baseline = if (containerRect != null) containerRect.top else anchorBounds.bottom
        val y = (baseline + margin - popupContentSize.height)
            .coerceIn(safe.top, (minOf(safe.bottom, windowSize.height) - popupContentSize.height).coerceAtLeast(safe.top))
        onAnchor(anchor.translate(-x - margin, -y - margin))
        return IntOffset(x, y)
    }
}

/** 两个按钮共用一个覆盖层。仅在开关变化时交接，不在每帧重组时争抢面板。 */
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
            child.place(0, 0)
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
    surfaceBounds: ComposerSurfaceBounds,
    window: IntSize,
    insets: WindowInsets,
    shown: Float,
) = layout { measurable, limits ->
    val margin = MessageMenuMargin.roundToPx()
    val safe = IntRect(
        insets.getLeft(this, layoutDirection) + margin, insets.getTop(this) + margin,
        window.width - insets.getRight(this, layoutDirection) - margin,
        window.height - insets.getBottom(this) - margin,
    )
    val width = minOf(MessageMenuMaxWidth.roundToPx(), safe.width, limits.maxWidth).coerceAtLeast(0)
    val available = (surfaceBounds.rect?.top?.roundToInt() ?: safe.bottom) - safe.top
    // 空间不足时改为内部滚动；极小分屏至少留一行可操作内容。
    val height = minOf(
        (window.height * 0.6f).roundToInt(), safe.height, limits.maxHeight,
        available.coerceAtLeast(80.dp.roundToPx()),
    ).coerceAtLeast(0)
    val shell = measurable.measure(Constraints(maxWidth = width, maxHeight = height))
    layout(limits.maxWidth, limits.maxHeight) placeMenu@{
        val origin = coordinates?.positionInWindow() ?: return@placeMenu
        val source = panel.buttonRect ?: return@placeMenu
        val container = surfaceBounds.rect?.takeUnless { it.isEmpty }?.roundToIntRect()
        val position = ComposerMenuPosition(safe, 0, container = { container }) {}
        // 完整宽度决定最终水平锚点；高度变化不影响底边。只减一次同帧覆盖层原点。
        val end = position.calculatePosition(
            source.roundToIntRect(), window, layoutDirection, IntSize(width, shell.height),
        )
        val center = lerp(source.center.x, end.x + width / 2f, shown)
        val bottom = lerp(source.bottom, (end.y + shell.height).toFloat(), shown)
        shell.place(
            (center - shell.width / 2f - origin.x).roundToInt(),
            (bottom - shell.height - origin.y).roundToInt(),
        )
    }
}

@Composable
internal fun ComposerMenuLayer(panel: ComposerMenuPanel, surfaceBounds: ComposerSurfaceBounds) {
    BackHandler { panel.onClosed(null) }
    val button = panel.buttonRect?.takeUnless { it.isEmpty } ?: return
    val window = LocalWindowInfo.current.containerSize
    val insets = WindowInsets.safeDrawing
    val shown = FastOutSlowInEasing.transform(panel.progress.value.coerceIn(0f, 1f))
    Box(Modifier.fillMaxSize()) {
        // 从首帧起隔离外部点击，但不请求焦点或收起软键盘。
        Box(Modifier.fillMaxSize().pointerInput(panel) {
            detectTapGestures { panel.onClosed(null) }
        })
        ActionMenuSurface(
            modifier = Modifier.placeMenuSurface(panel, surfaceBounds, window, insets, shown)
                .testTag("composer_menu_surface")
                .graphicsLayer { alpha = composerMenuSurfaceAlpha(shown) },
            color = lerpColor(LocalUiSlots.current.inputBar, MaterialTheme.colorScheme.surfaceContainer, shown),
        ) {
            Column(
                modifier = Modifier.revealMenu(button, shown).fillMaxWidth()
                    .graphicsLayer {
                        alpha = composerMenuContentAlpha(shown)
                        translationY = (1f - shown) * 20.dp.toPx()
                    }
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                panel.content { action -> panel.onClosed(action) }
            }
        }
    }
}
