package me.rerere.rikkahub.ui.components.fab

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.util.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import me.rerere.rikkahub.ui.components.ai.wheelCenters
import me.rerere.rikkahub.ui.components.ai.wheelTarget
import me.rerere.rikkahub.ui.style.ExtendedFloatingActionButton
import me.rerere.rikkahub.ui.style.FloatingActionButton
import me.rerere.rikkahub.ui.theme.rememberFixedSpec
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

internal const val APP_FAB_TAG = "app_fab"

/** 滚完停手多久把 FAB 放回来。 */
internal const val FAB_IDLE_REVEAL_MILLIS = 450L

/** 这一条单独占住屏幕底部的高度，页面内容压在它上面，不会被 FAB 挡住。 */
private val FabStripPadding = 10.dp

private const val SIDE_COUNT = 4

// 尺寸先写成 dp 数值：条的几何（高亮点落在哪）要能脱离 Compose 单测
internal const val SIDE_BUTTON_DP = 44f
internal const val STRIP_GAP_DP = 12f
internal const val APP_FAB_DP = 56f
private const val DOT_DP = 7f

private val SideButtonSize = SIDE_BUTTON_DP.dp
private val StripGap = STRIP_GAP_DP.dp
private val AppFabSize = APP_FAB_DP.dp
private val HighlightDotSize = DOT_DP.dp
private val WheelRadius = 132.dp

internal fun fabSideCenterDp(index: Int): Float = when (index) {
    0 -> SIDE_BUTTON_DP / 2f
    1 -> SIDE_BUTTON_DP * 1.5f + STRIP_GAP_DP
    2 -> SIDE_BUTTON_DP * 2.5f + STRIP_GAP_DP * 3f + APP_FAB_DP
    else -> SIDE_BUTTON_DP * 3.5f + STRIP_GAP_DP * 4f + APP_FAB_DP
}

internal fun fabRowWidthDp(): Float = SIDE_BUTTON_DP * 4 + STRIP_GAP_DP * 4 + APP_FAB_DP

/** 高亮点沿着一排四个按钮走，横划到一半就停在两个按钮中间。 */
internal fun fabHighlightDp(highlight: Float): Float {
    val clamped = highlight.coerceIn(0f, (SIDE_COUNT - 1).toFloat())
    val index = clamped.toInt().coerceAtMost(SIDE_COUNT - 2)
    val fraction = clamped - index
    return lerp(fabSideCenterDp(index), fabSideCenterDp(index + 1), fraction)
}

/** 高亮点的颜色跟着位置走：最左是红，最右是紫，中间按七色过渡。 */
internal fun fabHighlightColor(highlight: Float): Color {
    // 两侧各占一个色阶，跨过中央 FAB 时走完橙到蓝之间的色阶。
    val last = SpectrumColors.lastIndex.toFloat()
    val step = highlight + (highlight - 1f).coerceIn(0f, 1f) * (last - (SIDE_COUNT - 1))
    return spectrumColor(step / last)
}

/** 左右各两个的常驻按钮，顺序就是从左到右的顺序。 */
@Immutable
data class AppFabSide(
    val icon: ImageVector,
    val label: String,
    val color: Color,
    val onClick: () -> Unit,
)

/** 长按拉起的轮盘里的一格。 */
@Immutable
data class AppFabWheelItem(
    val icon: ImageVector,
    val label: String,
    val color: Color,
    val onClick: () -> Unit,
)

/** 当前页面对全局 FAB 的声明：图标、说法、点下去做什么。 */
@Immutable
data class AppFabSpec(
    val icon: ImageVector,
    val label: String,
    val onClick: () -> Unit,
    /** 展开成带文字的 Extended FAB；收起来只剩图标。 */
    val expanded: Boolean = false,
    /** 正在忙：图标换成进度圈。 */
    val loading: Boolean = false,
    val containerColor: Color = Color.Unspecified,
    /** 四个常驻按钮；为空就只画中间的 FAB。 */
    val sides: List<AppFabSide> = emptyList(),
    /** 高亮点在 sides 上的位置，横划时带小数。 */
    val highlight: Float = 0f,
    /** 长按拉起的轮盘；为空就没有长按。 */
    val wheel: List<AppFabWheelItem> = emptyList(),
)

@Stable
class AppFabState {
    private var owner: Any? = null

    var current: AppFabSpec? by mutableStateOf(null)
        private set

    /** 页面在组合期间持续声明自己那个 FAB；后声明的页面接手。 */
    internal fun present(owner: Any, spec: AppFabSpec) {
        this.owner = owner
        current = spec
    }

    /** 只收回自己声明的那个，别的页面已经接手时不碰。 */
    internal fun release(owner: Any) {
        if (this.owner !== owner) return
        this.owner = null
        current = null
    }
}

