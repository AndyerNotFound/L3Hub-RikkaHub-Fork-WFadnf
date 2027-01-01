package me.rerere.rikkahub.ui.components.dock

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import dev.chrisbanes.haze.HazeState
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import me.rerere.rikkahub.ui.components.ui.effectSurface
import me.rerere.rikkahub.ui.theme.rememberFixedSpec

internal const val DOCK_TAG = "app_fab"

/** 滚完停手多久把 FAB 放回来。 */
internal const val FAB_IDLE_REVEAL_MILLIS = 450L

/** FAB 距导航栏的底距，与滚动区域的尺寸无关。 */
internal val FabStripPadding = 19.dp

// 尺寸先写成 dp 数值：条的几何（高亮点落在哪）要能脱离 Compose 单测
internal const val SIDE_BUTTON_DP = 48f
internal const val STRIP_GAP_DP = 12f
internal const val DOCK_ACTION_DP = 56f
private const val DOT_DP = 7f

private val SideButtonSize = SIDE_BUTTON_DP.dp
private val DockSize = DOCK_ACTION_DP.dp
private val HighlightDotSize = DOT_DP.dp
internal val FabDotGap = 6.dp
// FAB 中心离导航栏上沿的距离：底距 + 高亮点 + 点间距 + 半个 FAB。所有页面都用这一个位置。
internal val FabDockOffset = FabStripPadding + HighlightDotSize + FabDotGap + DockSize / 2
// 列表末项和固定操作的避让距离，不是窗口 inset；滚动收起不改列表的滚动范围。
internal val FabStripHeight = FabDockOffset + DockSize / 2 + FabStripPadding

internal fun fabSideCenterDp(index: Int, sideCount: Int = 4): Float {
    require(sideCount == 2 || sideCount == 4)
    require(index in 0 until sideCount)
    // 右半排的中心还要跨过中央 FAB 和多出来的一段间距。
    val center = SIDE_BUTTON_DP / 2f + index * (SIDE_BUTTON_DP + STRIP_GAP_DP)
    return center + if (index >= sideCount / 2) DOCK_ACTION_DP + STRIP_GAP_DP else 0f
}

internal fun fabRowWidthDp(sideCount: Int = 4): Float =
    SIDE_BUTTON_DP * sideCount + STRIP_GAP_DP * sideCount + DOCK_ACTION_DP

/**
 * 侧翼是否高亮：双翼的 highlight=0.5 表示当前项在中央 FAB（指示点居中），两侧都不点亮。
 * 刚点下侧键时 picked 短暂覆盖高亮，等入口交接后随 faces 重置。
 */
internal fun fabSideLit(index: Int, highlight: Float, sideCount: Int, picked: Int? = null): Boolean {
    require(sideCount == 2 || sideCount == 4)
    require(index in 0 until sideCount)
    picked?.let { return it == index }
    if (sideCount == 2) {
        return when (index) {
            0 -> highlight <= 0.25f
            1 -> highlight >= 0.75f
            else -> false
        }
    }
    return highlight.roundToInt().coerceIn(0, sideCount - 1) == index
}

/** 高亮点沿侧键移动，首页 Pager 可连续插值；双翼则只在两个端点间移动。 */
internal fun fabHighlightDp(highlight: Float, sideCount: Int = 4): Float {
    val clamped = highlight.coerceIn(0f, (sideCount - 1).toFloat())
    val index = clamped.toInt().coerceAtMost(sideCount - 2)
    val fraction = clamped - index
    return lerp(fabSideCenterDp(index, sideCount), fabSideCenterDp(index + 1, sideCount), fraction)
}

/** 高亮点的颜色跟着位置走：最左是红，最右是紫。 */
internal fun fabHighlightColor(highlight: Float, sideCount: Int = 4): Color {
    if (sideCount == 2) return spectrumColor(highlight)
    // 首页四翼跨过中央 FAB 时走完橙到蓝之间的色阶。
    val last = SpectrumColors.lastIndex.toFloat()
    val step = highlight + (highlight - 1f).coerceIn(0f, 1f) * (last - 3f)
    return spectrumColor(step / last)
}

