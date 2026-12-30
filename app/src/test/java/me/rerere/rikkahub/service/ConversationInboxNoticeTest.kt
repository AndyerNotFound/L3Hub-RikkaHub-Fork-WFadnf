package me.rerere.rikkahub.service

import kotlin.uuid.Uuid
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationInboxNoticeTest {
    private fun notice(text: String) = UIMessagePart.Notice(title = "t", text = text)

    @Test
    fun `a notice keeps its origin and is replaced in place by the same key`() {
        val inbox = ConversationInbox()
        inbox.post("background_shell:a", notice("first"), NoticeOrigin.BACKGROUND_SHELL)
        inbox.post("runtime:b", notice("status"))
        inbox.post("background_shell:a", notice("second"), NoticeOrigin.BACKGROUND_SHELL)

        val notices = inbox.state.value.notices
        assertEquals(2, notices.size)
        // 同一个来源原地替换，顺序不变
        assertEquals("background_shell:a", notices[0].key)
        assertEquals("second", notices[0].notice.text)
        assertEquals(NoticeOrigin.BACKGROUND_SHELL, notices[0].origin)
        assertEquals(NoticeOrigin.RUNTIME, notices[1].origin)
    }

    @Test
    fun `user input is dispatched while runtime notices wait for the next request`() {
        val inbox = ConversationInbox()
        inbox.enqueue(listOf(UIMessagePart.Text("hello")))
        inbox.post("runtime:b", notice("status"))

        val turn = inbox.takeNext()
        assertTrue(turn is InboxTurn.Message)
        // 通知不占队首，用户输入仍然先派发；通知留到下一次请求前插入
        assertEquals(1, inbox.state.value.notices.size)
        assertEquals(NoticeOrigin.RUNTIME, inbox.state.value.notices.single().origin)
    }

    @Test
    fun `withdrawing one source leaves the other notices untouched`() {
        val inbox = ConversationInbox()
        inbox.post("background_shell:a", notice("shell"), NoticeOrigin.BACKGROUND_SHELL)
        inbox.post("runtime:b", notice("status"))

        inbox.withdraw("background_shell:a")

        val remaining = inbox.state.value.notices
        assertEquals(1, remaining.size)
        assertEquals(NoticeOrigin.RUNTIME, remaining.single().origin)
    }

    @Test
    fun `each turn is independent and replay cannot resurrect a read result`() {
        val inbox = ConversationInbox()
        val child = Uuid.random()
        val first = subAgentNoticeKey(child, Uuid.random())
        val second = subAgentNoticeKey(child, Uuid.random())
        assertTrue(inbox.postResult(first, notice("one"), NoticeOrigin.SUB_AGENT))
        assertFalse(inbox.postResult(first, notice("replay"), NoticeOrigin.SUB_AGENT))
        assertTrue(inbox.postResult(second, notice("two"), NoticeOrigin.SUB_AGENT))
        assertEquals(InboxTurn.Notices, inbox.takeNext())
        assertEquals(ResultReadState.UNREAD, inbox.resultReadState(first))
        assertEquals(listOf("one", "two"), inbox.takeNotices().map { it.text })
        assertEquals(ResultReadState.READ, inbox.resultReadState(first))
        assertEquals(ResultReadState.READ, inbox.resultReadState(second))
        assertFalse(inbox.postResult(first, notice("replay"), NoticeOrigin.SUB_AGENT))
        assertNull(inbox.takeNext())
        assertTrue(inbox.takeNoticesWithKeys().isEmpty())
    }

    @Test
    fun `manual reads fence automatic delivery but do not consume either kind of result`() {
        val inbox = ConversationInbox()
        val key = "background_shell:1"
        val child = subAgentNoticeKey(Uuid.random(), Uuid.random())
        inbox.postResult(key, notice("shell"), NoticeOrigin.BACKGROUND_SHELL)
        val review = inbox.blockForTools()
        val logRead = inbox.blockForTools()
        inbox.postResult(child, notice("answer"), NoticeOrigin.SUB_AGENT)
        inbox.enqueue(listOf(UIMessagePart.Text("next")))
        repeat(2) {
            assertEquals(listOf(key, child), inbox.state.value.notices.map { it.key })
            assertNull(inbox.takeNext())
            assertTrue(inbox.takeNotices().isEmpty())
            assertEquals(ResultReadState.UNREAD, inbox.resultReadState(key))
            assertEquals(ResultReadState.UNREAD, inbox.resultReadState(child))
            review.close()
        }
        logRead.close()
        assertTrue(inbox.takeNext() is InboxTurn.Message)
        assertEquals(listOf(key, child), inbox.takeNoticesWithKeys().map { it.key })
        val reread = inbox.blockForTools()
        assertEquals(ResultReadState.READ, inbox.resultReadState(key))
        assertEquals(ResultReadState.READ, inbox.resultReadState(child))
        reread.close()
        assertNull(inbox.takeNext())
    }

    @Test
    fun `discard during execution neither acknowledges nor resumes the inbox`() {
        val inbox = ConversationInbox()
        val lease = inbox.blockForTools()
        inbox.postResult("k", notice("cancelled"), NoticeOrigin.SUB_AGENT)
        inbox.pause()
        inbox.discardNotices()
        lease.close()
        assertTrue(inbox.state.value.paused)
        assertNull(inbox.resultReadState("k"))
        assertTrue(inbox.takeNotices().isEmpty())
    }

    @Test
    fun `sub-agent results from different children stay separate`() {
        val inbox = ConversationInbox()
        val first = kotlin.uuid.Uuid.random()
        val second = kotlin.uuid.Uuid.random()
        inbox.postResult(subAgentNoticeKey(first, Uuid.random()), notice("first"), NoticeOrigin.SUB_AGENT)
        inbox.postResult(subAgentNoticeKey(second, Uuid.random()), notice("second"), NoticeOrigin.SUB_AGENT)

        val notices = inbox.state.value.notices
        assertEquals(listOf("first", "second"), notices.map { it.notice.text })
        assertEquals(2, notices.count { it.origin == NoticeOrigin.SUB_AGENT })
    }

    @Test
    fun `pausing the queue does not drop runtime notices`() {
        val inbox = ConversationInbox()
        inbox.post("runtime:b", notice("status"))

        inbox.pause()

        // 暂停只挡新的一轮；正在等待插入的通知仍然在收件箱里
        assertTrue(inbox.state.value.paused)
        assertEquals(1, inbox.state.value.notices.size)
        assertEquals(1, inbox.takeNotices().size)
    }
}
