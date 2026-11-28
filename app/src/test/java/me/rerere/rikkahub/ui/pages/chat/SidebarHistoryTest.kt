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
    private val first = Folder(assistantId = assistantId, name = "Work")
    private val second = Folder(assistantId = assistantId, name = "Work")
    private val timestamp = Instant.parse("2026-11-25T12:00:00Z")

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
        val allKeys = rows(snapshot, null).groupHeaderKeys()

        assertEquals(2, firstKeys.size)
        assertEquals(2, secondKeys.size)
        assertTrue(firstKeys.intersect(secondKeys.toSet()).isEmpty())
        assertEquals(firstKeys + secondKeys, allKeys)
    }

    @Test
    fun `collapsed folder is only hidden in the all chats view`() {
        val conversation = chat(first.id)
        val snapshot = history(listOf(first), listOf(conversation))
        val collapsed = setOf(folderCollapseKey(first.id))

        val allRows = rows(snapshot, null, collapsed)
        assertEquals(SidebarRow.Kind.FOLDER_HEADER, allRows.single().kind)
        assertTrue(allRows.single().collapsed)
        assertEquals(listOf(conversation.id.toString()), rows(snapshot, first.id, collapsed).conversationIds())
    }

    private fun chat(folderId: Uuid?, pinned: Boolean = false) = Conversation(
        assistantId = assistantId,
        folderId = folderId,
        messageNodes = emptyList(),
        isPinned = pinned,
        createAt = timestamp,
        updateAt = timestamp,
    )

    private fun history(folders: List<Folder>, chats: List<Conversation>) = buildSidebarHistory(
        folders = folders,
        conversations = chats,
        sortOrder = ConversationSortOrder.UPDATE_TIME,
        defaultLabel = "Chat",
        weekLabel = { it.toString() },
    )

    private fun rows(history: SidebarHistory, requestedId: Uuid?, collapsed: Set<String> = emptySet()) =
        buildSidebarRows(
            sections = history.sections,
            folderId = history.resolveFolderId(requestedId),
            collapsedDates = emptySet(),
            collapsedFolders = collapsed,
            runningIds = emptySet(),
            checkedIds = emptySet(),
            defaultLabel = "Chat",
            pinnedLabel = "Pinned",
        )

    private fun List<SidebarRow>.conversationIds() =
        filter { it.kind == SidebarRow.Kind.CONVERSATION }.map { it.conversationId }

    private fun List<SidebarRow>.groupHeaderKeys() =
        filter { it.kind == SidebarRow.Kind.DATE_HEADER || it.kind == SidebarRow.Kind.PINNED_HEADER }
            .map { it.key }
}