/** 挂在 AppRoutes 上：FAB 的外观和位置归应用，做什么归当前页面。 */
val LocalAppFab = staticCompositionLocalOf<AppFabState> { error("No AppFabState provided") }

/** 让当前页面把主操作交给全局 FAB；离开组合时自动收回。 */
@Composable
fun ProvideAppFab(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    expanded: Boolean = false,
    loading: Boolean = false,
    containerColor: Color = Color.Unspecified,
    sides: List<AppFabSide> = emptyList(),
    highlight: Float = 0f,
    wheel: List<AppFabWheelItem> = emptyList(),
) {
    val state = LocalAppFab.current
    val owner = remember { Any() }
    val latestOnClick by rememberUpdatedState(onClick)
    SideEffect {
        state.present(
            owner,
            AppFabSpec(
                icon = icon,
                label = label,
                onClick = { latestOnClick() },
                expanded = expanded,
                loading = loading,
                containerColor = containerColor,
                sides = sides,
                highlight = highlight,
                wheel = wheel,
            ),
        )
    }
    DisposableEffect(state, owner) {
        onDispose { state.release(owner) }
    }
}

/**
 * 页面滚动时把 FAB 收下去，手停下来一会儿再放回来。
 * 收下去的那段高度照旧留着，滚动的列表不会跟着跳。
 */
@Stable
class AppFabHider {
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
fun rememberAppFabHider(): AppFabHider {
    val hider = remember { AppFabHider() }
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
fun rememberAppFabScrollModifier(hider: AppFabHider): Modifier {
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

/** 没有页面认领时不占高度；认领了就长出一条自己的底栏。 */
@Composable
fun AppFabHost(state: AppFabState, modifier: Modifier = Modifier, hidden: Boolean = false) {
    val spec = state.current ?: return
    val hiddenProgress by animateFloatAsState(if (hidden) 1f else 0f, rememberFixedSpec(240), label = "appFabHide")
    val withSides = spec.sides.size == SIDE_COUNT
    val contentHeight = if (withSides) (APP_FAB_DP + 6f + DOT_DP).dp else AppFabSize
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(vertical = FabStripPadding)
            .height(contentHeight),
        contentAlignment = Alignment.Center,
    ) {
        if (hiddenProgress < 1f) {
            Box(
                modifier = Modifier.graphicsLayer {
                    translationY = hiddenProgress * size.height
                    alpha = 1f - hiddenProgress
                },
            ) {
                if (withSides) {
                    StripWithSides(spec)
                } else {
                    FabButton(spec, Modifier.testTag(APP_FAB_TAG))
                }
            }
        }
    }
}

@Composable
private fun StripWithSides(spec: AppFabSpec) {
    val density = LocalDensity.current
    val dotCenter = with(density) { fabHighlightDp(spec.highlight).dp.toPx() }
    val dotColor = fabHighlightColor(spec.highlight)
    val nearest = spec.highlight.roundToInt().coerceIn(0, SIDE_COUNT - 1)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(StripGap),
        ) {
            SideButton(spec.sides[0], lit = nearest == 0)
            SideButton(spec.sides[1], lit = nearest == 1)
            FabButton(spec, Modifier.testTag(APP_FAB_TAG))
            SideButton(spec.sides[2], lit = nearest == 2)
            SideButton(spec.sides[3], lit = nearest == 3)
        }
        Box(Modifier.width(fabRowWidthDp().dp).height(HighlightDotSize)) {
            Box(
                modifier = Modifier
                    .offset { IntOffset((dotCenter - HighlightDotSize.toPx() / 2f).roundToInt(), 0) }
                    .size(HighlightDotSize)
                    .background(dotColor, CircleShape)
                    .testTag("app_fab_highlight"),
            )
        }
    }
}

