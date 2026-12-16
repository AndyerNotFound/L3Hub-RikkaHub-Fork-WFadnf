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
 * 消息还没滚到底部时跟着消息走，越过分界后停在输入区上方。容器不变，只变位置。
 */
@Stable
internal class UsageMeterPlacement {
    private data class Slot(val owner: Any, val top: Int)

    private var slot by mutableStateOf<Slot?>(null)
    private var root by mutableStateOf<Rect?>(null)
    var left by mutableIntStateOf(0)
        private set
    var width by mutableIntStateOf(0)
        private set
    var contentHeight by mutableIntStateOf(0)

    fun updateRoot(bounds: Rect) {
        root = bounds
    }

    fun offset(dockInsetPx: Int): IntOffset {
        val bounds = root ?: return IntOffset.Zero
        val rootLeft = bounds.left.toInt()
        val rootTop = bounds.top.toInt()
        val rootHeight = bounds.height.toInt()
        val dockTop = (rootHeight - dockInsetPx - contentHeight).coerceAtLeast(0)
        val slotTop = slot?.top?.minus(rootTop)
        val top = when {
            slotTop == null -> dockTop
            slotTop >= dockTop -> dockTop
            else -> slotTop
        }
        return IntOffset((left - rootLeft).coerceAtLeast(0), top)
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
                    left = bounds.left.toInt()
                    width = bounds.width.toInt()
                    slot = Slot(owner, bounds.top.toInt())
                }
        )
    }
}
