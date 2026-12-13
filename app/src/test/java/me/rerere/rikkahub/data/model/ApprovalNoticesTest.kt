package me.rerere.rikkahub.data.model

import kotlin.uuid.Uuid
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.service.ApprovalNotices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ApprovalNoticesTest {
    private val notices = ApprovalNotices()
    private val call = UIMessagePart.Tool("same", "write", "{}", approvalState = ToolApprovalState.Pending)
    private val message = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(call))
    private val chat = Conversation.ofId(Uuid.random()).copy(messageNodes = listOf(message.toMessageNode()))

    @Test
    fun dismissalDoesNotApproveOrReappearOnRename() {
        notices.refresh(chat)
        val item = notices.pending.value.single()
        notices.dismiss(setOf(item.key))
        notices.refresh(chat.copy(title = "renamed"))
        assertEquals(item.copy(title = "renamed", dismissed = true), notices.pending.value.single())
        assertTrue(chat.isAwaitingToolApproval)
        notices.refresh(checkNotNull(chat.withToolApproval("same", ToolApprovalState.Approved)))
        assertTrue(notices.pending.value.isEmpty())
    }

    @Test
    fun overlappingIdsStayIndependentAcrossPartsAndChats() {
        val other = chat.copy(id = Uuid.random())
        notices.refresh(other)
        val pair = message.copy(parts = listOf(call, call))
        notices.refresh(chat.copy(messageNodes = listOf(pair.toMessageNode())))
        assertEquals(3, notices.pending.value.map { it.key }.distinct().size)
        notices.refresh(chat.copy(isArchived = true))
        assertEquals(other.id, notices.pending.value.single().conversationId)
    }
}
