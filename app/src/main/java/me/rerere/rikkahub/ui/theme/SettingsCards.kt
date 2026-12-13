package me.rerere.rikkahub.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf

/** 设置子页复用的表单和列表不随卡片布局开关改变。 */
internal val LocalSettingsCards = compositionLocalOf { false }

@Composable
internal fun SettingsSubpageTheme(content: @Composable () -> Unit) {
    // 首页和助手管理页自行选择布局，不把开关传给详情页或其他子页。
    CompositionLocalProvider(
        LocalSettingsCards provides false,
        content = content,
    )
}
