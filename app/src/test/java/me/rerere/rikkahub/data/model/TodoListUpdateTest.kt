package me.rerere.rikkahub.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** todo_write 把一批操作应用到清单上的规则。工具本身只负责解析 JSON 和写回。 */
class TodoListUpdateTest {

    private fun item(content: String, status: TodoStatus = TodoStatus.PENDING) =
        TodoItem(content = content, status = status, id = "id-$content")

    private fun statuses(todos: List<TodoItem>) = todos.map { it.status }

    private fun List<TodoItem>.apply(vararg operations: TodoOperation) =
        applyTodoOperations(operations.toList())

    private val sample = listOf(
        item("read", TodoStatus.COMPLETED),
        item("edit", TodoStatus.IN_PROGRESS),
        item("test"),
        item("ship"),
    )

    // ---------- 新增 ----------

    @Test
    fun `new tasks are appended in the given order and default to pending`() {
        val result = sample.apply(
            TodoOperation(content = "docs"),
            TodoOperation(content = "release"),
        )

        assertEquals(listOf("read", "edit", "test", "ship", "docs", "release"), result.todos.map { it.content })
        assertEquals(TodoStatus.PENDING, result.todos[4].status)
        assertEquals(TodoStatus.PENDING, result.todos[5].status)
        assertTrue(result.addedTasks)
    }

    @Test
    fun `a new task may be created directly in progress`() {
        val result = emptyList<TodoItem>().apply(TodoOperation(content = "first", status = TodoStatus.IN_PROGRESS))

        assertEquals(listOf(TodoStatus.IN_PROGRESS), statuses(result.todos))
        assertEquals("first", result.todos.single().content)
    }

    @Test
    fun `adding beyond the limit is ignored and the rest of the list is untouched`() {
        val full = (1..MAX_TODO_ITEMS).map { item("task$it") }

        val result = full.apply(
            TodoOperation(content = "one more"),
            TodoOperation(index = 1, status = TodoStatus.COMPLETED),
        )

        // 超出的那条不加，但同一批里的更新照常生效
        assertEquals(MAX_TODO_ITEMS, result.todos.size)
        assertEquals(TodoStatus.COMPLETED, result.todos[0].status)
        assertEquals("task$MAX_TODO_ITEMS", result.todos.last().content)
        assertFalse(result.addedTasks)
    }

    @Test
    fun `new task text is cut to the length limit`() {
        val result = emptyList<TodoItem>().apply(TodoOperation(content = "x".repeat(MAX_TODO_TEXT_CHARS + 50)))

        assertEquals(MAX_TODO_TEXT_CHARS, result.todos.single().content.length)
    }

    @Test
    fun `each new task gets its own id`() {
        val result = emptyList<TodoItem>().apply(
            TodoOperation(content = "a"),
            TodoOperation(content = "b"),
        )

        val ids = result.todos.map { it.id }
        assertEquals(2, ids.toSet().size)
        assertFalse(ids.contains(null))
    }

    // ---------- 更新 ----------

    @Test
    fun `an update only changes the status of the addressed task`() {
        val result = sample.apply(TodoOperation(index = 3, status = TodoStatus.IN_PROGRESS))

        // 新的进行中顶掉原来那一项，这是清单「同一时刻只有一项进行中」的约定
        assertEquals(
            listOf(TodoStatus.COMPLETED, TodoStatus.PENDING, TodoStatus.IN_PROGRESS, TodoStatus.PENDING),
            statuses(result.todos),
        )
        assertEquals(listOf("read", "edit", "test", "ship"), result.todos.map { it.content })
        assertFalse(result.addedTasks)
    }

    @Test
    fun `a task can be marked completed or cancelled by index`() {
        assertEquals(TodoStatus.COMPLETED, sample.apply(TodoOperation(index = 1, status = TodoStatus.COMPLETED)).todos[0].status)
        assertEquals(TodoStatus.CANCELLED, sample.apply(TodoOperation(index = 1, status = TodoStatus.CANCELLED)).todos[0].status)
    }

    @Test
    fun `an index outside the list changes nothing`() {
        assertEquals(sample, sample.apply(TodoOperation(index = 5, status = TodoStatus.COMPLETED)).todos)
        assertEquals(sample, sample.apply(TodoOperation(index = 0, status = TodoStatus.COMPLETED)).todos)
        assertEquals(sample, sample.apply(TodoOperation(index = -1, status = TodoStatus.COMPLETED)).todos)
    }

    // ---------- 同一时刻只有一项进行中 ----------

