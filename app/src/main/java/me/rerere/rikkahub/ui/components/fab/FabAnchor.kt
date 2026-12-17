package me.rerere.rikkahub.ui.components.fab

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import me.rerere.rikkahub.ui.theme.rememberFixedSpec

internal val ChatFabSize = 64.dp

/** The page owns insets and pane placement; the host owns the surface and its measured height. */
internal class FabAnchor(val density: Density? = null) {
    var bounds by mutableStateOf<Rect?>(null)
        private set
    var heightLimit by mutableIntStateOf(0)
        private set
    var editorHeight by mutableIntStateOf(0)
    var expansion by mutableFloatStateOf(0f)

    fun slot(compact: Boolean = false): Modifier = Modifier.layout { measurable, constraints ->
        heightLimit = constraints.maxHeight
        val start = (if (compact) ChatFabSize else ChatFabSize + 16.dp).toPx()
        val height = (start + (editorHeight - start) * expansion).roundToInt()
            .coerceIn(constraints.minHeight, constraints.maxHeight)
        val child = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
        layout(child.width, height) { child.place(0, 0) }
    }.onGloballyPositioned { coordinates ->
        val origin = coordinates.positionInRoot()
        bounds = Rect(origin.x, origin.y, origin.x + coordinates.size.width, origin.y + coordinates.size.height)
    }
}

@Composable
internal fun AnchoredAppFab(icon: ImageVector, label: String, onClick: () -> Unit) {
    val density = LocalDensity.current
    val anchor = remember(density) { FabAnchor(density) }
    PublishFab(AppFabSpec(icon, label, onClick), anchor)
    Spacer(Modifier.size(ChatFabSize).then(anchor.slot(compact = true)))
}

/** Editor-specific behavior is supplied by the page; no chat view model lives in the host. */
internal class FabComposer(
    val expanded: Boolean,
    val fullscreen: Float,
    val editorColor: Color,
    val opaqueColor: Color,
    val ring: Boolean,
    val microphone: Boolean,
    val heldIcon: ImageVector,
    val noticeCount: Int,
    val voiceLabel: String,
    val onHold: (() -> Unit)?,
    val capture: () -> (() -> Unit)?,
    val onAnchor: (LayoutCoordinates, Color) -> Unit,
    val onBounds: (Rect) -> Unit,
    val decoration: @Composable (Shape) -> Modifier,
    val water: @Composable (Float) -> Modifier,
    val editor: @Composable (Boolean) -> Unit,
)

private class FabPlacement {
    var center: Offset? = null
    var owner: Any? = null
}

// Interpolate owner changes, not every IME frame. The next handoff starts at the last placed pixel.
@Composable
internal fun rememberFabPosition(owner: Any?, target: Offset, ready: Boolean): () -> Offset {
    val placed = remember { FabPlacement() }
    val start = remember(owner, ready) { placed.center ?: target }
    val progress = remember(owner, ready) { Animatable(if (placed.owner === owner || !ready) 1f else 0f) }
    val motion = rememberFixedSpec<Float>(240)
    LaunchedEffect(progress) {
        if (ready) progress.animateTo(1f, motion)
    }
    return {
        if (ready) {
            placed.owner = owner
            placed.center = start + (target - start) * progress.value
        }
        placed.center ?: target
    }
}
