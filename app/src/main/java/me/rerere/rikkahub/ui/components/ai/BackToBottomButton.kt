package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowUp02
import me.rerere.rikkahub.R

internal val BackToBottomGap = 8.dp

/**
 * 输入栏上方的回到底部按钮：与发送键共用宽度展开的进退场和主色样式。
 * 图标倒转发送箭头，背景在全局特效开启时使用输入栏同一份 Haze 源。
 */
@Composable
internal fun BackToBottomButton(
    visible: Boolean,
    onClick: () -> Unit,
    hazeState: HazeState?,
    modifier: Modifier = Modifier,
) {
    val reveal = composerReveal(visible)
    if (visible || reveal > 0f) {
        JoinedAction(
            width = ComposerButtonSize * reveal,
            first = true,
            last = true,
            click = onClick,
            modifier = modifier.testTag("chat_back_to_bottom"),
            enabled = visible,
            primary = true,
            effectHazeState = hazeState,
        ) {
            Icon(
                imageVector = HugeIcons.ArrowUp02,
                contentDescription = stringResource(R.string.chat_page_scroll_to_bottom),
                modifier = Modifier.size(ComposerButtonIconSize).graphicsLayer { rotationZ = 180f },
            )
        }
    }
}
