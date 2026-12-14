package me.rerere.rikkahub.data.model

import kotlin.uuid.Uuid
import me.rerere.ai.agent.AgentFinishReason
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.service.ApprovalNotices
import me.rerere.rikkahub.service.NoticeKind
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

    @Test
    fun disabledAndIntermediateTurnsDoNotPublishOrSuppressApprovals() {
        notices.refresh(chat)
        notices.recordTurn(chat, AgentFinishReason.Completed, enabled = false)
        notices.recordTurn(chat, null, enabled = false)
        notices.recordTurn(chat, AgentFinishReason.Paused, enabled = true)
        notices.recordTurn(chat, AgentFinishReason.AwaitingApproval(listOf("same")), enabled = true)
        assertTrue(notices.results.value.isEmpty())
        assertEquals(1, notices.pending.value.size)
    }

    @Test
    fun terminalResultsKeepTheirOwnRoutingAndDoNotBecomeApprovals() {
        val finished = chat.copy(messageNodes = listOf(message.copy(parts = emptyList()).toMessageNode()))
        notices.recordTurn(finished, AgentFinishReason.Completed, enabled = true)
        notices.recordTurn(finished, null, enabled = true)
        notices.recordTurn(finished, AgentFinishReason.Truncated, enabled = true)
        notices.recordTurn(finished, AgentFinishReason.StepLimitReached, enabled = true)
        notices.refresh(finished.copy(title = "renamed"))
        val results = notices.results.value
        assertEquals(
            listOf(NoticeKind.StepLimit, NoticeKind.Truncated, NoticeKind.Failed, NoticeKind.Completed),
            results.map { it.kind },
        )
        assertTrue(results.all { it.title == "renamed" && it.nodeId == finished.messageNodes.single().id })
        assertTrue(notices.pending.value.isEmpty())
        notices.dismiss(setOf(results.first().key))
        assertEquals(results.drop(1), notices.results.value)
    }

    @Test
    fun historyIsBoundedAndDeletingOneChatKeepsOtherResults() {
        val empty = Conversation.ofId(Uuid.random())
        repeat(101) { notices.recordTurn(empty, null, enabled = true) }
        assertEquals(100, notices.results.value.size)
        notices.recordTurn(chat, null, enabled = true)
        notices.refresh(chat)
        notices.forget(chat.id)
        assertTrue(notices.pending.value.isEmpty())
        assertEquals(99, notices.results.value.size)
        assertTrue(notices.results.value.all { it.conversationId == empty.id && it.nodeId == null })
    }
}