/** FAB 两侧的常驻按钮，按行内顺序传入。 */
@Immutable
data class DockSideAction(
    val icon: ImageVector,
    val label: String,
    val color: Color,
    val onClick: () -> Unit,
)

/** 长按拉起的轮盘里的一格。 */
@Immutable
data class DockAction(
    val icon: ImageVector,
    val label: String,
    val color: Color = Color.Unspecified,
    val loading: Boolean = false,
    val containerColor: Color = Color.Unspecified,
    val onClick: () -> Unit,
)

/** 当前页面对全局 FAB 的声明：图标、说法、点下去做什么。 */
@Immutable
data class DockActionSpec(
    val icon: ImageVector,
    val label: String,
    val onClick: () -> Unit,
    /** 展开成带文字的 Extended FAB；收起来只剩图标。 */
    val expanded: Boolean = false,
    /** 正在忙：图标换成进度圈。 */
    val loading: Boolean = false,
    val containerColor: Color = Color.Unspecified,
    /** 两个或四个常驻按钮；为空就只画中间的 FAB。 */
    val sides: List<DockSideAction> = emptyList(),
    /** 高亮点在 sides 上的位置，横划时带小数。 */
    val highlight: Float = 0f,
    /** 长按拉起的轮盘；为空就没有长按。 */
    val wheel: List<DockAction> = emptyList(),
    /** 暂时隐藏整组按钮（如输入法弹出），仍保留页面的声明。 */
    val visible: Boolean = true,
)

internal val LocalFabRoute = staticCompositionLocalOf<Any> { Unit }

internal data class FabClaim(
    val owner: Any,
    val bar: FloatingBarSpec,
) {
    val spec: DockActionSpec get() = bar.action
    val content: FloatingBarContent? get() = bar.content
    val anchor: DockAnchor? get() = (content as? FloatingBarContent.ChatEditor)?.anchor
    val composer: DockComposer? get() = (content as? FloatingBarContent.ChatEditor)?.composer
}

/** 转场期间两个页面都可能重组。只读取栈顶的一份浮动栏声明，不按 SideEffect 先后抢占。 */
@Stable
class DockState(private val route: () -> Any? = { Unit }) {
    private val claims = mutableStateMapOf<Any, FabClaim>()
    private var fallback: FloatingBarSpec? by mutableStateOf(null)
    private val fallbackOwner = Any()

    /** 页面没声明自己的浮动栏时兜底用这一条；传 null 会移除全局兜底。 */
    fun presentFallback(spec: DockActionSpec?) { fallback = spec?.let(::FloatingBarSpec) }

    fun presentFallback(bar: FloatingBarSpec?) { fallback = bar }

    internal fun isCurrentRoute(screen: Any): Boolean = route() == screen

    // 在消息列表的绘制阶段读取本页锚点；转场时不借用另一页的输入栏进度或矩形。
    internal fun composerExpansion(screen: Any): Float =
        (claims[screen]?.content as? FloatingBarContent.ChatEditor)?.anchor?.expansion ?: 0f

    internal fun dockBounds(screen: Any): Rect =
        (claims[screen]?.content as? FloatingBarContent.ChatEditor)?.anchor?.surfaceBounds ?: Rect.Zero

    internal fun usageInsetPx(screen: Any): Int = claims[screen]?.anchor?.usageInsetPx ?: 0

    internal val active: FabClaim?
        get() = route()?.let { claims[it] } ?: fallback?.let { FabClaim(fallbackOwner, it) }
    val current: DockActionSpec? get() = active?.spec

    internal fun present(owner: Any, bar: FloatingBarSpec, screen: Any = Unit) {
        claims[screen] = FabClaim(owner, bar)
    }

