package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import me.rerere.ai.ui.UIMessage
import kotlin.math.roundToInt

internal val MeterHeight = 56.dp

/**
 * 生成区域末尾的统计块（进度条 + 详细指标）。
 *
 * 块随最后一条助手消息一起在列表里滚动；当它在列表里的落点越过底部锚点（被滚到底栏后面）时，
 * 改由底部锚点绘制并让列表里的位置保留同样的高度。槽位消失（滚得更远）也保持贴底，不会消失。
 */
internal class UsageAnchors(
    private val meter: State<@Composable (Float, UIMessage?) -> Unit>,
) {
    private data class Slot(val owner: Any, val y: Int)
    private var message by mutableStateOf<Slot?>(null)
    private var dock by mutableStateOf<Slot?>(null)
    private var latest by mutableStateOf<UIMessage?>(null)
    private var contentHeightPx by mutableIntStateOf(0)

    val pinned by derivedStateOf { pinnedAt(message?.y, dock?.y) }
    val heightPx: Int get() = contentHeightPx

    @Composable
    fun MessageSlot(latestMessage: UIMessage) {
        // 槽位滚出组合后仍保留最后一条消息，贴底绘制时详细指标不会丢
        SideEffect { latest = latestMessage }
        val owner = remember(this) { Any() }
        DisposableEffect(owner) {
            onDispose { if (message?.owner === owner) message = null }
        }
        Box(Modifier.fillMaxWidth().onGloballyPositioned {
            message = Slot(owner, it.positionInRoot().y.roundToInt())
        }) {
            if (pinned) {
                val placeholder = with(LocalDensity.current) { contentHeightPx.toDp() }
                Spacer(Modifier.height(placeholder))
            } else {
                Measured(overlap = 0f, latestMessage = latestMessage)
            }
        }
    }

    @Composable
    fun DockSlot(progress: Float) {
        val owner = remember(this) { Any() }
        DisposableEffect(owner) {
            onDispose { if (dock?.owner === owner) dock = null }
        }
        Box(Modifier.fillMaxWidth().onGloballyPositioned {
            dock = Slot(owner, it.positionInRoot().y.roundToInt())
        }) {
            if (pinned) {
                Measured(overlap = 1f - progress, latestMessage = latest)
            } else if (contentHeightPx > 0) {
                // 未贴底时占住和贴底后一样的高度，底栏高度不随吸附切换跳变
                val placeholder = with(LocalDensity.current) { contentHeightPx.toDp() }
                Spacer(Modifier.height(placeholder))
            }
        }
    }

    @Composable
    private fun Measured(overlap: Float, latestMessage: UIMessage?) {
        Box(Modifier.onGloballyPositioned {
            if (it.size.height > 0) contentHeightPx = it.size.height
        }) {
            meter.value(overlap, latestMessage)
        }
    }
}

internal fun pinnedAt(messageY: Int?, dockY: Int?): Boolean =
    messageY == null || (dockY != null && messageY >= dockY)
