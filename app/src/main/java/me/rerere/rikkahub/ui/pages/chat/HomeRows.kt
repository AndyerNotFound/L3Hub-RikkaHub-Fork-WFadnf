package me.rerere.rikkahub.ui.pages.chat

import me.rerere.rikkahub.ui.views.chat.HomeRow
import me.rerere.rikkahub.ui.views.chat.HomeRowComposer
import me.rerere.rikkahub.ui.views.chat.HomeSectionRows
import kotlin.uuid.Uuid

internal fun homeFolderHeaderKey(sectionKey: String): String =
    HomeRowComposer.folderHeaderKey(sectionKey)

/**
 * 把当前助手的会话分组摊平成 Java 侧的段模型。
 *
 * 这里只做「业务模型 → 视图字段」的翻译：会话、文件夹、折叠状态是 Kotlin 的东西，
 * 摊平之后就不再带任何 Kotlin 类型。哪个 Tab 显示哪几行由
 * [HomeRowComposer] 在 Java 侧拼 —— 每个 Tab 各拼一份，互不影响。
 *
 * @param folderId 为 null 时拼全量视图（带文件夹标题）
 */
internal fun buildHomeRows(
    sections: List<HomeSection>,
    folderId: Uuid?,
    collapsedSections: Set<String>,
    runningIds: Set<String>,
    checkedIds: Set<String>,
    defaultLabel: String,
    pinnedLabel: String,
): List<HomeRow> = HomeRowComposer.compose(
    buildHomeSections(
        sections = sections,
        collapsedSections = collapsedSections,
        runningIds = runningIds,
        checkedIds = checkedIds,
        defaultLabel = defaultLabel,
        pinnedLabel = pinnedLabel,
    ),
    folderId?.toString() ?: HomeRowComposer.ALL_CHATS_KEY,
)

/**
 * 摊平每一个段，不做 Tab 筛选。
 *
 * 结果可以反复被 [HomeRowComposer] 使用：全量视图要文件夹标题、文件夹 Tab 不要，
 * 其余的行完全一样，所以只算一次。
 */
internal fun buildHomeSections(
    sections: List<HomeSection>,
    collapsedSections: Set<String>,
    runningIds: Set<String>,
    checkedIds: Set<String>,
    defaultLabel: String,
    pinnedLabel: String,
): List<HomeSectionRows> = sections.map { section ->
    val collapsed = homeFolderHeaderKey(section.key) in collapsedSections
    HomeSectionRows(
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
    section: HomeSection,
    collapsedSections: Set<String>,
    runningIds: Set<String>,
    checkedIds: Set<String>,
    defaultLabel: String,
    pinnedLabel: String,
): List<HomeRow> {
    val rows = ArrayList<HomeRow>()
    var collapsedWeek = false
    var conversationDepth = 1
    for (item in section.items) {
        when (item) {
            is ConversationListItem.DateHeader -> {
                val key = "d:${section.key}:${item.date}"
                collapsedWeek = key in collapsedSections
                conversationDepth = 2
                rows += HomeRow.dateHeader(key, item.label, collapsedWeek)
            }

            ConversationListItem.PinnedHeader -> {
                collapsedWeek = false
                conversationDepth = 2
                rows += HomeRow.pinnedHeader("p:${section.key}", pinnedLabel)
            }

            is ConversationListItem.Item -> {
                if (collapsedWeek) continue
                val conversation = item.conversation
                val id = conversation.id.toString()
                // 归档优先于运行态：一条会话被收起来了，还在不在跑都不该盖住那个黄盒
                // 「运行失败」暂时没有数据源（会话模型上没有「上次失败」这个字段），
                // 形状与配色已经在 HomeRow.Status 里备好，接上时加一个分支就行
                val status = when {
                    conversation.isArchived -> HomeRow.Status.ARCHIVED
                    id in runningIds -> HomeRow.Status.RUNNING
                    else -> HomeRow.Status.DONE
                }
                rows += HomeRow.conversation(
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