    internal fun present(owner: Any, action: DockActionSpec, screen: Any = Unit) {
        present(owner, FloatingBarSpec(action), screen)
    }

    internal fun release(owner: Any, screen: Any = Unit) {
        if (claims[screen]?.owner === owner) claims.remove(screen)
    }
}

/** 挂在 AppRoutes 上：应用持有同一条浮动栏外壳，各页面声明内容与动作。 */
val LocalDock = staticCompositionLocalOf<DockState> { error("No DockState provided") }

/** 让当前页面发布统一浮动栏；离开组合时自动收回。 */
@Composable
fun ProvideDock(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    expanded: Boolean = false,
    loading: Boolean = false,
    containerColor: Color = Color.Unspecified,
    sides: List<DockSideAction> = emptyList(),
    highlight: Float = 0f,
    wheel: List<DockAction> = emptyList(),
    visible: Boolean = true,
    content: FloatingBarContent? = null,
) {
    PublishFloatingBar(
        FloatingBarSpec(DockActionSpec(icon, label, onClick, expanded, loading, containerColor, sides, highlight, wheel, visible), content),
    )
}

/**
 * 普通页面发布固定式悬浮栏。
 * 单操作占满整行；一个辅助操作放在主操作之前，两个则分列两侧。
 */
@Composable
fun ProvidePageDock(
    primary: DockAction,
    sides: List<DockAction> = emptyList(),
    wheel: List<DockAction> = emptyList(),
    visible: Boolean = true,
    avoidIme: Boolean = false,
) {
    val actions = when (sides.size) {
        0 -> listOf(primary)
        1 -> listOf(sides[0], primary)
        2 -> listOf(sides[0], primary, sides[1])
        else -> error("Page dock accepts at most two side actions")
    }
    PublishFloatingBar(
        FloatingBarSpec(
            DockActionSpec(
                icon = primary.icon,
                label = primary.label,
                onClick = primary.onClick,
                loading = primary.loading,
                containerColor = primary.containerColor,
                wheel = wheel,
                visible = visible,
            ),
            FloatingBarContent.PageActions(PageDockSpec(actions, avoidIme)),
        ),
    )
}

@Composable
internal fun PublishFloatingBar(action: DockActionSpec, content: FloatingBarContent) =
    PublishFloatingBar(FloatingBarSpec(action, content))

@Composable
internal fun PublishFloatingBar(bar: FloatingBarSpec) {
    val state = LocalDock.current
    val screen = LocalFabRoute.current
    val owner = remember(screen) { Any() }
    SideEffect { state.present(owner, bar, screen) }
    DisposableEffect(state, screen, owner) {
        onDispose { state.release(owner, screen) }
    }
}

/**
 * 页面滚动时把 FAB 收下去，手停下来一会儿再放回来。
 * 收下去的那段高度照旧留着，滚动的列表不会跟着跳。
 */
@Stable
class DockHider {
    var hidden by mutableStateOf(false)
        private set

    internal var tick by mutableIntStateOf(0)
        private set

    internal fun onScroll() {
        hidden = true
        tick++
    }

    internal fun reveal() {
        hidden = false
    }
}

@Composable
fun rememberDockHider(): DockHider {
    val hider = remember { DockHider() }
    LaunchedEffect(hider) {
        // 每次滚动都把倒计时重新拉起，安静够久才放回来
        snapshotFlow { hider.tick }.collectLatest {
            delay(FAB_IDLE_REVEAL_MILLIS)
            hider.reveal()
        }
    }
    return hider
}

/** 挂在装着页面的那一层上：只看纵向滚动，横划翻页不算。 */
@Composable
fun rememberDockScrollModifier(hider: DockHider): Modifier {
    val connection = remember(hider) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (consumed.y != 0f) hider.onScroll()
                return Offset.Zero
            }
        }
    }
    return Modifier.nestedScroll(connection)
}

// 侧键和轮盘共用同一段行程，开合中途松手也从当前帧接上。
@Composable
internal fun fabSidesToWheel(holding: Boolean) = animateFloatAsState(
    if (holding) 1f else 0f, rememberFixedSpec(170), label = "fabSidesToWheel",
)

