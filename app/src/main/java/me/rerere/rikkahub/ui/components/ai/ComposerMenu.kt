package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.layout
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupPositionProvider
import me.rerere.rikkahub.data.model.QuickMessage
import me.rerere.rikkahub.ui.components.ui.ActionMenuItem
import me.rerere.rikkahub.ui.components.ui.ActionMenuSurface
import me.rerere.rikkahub.ui.components.ui.MessageMenuMargin
import me.rerere.rikkahub.ui.components.ui.MessageMenuMaxWidth
import me.rerere.rikkahub.ui.theme.LocalUiSlots
import me.rerere.rikkahub.ui.theme.rememberFixedSpec
import kotlin.math.roundToInt

/** 菜单展开与收起共用同一节奏：进出同参，中途反向也从当前速度接着走。 */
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
    val spec = rememberFixedSpec<Float>(ComposerMenuDurationMillis)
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
    LaunchedEffect(expanded, overlay) {
        if (expanded) {
            pending = null
            if (overlay == null) {
                latestDismiss()
                return@LaunchedEffect
            }
            overlay.show(panel)
            progress.animateTo(1f, spec)
        } else {
            if (progress.value > 0f) progress.animateTo(0f, spec)
            overlay?.release(panel)
            val action = pending
            pending = null
            action?.invoke()
        }
    }
    androidx.compose.runtime.DisposableEffect(overlay, panel) {
        onDispose { overlay?.release(panel) }
    }
    Box(Modifier.onGloballyPositioned {
        val pos = it.positionInWindow()
        panel.buttonRect = Rect(pos.x, pos.y, pos.x + it.size.width, pos.y + it.size.height)
    }) { button() }
}

private fun Rect.toPixelRect() = IntRect(left.roundToInt(), top.roundToInt(), right.roundToInt(), bottom.roundToInt())

/** 先测量最终面板，再在绘制层将四条边映射回按钮，避免初始轮廓落在面板裁剪区外。 */
@Composable
internal fun ComposerMenuLayer(panel: ComposerMenuPanel, surfaceBounds: ComposerSurfaceBounds) {
    val buttonRect = panel.buttonRect?.takeUnless { it.isEmpty } ?: return
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    val insets = WindowInsets.safeDrawing
    val direction = LocalLayoutDirection.current
    val margin = with(density) { MessageMenuMargin.roundToPx() }
    val safe = IntRect(
        insets.getLeft(density, direction) + margin, insets.getTop(density) + margin,
        window.width - insets.getRight(density, direction) - margin,
        window.height - insets.getBottom(density) - margin,
    )
    if (safe.width <= 0 || safe.height <= 0) return
    val container = surfaceBounds.rect?.takeUnless { it.isEmpty }?.toPixelRect()
    val position = ComposerMenuPosition(safe, 0, container = { container }) {}
    val widthPx = minOf(with(density) { MessageMenuMaxWidth.roundToPx() }, safe.width)
    val heightPx = minOf((window.height * 0.6f).roundToInt(), safe.height)
    val shown = panel.progress.value.coerceIn(0f, 1f)
    val rise = with(density) { 20.dp.toPx() }
    var origin by remember { mutableStateOf<Offset?>(null) }
    var target by remember { mutableStateOf<Offset?>(null) }
    BackHandler { panel.onClosed(null) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow() }) {
        // 面板有可用的几何信息后才接管外部点击；手势层不请求键盘焦点。
        if (target != null && shown > 0f) {
            Box(Modifier.fillMaxSize().pointerInput(panel) {
                detectTapGestures { panel.onClosed(null) }
            })
        }
        Box(Modifier.layout { measurable, constraints ->
            val child = measurable.measure(Constraints(
                maxWidth = minOf(widthPx, constraints.maxWidth),
                maxHeight = minOf(heightPx, constraints.maxHeight),
            ))
            layout(constraints.maxWidth, constraints.maxHeight) {
                val offset = position.calculatePosition(
                    buttonRect.toPixelRect(), window, direction, IntSize(child.width, child.height),
                )
                val base = origin ?: Offset.Zero
                child.place((offset.x - base.x).roundToInt(), (offset.y - base.y).roundToInt())
            }
        }) {
            // 在未变换的父节点取坐标，不能把本帧缩放结果反馈给下一帧。
            Box(Modifier.onGloballyPositioned { target = it.positionInWindow() }) {
                ActionMenuSurface(
                    modifier = Modifier.fillMaxWidth().graphicsLayer {
                        val at = target
                        alpha = if (at == null) 0f else composerMenuSurfaceAlpha(shown)
                        if (at != null && size.width > 0f && size.height > 0f) {
                            val remaining = 1f - shown
                            translationX = (buttonRect.center.x - at.x - size.width / 2f) * remaining
                            translationY = (buttonRect.center.y - at.y - size.height / 2f) * remaining
                            scaleX = shown + remaining * buttonRect.width / size.width
                            scaleY = shown + remaining * buttonRect.height / size.height
                        }
                    },
                    shape = MaterialTheme.shapes.extraLarge,
                    color = lerpColor(LocalUiSlots.current.inputBar, MaterialTheme.colorScheme.surfaceContainer, shown),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth()
                            .graphicsLayer { alpha = composerMenuContentAlpha(shown); translationY = (1f - shown) * rise }
                            .padding(16.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        panel.content { action -> panel.onClosed(action) }
                    }
                }
            }
        }
    }
}
