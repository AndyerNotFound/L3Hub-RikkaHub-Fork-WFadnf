package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import me.rerere.rikkahub.ui.theme.LocalFullWidthComponents
import kotlin.math.roundToInt

internal val ChatMessageMargin = 16.dp
private val SelectionSlot = ChatMessageMargin * 2

@Composable
internal fun ChatSelectableMessage(
    progress: State<Float>,
    endAligned: Boolean,
    checked: Boolean,
    enabled: Boolean,
    onSelectChange: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val fullWidth = LocalFullWidthComponents.current
    val showCheck by remember(progress) { derivedStateOf { progress.value > 0f } }
    Box(modifier.fillMaxWidth()) {
        // 普通模式借用列表两侧留白，只改变放置位置。用户气泡已有起始留白。
        val placement = when {
            fullWidth -> Modifier.layout { measurable, constraints ->
                // 全宽消息没有可借的边距，给勾选框留出空间，避免裁掉行尾。
                val inset = (SelectionSlot.toPx() * progress.value.coerceIn(0f, 1f))
                    .roundToInt().coerceAtMost(constraints.maxWidth)
                val message = measurable.measure(constraints.offset(horizontal = -inset))
                layout(message.width + inset, message.height) { message.placeRelative(inset, 0) }
            }
            endAligned -> Modifier
            else -> Modifier.offset {
                IntOffset((ChatMessageMargin.toPx() * progress.value.coerceIn(0f, 1f)).roundToInt(), 0)
            }
        }
        Box(placement.fillMaxWidth()) { content() }
        if (showCheck) {
            Checkbox(
                checked = checked,
                enabled = enabled,
                onCheckedChange = { onSelectChange() },
                modifier = Modifier
                    .offset {
                        val margin = if (fullWidth) 0 else ChatMessageMargin.roundToPx()
                        val slide = SelectionSlot.toPx() * (1f - progress.value.coerceIn(0f, 1f))
                        IntOffset(-margin - slide.roundToInt(), 0)
                    }
                    .size(SelectionSlot)
                    .graphicsLayer { alpha = progress.value.coerceIn(0f, 1f) },
            )
        }
    }
}
