package me.rerere.rikkahub.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf

/** 仅保护设置子页复用的表单和列表不受首页卡片布局开关影响。 */
internal val LocalSettingsCards = compositionLocalOf { false }

@Composable
internal fun SettingsSubpageTheme(content: @Composable () -> Unit) {
    // 卡片布局选项只切换设置首页；所有子页面继续沿用原有列表、表单和配色。
    CompositionLocalProvider(
        LocalSettingsCards provides false,
        content = content,
    )
}
