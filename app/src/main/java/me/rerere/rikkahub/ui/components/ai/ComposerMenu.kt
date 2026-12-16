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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toRect
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import me.rerere.rikkahub.data.model.QuickMessage
import me.rerere.rikkahub.ui.components.ui.ActionMenuItem
import me.rerere.rikkahub.ui.components.ui.ActionMenuSurface
import me.rerere.rikkahub.ui.components.ui.MessageMenuMargin
import me.rerere.rikkahub.ui.components.ui.MessageMenuMaxWidth
import me.rerere.rikkahub.ui.theme.rememberFixedSpec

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

/** Keep the button inside the final surface, including when the menu shifts at a window edge. */
internal class ComposerMenuPosition(
    private val safe: IntRect,
    private val margin: Int,
    private val onAnchor: (IntRect) -> Unit,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val x = (anchorBounds.center.x - popupContentSize.width / 2)
            .coerceIn(safe.left, (minOf(safe.right, windowSize.width) - popupContentSize.width).coerceAtLeast(safe.left))
        val y = (anchorBounds.bottom + margin - popupContentSize.height)
            .coerceIn(safe.top, (minOf(safe.bottom, windowSize.height) - popupContentSize.height).coerceAtLeast(safe.top))
        onAnchor(anchorBounds.translate(-x - margin, -y - margin))
        return IntOffset(x, y)
    }
}

/** Clip the shared surface without remeasuring the menu rows. */
private class ButtonMenuShape(
    val anchor: IntRect,
    val joinedEnd: Boolean,
    val square: Boolean,
    val target: Shape,
    val fraction: Float,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val end = target.createOutline(size, layoutDirection, density)
        if (fraction >= 1f) return end
        // Cut, continuous and other custom corners must grow too, not just fade in.
        if (end is Outline.Generic) {
            val bounds = lerp(anchor.toRect(), Rect(Offset.Zero, size), fraction)
            val frame = target.createOutline(bounds.size, layoutDirection, density)
            return Outline.Generic(Path().apply {
                addOutline(frame)
                translate(bounds.topLeft)
            })
        }
        val outer = CornerRadius(if (square) 0f else minOf(anchor.width, anchor.height) / 2f)
        val inner = if (joinedEnd) CornerRadius(with(density) { 4.dp.toPx() }) else outer
        val left = if (layoutDirection == LayoutDirection.Ltr) outer else inner
        val right = if (layoutDirection == LayoutDirection.Ltr) inner else outer
        val start = RoundRect(anchor.toRect(), left, right, right, left)
        val finish = if (end is Outline.Rounded) end.roundRect else RoundRect(Rect(Offset.Zero, size), CornerRadius.Zero)
        return Outline.Rounded(lerp(start, finish, fraction))
    }
}

internal fun composerButtonAlpha(progress: Float) = (1f - progress / 0.25f).coerceIn(0f, 1f)
internal fun composerContentAlpha(progress: Float) = ((progress - 0.25f) / 0.75f).coerceIn(0f, 1f)

/** Popup has a separate Compose root. Keep the source slot measured and share one
 * bounded transform across both windows, including when reversing mid-flight. */
@Composable
internal fun ComposerMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    joinedEnd: Boolean,
    square: Boolean = false,
    button: @Composable () -> Unit,
    content: @Composable (runAfterClose: (() -> Unit) -> Unit) -> Unit,
) {
    val progress = remember { Animatable(0f).apply { updateBounds(0f, 1f) } }
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    Box {
        Box(Modifier.graphicsLayer { alpha = composerButtonAlpha(progress.value) }) { button() }
        if (expanded) {
            ComposerMenuPopup(joinedEnd, square, progress, { action ->
                pending = action
                onDismiss()
            }, content)
        } else {
            // Launch from the composition that has already disposed the popup.
            LaunchedEffect(Unit) {
                progress.snapTo(0f)
                val action = pending
                pending = null
                action?.invoke()
            }
        }
    }
}

@Composable
private fun ComposerMenuPopup(
    joinedEnd: Boolean,
    square: Boolean,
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
    var anchor by remember { mutableStateOf<IntRect?>(null) }
    val position = remember(safe, margin) { ComposerMenuPosition(safe, margin) { anchor = it } }
    var closing by remember { mutableStateOf(false) }
    val spec = rememberFixedSpec<Float>(if (closing) 200 else 280)
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    LaunchedEffect(anchor != null, closing) {
        if (closing) {
            progress.animateTo(0f, spec, initialVelocity = 0f)
            onClosed(pending)
        } else if (anchor != null) {
            progress.animateTo(1f, spec)
        }
    }
    val width = with(density) { minOf(MessageMenuMaxWidth, (safe.width - 2 * margin).coerceAtLeast(1).toDp()) }
    val height = with(density) { minOf(window.height.toDp() * 0.6f, (safe.height - 2 * margin).coerceAtLeast(1).toDp()) }
    // Keep the IME attached to the editor. Back now belongs to the host window.
    BackHandler { closing = true }
    Popup(
        popupPositionProvider = position,
        onDismissRequest = { closing = true },
        properties = PopupProperties(focusable = false),
    ) {
        val origin = anchor
        val fraction = if (origin == null) 0f else progress.value
        val target = MaterialTheme.shapes.extraLarge
        ActionMenuSurface(
            modifier = Modifier.padding(MessageMenuMargin).width(width).heightIn(max = height)
                .graphicsLayer { alpha = 1f - composerButtonAlpha(fraction) },
            shape = if (origin == null) target else ButtonMenuShape(origin, joinedEnd, square, target, fraction),
        ) {
            val afterClose: (() -> Unit) -> Unit = { action ->
                if (!closing) {
                    pending = action
                    closing = true
                }
            }
            Column(
                modifier = Modifier.fillMaxWidth()
                    .graphicsLayer {
                        alpha = composerContentAlpha(fraction)
                        // Follow the moving center of the container at full text size.
                        if (origin != null) {
                            translationX = (origin.center.x - size.width / 2f) * (1f - fraction)
                            translationY = (origin.center.y - size.height / 2f) * (1f - fraction)
                        }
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