@Composable
internal fun StripWithSides(
    spec: DockActionSpec,
    enabled: Boolean,
    holding: Boolean,
    travel: Float,
    wheelCenters: List<Offset> = emptyList(),
    wheelDiameterPx: Float = 0f,
    selectedWheel: Int? = null,
    backdrop: HazeState? = null,
) {
    val density = LocalDensity.current
    val sideCount = spec.sides.size
    require(sideCount == 2 || sideCount == 4)
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    val fourFraction by animateFloatAsState(
        if (sideCount == 4) 1f else 0f, rememberFixedSpec(180), label = "fabOuterWings",
    )
    val nearest = spec.highlight.roundToInt().coerceIn(0, sideCount - 1)
    // 点了侧键之后立即把高亮放在它身上，等 pager 的高亮点滑到同一格再交回去；
    // 不然按压→松开→到位会连播两遍开关动画。
    val faces = spec.sides.map { FabSideFace(it.icon, it.label) }
    var picked by remember(faces) { mutableStateOf<Int?>(null) }
    val latestNearest by rememberUpdatedState(nearest)
    LaunchedEffect(faces, picked, spec.highlight, sideCount) {
        val target = picked ?: return@LaunchedEffect
        if (sideCount == 2 && spec.highlight == 0.5f) {
            // 中央模式高亮点不移动，等目标入口进入中央 FAB（faces 变化）或超时再交还。
            delay(700)
        } else {
            withTimeoutOrNull(700) {
                snapshotFlow { latestNearest }.first { it == target }
            }
        }
        if (picked == target) picked = null
    }
    val sidePx = with(density) { SideButtonSize.toPx() }
    val sideEnabled = enabled && !holding
    val slots = spec.sides.map { side ->
        spec.wheel.indexOfFirst { it.icon == side.icon && it.label == side.label }
    }

    fun travelTo(index: Int, x: Dp): Modifier {
        val restX = with(density) { x.toPx() * direction }
        val slot = slots[index]
        val target = if (slot >= 0) wheelCenters.getOrNull(slot) else null
        if (target == null) {
            // 轮盘上没这一格：往中间收掉，不留在原地。
            return Modifier.graphicsLayer {
                translationX = -restX * travel
                alpha = 1f - travel
            }
        }
        val dx = target.x - restX
        val dy = target.y
        val targetScale = if (sidePx > 0f) wheelDiameterPx / sidePx else 1f
        return Modifier.graphicsLayer {
            translationX = dx * travel
            translationY = dy * travel
            val scale = 1f + (targetScale - 1f) * travel
            scaleX = scale
            scaleY = scale
        }
    }

    fun lit(index: Int): Boolean {
        val slot = slots[index]
        return fabSideLit(index, spec.highlight, sideCount, picked) ||
            (slot >= 0 && selectedWheel == slot)
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(FabDotGap),
    ) {
        // 两种布局共用同一对内侧槽。外侧槽淡出不改变测量宽度，也不挤动内侧槽。
        val rowWidth = fabRowWidthDp()
        Box(Modifier.width(rowWidth.dp).height(DockSize), contentAlignment = Alignment.Center) {
            repeat(4) { position ->
                val index = fabSideIndex(position, sideCount)
                val x = (fabSideCenterDp(position) - rowWidth / 2f).dp
                val outer = position == 0 || position == 3
                val opacity = if (outer) fourFraction else 1f
                val side = index?.let { spec.sides[it] }
                SideSlot(
                    side = side,
                    backdrop = backdrop,
                    lit = index != null && lit(index),
                    enabled = sideEnabled && index != null && opacity > 0f,
                    opacity = opacity,
                    modifier = Modifier.offset(x = x).then(if (index != null) travelTo(index, x) else Modifier),
                    onClick = {
                        if (side != null && index != null) {
                            picked = index
                            side.onClick()
                        }
                    },
                )
            }
        }
        Box(
            Modifier.width(rowWidth.dp).height(HighlightDotSize).graphicsLayer { alpha = 1f - travel },
            contentAlignment = Alignment.Center,
        ) {
            FabSideHighlight(sideCount, spec.highlight, fourFraction, HighlightDotSize)
        }
    }
}

