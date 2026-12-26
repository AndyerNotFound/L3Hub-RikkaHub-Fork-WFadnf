package me.rerere.rikkahub.ui.pages.assistant.detail

import kotlin.uuid.Uuid
import me.rerere.rikkahub.data.model.Assistant

/**
 * 决定助手设置页初次打开的助手：
 * 优先使用路由指定的 [requestedId]，其次是全局当前助手 [fallbackId]，最后兜底列表第一个。
 */
internal fun resolveInitialAssistantId(
    assistants: List<Assistant>,
    requestedId: String?,
    fallbackId: Uuid,
): Uuid? {
    val requestedUuid = requestedId?.let { raw -> runCatching { Uuid.parse(raw) }.getOrNull() }
    return assistants.firstOrNull { it.id == requestedUuid }?.id
        ?: assistants.firstOrNull { it.id == fallbackId }?.id
        ?: assistants.firstOrNull()?.id
}

/**
 * 当前选中助手被删除时平滑回退到全局默认助手或第一个助手，不渲染不存在的占位助手。
 */
internal fun resolveDisplayedAssistant(
    assistants: List<Assistant>,
    selectedId: Uuid?,
    fallbackId: Uuid,
): Assistant? =
    assistants.firstOrNull { it.id == selectedId }
        ?: assistants.firstOrNull { it.id == fallbackId }
        ?: assistants.firstOrNull()
