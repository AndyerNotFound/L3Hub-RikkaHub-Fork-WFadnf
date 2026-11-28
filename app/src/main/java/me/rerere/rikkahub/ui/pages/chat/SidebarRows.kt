package me.rerere.rikkahub.ui.pages.chat

import me.rerere.rikkahub.ui.views.chat.SidebarRow
import kotlin.uuid.Uuid

internal fun sidebarFolderHeaderKey(sectionKey: String): String = "f:$sectionKey"

/**
 * 把当前 Tab 的会话分组摊平成 Java 行模型。
 * [folderId] 为 null 时显示带文件夹标题的全量视图。
 */
internal fun buildSidebarRows(
    sections: List<SidebarSection>,
    folderId: Uuid?,
    collapsedSections: Set<String>,
    runningIds: Set<String>,
    checkedIds: Set<String>,
    defaultLabel: String,
    pinnedLabel: String,
): List<SidebarRow> {
    val rows = ArrayList<SidebarRow>()
    for (section in sections) {
        if (folderId != null && section.folderId != folderId) continue

        // 文件夹折叠属于全量视图。单独打开文件夹 Tab 时没有文件夹标题可以展开。
        if (folderId == null) {
            val key = sidebarFolderHeaderKey(section.key)
            val collapsed = key in collapsedSections
            rows += SidebarRow.folderHeader(
                key,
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
