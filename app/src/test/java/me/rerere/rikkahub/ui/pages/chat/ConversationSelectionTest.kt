package me.rerere.rikkahub.ui.pages.chat

import kotlin.uuid.Uuid
import me.rerere.rikkahub.data.model.Conversation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationSelectionTest {
    private val first = Conversation(assistantId = Uuid.random(), messageNodes = emptyList())
    private val second = first.copy(id = Uuid.random())

    @Test
    fun togglingLastRowByIdExitsSelection() {
        val selection = ConversationSelection()
        selection.toggle(first)
        assertTrue(first.id in selection)
        selection.toggle(first.copy(title = "renamed"))
        assertFalse(selection.active)
        assertNull(selection.batch)
    }

    @Test
    fun dismissDeleteKeepsSelectionAndConfirmationUsesOriginalTargets() {
        val selection = ConversationSelection()
        selection.toggle(first)
        selection.request(ConversationRequest.Delete, requireNotNull(selection.batch))
        selection.toggle(second)
        assertEquals(listOf(first), selection.pending?.batch?.rows)
        selection.dismiss()
        assertNull(selection.pending)
        assertEquals(2, selection.batch?.rows?.size)
        selection.clear()
        assertFalse(selection.active)
    }

    @Test
    fun mixedSelectionChangesOnlyUnpinnedAndUnarchivedRows() {
        val archived = second.copy(isPinned = true, isArchived = true)
        val mixed = ConversationBatch(listOf(first, archived))
        assertEquals(listOf(first), mixed.pinChanges())
        assertEquals(listOf(first), mixed.archiveChanges())
        assertTrue(mixed.blockedBy(setOf(first.id)))
        assertFalse(mixed.movable)
        val all = ConversationBatch(listOf(archived))
        assertTrue(all.archived)
        assertTrue(all.pinned)
        assertFalse(all.blockedBy(setOf(archived.id)))
        assertEquals(listOf(archived), all.archiveChanges())
    }

    @Test
    fun folderPickerHighlightsOnlySharedLocations() {
        assertEquals(first, ConversationBatch(listOf(first, second)).commonLocation)
        val cross = ConversationBatch(listOf(first, second.copy(assistantId = Uuid.random())))
        assertTrue(cross.movable)
        assertNull(cross.commonLocation)
        assertNull(ConversationBatch(listOf(first, second.copy(folderId = Uuid.random()))).commonLocation)
    }

    @Test
    fun cancellingFolderMoveKeepsSelectionAndCommitClearsItOnce() {
        val selection = ConversationSelection()
        selection.toggle(first)
        selection.toggle(second)
        val targets = requireNotNull(selection.batch)
        selection.request(ConversationRequest.Folder, targets)
        val picker = selection.folderPicker
        assertTrue(picker.visible)
        picker.creatingFor = first.assistantId
        selection.dismiss()
        assertFalse(picker.visible)
        assertNull(picker.creatingFor)
        assertNull(selection.pending)
        assertEquals(targets, selection.batch)
        selection.request(ConversationRequest.Folder, targets)
        picker.commit { selection.clear() }
        picker.commit { error("duplicate move") }
        assertFalse(selection.active)
        assertFalse(picker.visible)
        assertNull(selection.pending)
    }

    @Test
    fun pagingKeepsOffscreenSelectionsButDrawerPrunesHiddenAndMissingRows() {
        val selection = ConversationSelection()
        selection.toggle(first)
        selection.toggle(second)
        val page = listOf(ConversationListItem.Item(first.copy(isPinned = true)))
        selection.refresh(page)
        assertEquals(listOf(second), selection.batch?.pinChanges())
        selection.refresh(page, prune = true)
        assertTrue(requireNotNull(selection.batch).pinned)
        selection.refresh(page, hidden = setOf(first.id), prune = true)
        assertFalse(selection.active)
    }
}
