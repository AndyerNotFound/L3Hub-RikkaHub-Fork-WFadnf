package me.rerere.rikkahub.ui.components.message

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import me.rerere.ai.core.MessageRole
import me.rerere.rikkahub.data.datastore.DisplaySetting
import me.rerere.rikkahub.ui.components.ui.effectSurfaceAlpha

/** 选中高亮优先于角色色，且不随气泡透明度淡掉；主题切换时直接读取当前色板。 */
internal fun chatMessageBubbleBorderColor(
    role: MessageRole,
    selected: Boolean,
    colorScheme: ColorScheme,
): Color = when {
    selected -> colorScheme.tertiary
    role == MessageRole.USER -> colorScheme.primary
    else -> colorScheme.outlineVariant
}

/** 与 effectSurface 使用同一份着色浓度，供流式输出或无 Haze 源时的静态底使用。 */
internal fun chatMessageBubbleTint(color: Color, displaySetting: DisplaySetting): Color =
    color.copy(alpha = color.alpha * displaySetting.effectSurfaceAlpha)
