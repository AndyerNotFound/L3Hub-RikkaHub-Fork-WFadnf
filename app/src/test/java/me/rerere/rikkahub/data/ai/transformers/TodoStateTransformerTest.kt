package me.rerere.rikkahub.data.ai.transformers

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.todoReminderToolPart
import me.rerere.rikkahub.data.model.TodoItem
import me.rerere.rikkahub.data.model.TodoStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TodoStateTransformerTest {
    private val todos = listOf(
        TodoItem("读代码", TodoStatus.COMPLETED, id = "t1"),
        TodoItem("改实现", TodoStatus.IN_PROGRESS, id = "t2"),
        TodoItem("跑测试", TodoStatus.PENDING, id = "t3"),
    )

    @Test
    fun `empty list changes nothing`() {
        val messages = listOf(UIMessage.user("hi"))
        assertEquals(messages, messages.withTodoState(emptyList()))
    }

    @Test
    fun `the list is appended as its own message and earlier messages are not touched`() {
        // 已有消息一个字节都不改：清单并进最后一条 user 消息会让它后面的前缀缓存整段失效
        val messages = listOf(
            UIMessage.user("hi"),
            UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("working"))),
        )

        val result = messages.withTodoState(todos)

        assertEquals(3, result.size)
        assertEquals(messages[0], result[0])
        assertEquals(messages[1], result[1])
        assertEquals(MessageRole.USER, result.last().role)
        assertTrue(result.last().isSynthetic)
        val text = result.last().parts.filterIsInstance<UIMessagePart.Text>().joinToString { it.text }
        assertEquals("Current task: 2. 改实现 [id=t2]", text)
    }

    @Test
    fun `the user message stays first in line when it is the last one`() {
        // 最后一条是真实 user 时也不并进去，照样追加在它后面
        val messages = listOf(UIMessage.user("hi"))

        val result = messages.withTodoState(todos)

        assertEquals(2, result.size)
        assertEquals(listOf(UIMessagePart.Text("hi")), result[0].parts)
        assertEquals("Current task: 2. 改实现 [id=t2]", (result[1].parts.single() as UIMessagePart.Text).text)
    }

    @Test
    fun `only the running task is sent, never the whole list`() {
        val result = listOf(UIMessage.user("hi")).withTodoState(todos)
        val text = result.last().parts.filterIsInstance<UIMessagePart.Text>().joinToString { it.text }

        assertTrue(text.contains("改实现"))
        // 未开始和已完成的都不发：发整张清单只是往上下文里堆模型用不上的行
        assertTrue(!text.contains("读代码"))
        assertTrue(!text.contains("跑测试"))
    }

    @Test
    fun `a list with nothing in progress is not injected`() {
        val finished = listOf(TodoItem("做完的", TodoStatus.COMPLETED), TodoItem("不做的", TodoStatus.CANCELLED))
        val messages = listOf(UIMessage.user("hi"))

        assertEquals(messages, messages.withTodoState(finished))
    }

    @Test
    fun `a todo tool call in this turn suppresses the injection`() {
        // 这一轮刚调过 todo_write：清单快照可能已经过时，再贴一份会出现两份不一样的清单
        val messages = listOf(
            UIMessage.user("hi"),
            UIMessage(
                role = MessageRole.ASSISTANT,
                parts = listOf(UIMessagePart.Tool(toolCallId = "1", toolName = "todo_write", input = "{}")),
            ),
        )

        assertEquals(messages, messages.withTodoState(todos))
    }

    @Test
    fun `a todo tool call from an earlier turn does not suppress this one`() {
        // 上一轮写的清单留在历史里；这一轮开头模型还没动过工具，照样要看到当前任务
        val messages = listOf(
            UIMessage.user("first"),
            UIMessage(
                role = MessageRole.ASSISTANT,
                parts = listOf(UIMessagePart.Tool(toolCallId = "1", toolName = "todo_write", input = "{}")),
            ),
            UIMessage.user("second"),
        )

        val result = messages.withTodoState(todos)

        assertEquals(4, result.size)
        assertEquals(MessageRole.USER, result.last().role)
    }

    @Test
    fun `a reminder already placed at the end is not repeated`() {
        // 工具间隙已经插过清单提醒时不再另附一份，否则同一个请求里会有两份清单
        val reminder = todoReminderToolPart(todos, step = 1)!!
        val messages = listOf(
            UIMessage.user("hi"),
            UIMessage(role = MessageRole.ASSISTANT, parts = listOf(reminder)),
        )

        assertEquals(messages, messages.withTodoState(todos))
    }

    @Test
    fun `no user message means no injection`() {
        val messages = listOf(
            UIMessage(role = MessageRole.SYSTEM, parts = listOf(UIMessagePart.Text("sys"))),
        )

        assertEquals(messages, messages.withTodoState(todos))
    }
}
