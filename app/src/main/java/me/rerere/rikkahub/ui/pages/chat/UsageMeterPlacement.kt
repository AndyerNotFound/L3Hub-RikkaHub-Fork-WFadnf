package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

internal val UsageMeterMinHeight = 56.dp

/**
 * 统计块的粘性滚动定位。
 *
 * 统计块始终挂在列表根节点同一个容器里，只按最后一条助手消息的占位位置调整偏移：
 * 消息还没滚到底部时跟着消息走，越过分界后停在输入区上方。
 *
 * 占位在 LazyColumn 里，消息滚出视口就会被回收。所以位置不能只靠占位那一份测量值：
 * 最后一条助手消息不在视口里时，按它在视口上方还是下方决定是吸底还是跟着离开。
 */
@Stable
internal class UsageMeterPlacement {
    private data class Slot(val owner: Any, val top: Int)

    private var slot by mutableStateOf<Slot?>(null)
    private var rootTop by mutableIntStateOf(0)
    private var rootHeight by mutableIntStateOf(0)
    var contentHeight by mutableIntStateOf(0)

    fun updateRoot(bounds: Rect) {
        rootTop = bounds.top.toInt()
        rootHeight = bounds.height.toInt()
    }

    /**
     * @param anchorVisible 最后一条助手消息当前在列表视口内（占位可测）
     * @param anchorBelow 不在视口内时，它是否在视口下方（被滚到前面去了）
     */
    fun offset(dockInsetPx: Int, anchorVisible: Boolean, anchorBelow: Boolean): IntOffset {
        if (rootHeight <= 0) return IntOffset.Zero
        val dockTop = (rootHeight - dockInsetPx - contentHeight).coerceAtLeast(0)
        if (!anchorVisible) {
            // 滚出视口后仍然吸底；在视口上方则跟着最后一条消息一起离开
            val top = if (anchorBelow) dockTop else -contentHeight.coerceAtLeast(1)
            return IntOffset(0, top)
        }
        val slotTop = slot?.top?.minus(rootTop) ?: dockTop
        val top = when {
            slotTop >= dockTop -> dockTop
            else -> slotTop
        }
        return IntOffset(0, top)
    }

    @Composable
    fun SlotPlaceholder() {
        val owner = remember(this) { Any() }
        DisposableEffect(owner) {
            onDispose { if (slot?.owner === owner) slot = null }
        }
        val density = LocalDensity.current
        val height = if (contentHeight > 0) {
            with(density) { contentHeight.toDp() }
        } else {
            UsageMeterMinHeight
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(height)
                .onGloballyPositioned { coords ->
                    val bounds = coords.boundsInRoot()
                    slot = Slot(owner, bounds.top.toInt())
                }
        )
    }
}
