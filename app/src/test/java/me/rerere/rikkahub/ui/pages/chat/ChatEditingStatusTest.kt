package me.rerere.rikkahub.ui.pages.chat

import kotlin.uuid.Uuid
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.files.hasInput
import me.rerere.rikkahub.data.model.ChatDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatEditingStatusTest {
    @Test
    fun pendingAndArchiveTakePrecedenceAndClearingRestoresUnderlyingStatus() {
        assertEquals(ChatStatus.Archived, ChatStatus.Archived.forDisplay(true, true))
        for (status in listOf(ChatStatus.Running, ChatStatus.Done, ChatStatus.Failed)) {
            assertEquals(ChatStatus.Awaiting, status.forDisplay(true, true))
            assertEquals(ChatStatus.Editing, status.forDisplay(false, true))
            assertEquals(status, status.forDisplay(false, false))
        }
    }

    @Test
    fun onlyTextOrAttachmentsCountAsInput() {
        assertFalse(ChatDraft(text = "  ", editingMessageId = Uuid.random()).hasInput())
        assertTrue(ChatDraft(text = "draft").hasInput())
        assertTrue(ChatDraft(parts = listOf(UIMessagePart.Image("content://image"))).hasInput())
    }
}
