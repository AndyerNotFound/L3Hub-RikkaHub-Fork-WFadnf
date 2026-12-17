package me.rerere.rikkahub.ui.components.ai

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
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

/**
 * 菜单外壳从输入容器顶边那条线向上长成完整面板：
 * 底边不动、顶边往上提，上方圆角从输入容器的圆角过渡到菜单形状自己的圆角。
 */
private class MenuGrowShape(
    val origin: IntRect,
    val target: Shape,
    val fraction: Float,
    val originCornerPx: Float,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val end = target.createOutline(size, layoutDirection, density)
        if (fraction >= 1f) return end
        if (end is Outline.Generic) {
            val top = size.height * (1f - fraction)
            val frame = target.createOutline(Size(size.width, size.height - top), layoutDirection, density)
            return Outline.Generic(Path().apply {
                addOutline(frame)
                translate(Offset(0f, top))
            })
        }
        val finish = if (end is Outline.Rounded) end.roundRect else RoundRect(Rect(Offset.Zero, size), CornerRadius.Zero)
        val left = origin.left.toFloat().coerceIn(0f, size.width)
        val right = origin.right.toFloat().coerceIn(0f, size.width)
        val edge = origin.top.toFloat().coerceIn(0f, size.height)
        val corner = CornerRadius(originCornerPx)
        val start = RoundRect(
            Rect(left, edge, right, edge),
            corner, corner, CornerRadius.Zero, CornerRadius.Zero,
        )
        return Outline.Rounded(lerp(start, finish, fraction))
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
    Box {
        button()
        if (mounted) {
            ComposerMenuPopup(
                progress = progress,
                onClosed = { action ->
                    if (action != null) pending = action
                    onDismiss()
                },
                content = content,
            )
        }
    }
}

@Composable
private fun ComposerMenuPopup(
    progress: Animatable<Float, AnimationVector1D>,
    onClosed: ((() -> Unit)?) -> Unit,
    content: @Composable (runAfterClose: (() -> Unit) -> Unit) -> Unit,
) {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val window = LocalWindowInfo.current.containerSize
    val insets = WindowInsets.safeDrawing
    val safe = IntRect(
        insets.getLeft(density, direction), insets.getTop(density),
        window.width - insets.getRight(density, direction), window.height - insets.getBottom(density),
    )
    val margin = with(density) { MessageMenuMargin.roundToPx() }
    val surfaceBounds = LocalComposerSurfaceBounds.current
    val container = surfaceBounds?.rect?.let { rect ->
        IntRect(
            rect.left.roundToInt(), rect.top.roundToInt(),
            rect.right.roundToInt(), rect.bottom.roundToInt(),
        )
    }
    var origin by remember { mutableStateOf<IntRect?>(null) }
    val position = remember(safe, margin, container) {
        ComposerMenuPosition(safe, margin, container = { container }) { origin = it }
    }
    // Keep the IME attached to the editor. Back now belongs to the host window.
    BackHandler { onClosed(null) }
    val width = with(density) { minOf(MessageMenuMaxWidth, (safe.width - 2 * margin).coerceAtLeast(1).toDp()) }
    val height = with(density) { minOf(window.height.toDp() * 0.6f, (safe.height - 2 * margin).coerceAtLeast(1).toDp()) }
    Popup(
        popupPositionProvider = position,
        onDismissRequest = { onClosed(null) },
        properties = PopupProperties(focusable = false),
    ) {
        val target = MaterialTheme.shapes.extraLarge
        val cornerPx = with(density) { ComposerMenuOriginCorner.toPx() }
        val originRect = origin
        val shown = if (originRect == null) 0f else progress.value.coerceIn(0f, 1f)
        val menuColor = MaterialTheme.colorScheme.surfaceContainer
        val composerColor = LocalUiSlots.current.inputBar
        val surfaceColor = lerpColor(composerColor, menuColor, shown)
        val reveal = composerMenuContentAlpha(shown)
        val rise = with(density) { 20.dp.toPx() }
        val afterClose: (() -> Unit) -> Unit = { action -> onClosed(action) }
        ActionMenuSurface(
            modifier = Modifier.padding(MessageMenuMargin).width(width).heightIn(max = height)
                .graphicsLayer { alpha = composerMenuSurfaceAlpha(shown) },
            shape = if (originRect == null) target else MenuGrowShape(originRect, target, shown, cornerPx),
            color = surfaceColor,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth()
                    .graphicsLayer {
                        alpha = reveal
                        translationY = (1f - shown) * rise
                    }
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                content(afterClose)
            }
        }
    }
}
