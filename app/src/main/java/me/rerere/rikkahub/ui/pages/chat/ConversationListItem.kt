package me.rerere.rikkahub.ui.pages.chat

import me.rerere.rikkahub.data.datastore.ConversationSortOrder
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.Folder
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlin.uuid.Uuid

/** 文件夹用于 Tab，分组用于渲染会话。两者按文件夹 ID 对应。 */
internal data class SidebarHistory(
    val folders: List<Folder> = emptyList(),
    val sections: List<SidebarSection> = emptyList(),
) {
    fun resolveFolderId(id: Uuid?): Uuid? = id?.takeIf { folders.any { folder -> folder.id == id } }

    fun findConversation(id: String): Conversation? = sections.asSequence()
        .flatMap { it.items.asSequence() }
        .filterIsInstance<ConversationListItem.Item>()
        .firstOrNull { it.conversation.id.toString() == id }
        ?.conversation
}

/** folderId 为 null 时表示未归类段。 */
internal data class SidebarSection(
    val folderId: Uuid?,
    val label: String,
    val items: List<ConversationListItem>,
)

internal sealed class ConversationListItem {
    data class DateHeader(val date: LocalDate, val label: String) : ConversationListItem()
    data object PinnedHeader : ConversationListItem()
    data class Item(val conversation: Conversation) : ConversationListItem()
}

internal fun buildSidebarHistory(
    folders: List<Folder>,
    conversations: List<Conversation>,
    sortOrder: ConversationSortOrder,
    defaultLabel: String,
    weekLabel: (LocalDate) -> String,
): SidebarHistory {
    val byFolder = conversations.groupBy { it.folderId }
    val zoneId = ZoneId.systemDefault()

    fun section(folder: Folder?): SidebarSection {
        val chats = byFolder[folder?.id].orEmpty()
        return SidebarSection(
            folderId = folder?.id,
            label = folder?.name ?: defaultLabel,
            items = buildSectionItems(chats, sortOrder, zoneId, weekLabel),
        )
    }

    // 全量视图沿用活跃时间排序，Tab 保留文件夹仓库给出的顺序。
    val latestByFolder = byFolder.mapValues { (_, chats) -> chats.maxOf { it.updateAt } }
    val sections = buildList {
        if (null in byFolder) add(section(null))
        for (folder in folders.sortedByDescending { latestByFolder[it.id] ?: Instant.MIN }) {
            add(section(folder))
        }
    }
    return SidebarHistory(folders, sections)
}

private fun buildSectionItems(
    conversations: List<Conversation>,
    sortOrder: ConversationSortOrder,
    zoneId: ZoneId,
    weekLabel: (LocalDate) -> String,
): List<ConversationListItem> = buildList {
    var pinnedHeaderAdded = false
    var lastWeek: LocalDate? = null
    for (conversation in conversations) {
        if (conversation.isPinned) {
            if (!pinnedHeaderAdded) {
                add(ConversationListItem.PinnedHeader)
                pinnedHeaderAdded = true
            }
        } else {
            val instant = when (sortOrder) {
                ConversationSortOrder.UPDATE_TIME -> conversation.updateAt
                ConversationSortOrder.CREATE_TIME -> conversation.createAt
            }
            val week = instant.atZone(zoneId).toLocalDate().weekStart()
            if (week != lastWeek) {
                add(ConversationListItem.DateHeader(week, weekLabel(week)))
                lastWeek = week
            }
        }
        add(ConversationListItem.Item(conversation))
    }
}

internal fun LocalDate.weekStart(): LocalDate =
    with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

/** 文件夹折叠状态的键；folderId 为 null 时表示「未归类」那一段 */
internal fun folderCollapseKey(folderId: Uuid?): String = folderId?.toString() ?: "unfiled"
