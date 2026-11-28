package me.rerere.rikkahub.ui.pages.chat

import me.rerere.rikkahub.ui.views.chat.SidebarRow
import java.time.LocalDate
import kotlin.uuid.Uuid

/**
 * 把当前 Tab 的会话分组摊平成 Java 行模型。
 * [folderId] 为 null 时显示带文件夹标题的全量视图。
 */
internal fun buildSidebarRows(
    sections: List<SidebarSection>,
    folderId: Uuid?,
    collapsedDates: Set<LocalDate>,
    collapsedFolders: Set<String>,
    runningIds: Set<String>,
    checkedIds: Set<String>,
    defaultLabel: String,
    pinnedLabel: String,
): List<SidebarRow> {
    val rows = ArrayList<SidebarRow>()
    for (section in sections) {
        if (folderId != null && section.folderId != folderId) continue
        val sectionKey = folderCollapseKey(section.folderId)

        // 文件夹折叠属于全量视图。单独打开文件夹 Tab 时没有文件夹标题可以展开。
        if (folderId == null) {
            val collapsed = sectionKey in collapsedFolders
            rows += SidebarRow.folderHeader(
                "f:$sectionKey",
                section.label.ifBlank { defaultLabel },
                section.items.count { it is ConversationListItem.Item },
                collapsed,
                section.folderId?.toString(),
            )
            if (collapsed) continue
        }

        var collapsedWeek = false
        var conversationDepth = 1
        for (item in section.items) {
            when (item) {
                is ConversationListItem.DateHeader -> {
                    collapsedWeek = item.date in collapsedDates
                    conversationDepth = 2
                    rows += SidebarRow.dateHeader(
                        "d:$sectionKey:${item.date}",
                        item.label,
                        collapsedWeek,
                        item.date.toString(),
                    )
                }

                ConversationListItem.PinnedHeader -> {
                    collapsedWeek = false
                    conversationDepth = 2
                    rows += SidebarRow.pinnedHeader("p:$sectionKey", pinnedLabel)
                }

                is ConversationListItem.Item -> {
                    if (collapsedWeek) continue
                    val conversation = item.conversation
                    val id = conversation.id.toString()
                    rows += SidebarRow.conversation(
                        id,
                        conversation.title.ifBlank { defaultLabel },
                        conversation.isPinned,
                        id in runningIds,
                        id in checkedIds,
                        conversationDepth,
                    )
                }
            }
        }
    }
    return rows
}
