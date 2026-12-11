package me.rerere.rikkahub.data.ai

import me.rerere.ai.agent.expandNotices
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.tools.local.buildTodoPrompt
import me.rerere.rikkahub.data.ai.transformers.withTodoState
import me.rerere.rikkahub.data.model.Guidance
import me.rerere.rikkahub.data.model.GuidanceMode
import me.rerere.rikkahub.data.model.TodoItem
import me.rerere.rikkahub.data.model.TodoStatus
import me.rerere.rikkahub.data.model.hasActiveTodo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuidanceInjectionTest {
    private val todos = listOf(
        TodoItem(content = "读代码", status = TodoStatus.COMPLETED),
        TodoItem(content = "改注入点", status = TodoStatus.IN_PROGRESS, id = "task-edit"),
    )

    @Test
    fun `guidance becomes an executed tool call that needs no approval`() {
        val part = guidanceToolPart(Guidance(content = "先别改 app/", mode = GuidanceMode.REPEAT), step = 1)

        assertEquals(GUIDANCE_TOOL_NAME, part.toolName)
        assertTrue(part.isExecuted)
        assertTrue(part.approvalState !is me.rerere.ai.ui.ToolApprovalState.Pending)
        assertEquals("先别改 app/", (part.output.single() as UIMessagePart.Text).text)
    }

    @Test
    fun `each injection gets its own tool call id`() {
        val guidance = Guidance(content = "保持")
        val first = guidanceToolPart(guidance, step = 1)
        val second = guidanceToolPart(guidance, step = 1)

        // 同一条助手消息里两个相同 id 的 tool_use 会被 Anthropic 整条拒掉
        assertNotEquals(first.toolCallId, second.toolCallId)
    }

    @Test
    fun `tool call ids stay inside the provider limit`() {
        // OpenAI 系的 tool_call_id 上限 40 字符，超了整条请求会被拒；前缀 2 位 + 16 位十六进制
        assertEquals(18, guidanceToolPart(Guidance(content = "x"), step = 1).toolCallId.length)
        assertEquals(18, todoReminderToolPart(todos, step = 1)!!.toolCallId.length)
    }

    @Test
    fun `an empty todo list yields no reminder`() {
        assertNull(todoReminderToolPart(emptyList(), step = 1))
    }

    @Test
    fun `todo reminder carries the rendered list`() {
        val part = todoReminderToolPart(todos, step = 1)!!

        assertEquals(TODO_REMINDER_TOOL_NAME, part.toolName)
        assertEquals(buildTodoPrompt(todos), part.todoReminderText())
        assertTrue(part.todoReminderText()!!.contains("改注入点"))
        assertTrue(part.todoReminderText()!!.contains("[id=task-edit]"))
    }

    @Test
    fun `steps are counted since the last guidance`() {
        fun tool(id: String) = UIMessagePart.Tool(
            toolCallId = id,
            toolName = "read",
            input = "{}",
            output = listOf(UIMessagePart.Text("ok")),
        )

        fun assistant(stepCount: Int, vararg parts: UIMessagePart) =
            UIMessage(role = MessageRole.ASSISTANT, parts = parts.toList(), stepCount = stepCount)

        // 第 2 步插的引导
        val guidance = guidanceToolPart(Guidance(content = "看这里"), step = 2)

        // 还没插过：这一步就该插
        assertNull(assistant(1, tool("1")).stepsSinceLastGuidance())
        // 插入后的下一步
        assertEquals(1, assistant(3, tool("1"), guidance, tool("2")).stepsSinceLastGuidance() ?: -1)
        // 连两步只吐工具调用、中间没有文本，也不会挤成一段
        assertEquals(2, assistant(4, tool("1"), guidance, tool("2"), tool("3")).stepsSinceLastGuidance() ?: -1)
    }

    @Test
    fun `a tool call the model made itself is not mistaken for an injection`() {
        // 模型照着历史误调同名工具时，id 是 provider 给的，没有注入前缀
        val hallucinated = UIMessagePart.Tool(
            toolCallId = "toolu_01ABC",
            toolName = TODO_REMINDER_TOOL_NAME,
            input = "{}",
            output = listOf(UIMessagePart.Text("whatever")),
        )

        assertFalse(hallucinated.isInjectedTool())
        assertNull(hallucinated.todoReminderText())
        assertFalse(
            UIMessage(role = MessageRole.ASSISTANT, parts = listOf(hallucinated)).hasTodoReminder()
        )
    }

    @Test
    fun `guidance text is only read from guidance tools`() {
        val guidance = guidanceToolPart(Guidance(content = "看这里"), step = 1)
        val todoPart = todoReminderToolPart(todos, step = 1)!!

        assertEquals("看这里", guidance.guidanceText())
        assertNull(todoPart.guidanceText())
        assertNull(guidance.todoReminderText())
    }

    @Test
    fun `injected calls become user messages before the request`() {
        val read = UIMessagePart.Tool(
            toolCallId = "call_1",
            toolName = "read",
            input = "{}",
            output = listOf(UIMessagePart.Text("ok")),
        )
        val reminder = todoReminderToolPart(todos, step = 2)!!
        val guidance = guidanceToolPart(Guidance(content = "先别改 app/"), step = 2)
        val assistant = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(read, reminder, guidance, UIMessagePart.Text("继续")),
            stepCount = 2,
        )

        val expanded = listOf(assistant).expandInjectedTools()

        // 真实工具调用留在助手消息里；两条注入各拆成一条 user 消息，模型看到的顺序不变
        assertEquals(
            listOf(MessageRole.ASSISTANT, MessageRole.USER, MessageRole.USER, MessageRole.ASSISTANT),
            expanded.map { it.role },
        )
        assertEquals(1, expanded[0].parts.size)
        assertEquals(buildTodoPrompt(todos), (expanded[1].parts.single() as UIMessagePart.Text).text)
        assertEquals("先别改 app/", (expanded[2].parts.single() as UIMessagePart.Text).text)
        assertEquals("继续", (expanded[3].parts.single() as UIMessagePart.Text).text)
        assertTrue(expanded.flatMap { it.parts }.none { it is UIMessagePart.Tool && it.isInjectedTool() })
    }

    @Test
    fun `a model made tool call with an injected name is left alone`() {
        // 没有注入前缀，就是模型自己调的：展开只认应用插的那一种
        val hallucinated = UIMessagePart.Tool(
            toolCallId = "toolu_01ABC",
            toolName = GUIDANCE_TOOL_NAME,
            input = "{}",
            output = listOf(UIMessagePart.Text("whatever")),
        )
        val assistant = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(hallucinated))

        assertEquals(listOf(assistant), listOf(assistant).expandInjectedTools())
    }

    @Test
    fun `todo reminders are dropped from the request when the switch is off`() {
        val read = UIMessagePart.Tool(
            toolCallId = "call_1",
            toolName = "read",
            input = "{}",
            output = listOf(UIMessagePart.Text("ok")),
        )
        val reminder = todoReminderToolPart(todos, step = 2)!!
        val guidance = guidanceToolPart(Guidance(content = "先别改 app/"), step = 2)
        val assistant = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(read, reminder, guidance, UIMessagePart.Text("继续")),
            stepCount = 2,
        )

        val expanded = listOf(assistant).expandInjectedTools(includeTodoReminders = false)

        // 清单提醒直接丢掉，历史里那几份也不再作为 user 消息进请求；引导仍然照常展开
        assertEquals(
            listOf(MessageRole.ASSISTANT, MessageRole.USER, MessageRole.ASSISTANT),
            expanded.map { it.role },
        )
        assertEquals("先别改 app/", (expanded[1].parts.single() as UIMessagePart.Text).text)
        assertTrue(
            expanded.flatMap { it.parts }.none { part ->
                part is UIMessagePart.Text && part.text.contains("Current task:")
            }
        )
        assertTrue(
            expanded.flatMap { it.parts }.none { part ->
                part is UIMessagePart.Tool && part.todoReminderText() != null
            }
        )
    }

    @Test
    fun `todo write acknowledgements do not suppress due reminders`() {
        val write = UIMessagePart.Tool(
            toolCallId = "write", toolName = "todo_write", input = "{}",
            output = listOf(UIMessagePart.Text("Succeed")),
        )
        val message = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(write), stepCount = 1)

        listOf(0, 1, 4, 9).forEach { interval -> assertTrue(message.todoReminderDue(interval)) }
    }

    @Test
    fun `todo reminder intervals still use step counts after writes`() {
        val reminder = todoReminderToolPart(todos, step = 1)!!
        val write = UIMessagePart.Tool(
            toolCallId = "write", toolName = "todo_write", input = "{}",
            output = listOf(UIMessagePart.Text("Succeed")),
        )
        val message = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(reminder, write), stepCount = 3)

        assertTrue(message.todoReminderDue(interval = 1))
        assertTrue(message.todoReminderDue(interval = 2))
        assertFalse(message.todoReminderDue(interval = 4))
        assertFalse(message.copy(stepCount = 1).todoReminderDue(interval = 1))
    }

    @Test
    fun `refreshing the current task preserves notice todo guidance ordering in the request`() {
        val notice = UIMessagePart.Notice(title = "通知", text = "后台完成")
        val stale = todoReminderToolPart(listOf(TodoItem("旧任务", TodoStatus.IN_PROGRESS, "old")), step = 2)!!
        val guidance = guidanceToolPart(Guidance(content = "先别改 UI"), step = 2)
        val assistant = UIMessage(
            role = MessageRole.ASSISTANT, parts = listOf(notice, stale, guidance), stepCount = 2,
        )
        val messages = listOf(UIMessage.user("hi"), assistant)

        val expanded = messages.withTodoState(todos).expandNotices().expandInjectedTools()

        assertEquals(
            listOf("hi", "后台完成", buildTodoPrompt(todos), "先别改 UI"),
            expanded.map { it.toText() },
        )
        assertTrue(expanded.all { it.role == MessageRole.USER })
        assertEquals("Current task: 1. 旧任务 [id=old]", stale.todoReminderText())
    }

    @Test
    fun `disabled or inactive todos drop historical and current reminders without dropping guidance`() {
        val history = todoReminderToolPart(todos, step = 1)!!
        val current = todoReminderToolPart(todos, step = 2)!!
        val guidance = guidanceToolPart(Guidance(content = "收尾"), step = 2)
        val messages = listOf(
            UIMessage.user("hi"),
            UIMessage(
                role = MessageRole.ASSISTANT,
                parts = listOf(history, UIMessagePart.Text("继续"), current, guidance), stepCount = 2,
            ),
        )
        val inactiveLists = listOf(
            emptyList(),
            todos.map { it.copy(status = TodoStatus.COMPLETED) },
            todos.map { it.copy(status = TodoStatus.CANCELLED) },
            listOf(TodoItem("完成", TodoStatus.COMPLETED), TodoItem("取消", TodoStatus.CANCELLED)),
        )
        (inactiveLists.map { true to it } + listOf(false to todos)).forEach { (enabled, liveTodos) ->
            // 与 buildStep 一致：输入转换器和提醒展开使用同一份最新清单与开关。
            val expanded = messages.withTodoState(if (enabled) liveTodos else emptyList())
                .expandInjectedTools(includeTodoReminders = enabled && liveTodos.hasActiveTodo())

            assertEquals(listOf("hi", "继续", "收尾"), expanded.map { it.toText() })
            assertFalse(expanded.any { it.toText().contains("Current task:") })
            assertTrue(expanded.flatMap { it.parts }.none { it is UIMessagePart.Tool && it.isInjectedTool() })
        }
        assertEquals(4, messages.last().parts.size)
    }
}
