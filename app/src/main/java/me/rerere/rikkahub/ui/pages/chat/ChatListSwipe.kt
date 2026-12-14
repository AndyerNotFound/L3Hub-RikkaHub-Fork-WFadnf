package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.abs

internal enum class ChatPageView {
    Messages, Reading, Map, TaskTree;

    val showsPreview: Boolean get() = this == Map || this == TaskTree

    fun back(): ChatPageView = when (this) {
        TaskTree -> Map
        Map, Reading, Messages -> Messages
    }

    fun forLayout(threePane: Boolean): ChatPageView =
        if (threePane && this == TaskTree) Map else this
}

// 输入栏和消息必须使用同一个图层变换，不能各自启动动画。
internal fun Modifier.messagePageMotion(progress: Animatable<Float, *>, direction: LayoutDirection) =
    graphicsLayer {
        val p = progress.value.coerceIn(0f, 1f)
        translationX = p * size.width * if (direction == LayoutDirection.Rtl) 1f else -1f
        alpha = if (p == 1f) 0f else 1f - p * 0.4f
    }

internal fun settlePreview(start: Boolean, completed: Boolean, velocity: Float, threshold: Float, progress: Float) =
    when {
        !completed -> start
        abs(velocity) > threshold -> velocity > 0f
        else -> progress > 0.5f
    }

private val PreviewSwipeSpec = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 500f)

/**
 * 概览页露出的比例，0 是聊天页，1 是概览页。
 * 外部切换 [previewMode]（如顶栏按钮、点击跳转）时动画过去；手势拖动时由 [previewSwipeGesture] 直接驱动。
 */
@Composable
internal fun rememberPreviewSwipeProgress(previewMode: Boolean): Animatable<Float, *> {
    val progress = remember { Animatable(if (previewMode) 1f else 0f) }
    LaunchedEffect(previewMode) {
        val target = if (previewMode) 1f else 0f
        // 松手时手势已经带着速度动画到目标了，这里不要再打断它
        if (progress.targetValue != target || (!progress.isRunning && progress.value != target)) {
            progress.animateTo(target, PreviewSwipeSpec)
        }
    }
    return progress
}

/**
 * 聊天页向左滑进入概览，概览页向右滑返回（RTL 下方向相反）。
 * 只在方向对的时候才接管手势，反方向留给侧边抽屉；横向滚动的子组件（代码块、表格）会先消费掉事件，不受影响。
 */
internal fun Modifier.previewSwipeGesture(
    progress: Animatable<Float, *>,
    scope: CoroutineScope,
    layoutDirection: LayoutDirection,
    view: ChatPageView,
    canEnterPreview: () -> Boolean,
    isPreviewMode: () -> Boolean,
    canExitPreview: () -> Boolean = { true },
    onPreviewModeChange: (Boolean) -> Unit,
): Modifier = pointerInput(layoutDirection, progress, view) {
    // 手指往左（LTR）是进入概览的方向
    val sign = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f
    val flingThreshold = 400.dp.toPx()

    // 拖动进度自己记，不读 progress.value：snapTo 可能要等上一段动画取消才生效
    var dragProgress = 0f
    fun dragBy(dx: Float, width: Float) {
        dragProgress = (dragProgress - dx * sign / width).coerceIn(0f, 1f)
        val value = dragProgress
        scope.launch(start = CoroutineStart.UNDISPATCHED) { progress.snapTo(value) }
    }

    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val startInPreview = isPreviewMode()
        val enabled = if (startInPreview) canExitPreview() else canEnterPreview()
        if (!enabled) return@awaitEachGesture
        var slop = 0f
        val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
            val towardsPreview = -over * sign > 0
            if (towardsPreview != startInPreview) {
                change.consume()
                slop = over
            }
        } ?: return@awaitEachGesture

        val width = size.width.toFloat().coerceAtLeast(1f)
        val tracker = VelocityTracker()
        tracker.addPointerInputChange(drag)
        dragProgress = progress.value.coerceIn(0f, 1f)
        var completed = false
        try {
            dragBy(slop, width)
            // Initial 阶段接管位移。系统取消是已消费的 up，不能按正常松手提交翻页。
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes
                    .singleOrNull()?.takeIf { it.id == drag.id } ?: break
                if (change.isConsumed) break
                tracker.addPointerInputChange(change)
                if (!change.pressed) {
                    completed = change.changedToUp()
                    break
                }
                dragBy(change.positionChangeIgnoreConsumed().x, width)
                change.consume()
            }
        } finally {
            // 页面、布局方向变化也会取消 pointerInput；此时归位到最新页面，不回写旧选择。
            val current = isPreviewMode()
            val commit = completed && current == startInPreview &&
                (if (current) canExitPreview() else canEnterPreview())
            val velocity = if (commit) -tracker.calculateVelocity().x * sign else 0f
            val target = settlePreview(current, commit, velocity, flingThreshold, dragProgress)
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                progress.animateTo(
                    targetValue = if (target) 1f else 0f,
                    animationSpec = PreviewSwipeSpec,
                    initialVelocity = velocity / width,
                )
            }
            if (target != current) onPreviewModeChange(target)
        }
    }
}

// 横滚先吃完树内距离，只把起始边界剩余的拖动交给翻页；反拖先收回露出的地图。
internal fun treeEdgeProgress(progress: Float, delta: Float, width: Float): Float =
    (progress - delta / width.coerceAtLeast(1f)).coerceIn(0f, 1f)

@Composable
internal fun Modifier.treeEdgeSwipe(
    progress: Animatable<Float, *>,
    enabled: Boolean,
    onBack: () -> Unit,
): Modifier {
    val scope = rememberCoroutineScope()
    val back = rememberUpdatedState(onBack)
    val sign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    val threshold = with(LocalDensity.current) { 400.dp.toPx() }
    val width = remember { mutableFloatStateOf(1f) }
    val connection = remember(progress, enabled, sign, threshold) {
        object : NestedScrollConnection {
            private var drag: Float? = null

            private fun move(dx: Float): Offset {
                val before = drag ?: progress.value
                val after = treeEdgeProgress(before, dx * sign, width.floatValue)
                drag = after
                scope.launch(start = CoroutineStart.UNDISPATCHED) { progress.snapTo(after) }
                return Offset((before - after) * width.floatValue * sign, 0f)
            }

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || drag == null || available.x * sign >= 0f) {
                    return Offset.Zero
                }
                return move(available.x)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (!enabled || source != NestedScrollSource.UserInput || available.x * sign <= 0f) {
                    return Offset.Zero
                }
                return move(available.x)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                val position = drag ?: return Velocity.Zero
                drag = null
                val velocity = -available.x * sign
                val stay = settlePreview(true, true, velocity, threshold, position)
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    progress.animateTo(if (stay) 1f else 0f, PreviewSwipeSpec, velocity / width.floatValue)
                }
                if (!stay) back.value()
                return Velocity(available.x, 0f)
            }
        }
    }
    return onSizeChanged { width.floatValue = it.width.coerceAtLeast(1).toFloat() }.nestedScroll(connection)
}
