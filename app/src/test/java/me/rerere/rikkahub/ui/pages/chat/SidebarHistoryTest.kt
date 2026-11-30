package me.rerere.rikkahub.ui.pages.chat

import me.rerere.rikkahub.data.datastore.ConversationSortOrder
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.Folder
import me.rerere.rikkahub.ui.views.chat.SidebarRow
import me.rerere.rikkahub.ui.views.chat.SidebarRowComposer
import me.rerere.rikkahub.ui.views.chat.SidebarSectionRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.uuid.Uuid

class SidebarHistoryTest {
    private val assistantId = Uuid.random()
    private val otherAssistantId = Uuid.random()
    private val first = Folder(assistantId = assistantId, name = "Work")
    private val second = Folder(assistantId = assistantId, name = "Work")
    private val timestamp = Instant.parse("2026-11-25T12:00:00Z")

    // 2026-11-25 是周三，所属周从周一开始。周键是 d:<段键>:<日期>，段键是文件夹 id 或 unfiled:<assistantId>。
    private val week = "2026-11-23"
    private val firstWeekKey = "d:${first.id}:$week"
    private val secondWeekKey = "d:${second.id}:$week"
    private val unfiledWeekKey = "d:unfiled:$assistantId:$week"
    private val otherUnfiledWeekKey = "d:unfiled:$otherAssistantId:$week"
    // 「聊天」Tab 只有一个段，段键是空串，于是周键里夹着一个空段。
    private val allChatsWeekKey = "d::$week"

    @Test
    fun `activity changes folder order without moving tabs or changing the selected folder`() {
        val firstChat = chat(first.id)
        val secondChat = chat(second.id).copy(updateAt = timestamp.plusSeconds(1))
        val updatedFirst = firstChat.copy(updateAt = timestamp.plusSeconds(2))
        val before = history(listOf(first, second), listOf(secondChat, firstChat))
        val after = history(listOf(first, second), listOf(updatedFirst, secondChat))

        // 文件夹 Tab 按段内最新一条会话排，最新在前；仓库给的是创建顺序，不参与。
        assertEquals(listOf(second.id, first.id), before.folders.map { it.id })
        assertEquals(listOf(first.id, second.id), after.folders.map { it.id })
        for (snapshot in listOf(before, after)) {
            assertEquals(second.id, snapshot.resolveFolderId(second.id))
            assertEquals(listOf(secondChat.id.toString()), rows(snapshot, second.id).conversationIds())
        }
    }

    @Test
    fun `flipping the direction reverses the folder tabs`() {
        val snapshot = history(
            folders = listOf(first, second),
            chats = listOf(chat(first.id), chat(second.id).copy(updateAt = timestamp.plusSeconds(1))),
            descending = false,
        )

        // 同一批会话，方向翻过来，Tab 顺序也就跟着翻。
        assertEquals(listOf(first.id, second.id), snapshot.folders.map { it.id })
    }

    @Test
    fun `missing selected folder falls back to all chats while an empty folder stays selected`() {
        val unfiledChat = chat(null)
        val snapshot = history(listOf(second), listOf(unfiledChat))

        assertNull(snapshot.resolveFolderId(first.id))
        assertEquals(listOf(unfiledChat.id.toString()), rows(snapshot, first.id).conversationIds())
        assertEquals(second.id, snapshot.resolveFolderId(second.id))
        assertTrue(rows(snapshot, second.id).isEmpty())
    }

    @Test
    fun `equal week and pinned headers use a distinct key for each folder`() {
        val chats = listOf(
            chat(first.id, pinned = true),
            chat(second.id, pinned = true),
            chat(first.id),
            chat(second.id),
        )
        val snapshot = history(listOf(first, second), chats)

        // 两个同名文件夹靠 id 区分：段键不同，周键和置顶键也就不撞。
        assertEquals(listOf("p:${first.id}", firstWeekKey), rows(snapshot, first.id).groupHeaderKeys())
        assertEquals(listOf("p:${second.id}", secondWeekKey), rows(snapshot, second.id).groupHeaderKeys())
        // 全量视图把两段依次摊平，四个标题键各自独立。
        assertEquals(
            listOf("p:${first.id}", firstWeekKey, "p:${second.id}", secondWeekKey),
            rows(snapshot, null).groupHeaderKeys(),
        )
    }

