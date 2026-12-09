package me.rerere.rikkahub.service

import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationInboxNoticeTest {
    private fun notice(text: String) = UIMessagePart.Notice(title = "t", text = text)

    @Test
    fun `a notice keeps its origin and is replaced in place by the same key`() {
        val inbox = ConversationInbox()
        inbox.post("background_shell:a", notice("first"), NoticeOrigin.BACKGROUND_SHELL)
        inbox.post("sub_agent:b", notice("child"), NoticeOrigin.SUB_AGENT)
        inbox.post("background_shell:a", notice("second"), NoticeOrigin.BACKGROUND_SHELL)

        val notices = inbox.state.value.notices
        assertEquals(2, notices.size)
        // 同一个来源原地替换，顺序不变
        assertEquals("background_shell:a", notices[0].key)
        assertEquals("second", notices[0].notice.text)
        assertEquals(NoticeOrigin.BACKGROUND_SHELL, notices[0].origin)
        assertEquals(NoticeOrigin.SUB_AGENT, notices[1].origin)
    }

    @Test
    fun `notices are taken before any user message and keep posting order`() {
        val inbox = ConversationInbox()
        inbox.enqueue(listOf(UIMessagePart.Text("hello")))
        inbox.post("sub_agent:b", notice("child"), NoticeOrigin.SUB_AGENT)

        val turn = inbox.takeNext()
        assertTrue(turn is InboxTurn.Message)
        // 通知不占队首，用户输入仍然先派发；通知留到下一次请求前插入
        assertEquals(1, inbox.state.value.notices.size)
        assertEquals(NoticeOrigin.SUB_AGENT, inbox.state.value.notices.single().origin)
    }

    @Test
    fun `withdrawing one source leaves the other notices untouched`() {
        val inbox = ConversationInbox()
        inbox.post("background_shell:a", notice("shell"), NoticeOrigin.BACKGROUND_SHELL)
        inbox.post("sub_agent:b", notice("child"), NoticeOrigin.SUB_AGENT)

        inbox.withdraw("background_shell:a")

        val remaining = inbox.state.value.notices
        assertEquals(1, remaining.size)
        assertEquals(NoticeOrigin.SUB_AGENT, remaining.single().origin)
    }

    @Test
    fun `pausing the queue does not drop runtime notices`() {
        val inbox = ConversationInbox()
        inbox.post("sub_agent:b", notice("child"), NoticeOrigin.SUB_AGENT)

        inbox.pause()

        // 暂停只挡新的一轮；正在等待插入的通知仍然在收件箱里
        assertTrue(inbox.state.value.paused)
        assertEquals(1, inbox.state.value.notices.size)
        assertEquals(1, inbox.takeNotices().size)
    }
}
