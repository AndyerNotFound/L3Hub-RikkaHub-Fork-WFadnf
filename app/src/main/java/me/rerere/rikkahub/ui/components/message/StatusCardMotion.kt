package me.rerere.rikkahub.ui.components.message

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.theme.motionAnimationsEnabled
import me.rerere.rikkahub.ui.theme.rememberOffsetSpec
import me.rerere.rikkahub.ui.theme.rememberRevealEnter
import me.rerere.rikkahub.ui.theme.rememberRevealExit

// 退场项暂留原位；活跃项始终按最新顺序排列。旧任务可能没有 ID，允许重复文本。
internal data class StatusKey(val id: Any, val occurrence: Int)

internal fun statusKeys(ids: List<Any>): List<StatusKey> {
    val counts = mutableMapOf<Any, Int>()
    return ids.map { id ->
        val occurrence = counts[id] ?: 0
        counts[id] = occurrence + 1
        StatusKey(id, occurrence)
    }
}

internal fun statusOrder(previous: List<StatusKey>, current: List<StatusKey>): List<StatusKey> {
    val result = current.toMutableList()
    previous.forEachIndexed { index, id ->
        if (id !in current) result.add(index.coerceAtMost(result.size), id)
    }
    return result
}

/** 空列表也要调用，直到最后一行退出。index 为 -1 表示只显示旧内容。 */
@Composable
internal fun <T : Any> StatusRows(
    items: List<T>,
    id: (T) -> Any,
    cardOwner: Any? = null,
    content: @Composable (Int, T) -> Unit,
) {
    val animated = motionAnimationsEnabled() && !LocalSettings.current.displaySetting.disableAnimations
    val keys = statusKeys(items.map(id))
    val wholeCard = cardOwner != null
    var retained by remember(cardOwner) { mutableStateOf(keys) }
    val order = if (animated) statusOrder(retained, keys) else keys
    val next = mutableListOf<StatusKey>()
    val edge = if (wholeCard) Alignment.Bottom else Alignment.Top
    val slide = rememberOffsetSpec()
    val enter = rememberRevealEnter(edge) + slideInVertically(slide) { it / (if (wholeCard) 12 else 4) }
    val exit = rememberRevealExit(edge) + slideOutVertically(slide) { if (wholeCard) it / 12 else -it / 4 }
    order.forEach { rowKey ->
        key(cardOwner, rowKey) {
            val index = keys.indexOf(rowKey)
            val live = index >= 0
            val visibility = remember(animated) { MutableTransitionState(!animated || rowKey in retained) }
            visibility.targetState = live
            val keepInComposition = live || !visibility.isIdle || visibility.currentState
            if (keepInComposition) {
                next.add(rowKey)
                AnimatedVisibility(visibleState = visibility, enter = enter, exit = exit) {
                    // 仅保留最后实际显示过的值，不把失效下标传给操作回调。
                    val last = remember { mutableStateOf(items.getOrNull(index)) }
                    if (live) SideEffect { last.value = items[index] }
                    val value = if (live) items[index] else last.value
                    if (value != null) {
                        val modifier = if (live) Modifier else Modifier.clearAndSetSemantics {}.pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                            }
                        }
                        Box(modifier) { content(index, value) }
                    }
                }
            }
        }
    }
    SideEffect { retained = next }
}
