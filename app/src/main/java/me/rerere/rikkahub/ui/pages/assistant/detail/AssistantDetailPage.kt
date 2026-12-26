package me.rerere.rikkahub.ui.pages.assistant.detail

import androidx.compose.runtime.Composable

/**
 * 兼容旧调用点：原大头像 + 链接中转首页已移除，统一进入助手设置表单页。
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun AssistantDetailPage(id: String, fromHomeCard: Boolean = false) {
    AssistantSettingsPage(id = id)
}
