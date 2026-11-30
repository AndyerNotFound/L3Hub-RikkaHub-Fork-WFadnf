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
    /**
     * 「聊天」Tab 的那一份：所有会话摊平后按同一套规则排好、按日期分段。
     *
     * 与 [sections] 的区别只有一处 —— 没有文件夹这一层。日期标题和会话在两种视图里
     * 是同一套层级、同一套折叠键，所以这里直接用 [ConversationListItem] 那一套模型，
     * 桥接层摊平时的规则完全一样。
     */
    val allChats: SidebarSection? = null,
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
    val key: String,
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
    assistantId: Uuid,
    folders: List<Folder>,
    conversations: List<Conversation>,
    sortOrder: ConversationSortOrder,
    descending: Boolean,
    defaultLabel: String,
    weekLabel: (LocalDate) -> String,
): SidebarHistory {
    val byFolder = conversations.groupBy { it.folderId }
    val zoneId = ZoneId.systemDefault()

    fun section(folder: Folder?): SidebarSection {
        val chats = byFolder[folder?.id].orEmpty()
        return SidebarSection(
            key = folder?.id?.toString() ?: "unfiled:$assistantId",
            folderId = folder?.id,
            label = folder?.name ?: defaultLabel,
            items = buildSectionItems(chats, sortOrder, zoneId, weekLabel),
        )
    }

    // 文件夹 Tab 的顺序：按段内最新一条会话的时间。仓库给的是创建顺序，
    // 用户扫一眼 Tab 时想看到的是「哪个文件夹最近动过」。
    // 按标题排序时没有时间可依，退回名称升序 —— 总比留着创建顺序像样。
    val latestByFolder = byFolder.mapValues { (_, chats) ->
        chats.maxOfOrNull { it.updateAt } ?: Instant.MIN
    }
    val sortedFolders = if (sortOrder == ConversationSortOrder.TITLE) {
        folders.sortedBy { it.name.lowercase() }
    } else {
        val byLatest = folders.sortedByDescending { latestByFolder[it.id] ?: Instant.MIN }
        if (descending) byLatest else byLatest.reversed()
    }

    val sections = buildList {
        if (null in byFolder) add(section(null))
        for (folder in sortedFolders) add(section(folder))
    }

    // 「聊天」Tab 与文件夹 Tab 同构：会话直接摆在日期标题下面，没有文件夹那一层。
    // 用的是同一份已排序的会话清单（SQL 里 pinned 在前、其余按当前规则排）。
    val allChats = SidebarSection(
        key = SIDEBAR_ALL_CHATS_SECTION_KEY,
        folderId = null,
        label = "",
        items = buildSectionItems(conversations, sortOrder, zoneId, weekLabel),
    )
    return SidebarHistory(sortedFolders, sections, allChats)
}

/** 「聊天」Tab 的段键。与文件夹 id、`unfiled:<assistantId>` 都不会撞。 */
internal const val SIDEBAR_ALL_CHATS_SECTION_KEY = ""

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
        } else if (sortOrder != ConversationSortOrder.TITLE) {
            // 按标题排的时候日期没有意义：一串会话会被打散到不同的周里，
            // 那些「本周 / 上周」标题反而把字母顺序切得七零八落。只留置顶段。
            val instant = when (sortOrder) {
                ConversationSortOrder.UPDATE_TIME -> conversation.updateAt
                ConversationSortOrder.CREATE_TIME -> conversation.createAt
                // 上面已经挡掉 TITLE，这里只是让 when 完整
                ConversationSortOrder.TITLE -> conversation.updateAt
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
