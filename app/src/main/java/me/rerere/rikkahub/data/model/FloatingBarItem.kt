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

    /** 图像生成 */
    IMAGE_GEN,

    /** 工作区设置 */
    WORKSPACES,

    /** 工作区终端 */
    TERMINAL,

    /** 搜索会话 */
    SEARCH,

    /** 设置 */
    SETTINGS,
}

/** 更多功能菜单项上限。 */
const val MAX_FLOATING_BAR_ITEMS = 5

/** 默认槽位：聊天与媒体创作。 */
val DEFAULT_FLOATING_BAR_ITEMS: List<FloatingBarItem> = listOf(
    FloatingBarItem.CHAT,
    FloatingBarItem.MEDIA_CREATION,
)
