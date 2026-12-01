package me.rerere.rikkahub.ui.style

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Tab
import androidx.compose.material3.TabIndicatorScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.datastore.AnimationSpeed
import me.rerere.rikkahub.ui.theme.LocalAnimationSpeed
import me.rerere.rikkahub.ui.theme.motionAnimationsEnabled

/** 指示线的高度，与 M3 的 PrimaryNavigationTab 规格一致。 */
private val IndicatorHeight = 3.dp

/**
 * 指示线两端的圆角：只圆上面两个角。
 *
 * 与首页那条 Tab 用的 `m3_tabs_rounded_line_indicator` 一致 —— 3dp 高的条子上
 * 四角全圆和只圆上面看着差不多，但贴着底边时下沿必须是齐的，否则会露出一条缝。
 */
private val IndicatorShape = RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)

/** Tab 条的高度：首页那条 TabLayout 写死 48dp。 */
private val TabHeight = 48.dp

/** 行内图标的大小：首页 TabLayout 没有图标，聊天顶栏那条是 `tabInlineLabel` + 18dp。 */
val AppTabIconSize = 18.dp

/**
 * 各页面通用的 Tab 条，观感照「首页概览」那条来：
 *
 * - 容器是透明的，底下没有分隔线 —— Tab 条浮在页面底色上，不像一块单独的卡片；
 * - 指示线 3dp 高、两端圆角、颜色走 primary，**占满整个 Tab**（不是只盖住文字）；
 * - 切 Tab 时指示线先被拉长、再合拢：两条边各跑各的弹簧，前面那条先到、后面那条追上。
 *   这是 Material `TabLayout` 的 elastic 模式（首页那条 Tab 用的就是它），Compose 这套
 *   只给了一个 offset + width 的同参动画，做不出拉长，所以指示线自己量、自己排。
 * - 选中的字是 primary，未选中是 onSurfaceVariant。
 */
@Composable
fun AppTabRow(
    selectedTabIndex: Int,
    modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState(),
    edgePadding: Dp = 16.dp,
    minTabWidth: Dp = 72.dp,
    tabs: @Composable () -> Unit,
) {
    // 只用可滚动那一档：首页的 TabLayout 是 tabMode="scrollable" + tabGravity="start"，
    // 几个 Tab 从左往右排、宽度按内容走。固定平分那一档（tabMode="fixed"）在首页没有对应物，
    // 少一个可选项，各页面才不会又长出第二种样子
    PrimaryScrollableTabRow(
        selectedTabIndex = selectedTabIndex,
        modifier = modifier,
        scrollState = scrollState,
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        edgePadding = edgePadding,
        indicator = { HomeStyleIndicator(selectedTabIndex = selectedTabIndex) },
        divider = {},
        minTabWidth = minTabWidth,
        tabs = tabs,
    )
}

/**
 * Tab 条里的一格。选中态走 primary、未选中走 onSurfaceVariant —— 和首页那条一致。
 *
 * 不直接调 `Tab` 是为了让这几件事只有一处可改：
 * - **行高 48dp**：M3 的 Tab 一旦拿到 `icon` 槽就把图标顶到文字上方，行高涨到 60dp 以上，
 *   和首页那条差一截；
 * - **图标走行内**（TabLayout 的 `tabInlineLabel`）：图标与文字同一排，中间 8dp；
 * - **字号 13sp**：首页用的是 `TextAppearance.M3.LabelLarge` 收回 13sp，M3 默认是 14sp；
 * - **选中 / 未选中色**：`Tab` 的这两个色都是默认值，每个调用点自己填一遍就会走样。
 */
@Composable
fun AppTab(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    text: @Composable () -> Unit,
    icon: (@Composable () -> Unit)? = null,
) {
    Tab(
        selected = selected,
        onClick = onClick,
        modifier = modifier.height(TabHeight),
        selectedContentColor = MaterialTheme.colorScheme.primary,
        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        text = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                icon?.invoke()
                ProvideTextStyle(
                    MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                    content = text,
                )
            }
        },
    )
}

/**
 * 指示线的两条边。分开存是因为它们要跑不同的弹簧：先到的那条把条子拉长，后到的那条把它合回去。
 *
 * 首次测量前两者都是 null，测量里就地补上 —— 这样第一帧不会闪一条宽度为 0 的线。
 */
private class IndicatorEdges {
    var left: Animatable<Dp, AnimationVector1D>? = null
    var right: Animatable<Dp, AnimationVector1D>? = null

    // 上一次「已经起跑」的目标：判断该不该再起一段，也用来判断往哪边走。
    // 记在这里而不是读 Animatable.targetValue —— animateTo 在协程里跑，
    // 紧接着的下一帧可能还没看到它更新，会白起一段。
    var targetLeft: Dp? = null
    var targetRight: Dp? = null