    @Test
    fun `all chats tab is one flat date header without a folder level`() {
        val snapshot = history(listOf(first, second), listOf(chat(first.id), chat(second.id)))
        val all = allChatsRows(snapshot)

        // 文件夹那一层已经不在「聊天」Tab 里了：日期标题是最高级，会话跟在它下面。
        assertEquals(
            listOf(
                SidebarRow.Kind.DATE_HEADER,
                SidebarRow.Kind.CONVERSATION,
                SidebarRow.Kind.CONVERSATION,
            ),
            all.map { it.kind },
        )
        assertEquals(listOf(allChatsWeekKey), all.filter { it.kind == SidebarRow.Kind.DATE_HEADER }.map { it.key })
        assertEquals(0, all.first { it.kind == SidebarRow.Kind.DATE_HEADER }.depth)
        assertEquals(1, all.first { it.kind == SidebarRow.Kind.CONVERSATION }.depth)
        assertTrue(all.none { it.kind == SidebarRow.Kind.FOLDER_HEADER })
    }

    @Test
    fun `same named folders fold the same week independently`() {
        val firstChat = chat(first.id)
        val secondChat = chat(second.id)
        val snapshot = history(listOf(first, second), listOf(firstChat, secondChat))

        val collapsedFirst = rows(snapshot, null, setOf(firstWeekKey))
        val firstHeaders = collapsedFirst.filter { it.kind == SidebarRow.Kind.DATE_HEADER }
        assertEquals(listOf(firstWeekKey, secondWeekKey), firstHeaders.map { it.key })
        assertEquals(listOf(true, false), firstHeaders.map { it.collapsed })
        assertEquals(listOf(secondChat.id.toString()), collapsedFirst.conversationIds())

        val collapsedSecond = rows(snapshot, null, setOf(secondWeekKey))
        assertEquals(listOf(firstChat.id.toString()), collapsedSecond.conversationIds())
        assertEquals(
            listOf(false, true),
            collapsedSecond.filter { it.kind == SidebarRow.Kind.DATE_HEADER }.map { it.collapsed },
        )

        // 文件夹 Tab 命中的是同一个周键：折叠只影响它自己那一段。
        assertTrue(rows(snapshot, first.id, setOf(firstWeekKey)).conversationIds().isEmpty())
        assertEquals(
            listOf(secondChat.id.toString()),
            rows(snapshot, second.id, setOf(firstWeekKey)).conversationIds(),
        )
    }

    @Test
    fun `week folding is consistent between all chats view and folder tab`() {
        val unfiledChat = chat(null)
        val folderChat = chat(first.id)
        val snapshot = history(listOf(first), listOf(unfiledChat, folderChat))

        for (key in listOf(unfiledWeekKey, firstWeekKey)) {
            val allView = rows(snapshot, null, setOf(key))
            assertEquals(
                listOf(key),
                allView.filter { it.kind == SidebarRow.Kind.DATE_HEADER && it.collapsed }.map { row -> row.key },
            )

            // 同一个段键在两边给出同一行：同样的 key、同样的折叠状态。
            val tabHeaders = rows(snapshot, first.id, setOf(key))
                .filter { it.kind == SidebarRow.Kind.DATE_HEADER }
            val allHeaders = allView.filter { it.kind == SidebarRow.Kind.DATE_HEADER && it.key == firstWeekKey }
            assertEquals(
                allHeaders.map { it.key to it.collapsed },
                tabHeaders.map { it.key to it.collapsed },
            )
        }

        assertEquals(
            listOf(unfiledChat.id.toString()),
            rows(snapshot, null, setOf(firstWeekKey)).conversationIds(),
        )
        assertTrue(rows(snapshot, first.id, setOf(firstWeekKey)).conversationIds().isEmpty())
        assertEquals(
            listOf(folderChat.id.toString()),
            rows(snapshot, null, setOf(unfiledWeekKey)).conversationIds(),
        )
        assertEquals(
            listOf(folderChat.id.toString()),
            rows(snapshot, first.id, setOf(unfiledWeekKey)).conversationIds(),
        )
    }

