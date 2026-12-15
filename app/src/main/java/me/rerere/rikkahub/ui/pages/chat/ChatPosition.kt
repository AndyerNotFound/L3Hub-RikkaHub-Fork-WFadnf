package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.rerere.rikkahub.data.model.MessageNode

internal sealed interface ChatPosition {
    data object Bottom : ChatPosition
    data class Reading(val id: Uuid, val index: Int, val offset: Int) : ChatPosition {
        fun resolve(nodes: List<MessageNode>): Int = nodes.indexOfFirst { it.id == id }
            .takeIf { it >= 0 } ?: index.coerceAtMost(nodes.lastIndex)
    }
    data class Pinned(val id: Uuid, val offset: Int) : ChatPosition
}

@Composable
internal fun RestoreChatPosition(vm: ChatVM, list: LazyListState, anchor: ChatScrollAnchorState) {
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(vm, list, anchor) {
        val saved = vm.chatPosition
        anchor.restoringReading = false
        val job = scope.launch {
            val nodes = vm.conversation.value.messageNodes
            if (nodes.isEmpty() || anchor.awaitingSend || list.isScrollInProgress) return@launch
            when (saved) {
                null -> return@launch
                is ChatPosition.Reading -> {
                    val index = saved.resolve(nodes)
                    list.requestScrollToItem(index, if (nodes[index].id == saved.id) saved.offset else 0)
                    return@launch
                }
                is ChatPosition.Pinned -> {
                    val index = nodes.indexOfFirst { it.id == saved.id }
                    if (index < 0) return@launch
                    anchor.restorePin(saved.id)
                    list.requestScrollToItem(index, saved.offset)
                    return@launch
                }
                ChatPosition.Bottom -> Unit
            }
            // 返回时折叠卡片和输入栏会重新测量。只在入场期间追踪末项，不长期锁住列表。
            val request = anchor.scrollRequest
            withTimeoutOrNull(700L) {
                snapshotFlow { list.layoutInfo to list.isScrollInProgress }
                    .takeWhile { (_, moving) -> !moving && !anchor.awaitingSend && request == anchor.scrollRequest }
                    .collect { (info, _) ->
                        if (info.totalItemsCount > 0 && list.canScrollForward) {
                            list.requestScrollToItem(info.totalItemsCount - 1)
                        }
                    }
            }
        }
        onPauseOrDispose {
            job.cancel()
            val index = list.firstVisibleItemIndex
            val id = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.key as? Uuid
            val pin = anchor.nodeId
            vm.chatPosition = when {
                vm.conversation.value.messageNodes.isEmpty() -> null
                anchor.pinned && pin != null -> ChatPosition.Pinned(pin, if (id == pin) list.firstVisibleItemScrollOffset else 0)
                list.layoutInfo.totalItemsCount == 0 -> vm.chatPosition
                !list.canScrollForward -> ChatPosition.Bottom
                id != null -> ChatPosition.Reading(id, index, list.firstVisibleItemScrollOffset)
                else -> vm.chatPosition
            }
        }
    }
}