    /** Tab 的个数。集合换了（分组变了、标签页被关掉）就不再是同一排，下一次测量直接落位。 */
    var tabCount: Int = -1

    fun reset() {
        left = null
        right = null
        targetLeft = null
        targetRight = null
    }
}

/** 两条边各自的曲线：leading 先到、trailing 后追，中间那一刻就是「拉长再合拢」。 */
private class IndicatorSpecs(
    val leading: FiniteAnimationSpec<Dp>,
    val trailing: FiniteAnimationSpec<Dp>,
)

@Composable
private fun rememberIndicatorSpecs(): IndicatorSpecs {
    if (!motionAnimationsEnabled()) return IndicatorSpecs(snap(), snap())
    return when (LocalAnimationSpeed.current) {
        AnimationSpeed.SYSTEM -> IndicatorSpecs(
            leading = spring(dampingRatio = 0.8f, stiffness = 1000f),
            trailing = spring(dampingRatio = 0.9f, stiffness = 320f),
        )

        AnimationSpeed.FAST -> IndicatorSpecs(
            leading = spring(dampingRatio = 0.85f, stiffness = 1500f),
            trailing = spring(dampingRatio = 0.92f, stiffness = 560f),
        )

        AnimationSpeed.GENTLE -> IndicatorSpecs(
            leading = spring(dampingRatio = 0.75f, stiffness = 560f),
            trailing = spring(dampingRatio = 0.88f, stiffness = 190f),
        )
    }
}

@Composable
private fun TabIndicatorScope.HomeStyleIndicator(selectedTabIndex: Int) {
    val color = MaterialTheme.colorScheme.primary
    val edges = remember { IndicatorEdges() }
    val specs = rememberIndicatorSpecs()
    val scope = rememberCoroutineScope()

    Spacer(
        modifier = Modifier
            // 报出的宽度是「整个 Tab 的宽度」：TabRow 会按 (tabWidth - 报出宽度) / 2 居中摆放，
            // 于是偏移正好是 0，指示条落在 Tab 自己的坐标系里，再由下面按动画值平移。
            .tabIndicatorLayout { measurable, _, positions ->
                val target = positions.getOrNull(selectedTabIndex)
                if (target == null) {
                    // Tab 还没量出来，或者选中项一时越界（比如文件夹列表为空）：把状态清掉，
                    // 等下一次有效的测量直接落位，不从某个旧坐标弹过来
                    edges.reset()
                    edges.tabCount = positions.size
                    return@tabIndicatorLayout layout(0, 0) {}
                }
                if (edges.tabCount != positions.size) {
                    // 换了一排 Tab：这些坐标跟上一条线没有关系
                    edges.reset()
                    edges.tabCount = positions.size
                }
                val targetLeft = target.left
                val targetRight = target.left + target.width

                if (edges.left == null || edges.right == null) {
                    edges.left = Animatable(targetLeft, Dp.VectorConverter)
                    edges.right = Animatable(targetRight, Dp.VectorConverter)
                    edges.targetLeft = targetLeft
                    edges.targetRight = targetRight
                }
                val leftAnim = edges.left!!
                val rightAnim = edges.right!!

                if (edges.targetLeft != targetLeft || edges.targetRight != targetRight) {
                    // 往右走：右边先到、左边后追；往左走反过来。方向在起跑的这一刻定下来，
                    // 跑起来就不再改 —— 中途改曲线会让弹簧从半路重新起跑，看着像卡一下。
                    val goingRight = targetLeft > (edges.targetLeft ?: targetLeft)
                    edges.targetLeft = targetLeft
                    edges.targetRight = targetRight
                    scope.launch {
                        leftAnim.animateTo(
                            targetValue = targetLeft,
                            animationSpec = if (goingRight) specs.trailing else specs.leading,
                        )
                    }
                    scope.launch {
                        rightAnim.animateTo(
                            targetValue = targetRight,
                            animationSpec = if (goingRight) specs.leading else specs.trailing,
                        )
                    }
                }

                val left = leftAnim.value
                val width = (rightAnim.value - left).coerceAtLeast(0.dp)
                val indicatorHeight = IndicatorHeight.roundToPx()
                val placeable = measurable.measure(
                    Constraints.fixed(
                        width = width.roundToPx().coerceAtLeast(0),
                        height = indicatorHeight,
                    )
                )
                // 容器是父布局用 placeRelative 摆的，RTL 下已经被镜像过一道；
                // 里面这一层是 place，不会镜像，所以这里要自己取反（M3 官方指示线同样如此）
                val x = if (layoutDirection == LayoutDirection.Ltr) left else -left
                layout(target.width.roundToPx(), indicatorHeight) {
                    placeable.place(x.roundToPx(), 0)
                }
            }
            .height(IndicatorHeight)
            .background(color = color, shape = IndicatorShape)
    )
}
