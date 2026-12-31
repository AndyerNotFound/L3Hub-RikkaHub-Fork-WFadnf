package me.rerere.rikkahub.data.model

/**
 * 将一次明确的开关操作应用到会话自己的快照。助手设置另用同一个操作更新，
 * 不能用任一侧的整组勾选项覆盖另一侧。系统提示和本地工具等未固定的字段直接跟随助手。
 */
internal fun Conversation.withInjectionUpdate(
    stored: Assistant,
    change: (Assistant) -> Assistant,
): Conversation? {
    if (isArchived || assistantId != stored.id) return null
    val snapshot = config ?: return this
    val updated = change(stored.withConversation(this))
    val newConfig = snapshot.copy(
        enableWebSearch = updated.enableWebSearch,
        mcpServers = updated.mcpServers,
        enabledSkills = updated.enabledSkills,
    )
    if (newConfig == snapshot && updated.modeInjectionIds == modeInjectionIds && updated.lorebookIds == lorebookIds) {
        return this
    }
    return copy(
        config = newConfig,
        modeInjectionIds = updated.modeInjectionIds,
        lorebookIds = updated.lorebookIds,
    )
}
