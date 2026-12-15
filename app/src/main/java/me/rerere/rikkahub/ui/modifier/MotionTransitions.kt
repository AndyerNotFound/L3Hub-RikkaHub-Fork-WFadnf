package me.rerere.rikkahub.ui.modifier

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberOffsetSpec
import me.rerere.rikkahub.ui.theme.rememberRevealEnter
import me.rerere.rikkahub.ui.theme.rememberRevealEnterHorizontal
import me.rerere.rikkahub.ui.theme.rememberRevealExit
import me.rerere.rikkahub.ui.theme.rememberRevealExitHorizontal
import me.rerere.rikkahub.ui.theme.rememberSizeSpec
import me.rerere.rikkahub.ui.theme.rememberSpatialSpec
import kotlin.math.roundToInt

@Composable
fun MotionExpandCollapse(
    visible: Boolean,
    modifier: Modifier = Modifier,
    // 进出同侧：顶边固定，内容从顶边展开、往顶边收起
    enter: EnterTransition = rememberRevealEnter(),
    exit: ExitTransition = rememberRevealExit(),
    content: @Composable AnimatedVisibilityScope.() -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = enter,
        exit = exit,
        content = content,
    )
}

/**
 * 与 [MotionExpandCollapse] 相同，但完全收起且退场播完后不再占位。
 *
 * 放进 `Column(verticalArrangement = Arrangement.spacedBy(...))` 时，一个隐藏的 0 高度
 * 节点仍会多出一段间距；这一版收完就从布局里消失，展开时再重新加入。
 */
@Composable
fun MotionExpandCollapseWhen(
    visible: Boolean,
    modifier: Modifier = Modifier,
    enter: EnterTransition = rememberRevealEnter(),
    exit: ExitTransition = rememberRevealExit(),
    content: @Composable AnimatedVisibilityScope.() -> Unit,
) {
    val state = remember { MutableTransitionState(visible) }
    state.targetState = visible
    if (state.isIdle && !state.currentState) return
    AnimatedVisibility(
        visibleState = state,
        modifier = modifier,
        enter = enter,
        exit = exit,
        content = content,
    )
}

/**
 * [MotionExpandCollapse] 的 [MutableTransitionState] 版本：调用方要自己控制初始状态
 * （例如按消息 id 重置、避免切换内容时闪一次动画）时用它。
 * 其余行为与 Boolean 版完全一致，内部按 targetState 委托过去。
 */
@Composable
fun MotionExpandCollapse(
    visibleState: MutableTransitionState<Boolean>,
    modifier: Modifier = Modifier,
    enter: EnterTransition = rememberRevealEnter(),
    exit: ExitTransition = rememberRevealExit(),
    content: @Composable AnimatedVisibilityScope.() -> Unit,
) {
    MotionExpandCollapse(
        visible = visibleState.targetState,
        modifier = modifier,
        enter = enter,
        exit = exit,
        content = content,
    )
}

/**
 * 贴着上一块内容向下长出来的「滑出」收放：高度、内容位移、透明度走同一条时间线。
 *
 * 只做高度收放时，内容是被一点点裁开露出来的，观感更接近「揭开」而不是「滑出」；
 * 这里让内容自己从上方滑进来，收起时沿进场那一侧原路滑回去——进出同参同向、曲线与时长一致，
 * 两端都不会一帧硬切。适用于挂上去就会顶动下方组件的收纳条（如消息下面的「本轮改动」）。
 */
@Composable
fun MotionSlideReveal(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable AnimatedVisibilityScope.() -> Unit,
) {
    // 高度与位移各取一份同档位的空间曲线：两条时间线一致，展开/收起都不会一边先到
    val sizeSpec = rememberSizeSpec()
    val offsetSpec = rememberOffsetSpec()
    val effectsSpec = rememberEffectsSpec<Float>()
    MotionExpandCollapse(
        visible = visible,
        modifier = modifier,
        // 收放从顶边起、往顶边收：expandVertically / shrinkVertically 的默认对齐是
        // Bottom / Top，必须两边都写出来才是同一侧；内容再沿同一条上下路径滑出滑回
        enter = expandVertically(animationSpec = sizeSpec, expandFrom = Alignment.Top) +
            slideInVertically(offsetSpec) { -it / 2 } +
            fadeIn(effectsSpec),
        exit = shrinkVertically(animationSpec = sizeSpec, shrinkTowards = Alignment.Top) +
            slideOutVertically(offsetSpec) { -it / 2 } +
            fadeOut(effectsSpec),
        content = content,
    )
}

