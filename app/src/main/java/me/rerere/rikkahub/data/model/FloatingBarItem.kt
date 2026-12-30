package me.rerere.rikkahub.data.model

import kotlinx.serialization.Serializable

/** 更多功能菜单项。保留原枚举及序列化名称，顺序与旧悬浮栏一致。 */
@Serializable
enum class FloatingBarItem {
    /** 打开会话列表 */
    CHAT,

    /** 媒体创作 */
    MEDIA_CREATION,

    /** 翻译 */
    TRANSLATOR,

    /** 助手 */
    ASSISTANT,

    /** 收藏 */
    FAVORITE,

    /** 历史记录 */
    HISTORY,

    /** 用量统计 */
    STATS,

    /** 图像生成（旧菜单保留；入口已并入媒体创作） */
    IMAGE_GEN,

    /** 工作区设置 */
    WORKSPACES,

    /** 工作区终端 */
    TERMINAL,

    /** 搜索会话 */
    SEARCH,

    /** 设置 */
    SETTINGS,

    NEW_CHAT,
    DETAILS,
    PROMPTS,
    QUICK_MESSAGES,
    PROVIDERS,
    MCP,
    READING,
    EXPORT,
    /** Retained only for decoding old saved menus; normalization removes it. */
    TASK_TREE,
    MAP,
    NOTICES,
}

/** 默认槽位：聊天与媒体创作。 */
val DEFAULT_FLOATING_BAR_ITEMS: List<FloatingBarItem> = listOf(
    FloatingBarItem.CHAT,
    FloatingBarItem.MEDIA_CREATION,
)

internal const val FAB_WHEEL_LIMIT = 8

internal val DEFAULT_FAB_WHEEL_ITEMS = listOf(
    FloatingBarItem.CHAT, FloatingBarItem.SEARCH, FloatingBarItem.NEW_CHAT,
    FloatingBarItem.ASSISTANT, FloatingBarItem.SETTINGS,
)

internal fun List<FloatingBarItem>.wheelItems() = distinct().take(FAB_WHEEL_LIMIT)

internal fun List<FloatingBarItem>.setFeatureEnabled(
    feature: FloatingBarItem,
    enabled: Boolean,
    limit: Int = Int.MAX_VALUE,
): List<FloatingBarItem> = when {
    !enabled -> filterNot { it == feature }
    feature in this || size >= limit -> this
    else -> this + feature
}

internal fun List<FloatingBarItem>.moveFeature(
    source: FloatingBarItem,
    target: FloatingBarItem,
): List<FloatingBarItem> {
    val from = indexOf(source)
    val to = indexOf(target)
    if (from < 0 || to < 0 || from == to) return this
    return toMutableList().apply { add(to, removeAt(from)) }
}
