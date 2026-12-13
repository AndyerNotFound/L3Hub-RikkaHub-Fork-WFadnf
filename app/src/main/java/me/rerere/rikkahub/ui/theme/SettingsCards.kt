package me.rerere.rikkahub.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf

/** 设置子页复用的表单和列表不随卡片布局开关改变。 */
internal val LocalSettingsCards = compositionLocalOf { false }

@Composable
internal fun SettingsSubpageTheme(content: @Composable () -> Unit) {
    // 设置首页和 IM 助手页各自选择布局，管理页及其他子页保持原样。
    CompositionLocalProvider(
        LocalSettingsCards provides false,
        content = content,
    )
}
