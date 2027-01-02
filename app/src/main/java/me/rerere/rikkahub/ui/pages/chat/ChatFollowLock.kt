package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

internal class ChatFollowLock(initiallyLocked: Boolean) {
    var locked by mutableStateOf(initiallyLocked)
        private set
    var pending by mutableStateOf(false)
        private set

    fun input(atBottom: Boolean) {
        locked = false
        pending = atBottom
    }

    fun settle() {
        if (!pending) return
        pending = false
        locked = true
    }
}

@Composable
internal fun FollowStreamingReply(
    state: LazyListState,
    anchor: ChatScrollAnchorState,
    follow: ChatFollowLock,
) {
    LaunchedEffect(state, anchor, follow) {
        launch {
            // 记录惯性滚动触底；输出增长不能撤销已经发生的触底。
            snapshotFlow { state.isScrollInProgress && !state.canScrollForward }.collect { reached ->
                if (reached && !anchor.scrollPending && !follow.locked) follow.input(true)
            }
        }
        launch {
            snapshotFlow {
                follow.pending && !state.isScrollInProgress && !anchor.scrollPending
            }.collectLatest { idle ->
                if (!idle) return@collectLatest
                delay(200)
                if (follow.pending && !state.isScrollInProgress && !anchor.scrollPending) {
                    anchor.pinned = false
                    follow.settle()
                }
            }
        }
        // 只在内容溢出时定位。直接指定末项的落点，让下一次测量把这期间新增的行一起算进去。
        // 不按上一帧的高度差发起滚动，否则每次换行都会切换滚动状态、触发快速跳转按钮。
        snapshotFlow {
            if (follow.locked && !anchor.scrollPending && !state.isScrollInProgress && state.canScrollForward) {
                state.layoutInfo
            } else null
        }.collect { info ->
            if (info == null || info.totalItemsCount == 0) return@collect
            val end = info.viewportEndOffset - info.afterContentPadding
            if (end <= 0) return@collect
            val lastIndex = info.totalItemsCount - 1
            val last = info.visibleItemsInfo.lastOrNull() ?: return@collect
            if (last.index == lastIndex && last.offset + last.size <= end) return@collect
            // 末项是固定高度的占位。可见时直接对齐底边，不可见时由列表从末项向前填满视口。
            val offset = if (last.index == lastIndex) last.size - end else 0
            state.requestScrollToItem(lastIndex, offset)
        }
    }
}