@Composable
private fun SideSlot(
    backdrop: HazeState?,
    side: DockSideAction?, lit: Boolean, enabled: Boolean, opacity: Float,
    modifier: Modifier, onClick: () -> Unit,
) {
    // 离场只留图案，不保留上一页的回调或读屏动作；反向切换从当前透明度继续。
    var previous by remember { mutableStateOf<DockSideAction?>(null) }
    if (side != null) {
        SideEffect { previous = side.copy(onClick = NoFabAction) }
    }
    if (side == null && opacity == 0f) return
    val drawing = side ?: previous ?: return
    val accent by animateColorAsState(drawing.color, rememberFixedSpec(180), label = "fabSideAccent")
    val source = remember(drawing.icon, drawing.label) { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val fill by animateFloatAsState(if (lit || pressed) 1f else 0f, rememberFixedSpec(160), label = "sideFill")
    FabSpectrumButton(
        icon = drawing.icon,
        label = drawing.label,
        accent = accent,
        emphasis = fill,
        backdrop = backdrop,
        modifier = modifier.size(SideButtonSize).graphicsLayer {
            alpha = opacity
            scaleX = 0.8f + 0.2f * opacity
            scaleY = scaleX
        }.then(if (enabled) Modifier else Modifier.clearAndSetSemantics {}),
        enabled = enabled,
        interactionSource = source,
        onClick = onClick,
    )
}

/**
 * 侧键和轮盘里的格子就是同一颗按钮：surfaceContainerHigh 圆面、光谱描边往内填满、
 * 图标跟着填色变；强调时阴影抬到 6dp。
 */
@Composable
internal fun FabSpectrumButton(
    icon: ImageVector,
    label: String,
    accent: Color,
    emphasis: Float,
    backdrop: HazeState?,
    modifier: Modifier = Modifier,
    iconSize: Dp = 24.dp,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    onClick: (() -> Unit)? = null,
) {
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = if (backdrop == null) base else Color.Transparent,
        shadowElevation = if (emphasis > 0.5f) 6.dp else 2.dp,
    ) {
        val pane = if (backdrop == null) Modifier else Modifier.effectSurface(CircleShape, base, backdrop)
        var content = Modifier.fillMaxSize().then(pane).spectrumFill(accent, emphasis)
        if (onClick != null) {
            val source = interactionSource ?: remember { MutableInteractionSource() }
            content = content.clickable(
                enabled = enabled,
                interactionSource = source,
                indication = ripple(bounded = false, radius = 24.dp),
                role = Role.Button,
                onClick = onClick,
            )
        }
        val tint = spectrumIcon(accent, emphasis)
        Box(content.semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
            if (onClick != null) {
                FabSideIcon(FabSideFace(icon, label), iconSize, tint)
            } else {
                Icon(icon, contentDescription = null, modifier = Modifier.size(iconSize), tint = tint)
            }
        }
    }
}

@Composable
internal fun FabIcon(spec: DockActionSpec, size: Dp) {
    // 加载指示器也参与图标切换，避免销毁整段动画。
    AnimatedContent(
        targetState = if (spec.loading) null else spec.icon,
        transitionSpec = {
            (slideInVertically { it } + fadeIn()) togetherWith (slideOutVertically { -it } + fadeOut())
        },
        label = "appFabIconRoll",
    ) { icon ->
        if (icon == null) {
            CircularProgressIndicator(modifier = Modifier.size(size), strokeWidth = 3.dp)
        } else {
            Icon(icon, contentDescription = null, modifier = Modifier.size(size))
        }
    }
}
