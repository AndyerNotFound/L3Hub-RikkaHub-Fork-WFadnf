package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import kotlin.uuid.Uuid
import me.rerere.rikkahub.data.model.MessageNode

internal sealed interface ChatPosition {
    data object Bottom : ChatPosition
    data class Header(val offset: Int) : ChatPosition
    data class Reading(val id: Uuid, val index: Int, val offset: Int) : ChatPosition {
        /** 保存的 index 是消息下标，UI 定位时统一加固定首项。 */
        fun resolve(nodes: List<MessageNode>): Int {
            if (nodes.getOrNull(index)?.id == id) return index
            return nodes.indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: index.coerceIn(0, nodes.lastIndex)
        }
    }
    data class Pinned(val id: Uuid, val offset: Int) : ChatPosition
}

/** 随返回栈保存的是位置和测量值，不持有列表、消息或页面本身。 */
internal data class ChatViewport(
    val position: ChatPosition,
    val anchorId: Uuid?,
    val lastNodeId: Uuid,
    val anchorHeight: Int,
    val lastNodeMinHeight: Int,
)

internal fun ChatScrollAnchorState.restoreMeasurements(saved: ChatViewport, nodes: List<MessageNode>) {
    if (followReply || awaitingSend) return
    onMessagesChanged(nodes)
    if (nodeId == null || nodeId != saved.anchorId || nodes.lastOrNull()?.id != saved.lastNodeId) {
        minHeight.intValue = 0
        return
    }
    anchorMessageHeight = saved.anchorHeight
    minHeight.intValue = saved.lastNodeMinHeight
}

private fun LazyListState.captureViewport(anchor: ChatScrollAnchorState, lastNodeId: Uuid): ChatViewport? {
    val info = layoutInfo
    if (info.totalItemsCount == 0) return null
    val first = firstVisibleItemIndex
    val index = messageIndexFromChatList(first)
    val id = info.visibleItemsInfo.firstOrNull { it.index == first }?.key as? Uuid
    val pin = anchor.nodeId
    val offset = firstVisibleItemScrollOffset
    val position = when {
        anchor.pinned && pin != null -> ChatPosition.Pinned(pin, if (id == pin) offset else 0)
        !canScrollForward -> ChatPosition.Bottom
        index == null -> ChatPosition.Header(offset)
        id != null -> ChatPosition.Reading(id, index, offset)
        else -> return null
    }
    return ChatViewport(position, pin, lastNodeId, anchor.anchorMessageHeight, anchor.minHeight.intValue)
}

internal fun restoreChatPosition(
    list: LazyListState,
    anchor: ChatScrollAnchorState,
    nodes: List<MessageNode>,
    saved: ChatViewport?,
    nodeId: Uuid?,
) {
    if (nodes.isEmpty() || anchor.awaitingSend || list.isScrollInProgress) return
    if (saved != null) anchor.restoreMeasurements(saved, nodes)
    // 地图选中轮次时，目标已写进列表。普通横滑则沿用列表自身的阅读位置，
    // 只有原先贴底时才需要在首帧追上侧页期间增长的回复。
    if (anchor.restoringReading) return
    if (list.layoutInfo.totalItemsCount > 0 && saved?.position != ChatPosition.Bottom) return
    // 深链只在首次进入时生效，返回时以离开前的阅读位置为准。
    val position = saved?.position ?: nodeId?.let { id ->
        val index = nodes.indexOfFirst { it.id == id }
        if (index >= 0) ChatPosition.Reading(id, index, 0) else null
    } ?: ChatPosition.Bottom
    anchor.restoringReading = position != ChatPosition.Bottom
    when (position) {
        is ChatPosition.Header -> list.requestScrollToItem(0, position.offset)
        is ChatPosition.Reading -> {
            val index = position.resolve(nodes)
            val offset = if (nodes[index].id == position.id) position.offset else 0
            list.requestScrollToItem(chatListIndex(index), offset)
        }
        is ChatPosition.Pinned -> {
            val index = nodes.indexOfFirst { it.id == position.id }
            if (index < 0) return
            if (anchor.nodeId == position.id) anchor.restorePin(position.id)
            list.requestScrollToItem(chatListIndex(index), position.offset)
        }
        // 末尾还有建议、引导卡和占位项。越过它们，首轮测量会直接约束到实际末尾。
        ChatPosition.Bottom -> list.requestScrollToItem(chatListIndex(nodes.size) + 4)
    }
}

@Composable
internal fun ChatPositionEffect(state: ChatPageUiState, anchor: ChatScrollAnchorState, nodeId: Uuid?) {
    val vm = state.vm
    val list = state.chatListState
    val conversation = state.conversationState
    val currentAnchor = rememberUpdatedState(anchor)
    // 只在消息列表重新挂载时定位，不在每次 ON_RESUME 时重放旧快照。
    // 空会话就绪时也只进入一次，后续首条消息交给发送锚点。
    if (vm.conversationReady || state.messageCount > 0) {
        DisposableEffect(vm, list) {
            restoreChatPosition(list, anchor, vm.conversation.value.messageNodes, vm.chatViewport, nodeId)
            onDispose {
                val last = conversation.value.messageNodes.lastOrNull()
                vm.chatViewport = if (last == null) null else {
                    list.captureViewport(currentAnchor.value, last.id) ?: vm.chatViewport
                }
            }
        }
    }
}
