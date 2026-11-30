package me.rerere.rikkahub.ui.pages.chat

import me.rerere.rikkahub.data.datastore.ConversationSortOrder
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.Folder
import me.rerere.rikkahub.ui.views.chat.SidebarRow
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

    @Test
    fun `activity changes section order without moving tabs or changing the selected folder`() {
        val firstChat = chat(first.id)
        val secondChat = chat(second.id).copy(updateAt = timestamp.plusSeconds(1))
        val updatedFirst = firstChat.copy(updateAt = timestamp.plusSeconds(2))
        val before = history(listOf(first, second), listOf(secondChat, firstChat))
        val after = history(listOf(first, second), listOf(updatedFirst, secondChat))

        assertEquals(listOf(second.id, first.id), before.sections.map { it.folderId })
        assertEquals(listOf(first.id, second.id), after.sections.map { it.folderId })
        for (snapshot in listOf(before, after)) {
            assertEquals(listOf(first.id, second.id), snapshot.folders.map { it.id })
            assertEquals(second.id, snapshot.resolveFolderId(second.id))
            assertEquals(listOf(secondChat.id.toString()), rows(snapshot, second.id).conversationIds())
        }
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
        val firstKeys = rows(snapshot, first.id).groupHeaderKeys()
        val secondKeys = rows(snapshot, second.id).groupHeaderKeys()
        val allRows = rows(snapshot, null)
        val allKeys = allRows.groupHeaderKeys()

        // 两个同名文件夹靠 id 区分：段键不同，周键和置顶键也就不撞。
        assertEquals(listOf("p:${first.id}", firstWeekKey), firstKeys)
        assertEquals(listOf("p:${second.id}", secondWeekKey), secondKeys)
        assertEquals(firstKeys + secondKeys, allKeys)
        assertEquals(listOf("f:${first.id}", "f:${second.id}"), allRows.folderHeaderKeys())
    }

    @Test
    fun `folding a folder hides its chats only in the all chats view`() {
        val conversation = chat(first.id)
        val snapshot = history(listOf(first), listOf(conversation))
        val collapsed = setOf("f:${first.id}")

        val allRows = rows(snapshot, null, collapsed)
        val header = allRows.single()
        assertEquals(SidebarRow.Kind.FOLDER_HEADER, header.kind)
        assertEquals("f:${first.id}", header.key)
        assertEquals(first.id.toString(), header.folderId)
        assertEquals(1, header.count)
        assertTrue(header.collapsed)

        // 文件夹 Tab 里没有文件夹标题可以收起，会话照常显示。
        val tabRows = rows(snapshot, first.id, collapsed)
        assertEquals(listOf(conversation.id.toString()), tabRows.conversationIds())
        assertTrue(tabRows.none { it.kind == SidebarRow.Kind.FOLDER_HEADER })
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
        assertEquals(listOf("f:${first.id}", "f:${second.id}"), collapsedFirst.folderHeaderKeys())
        assertTrue(collapsedFirst.none { it.kind == SidebarRow.Kind.FOLDER_HEADER && it.collapsed })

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
    fun `unfiled folding is isolated across assistants`() {
        val mineChat = chat(null)
        val theirsChat = chat(null, assistantId = otherAssistantId)
        val mine = history(emptyList(), listOf(mineChat))
        val theirs = history(emptyList(), listOf(theirsChat), assistantId = otherAssistantId)
        val combined = SidebarHistory(folders = mine.folders, sections = mine.sections + theirs.sections)

        assertEquals(
            listOf("f:unfiled:$assistantId", "f:unfiled:$otherAssistantId"),
            rows(combined, null).folderHeaderKeys(),
        )

        val collapsedMine = rows(combined, null, setOf("f:unfiled:$assistantId"))
        assertEquals(
            listOf(true, false),
            collapsedMine.filter { it.kind == SidebarRow.Kind.FOLDER_HEADER }.map { it.collapsed },
        )
        assertEquals(listOf(theirsChat.id.toString()), collapsedMine.conversationIds())

        val collapsedTheirs = rows(combined, null, setOf("f:unfiled:$otherAssistantId"))
        assertEquals(
            listOf(false, true),
            collapsedTheirs.filter { it.kind == SidebarRow.Kind.FOLDER_HEADER }.map { it.collapsed },
        )
        assertEquals(listOf(mineChat.id.toString()), collapsedTheirs.conversationIds())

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
    ) = buildSidebarHistory(
        assistantId = assistantId,
        folders = folders,
        conversations = chats,
        sortOrder = ConversationSortOrder.UPDATE_TIME,
        descending = true,
        defaultLabel = "Chat",
        weekLabel = { it.toString() },
    )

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

    private fun List<SidebarRow>.conversationIds() =
        filter { it.kind == SidebarRow.Kind.CONVERSATION }.map { it.conversationId }

    private fun List<SidebarRow>.folderHeaderKeys() =
        filter { it.kind == SidebarRow.Kind.FOLDER_HEADER }.map { it.key }

    private fun List<SidebarRow>.groupHeaderKeys() =
        filter { it.kind == SidebarRow.Kind.DATE_HEADER || it.kind == SidebarRow.Kind.PINNED_HEADER }
            .map { it.key }
}