    @Test
    fun `unfiled sections stay apart across assistants`() {
        val mineChat = chat(null)
        val theirsChat = chat(null, assistantId = otherAssistantId)
        val mine = history(emptyList(), listOf(mineChat))
        val theirs = history(emptyList(), listOf(theirsChat), assistantId = otherAssistantId)
        val combined = SidebarHistory(folders = mine.folders, sections = mine.sections + theirs.sections)

        // 未归类段的键带助手 id，两个助手各占一段，不会并成一段。
        assertEquals(
            listOf("unfiled:$assistantId", "unfiled:$otherAssistantId"),
            combined.sections.map { it.key },
        )
        assertEquals(listOf(unfiledWeekKey, otherUnfiledWeekKey), rows(combined, null).groupHeaderKeys())

        // 周键带同一份段键，所以两边互不干扰。
        assertEquals(
            listOf(theirsChat.id.toString()),
            rows(combined, null, setOf(unfiledWeekKey)).conversationIds(),
        )
        assertEquals(
            listOf(mineChat.id.toString()),
            rows(combined, null, setOf(otherUnfiledWeekKey)).conversationIds(),
        )
    }

    @Test
    fun `sorting by title drops the week headers`() {
        val snapshot = history(
            folders = listOf(first),
            chats = listOf(chat(first.id), chat(first.id)),
            sortOrder = ConversationSortOrder.TITLE,
        )
        val tab = rows(snapshot, first.id)

        // 一周一周的标题会把字母顺序切碎，按标题排时只留置顶段。
        assertTrue(tab.groupHeaderKeys().isEmpty())
        assertEquals(2, tab.conversationIds().size)
    }

    private fun chat(
        folderId: Uuid?,
        pinned: Boolean = false,
        assistantId: Uuid = this.assistantId,
    ) = Conversation(
        assistantId = assistantId,
        folderId = folderId,
        messageNodes = emptyList(),
        isPinned = pinned,
        createAt = timestamp,
        updateAt = timestamp,
    )

    private fun history(
        folders: List<Folder>,
        chats: List<Conversation>,
        assistantId: Uuid = this.assistantId,
        sortOrder: ConversationSortOrder = ConversationSortOrder.UPDATE_TIME,
        descending: Boolean = true,
    ) = buildSidebarHistory(
        assistantId = assistantId,
        folders = folders,
        conversations = chats,
        sortOrder = sortOrder,
        descending = descending,
        defaultLabel = "Chat",
        weekLabel = { it.toString() },
    )

    /** 某个 Tab 的行；[requestedId] 为 null 时是全量视图（各段依次摊平）。 */
    private fun rows(history: SidebarHistory, requestedId: Uuid?, collapsed: Set<String> = emptySet()) =
        buildSidebarRows(
            sections = history.sections,
            folderId = history.resolveFolderId(requestedId),
            collapsedSections = collapsed,
            runningIds = emptySet(),
            checkedIds = emptySet(),
            defaultLabel = "Chat",
            pinnedLabel = "Pinned",
        )

    /** 「聊天」Tab 的行：走 [SidebarHistory.allChats] 那一份，与生产代码同一条路径。 */
    private fun allChatsRows(history: SidebarHistory): List<SidebarRow> {
        val section = history.allChats ?: return emptyList()
        return SidebarRowComposer.allChats(sections(listOf(section)))
    }

    private fun sections(sections: List<SidebarSection>): List<SidebarSectionRows> = buildSidebarSections(
        sections = sections,
        collapsedSections = emptySet(),
        runningIds = emptySet(),
        checkedIds = emptySet(),
        defaultLabel = "Chat",
        pinnedLabel = "Pinned",
    )

    private fun List<SidebarRow>.conversationIds() =
        filter { it.kind == SidebarRow.Kind.CONVERSATION }.map { it.conversationId }

    private fun List<SidebarRow>.folderHeaderKeys() =
        filter { it.kind == SidebarRow.Kind.FOLDER_HEADER }.map { it.key }

    private fun List<SidebarRow>.groupHeaderKeys() =
        filter { it.kind == SidebarRow.Kind.DATE_HEADER || it.kind == SidebarRow.Kind.PINNED_HEADER }
            .map { it.key }
}
