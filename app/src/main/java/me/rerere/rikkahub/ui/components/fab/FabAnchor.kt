package me.rerere.rikkahub.ui.components.fab

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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

internal val ChatFabSize = 64.dp

/** The page owns insets and pane placement; the host owns the surface and its measured height. */
internal class FabAnchor(val density: Density? = null) {
    var bounds by mutableStateOf<Rect?>(null)
        private set
    var heightLimit by mutableIntStateOf(0)
        private set
    var editorHeight by mutableIntStateOf(0)
    var expansion by mutableFloatStateOf(0f)

    fun slot(): Modifier = Modifier.layout { measurable, constraints ->
        heightLimit = constraints.maxHeight
        // 输入区底部 8dp/预览条底部 8dp 加上这一槽，正好等于整条 FAB 栏高。
        val start = (FabStripHeight - 8.dp).toPx()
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
    Spacer(Modifier.width(ChatFabSize).then(anchor.slot()))
}

/** Start only after crossing the wheel. A non-null result stops that session on release. */
internal typealias StartFabVoice = () -> (() -> Unit)?

/** Editor-specific behavior is supplied by the page; no chat view model lives in the host. */
internal class FabComposer(
    val expanded: Boolean,
    val fullscreen: Float,
    val editorColor: Color,
    val opaqueColor: Color,
    val ring: Boolean,
    val microphone: Boolean,
    val noticeCount: Int,
    val voiceLabel: String,
    val startVoice: StartFabVoice?,
    val onAnchor: (LayoutCoordinates, Color) -> Unit,
    val onBounds: (Rect) -> Unit,
    val decoration: @Composable (Shape) -> Modifier,
    val water: @Composable (Float) -> Modifier,
    val editor: @Composable (Boolean) -> Unit,
)