/**
 * [MotionExpandCollapse] 的横向版本：宽度收放，用于按钮文字、侧栏一类从左往右挤出的内容。
 */
@Composable
fun MotionExpandCollapseHorizontal(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable AnimatedVisibilityScope.() -> Unit,
) {
    MotionExpandCollapse(
        visible = visible,
        modifier = modifier,
        enter = rememberRevealEnterHorizontal(),
        exit = rememberRevealExitHorizontal(),
        content = content,
    )
}

/**
 * 容器高度的弹性伸展与折叠：内容变少时高度按空间曲线收回来。
 *
 * 只改报告给父布局的高度，内容仍按自然高度排版并贴顶放置，超出的那一截由外层裁掉，
 * 所以文字不会在伸缩过程中重新换行；气泡自己的圆角与背景跟着报告高度走。
 *
 * 增长是否也动画由 [animateGrowth] 决定，默认直接跟上：流式追加时高度每来一段文本就要追一次，
 * 而动画对象是测量阶段读的，动画一推进整棵内容就要重新测量一遍，逐帧失效的正是这一段。
 * 内容变短（折叠、卡片收起）时仍然走动画，那个方向才有可见的收放过程。
 *
 * [enabled] 为 false 时原样返回。
 */
@Composable
fun Modifier.motionStretchHeight(
    enabled: Boolean = true,
    animateGrowth: Boolean = false,
    animationSpec: FiniteAnimationSpec<Float> = rememberSpatialSpec(),
): Modifier {
    if (!enabled) return this
    val scope = rememberCoroutineScope()
    val state = remember { StretchHeightState() }
    return this
        // 内容按自然高度排版，比报告出去的高度长；裁切线就是气泡当前的底边
        .clipToBounds()
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            val natural = placeable.height.toFloat()
            if (state.target != natural) {
                state.target = natural
                state.job?.cancel()
                // 增长不跑动画。下一次收缩在本轮测量就从实际高度起步，不能等协程对齐旧值。
                val from = state.reported
                state.animatable = if (from != null && (animateGrowth || natural < from)) {
                    Animatable(from).also { motion ->
                        state.job = scope.launch { motion.animateTo(natural, animationSpec) }
                    }
                } else null
            }
            val value = state.animatable?.value ?: natural
            val reported = if (animateGrowth) value else maxOf(natural, value)
            val height = constraints.constrainHeight(reported.roundToInt())
            state.reported = height.toFloat()
            layout(placeable.width, height) { placeable.place(0, 0) }
        }
}

/** [motionStretchHeight] 的动画对象挂在组合外：测量里懒创建，绘制层只读。 */
private class StretchHeightState {
    var animatable: Animatable<Float, AnimationVector1D>? = null
    var job: Job? = null
    var target: Float? = null
    var reported: Float? = null
}

/**
 * 内容刷新 / 切换时的纵向滚动过渡：新内容从下方滚入，旧内容沿同一条路径向下退出。
 * 尺寸变化用 `SizeTransform(clip = false)` 收放，滚入的内容不会被容器边缘提前裁掉。
 */
@Composable
fun <S> MotionScrollSwap(
    targetState: S,
    modifier: Modifier = Modifier,
    enterTravel: Dp = 32.dp,
    exitTravel: Dp = enterTravel,
    contentAlignment: Alignment = Alignment.TopStart,
    label: String = "MotionScrollSwap",
    content: @Composable AnimatedContentScope.(S) -> Unit,
) {
    val density = LocalDensity.current
    val enterDistance = with(density) { enterTravel.roundToPx() }
    val exitDistance = with(density) { exitTravel.roundToPx() }
    // 进出共用同一组曲线：位移、透明度、尺寸走同一条时间线
    val slideSpec = rememberOffsetSpec()
    val fadeSpec = rememberEffectsSpec<Float>()
    val sizeSpec = rememberSizeSpec()

    AnimatedContent(
        targetState = targetState,
        modifier = modifier,
        transitionSpec = {
            (slideInVertically(slideSpec) { enterDistance } + fadeIn(fadeSpec)) togetherWith
                (slideOutVertically(slideSpec) { exitDistance } + fadeOut(fadeSpec)) using
                SizeTransform(clip = false) { _, _ -> sizeSpec }
        },
        contentAlignment = contentAlignment,
        label = label,
        content = content,
    )
}
