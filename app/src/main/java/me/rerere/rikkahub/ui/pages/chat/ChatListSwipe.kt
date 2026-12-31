package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.sqrt

// 同一条横轴：右滑到地图，左滑到任务树，两边都直接返回消息。
internal enum class ChatPageView(val offset: Float = 0f) {
    Messages, Reading, Map(-1f), TaskTree(1f);

    val showsPreview: Boolean get() = offset != 0f

    fun back(): ChatPageView = Messages
}

// 输入栏和消息必须使用同一个图层变换，不能各自启动动画。
internal fun Modifier.messagePageMotion(progress: Animatable<Float, *>, direction: LayoutDirection) =
    graphicsLayer {
        val p = progress.value.coerceIn(-1f, 1f)
        translationX = p * size.width * if (direction == LayoutDirection.Rtl) 1f else -1f
        alpha = 1f - abs(p) * 0.4f
    }

private val PreviewSwipeSpec = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 500f)

@Composable
internal fun rememberPreviewSwipeProgress(view: ChatPageView): Animatable<Float, *> {
    val progress = remember { Animatable(view.offset).apply { updateBounds(-1f, 1f) } }
    LaunchedEffect(view) {
        // 返回键、地图跳转等外部操作也走同一条轴，不重启松手时已带速度的动画。
        if (progress.targetValue != view.offset || (!progress.isRunning && progress.value != view.offset)) {
            progress.animateTo(view.offset, PreviewSwipeSpec)
        }
    }
    return progress
}

// 只在已经露出的两页之间落位。快速反甩是收回当前页，不是打开另一侧。
internal fun settleChatSwipe(position: Float, velocity: Float, flingThreshold: Float): ChatPageView {
    val open = if (abs(velocity) > flingThreshold) position * velocity > 0f else abs(position) > 0.5f
    return when {
        !open -> ChatPageView.Messages
        position < 0f -> ChatPageView.Map
        else -> ChatPageView.TaskTree
    }
}

// 树本身可以横滚。只有拖到起点后没被树消耗的距离才交给翻页手势。
private class TreeStartEdge(private val sign: Float) : NestedScrollConnection {
    var onPull: ((Float) -> Unit)? = null

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        val pull = onPull ?: return Offset.Zero
        if (source != NestedScrollSource.UserInput || available.x * sign >= 0f) return Offset.Zero
        pull(available.x)
        return Offset(available.x, 0f)
    }
}

@Composable
internal fun Modifier.chatViewSwipe(
    enabled: Boolean,
    view: ChatPageView,
    progress: Animatable<Float, *>,
    onViewChange: (ChatPageView) -> Unit,
): Modifier {
    val scope = rememberCoroutineScope()
    val currentView by rememberUpdatedState(view)
    val changeView by rememberUpdatedState(onViewChange)
    val direction = LocalLayoutDirection.current
    if (!enabled) return this
    val sign = if (direction == LayoutDirection.Rtl) 1f else -1f
    val edge = remember(view, sign) { if (view == ChatPageView.TaskTree) TreeStartEdge(sign) else null }
    val host = if (edge == null) this else nestedScroll(edge)
    return host.pointerInput(progress, view, direction) {
        val flingThreshold = 400.dp.toPx()
        val min = if (view == ChatPageView.TaskTree) 0f else -1f
        val max = if (view == ChatPageView.Map) 0f else 1f
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (down.type != PointerType.Touch || currentEvent.changes.size != 1) return@awaitEachGesture
            val tracker = VelocityTracker()
            tracker.addPointerInputChange(down)
            val slop = viewConfiguration.touchSlop
            val width = size.width.coerceAtLeast(1).toFloat()
            var dragging = false
            var completed = false
            var position = 0f
            fun dragBy(dx: Float) {
                if (!dragging) {
                    position = progress.value
                    dragging = true
                }
                position = (position + dx * sign / width).coerceIn(min, max)
                val next = position
                scope.launch(start = CoroutineStart.UNDISPATCHED) { progress.snapTo(next) }
            }
            edge?.onPull = ::dragBy
            try {
                while (true) {
                    // 先让代码块、表格等子控件处理；横向锁定后才接管后续事件。
                    val pass = if (dragging) PointerEventPass.Initial else PointerEventPass.Main
                    val change = awaitPointerEvent(pass).changes.singleOrNull() ?: break
                    if (change.id != down.id) break
                    tracker.addPointerInputChange(change)
                    // 树在 Main 消费横滚时仍要等边界回调；其它子控件消费后直接让路。
                    if (change.isConsumed && change.pressed && edge != null && pass == PointerEventPass.Main) continue
                    if (change.isConsumed) break
                    if (!change.pressed) {
                        completed = change.changedToUp()
                        break
                    }
                    val dx = if (dragging) {
                        change.position.x - change.previousPosition.x
                    } else {
                        val delta = change.position - down.position
                        if (abs(delta.y) > slop && abs(delta.y) >= abs(delta.x)) break
                        if (abs(delta.x) <= slop || abs(delta.x) <= abs(delta.y) * 1.5f) continue
                        val p = progress.value
                        if ((p >= max && delta.x * sign > 0f) || (p <= min && delta.x * sign < 0f)) break
                        delta.x - delta.x.sign * slop
                    }
                    change.consume()
                    dragBy(dx)
                }
            } finally {
                edge?.onPull = null
                if (dragging) {
                    // 系统取消、多指或外部切页不提交手势，也不能把进度留在半屏。
                    val commit = completed && currentView == view
                    val velocity = if (commit) tracker.calculateVelocity().x * sign else 0f
                    val target = if (commit) settleChatSwipe(position, velocity, flingThreshold) else currentView
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        // 限制临界阻尼弹簧的初速度，快速收回时不能冲过中点闪出另一侧。
                        val limit = sqrt(PreviewSwipeSpec.stiffness) * abs(target.offset - position)
                        val speed = (velocity / width).coerceIn(-limit, limit)
                        progress.animateTo(target.offset, PreviewSwipeSpec, speed)
                    }
                    if (target != currentView) changeView(target)
                }
            }
        }
    }
}