    @Test
    fun `several in_progress tasks keep the last one marked`() {
        val result = sample.apply(
            TodoOperation(index = 3, status = TodoStatus.IN_PROGRESS),
            TodoOperation(index = 4, status = TodoStatus.IN_PROGRESS),
        )

        assertEquals(listOf(TodoStatus.COMPLETED, TodoStatus.PENDING, TodoStatus.PENDING, TodoStatus.IN_PROGRESS), statuses(result.todos))
    }

    // ---------- 自动接续 ----------

    @Test
    fun `finishing the running task starts the next pending one`() {
        val result = sample.apply(TodoOperation(index = 2, status = TodoStatus.COMPLETED))

        assertEquals(
            listOf(TodoStatus.COMPLETED, TodoStatus.COMPLETED, TodoStatus.IN_PROGRESS, TodoStatus.PENDING),
            statuses(result.todos),
        )
    }

    @Test
    fun `cancelling the running task also starts the next pending one`() {
        val result = sample.apply(TodoOperation(index = 2, status = TodoStatus.CANCELLED))

        assertEquals(TodoStatus.CANCELLED, result.todos[1].status)
        assertEquals(TodoStatus.IN_PROGRESS, result.todos[2].status)
    }

    @Test
    fun `the next task skips ones that are completed or cancelled`() {
        val list = listOf(
            item("edit", TodoStatus.IN_PROGRESS),
            item("done", TodoStatus.COMPLETED),
            item("dropped", TodoStatus.CANCELLED),
            item("next"),
        )

        val result = list.apply(TodoOperation(index = 1, status = TodoStatus.COMPLETED))

        assertEquals(TodoStatus.COMPLETED, result.todos[1].status)
        assertEquals(TodoStatus.CANCELLED, result.todos[2].status)
        assertEquals(TodoStatus.IN_PROGRESS, result.todos[3].status)
        assertEquals("next", result.todos[3].content)
    }

    @Test
    fun `finishing the last task leaves nothing in progress`() {
        val result = listOf(item("only", TodoStatus.IN_PROGRESS))
            .apply(TodoOperation(index = 1, status = TodoStatus.COMPLETED))

        assertEquals(listOf(TodoStatus.COMPLETED), statuses(result.todos))
    }

    @Test
    fun `a list with no pending task stays without one in progress after finishing`() {
        val list = listOf(
            item("edit", TodoStatus.IN_PROGRESS),
            item("dropped", TodoStatus.CANCELLED),
        )

        val result = list.apply(TodoOperation(index = 1, status = TodoStatus.COMPLETED))

        assertEquals(listOf(TodoStatus.COMPLETED, TodoStatus.CANCELLED), statuses(result.todos))
    }

    @Test
    fun `a running task set back to pending is started again`() {
        // 模型改主意：把正在做的那一项退回未开始。它仍是第一条未开始的，重新成为当前任务
        val result = sample.apply(TodoOperation(index = 2, status = TodoStatus.PENDING))

        assertEquals(TodoStatus.IN_PROGRESS, result.todos[1].status)
        assertEquals(TodoStatus.PENDING, result.todos[2].status)
    }

    @Test
    fun `updating a task that is not the running one does not start another`() {
        val result = sample.apply(TodoOperation(index = 3, status = TodoStatus.CANCELLED))

        // 正在做的没动，别的项不许把进行中抢走
        assertEquals(TodoStatus.IN_PROGRESS, result.todos[1].status)
        assertEquals(TodoStatus.CANCELLED, result.todos[2].status)
        assertEquals(TodoStatus.PENDING, result.todos[3].status)
    }

    @Test
    fun `adding a task does not start the next pending one`() {
        val list = listOf(item("done", TodoStatus.COMPLETED), item("later"))

        val result = list.apply(TodoOperation(content = "added"))

        assertEquals(
            listOf(TodoStatus.COMPLETED, TodoStatus.PENDING, TodoStatus.PENDING),
            statuses(result.todos),
        )
    }

    // ---------- 混合与空操作 ----------

    @Test
    fun `updates and additions in one call are applied in order`() {
        val result = sample.apply(
            TodoOperation(index = 2, status = TodoStatus.COMPLETED),
            TodoOperation(content = "extra"),
            TodoOperation(index = 4, status = TodoStatus.IN_PROGRESS),
        )

        assertEquals(listOf("read", "edit", "test", "ship", "extra"), result.todos.map { it.content })
        // 最后一项操作指名的进行中生效，前面的自动接续被它盖掉
        assertEquals(
            listOf(TodoStatus.COMPLETED, TodoStatus.COMPLETED, TodoStatus.PENDING, TodoStatus.IN_PROGRESS, TodoStatus.PENDING),
            statuses(result.todos),
        )
        assertTrue(result.addedTasks)
    }

