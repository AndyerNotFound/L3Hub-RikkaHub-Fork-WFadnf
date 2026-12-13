package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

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
    LaunchedEffect(follow) {
        // 记录惯性滚动触底；输出增长不能撤销已经发生的触底。
        snapshotFlow { state.isScrollInProgress && !state.canScrollForward }.collect { reached ->
            if (reached && !anchor.scrollPending && !follow.locked) follow.input(true)
        }
    }
    LaunchedEffect(follow, Unit) {
        snapshotFlow { follow.pending && !state.isScrollInProgress }.collectLatest { idle ->
            if (idle) {
                delay(200)
                if (!state.isScrollInProgress && !anchor.scrollPending) {
                    anchor.pinned = false
                    follow.settle()
                }
            }
        }
    }
    LaunchedEffect(state, follow) {
        // 只追真实末项。内容缩短由 LazyColumn 自行约束，避免反向补位引发回摆。
        snapshotFlow {
            if (follow.locked && !state.isScrollInProgress) state.layoutInfo else null
        }.collect { info ->
            if (info == null || !follow.locked || !state.canScrollForward ||
                state.isScrollInProgress || anchor.scrollPending || info.totalItemsCount == 0
            ) return@collect
            val last = info.visibleItemsInfo.lastOrNull() ?: return@collect
            if (last.index != info.totalItemsCount - 1) {
                state.requestScrollToItem(info.totalItemsCount - 1)
            } else {
                val gap = last.offset + last.size + info.afterContentPadding - info.viewportEndOffset
                if (gap > 0) state.scrollBy(gap.toFloat())
            }
        }
    }
}
