package me.rerere.rikkahub.ui.components.ai

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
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
import androidx.compose.foundation.clickable
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.layout
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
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
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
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

/** 面板从输入容器顶边冒出来时沿用的外圆角。 */
private val ComposerMenuOriginCorner = 32.dp

/** 内容在面板长到一定高度后才逐渐显形，和外壳共用一条时间线。 */
internal fun composerMenuContentAlpha(progress: Float): Float {
    val t = ((progress - 0.12f) / 0.88f).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** 外壳从第一帧就出现，不留一段空白壳子。 */
internal fun composerMenuSurfaceAlpha(progress: Float): Float =
    (progress / 0.18f).coerceIn(0f, 1f)

/**
 * 输入栏外框的当前位置（root 坐标）。
 * 菜单要从这个容器上长出来，而不是从 45dp 的小按钮上凭空弹出来。
 */
internal class ComposerSurfaceBounds {
    var rect by mutableStateOf<Rect?>(null)
}

internal val LocalComposerSurfaceBounds = compositionLocalOf<ComposerSurfaceBounds?> { null }

/** 输入栏菜单的同一窗口覆盖层：菜单挂在聊天页根 Box 上，不再开 Popup 窗口。 */
@androidx.compose.runtime.Stable
internal class ComposerOverlayState {
    var panel by mutableStateOf<ComposerMenuPanel?>(null)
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

/** 容器变换：从按钮自己的矩形长成菜单的圆角面板。 */
private class MenuGrowShape(
    val origin: Rect,
    val target: Shape,
    val fraction: Float,
    val cornerPx: Float,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        if (fraction >= 1f) return target.createOutline(size, layoutDirection, density)
        val t = fraction.coerceIn(0f, 1f)
        val endCorner = (target.createOutline(size, layoutDirection, density) as? Outline.Rounded)
            ?.roundRect?.topLeftCornerRadius?.x ?: 0f
        val rect = Rect(
            androidx.compose.ui.util.lerp(origin.left, 0f, t),
            androidx.compose.ui.util.lerp(origin.top, 0f, t),
            androidx.compose.ui.util.lerp(origin.right, size.width, t),
            androidx.compose.ui.util.lerp(origin.bottom, size.height, t),
        )
        val radius = androidx.compose.ui.util.lerp(origin.height.coerceAtMost(origin.width) / 2f, endCorner, t)
        return Outline.Rounded(RoundRect(rect, CornerRadius(radius)))
    }
}

/** Popup has a separate Compose root. Keep the source slot measured and share one
 * bounded transform across both windows, including when reversing mid-flight. */
@Composable
internal fun ComposerMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    button: @Composable () -> Unit,
    content: @Composable (runAfterClose: (() -> Unit) -> Unit) -> Unit,
) {
    val progress = remember { Animatable(0f).apply { updateBounds(0f, 1f) } }
    var mounted by remember { mutableStateOf(expanded) }
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val spec = rememberFixedSpec<Float>(ComposerMenuDurationMillis)
    val overlay = LocalComposerOverlay.current
    var buttonRect by remember { mutableStateOf<Rect?>(null) }
    val panel = remember { ComposerMenuPanel(progress) }
    val latestContent by androidx.compose.runtime.rememberUpdatedState(content)
    val latestDismiss by androidx.compose.runtime.rememberUpdatedState(onDismiss)
    panel.onClosed = { action ->
        if (action != null) pending = action
        latestDismiss()
    }
    panel.content = latestContent
    panel.buttonRect = buttonRect
    LaunchedEffect(expanded) {
        if (expanded) {
            mounted = true
            progress.animateTo(1f, spec, initialVelocity = progress.velocity)
        } else if (mounted) {
            progress.animateTo(0f, spec, initialVelocity = progress.velocity)
            mounted = false
            progress.snapTo(0f)
            val action = pending
            pending = null
            action?.invoke()
        }
    }
    androidx.compose.runtime.SideEffect {
        if (overlay != null) {
            if (mounted) overlay.panel = panel
            else if (overlay.panel === panel) overlay.panel = null
        }
    }
    androidx.compose.runtime.DisposableEffect(overlay, panel) {
        onDispose {
            if (overlay?.panel === panel) overlay?.panel = null
        }
    }
    Box(Modifier.onGloballyPositioned {
        val pos = it.positionInWindow()
        buttonRect = Rect(pos.x, pos.y, pos.x + it.size.width, pos.y + it.size.height)
    }) {
        button()
    }
}

/** 同一窗口内画的菜单层：从按钮的矩形做容器变换长到菜单形状，底边贴着输入容器顶边。 */
@Composable
internal fun ComposerMenuLayer(panel: ComposerMenuPanel) {
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    val insets = WindowInsets.safeDrawing
    val safe = IntRect(
        insets.getLeft(density, LayoutDirection.Ltr), insets.getTop(density),
        window.width - insets.getRight(density, LayoutDirection.Ltr), window.height - insets.getBottom(density),
    )
    val marginPx = with(density) { MessageMenuMargin.roundToPx() }
    val widthPx = with(density) { minOf(MessageMenuMaxWidth, (safe.width - 2 * marginPx).coerceAtLeast(1).toDp()).roundToPx() }
    val maxHeightPx = with(density) { minOf(window.height.toDp() * 0.6f, (safe.height - 2 * marginPx).coerceAtLeast(1).toDp()).roundToPx() }
    val shown = panel.progress.value.coerceIn(0f, 1f)
    BackHandler { panel.onClosed(null) }
    // 点外面收起（透明遮罩，只有点击，没有样式）
    Box(
        Modifier.fillMaxSize().clickable(
            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
            indication = null,
        ) { panel.onClosed(null) },
    )
    val buttonRect = panel.buttonRect ?: return
    val container = LocalComposerSurfaceBounds.current?.rect
    val centerX = container?.center?.x ?: buttonRect.center.x
    val baseline = (container?.top ?: buttonRect.top) + marginPx
    var surfaceTopLeft by remember { mutableStateOf(Offset.Zero) }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.layout { measurable, constraints ->
                val p = measurable.measure(Constraints(maxWidth = widthPx, maxHeight = maxHeightPx))
                val x = (centerX - p.width / 2f).roundToInt()
                    .coerceIn(safe.left, (window.width - safe.right - p.width).coerceAtLeast(safe.left))
                val y = (baseline - p.height).roundToInt()
                    .coerceIn(safe.top, (window.height - safe.bottom - p.height).coerceAtLeast(safe.top))
                layout(p.width, p.height) { p.place(x, y) }
            },
        ) {
            val target = MaterialTheme.shapes.extraLarge
            val surfaceColor = androidx.compose.ui.graphics.lerp(
                LocalUiSlots.current.inputBar,
                MaterialTheme.colorScheme.surfaceContainer,
                shown,
            )
            val reveal = composerMenuContentAlpha(shown)
            val rise = with(density) { 20.dp.toPx() }
            val originLocal = Rect(
                buttonRect.left - surfaceTopLeft.x, buttonRect.top - surfaceTopLeft.y,
                buttonRect.right - surfaceTopLeft.x, buttonRect.bottom - surfaceTopLeft.y,
            )
            ActionMenuSurface(
                modifier = Modifier.fillMaxWidth()
                    .onGloballyPositioned { surfaceTopLeft = it.positionInWindow() }
                    .graphicsLayer { alpha = composerMenuSurfaceAlpha(shown) },
                shape = MenuGrowShape(originLocal, target, shown, with(density) { ComposerMenuOriginCorner.toPx() }),
                color = surfaceColor,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .graphicsLayer { alpha = reveal; translationY = (1f - shown) * rise }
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