    @Test
    fun `an empty operation list changes nothing`() {
        val result = sample.apply()

        assertEquals(sample, result.todos)
        assertFalse(result.addedTasks)
    }

    @Test
    fun `the source list is never mutated`() {
        sample.apply(TodoOperation(index = 2, status = TodoStatus.COMPLETED), TodoOperation(content = "x"))

        assertEquals(TodoStatus.IN_PROGRESS, sample[1].status)
        assertEquals(4, sample.size)
    }

    // ---------- 状态拼写 ----------

    @Test
    fun `status synonyms are accepted`() {
        assertEquals(TodoStatus.IN_PROGRESS, parseTodoStatus("in_progress"))
        assertEquals(TodoStatus.IN_PROGRESS, parseTodoStatus("In-Progress"))
        assertEquals(TodoStatus.IN_PROGRESS, parseTodoStatus("  doing  "))
        assertEquals(TodoStatus.IN_PROGRESS, parseTodoStatus("running"))
        assertEquals(TodoStatus.COMPLETED, parseTodoStatus("done"))
        assertEquals(TodoStatus.COMPLETED, parseTodoStatus("FINISHED"))
        assertEquals(TodoStatus.CANCELLED, parseTodoStatus("Canceled"))
        assertEquals(TodoStatus.CANCELLED, parseTodoStatus("dropped"))
    }

    @Test
    fun `unknown or missing statuses mean pending`() {
        // 认不出来的写法一律当未开始，不要猜成进行中
        assertEquals(TodoStatus.PENDING, parseTodoStatus("whatever"))
        assertEquals(TodoStatus.PENDING, parseTodoStatus(null))
        assertEquals(TodoStatus.PENDING, parseTodoStatus(""))
    }

    // ---------- 清单提醒 ----------

    @Test
    fun `the reminder carries only the running task and its position`() {
        assertEquals("Current task: 2. edit", sample.currentTaskPrompt())
    }

    @Test
    fun `without a running task the first pending one is announced instead`() {
        // 用户手动删掉了正在做的那一项：还有活要干，模型得知道从哪一项接
        assertEquals("Current task: 1. a", listOf(item("a"), item("b", TodoStatus.COMPLETED)).currentTaskPrompt())
        // 已完成和取消的不算待办，不能当成当前任务发给模型
        assertEquals("", listOf(item("a", TodoStatus.COMPLETED), item("b", TodoStatus.CANCELLED)).currentTaskPrompt())
        assertEquals("", emptyList<TodoItem>().currentTaskPrompt())
    }

    @Test
    fun `the reminder never mentions other tasks`() {
        val prompt = sample.currentTaskPrompt()

        assertFalse(prompt.contains("read"))
        assertFalse(prompt.contains("test"))
        assertFalse(prompt.contains("ship"))
        // 取消项是用户特意丢掉的，更不能让模型看到后再捡回来
        val withCancelled = sample + item("dropped", TodoStatus.CANCELLED)
        assertFalse(withCancelled.currentTaskPrompt().contains("dropped"))
    }

    @Test
    fun `the number in the reminder is the index the model sends back`() {
        // 提醒里的序号要能原样放进 todo_write 的 index 里
        val list = listOf(item("a"), item("b", TodoStatus.IN_PROGRESS), item("c"))
        val shown = Regex("Current task: (\\d+)\\.").find(list.currentTaskPrompt())!!.groupValues[1].toInt()

        val result = list.apply(TodoOperation(index = shown, status = TodoStatus.COMPLETED))

        assertEquals(TodoStatus.COMPLETED, result.todos[1].status)
        assertEquals("b", result.todos[1].content)
    }

    @Test
    fun `a task announced without one in progress can be completed by its number`() {
        // 没有进行中时提醒报的是第一条未开始的；模型照这个序号标完成，它完成后下一条接上
        val list = listOf(item("a"), item("b"), item("c"))

        val shown = Regex("Current task: (\\d+)\\.").find(list.currentTaskPrompt())!!.groupValues[1].toInt()
        val result = list.apply(TodoOperation(index = shown, status = TodoStatus.COMPLETED))

        assertEquals(1, shown)
        assertEquals(
            listOf(TodoStatus.COMPLETED, TodoStatus.IN_PROGRESS, TodoStatus.PENDING),
            statuses(result.todos),
        )
    }
}
