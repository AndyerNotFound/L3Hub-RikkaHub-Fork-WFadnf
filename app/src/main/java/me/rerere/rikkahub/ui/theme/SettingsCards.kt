package me.rerere.rikkahub.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import me.rerere.rikkahub.ui.context.LocalSettings

/** 只在设置子页生效，复用的表单、列表在其他页面仍走原样式。 */
internal val LocalSettingsCards = compositionLocalOf { false }

@Composable
internal fun SettingsSubpageTheme(content: @Composable () -> Unit) {
    val cards = LocalSettings.current.displaySetting.settingsCardLayout
    val slots = LocalUiSlots.current
    val scheme = MaterialTheme.colorScheme
    val pageSlots = remember(cards, slots, scheme) {
        if (cards) slots.copy(
            pageBackground = scheme.surface,
            topBar = scheme.surface,
            card = scheme.surfaceContainer,
            listItem = scheme.surfaceContainer,
        ) else slots
    }
    // 两种布局保留同一棵子树，切换开关不重建页面的滚动状态、编辑草稿和启动器。
    CompositionLocalProvider(
        LocalSettingsCards provides cards,
        LocalUiSlots provides pageSlots,
        content = content,
    )
}
