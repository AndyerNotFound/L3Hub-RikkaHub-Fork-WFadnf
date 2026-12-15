package me.rerere.rikkahub.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf

/** 设置首页使用固定网格，子页保持列表布局。 */
internal val LocalSettingsCards = compositionLocalOf { false }

@Composable
internal fun SettingsSubpageTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalSettingsCards provides false,
        content = content,
    )
}
