package me.rerere.rikkahub.ui.components.dock

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal val ChatFabSize = 64.dp

/** The page owns insets and pane placement; the host owns the surface and its measured height. */
class DockAnchor(
    val density: Density? = null,
    private val imeLift: WindowInsets = WindowInsets(),
) {
    private val imeLiftPx: Int get() = density?.let { imeLift.getBottom(it) } ?: 0

    // 形变结束后只跟完本次键盘退场。回到底部后，其他输入框唤起键盘不再带走按钮。
    private var followingIme = false
    val fabLiftPx: Int get() = if (followingIme) imeLiftPx else 0

    fun updateFabLift(editing: Boolean): Int {
        val lift = if (editing || followingIme) imeLiftPx else 0
        followingIme = lift > 0
        return lift
    }

    // 只发布不随编辑高度变化的底边；键盘位移留给宿主在放置时读取。
    internal var dock by mutableStateOf<FabDock?>(null)
        private set
    var heightLimit by mutableIntStateOf(0)
        private set
    var editorHeight by mutableIntStateOf(0)
    var expansion by mutableFloatStateOf(0f)
    var wheelActive by mutableStateOf(false)
    // 宿主实测外壳在窗口坐标系中的矩形，供外部读数条和底部遮罩贴顶边对齐，不再猜底边距。
    internal var surfaceBounds by mutableStateOf(Rect.Zero)
    // 读数的实测高度在退场时保留；列表只避让底栏当前实际占用的部分。
    internal var usageHeightPx by mutableIntStateOf(0)
    internal var usageInsetPx by mutableIntStateOf(0)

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
        dock = FabDock(origin.x, origin.y + coordinates.size.height + imeLiftPx, coordinates.size.width)
    }
}

internal data class FabDock(val left: Float, val bottom: Float, val width: Int)

@Composable
internal fun AnchoredDockAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    val density = LocalDensity.current
    val anchor = remember(density) { DockAnchor(density) }
    PublishFloatingBar(
        FloatingBarSpec(DockActionSpec(icon, label, onClick), FloatingBarContent.ChatEditor(anchor)),
    )
    Spacer(Modifier.width(ChatFabSize).then(anchor.slot()))
}

/** Start only after crossing the wheel. A non-null result stops that session on release. */
typealias StartFabVoice = () -> (() -> Unit)?

/** Editor-specific behavior is supplied by the page; no chat view model lives in the host. */
class DockComposer(
    val expanded: Boolean,
    val fullscreen: Float,
    val editorColor: Color,
    val opaqueColor: Color,
    val ring: Boolean,
    val microphone: Boolean,
    val noticeCount: Int,
    val voiceLabel: String,
    val startVoice: StartFabVoice?,
    val decoration: @Composable (Shape) -> Modifier,
    val water: @Composable (Float) -> Modifier,
    val editor: @Composable (ready: Boolean, compactHit: Modifier) -> Unit,
    // 单行输入栏与展开编辑器都占用整块停靠区，只有前者接收轮盘手势。
    val compact: Boolean = false,
    val overlay: @Composable () -> Unit = {},
    val cornerRadius: Dp = 32.dp,
)
