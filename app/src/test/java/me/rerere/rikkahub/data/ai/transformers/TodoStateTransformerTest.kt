package me.rerere.rikkahub.data.ai.transformers

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.guidanceToolPart
import me.rerere.rikkahub.data.ai.todoReminderText
import me.rerere.rikkahub.data.ai.todoReminderToolPart
import me.rerere.rikkahub.data.model.Guidance
import me.rerere.rikkahub.data.model.TodoItem
import me.rerere.rikkahub.data.model.TodoStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    fun `an executed todo write in this turn still gets the latest task`() {
        // Succeed 没有清单正文；不能再因为刚调用过 todo_write 而跳过本次提醒。
        val messages = listOf(
            UIMessage.user("hi"),
            UIMessage(
                role = MessageRole.ASSISTANT,
                parts = listOf(
                    UIMessagePart.Tool(
                        toolCallId = "1", toolName = "todo_write", input = "{}",
                        output = listOf(UIMessagePart.Text("Succeed")),
                    ),
                ),
            ),
        )

        val result = messages.withTodoState(todos)

        assertEquals(messages, result.dropLast(1))
        assertEquals("Current task: 2. 改实现 [id=t2]", result.last().toText())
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
            UIMessage(role = MessageRole.ASSISTANT, parts = listOf(reminder), stepCount = 1),
        )

        assertEquals(messages, messages.withTodoState(todos))
    }

    @Test
    fun `a reminder from a previous step cannot suppress the latest task`() {
        val previous = todoReminderToolPart(listOf(TodoItem("旧任务", TodoStatus.IN_PROGRESS, "old")), step = 1)!!
        val messages = listOf(
            UIMessage.user("hi"),
            UIMessage(role = MessageRole.ASSISTANT, parts = listOf(previous), stepCount = 2),
        )

        val result = messages.withTodoState(todos)

        assertEquals(messages, result.dropLast(1))
        assertEquals("Current task: 2. 改实现 [id=t2]", result.last().toText())
    }

    @Test
    fun `a historical reminder before another tool does not count even with the same step`() {
        val previous = todoReminderToolPart(todos, step = 1)!!
        val write = UIMessagePart.Tool(
            toolCallId = "write", toolName = "todo_write", input = "{}",
            output = listOf(UIMessagePart.Text("Succeed")),
        )
        val messages = listOf(
            UIMessage.user("hi"),
            UIMessage(role = MessageRole.ASSISTANT, parts = listOf(previous, write), stepCount = 1),
        )

        val result = messages.withTodoState(todos)

        assertEquals(messages, result.dropLast(1))
        assertEquals("Current task: 2. 改实现 [id=t2]", result.last().toText())
    }

    @Test
    fun `model text after a reminder makes it historical`() {
        val previous = todoReminderToolPart(todos, step = 1)!!
        val messages = listOf(
            UIMessage.user("hi"),
            UIMessage(
                role = MessageRole.ASSISTANT,
                parts = listOf(previous, UIMessagePart.Text("继续")), stepCount = 1,
            ),
        )

        assertEquals(messages.size + 1, messages.withTodoState(todos).size)
    }

    @Test
    fun `a stale reminder in this batch is refreshed without another message`() {
        val previous = todoReminderToolPart(listOf(TodoItem("旧任务", TodoStatus.IN_PROGRESS, "old")), step = 2)!!
        val guidance = guidanceToolPart(Guidance(content = "先别改 UI"), step = 2)
        val messages = listOf(
            UIMessage.user("hi"),
            UIMessage(role = MessageRole.ASSISTANT, parts = listOf(previous, guidance), stepCount = 2),
        )

        val result = messages.withTodoState(todos)
        val refreshed = result.last().parts.first() as UIMessagePart.Tool

        assertEquals(messages.size, result.size)
        assertEquals(previous.toolCallId, refreshed.toolCallId)
        assertEquals("Current task: 2. 改实现 [id=t2]", refreshed.todoReminderText())
        assertEquals(guidance, result.last().parts.last())
        assertEquals("Current task: 1. 旧任务 [id=old]", previous.todoReminderText())
        assertEquals(previous, messages.last().parts.first())
    }

    @Test
    fun `duplicate reminders in the same batch collapse to the latest task`() {
        val stale = todoReminderToolPart(listOf(TodoItem("旧任务", TodoStatus.IN_PROGRESS)), step = 2)!!
        val latest = todoReminderToolPart(todos, step = 2)!!
        val guidance = guidanceToolPart(Guidance(content = "小心点"), step = 2)
        val messages = listOf(
            UIMessage.user("hi"),
            UIMessage(role = MessageRole.ASSISTANT, parts = listOf(stale, latest, guidance), stepCount = 2),
        )

        val result = messages.withTodoState(todos)
        val reminders = result.last().parts.filterIsInstance<UIMessagePart.Tool>().mapNotNull { it.todoReminderText() }

        assertEquals(listOf("Current task: 2. 改实现 [id=t2]"), reminders)
        assertEquals(guidance, result.last().parts.last())
        assertEquals(3, messages.last().parts.size)
    }

    @Test
    fun `synthetic user messages do not hide a reminder in the current batch`() {
        val reminder = todoReminderToolPart(todos, step = 1)!!
        val messages = listOf(
            UIMessage.user("hi"),
            UIMessage(role = MessageRole.ASSISTANT, parts = listOf(reminder), stepCount = 1),
            UIMessage.user("内部注入").copy(isSynthetic = true),
        )

        assertEquals(messages, messages.withTodoState(todos))
    }

    @Test
    fun `an earlier turns reminder with a matching step is still historical`() {
        val reminder = todoReminderToolPart(todos, step = 1)!!
        val messages = listOf(
            UIMessage.user("first"),
            UIMessage(role = MessageRole.ASSISTANT, parts = listOf(reminder), stepCount = 1),
            UIMessage.user("second"),
        )

        assertEquals(messages, messages.withTodoState(todos).dropLast(1))
    }

    @Test
    fun `missing invalid or future reminder steps are not trusted for deduplication`() {
        val reminder = todoReminderToolPart(todos, step = 1)!!
        listOf("{}", "not json", """{"step":"bad"}""", """{"step":3}""").forEach { input ->
            val messages = listOf(
                UIMessage.user("hi"),
                UIMessage(role = MessageRole.ASSISTANT, parts = listOf(reminder.copy(input = input)), stepCount = 1),
            )
            assertEquals(messages.size + 1, messages.withTodoState(todos).size)
        }
    }

    @Test
    fun `a model made reminder cannot suppress the current task`() {
        val hallucinated = todoReminderToolPart(todos, step = 1)!!.copy(toolCallId = "provider_id")
        val messages = listOf(
            UIMessage.user("hi"),
            UIMessage(role = MessageRole.ASSISTANT, parts = listOf(hallucinated), stepCount = 1),
        )

        assertEquals(messages.size + 1, messages.withTodoState(todos).size)
    }

    @Test
    fun `a repeated request transformation is idempotent and refreshes its own state`() {
        val messages = listOf(UIMessage.user("hi"))
        val first = messages.withTodoState(todos)

        assertEquals(first, first.withTodoState(todos))

        val updated = todos.map { if (it.id == "t2") it.copy(status = TodoStatus.COMPLETED) else it }
        val refreshed = first.withTodoState(updated)
        assertEquals(2, refreshed.size)
        assertEquals(messages.single(), refreshed.first())
        assertEquals("Current task: 3. 跑测试 [id=t3]", refreshed.last().toText())
        assertEquals(messages, refreshed.withTodoState(emptyList()))
    }

    @Test
    fun `matching text in a real or unrelated synthetic user message is not swallowed`() {
        val user = UIMessage.user("Current task: 2. 改实现 [id=t2]")
        val unrelated = user.copy(isSynthetic = true)
        val messages = listOf(user, unrelated)

        assertEquals(messages, messages.withTodoState(todos).dropLast(1))
    }

    @Test
    fun `no active task removes stale batch reminders but keeps guidance`() {
        val reminder = todoReminderToolPart(todos, step = 2)!!
        val guidance = guidanceToolPart(Guidance(content = "收尾"), step = 2)
        val messages = listOf(
            UIMessage.user("hi"),
            UIMessage(role = MessageRole.ASSISTANT, parts = listOf(reminder, guidance), stepCount = 2),
        )
        val finished = todos.map { it.copy(status = TodoStatus.COMPLETED) }
        val cancelled = todos.map { it.copy(status = TodoStatus.CANCELLED) }

        listOf(emptyList(), finished, cancelled).forEach { inactive ->
            val result = messages.withTodoState(inactive)
            assertEquals(2, result.size)
            assertEquals(listOf(guidance), result.last().parts)
            assertFalse(result.last().parts.filterIsInstance<UIMessagePart.Tool>().any { it.todoReminderText() != null })
        }
        assertEquals(listOf(reminder, guidance), messages.last().parts)
    }

    @Test
    fun `removing the last batch reminder does not leave an empty assistant message`() {
        val user = UIMessage.user("hi")
        val reminder = todoReminderToolPart(todos, step = 1)!!
        val messages = listOf(user, UIMessage(role = MessageRole.ASSISTANT, parts = listOf(reminder), stepCount = 1))

        assertEquals(listOf(user), messages.withTodoState(emptyList()))
    }

    @Test
    fun `legacy tasks keep index-only reminders without allocating ids`() {
        val legacy = listOf(TodoItem("旧任务", TodoStatus.PENDING))
        val result = listOf(UIMessage.user("hi")).withTodoState(legacy)

        assertEquals("Current task: 1. 旧任务", result.last().toText())
        assertNull(legacy.single().id)
    }

    @Test
    fun `no user message means no injection`() {
        val messages = listOf(
            UIMessage(role = MessageRole.SYSTEM, parts = listOf(UIMessagePart.Text("sys"))),
        )

        assertEquals(messages, messages.withTodoState(todos))
    }
}