@Composable
private fun SideButton(side: AppFabSide, lit: Boolean) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val active = lit || pressed
    val stroke = if (active) side.color else FabStrokeIdle
    Box(
        modifier = Modifier
            .size(SideButtonSize)
            .clip(CircleShape)
            .background(
                if (active) side.color.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                CircleShape,
            )
            .border(BorderStroke(if (active) 2.dp else 1.5.dp, stroke), CircleShape)
            .clickable(
                interactionSource = source,
                indication = ripple(bounded = false, radius = SideButtonSize / 2),
                role = Role.Button,
                onClick = side.onClick,
            )
            .semantics { contentDescription = side.label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = side.icon,
            contentDescription = null,
            modifier = Modifier.size(22.dp),
            tint = if (active) side.color else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FabButton(spec: AppFabSpec, modifier: Modifier = Modifier) {
    val container = if (spec.containerColor == Color.Unspecified) {
        FloatingActionButtonDefaults.containerColor
    } else {
        spec.containerColor
    }
    if (spec.expanded) {
        ExtendedFloatingActionButton(
            text = { Text(spec.label) },
            icon = { FabIcon(spec) },
            expanded = true,
            onClick = spec.onClick,
            containerColor = container,
            modifier = modifier,
        )
        return
    }
    val wheel = spec.wheel
    if (wheel.isEmpty()) {
        FloatingActionButton(onClick = spec.onClick, containerColor = container, modifier = modifier) {
            FabIcon(spec)
        }
        return
    }
    FabWithWheel(spec, container, modifier)
}

@Composable
private fun FabWithWheel(spec: AppFabSpec, container: Color, modifier: Modifier) {
    val wheel = spec.wheel
    val haptic = LocalHapticFeedback.current
    val radiusPx = with(LocalDensity.current) { WheelRadius.toPx() }
    val centers = remember(wheel.size, radiusPx) { wheelCenters(wheel.size, radiusPx) }
    var open by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Int?>(null) }
    val progress by animateFloatAsState(if (open) 1f else 0f, rememberFixedSpec(170), label = "appFabWheel")
    val latestWheel by rememberUpdatedState(wheel)
    val latestSelected by rememberUpdatedState(selected)
    val latestClick by rememberUpdatedState(spec.onClick)

    if (open || progress > 0f) {
        AppWheelTargets(wheel, centers, selected, progress)
    }

    val gesture = Modifier.pointerInput(wheel.size, radiusPx) {
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            // 先等一个长按阈值：抬手是点击，超时就把轮盘拉起来
            val early = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                val up = waitForUpOrCancellation()
                up?.consume()
                up != null
            }
            if (early != null) {
                if (early) latestClick()
                return@awaitEachGesture
            }
            open = true
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            try {
                while (true) {
                    val change = awaitPointerEvent().changes.singleOrNull() ?: break
                    if (change.id != down.id || change.isConsumed) break
                    val point = change.position - Offset(size.width / 2f, size.height / 2f)
                    val index = wheelTarget(centers, point, radiusPx)
                    if (index != null && index != latestSelected) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    selected = index
                    change.consume()
                    if (!change.pressed) {
                        index?.let { latestWheel.getOrNull(it)?.onClick?.invoke() }
                        break
                    }
                }
            } finally {
                open = false
                selected = null
            }
        }
    }

    FloatingActionButton(
        onClick = {},
        containerColor = container,
        modifier = modifier.then(gesture),
    ) {
        FabIcon(spec)
    }
}

@Composable
private fun AppWheelTargets(
    items: List<AppFabWheelItem>,
    centers: List<Offset>,
    selected: Int?,
    progress: Float,
) {
    val diameter = minOf(48.dp, WheelRadius * 0.39f)
    Popup(alignment = Alignment.BottomCenter) {
        Box(Modifier.size(WheelRadius * 2 + AppFabSize, WheelRadius + AppFabSize), contentAlignment = Alignment.BottomCenter) {
            selected?.let { items.getOrNull(it) }?.let { item ->
                Surface(
                    modifier = Modifier.padding(bottom = AppFabSize + 8.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                ) {
                    Text(
                        item.label,
                        Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            items.forEachIndexed { index, item ->
                val active = selected == index
                val emphasis by animateFloatAsState(if (active) 1f else 0f, rememberFixedSpec(90), label = "appWheelTarget")
                val center = centers[index]
                Surface(
                    modifier = Modifier.size(diameter).graphicsLayer {
                        translationX = center.x * progress
                        translationY = center.y * progress + size.height / 2f - AppFabSize.toPx() / 2f
                        alpha = progress
                        scaleX = progress * (1f + emphasis * 0.18f)
                        scaleY = scaleX
                    },
                    shape = CircleShape,
                    color = if (active) item.color.copy(alpha = 0.28f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(if (active) 2.dp else 1.5.dp, if (active) item.color else FabStrokeIdle),
                    shadowElevation = if (active) 6.dp else 2.dp,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.label,
                            modifier = Modifier.size(24.dp),
                            tint = if (active) item.color else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FabIcon(spec: AppFabSpec) {
    if (spec.loading) {
        CircularProgressIndicator(
            modifier = Modifier.size(24.dp),
            strokeWidth = 3.dp,
        )
        return
    }
    // 换页时不重建整个 FAB，只让图标滚一下
    AnimatedContent(
        targetState = spec.icon,
        transitionSpec = {
            (slideInVertically { it } + fadeIn()) togetherWith (slideOutVertically { -it } + fadeOut())
        },
        label = "appFabIconRoll",
    ) { icon ->
        Icon(icon, contentDescription = spec.label.takeIf { !spec.expanded })
    }
}
