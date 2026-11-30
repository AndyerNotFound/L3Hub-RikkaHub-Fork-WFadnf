package me.rerere.rikkahub.ui.pages.chat

import me.rerere.rikkahub.ui.views.chat.SidebarRow
import me.rerere.rikkahub.ui.views.chat.SidebarRowComposer
import me.rerere.rikkahub.ui.views.chat.SidebarSectionRows
import kotlin.uuid.Uuid

internal fun sidebarFolderHeaderKey(sectionKey: String): String =
    SidebarRowComposer.folderHeaderKey(sectionKey)

/**
 * 把当前助手的会话分组摊平成 Java 侧的段模型。
 *
 * 这里只做「业务模型 → 视图字段」的翻译：会话、文件夹、折叠状态是 Kotlin 的东西，
 * 摊平之后就不再带任何 Kotlin 类型。哪个 Tab 显示哪几行由
 * [SidebarRowComposer] 在 Java 侧拼 —— 每个 Tab 各拼一份，互不影响。
 *
 * @param folderId 为 null 时拼全量视图（带文件夹标题）
 */
internal fun buildSidebarRows(
    sections: List<SidebarSection>,
    folderId: Uuid?,
    collapsedSections: Set<String>,
    runningIds: Set<String>,
    checkedIds: Set<String>,
    defaultLabel: String,
    pinnedLabel: String,
): List<SidebarRow> = SidebarRowComposer.compose(
    buildSidebarSections(
        sections = sections,
        collapsedSections = collapsedSections,
        runningIds = runningIds,
        checkedIds = checkedIds,
        defaultLabel = defaultLabel,
        pinnedLabel = pinnedLabel,
    ),
    folderId?.toString() ?: SidebarRowComposer.ALL_CHATS_KEY,
)

/**
 * 摊平每一个段，不做 Tab 筛选。
 *
 * 结果可以反复被 [SidebarRowComposer] 使用：全量视图要文件夹标题、文件夹 Tab 不要，
 * 其余的行完全一样，所以只算一次。
 */
internal fun buildSidebarSections(
    sections: List<SidebarSection>,
    collapsedSections: Set<String>,
    runningIds: Set<String>,
    checkedIds: Set<String>,
    defaultLabel: String,
    pinnedLabel: String,
): List<SidebarSectionRows> = sections.map { section ->
    val collapsed = sidebarFolderHeaderKey(section.key) in collapsedSections
    SidebarSectionRows(
        section.key,
        section.folderId?.toString(),
        section.label.ifBlank { defaultLabel },
        section.items.count { it is ConversationListItem.Item },
        collapsed,
        buildSectionRows(section, collapsedSections, runningIds, checkedIds, defaultLabel, pinnedLabel),
    )
}

/** 段内的行：日期标题 / 置顶标题 / 会话，不含文件夹标题。 */
private fun buildSectionRows(
    section: SidebarSection,
    collapsedSections: Set<String>,
    runningIds: Set<String>,
    checkedIds: Set<String>,
    defaultLabel: String,
    pinnedLabel: String,
): List<SidebarRow> {
    val rows = ArrayList<SidebarRow>()
    var collapsedWeek = false
    var conversationDepth = 1
    for (item in section.items) {
        when (item) {
            is ConversationListItem.DateHeader -> {
                val key = "d:${section.key}:${item.date}"
                collapsedWeek = key in collapsedSections
                conversationDepth = 2
                rows += SidebarRow.dateHeader(key, item.label, collapsedWeek)
            }

            ConversationListItem.PinnedHeader -> {
                collapsedWeek = false
                conversationDepth = 2
                rows += SidebarRow.pinnedHeader("p:${section.key}", pinnedLabel)
            }

            is ConversationListItem.Item -> {
                if (collapsedWeek) continue
                val conversation = item.conversation
                val id = conversation.id.toString()
                // 目前只有「在跑」与「没在跑」两态可判：会话模型上还没有
                // 「上一次运行失败」与「已归档」这两个字段。后两态的形状与配色
                // 已经在 SidebarRow.Status 里备好，那边一带上字段，这里换成
                // if / else if 就行
                val status = if (id in runningIds) {
                    SidebarRow.Status.RUNNING
                } else {
                    SidebarRow.Status.DONE
                }
                rows += SidebarRow.conversation(
                    id,
                    conversation.title.ifBlank { defaultLabel },
                    conversation.isPinned,
                    status,
                    id in checkedIds,
                    conversationDepth,
                )
            }
        }
    }
    return rows
}
