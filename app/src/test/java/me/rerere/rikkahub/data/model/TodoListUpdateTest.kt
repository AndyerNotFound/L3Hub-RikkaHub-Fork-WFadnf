package me.rerere.rikkahub.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** todo_write 把一批操作应用到清单上的规则。工具本身只负责解析 JSON 和写回。 */
class TodoListUpdateTest {

    private fun item(content: String, status: TodoStatus = TodoStatus.PENDING) =
        TodoItem(content = content, status = status, id = "id-$content")

    private fun statuses(todos: List<TodoItem>) = todos.map { it.status }

    private fun add(content: String, status: TodoStatus? = null) =
        TodoOperation(content = content, status = status, action = TodoOperationAction.ADD)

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
            add(content = "docs"),
            add(content = "release"),
        )

        assertEquals(listOf("read", "edit", "test", "ship", "docs", "release"), result.todos.map { it.content })
        assertEquals(TodoStatus.PENDING, result.todos[4].status)
        assertEquals(TodoStatus.PENDING, result.todos[5].status)
        assertTrue(result.addedTasks)
    }

    @Test
    fun `a new task may be created directly in progress`() {
        val result = emptyList<TodoItem>().apply(add(content = "first", status = TodoStatus.IN_PROGRESS))

        assertEquals(listOf(TodoStatus.IN_PROGRESS), statuses(result.todos))
        assertEquals("first", result.todos.single().content)
    }

    @Test
    fun `adding beyond the limit rejects the batch including earlier updates`() {
        val full = (1..MAX_TODO_ITEMS).map { item("task$it") }

        assertThrows(IllegalArgumentException::class.java) {
            full.apply(
                TodoOperation(id = "id-task1", status = TodoStatus.COMPLETED),
                add(content = "one more"),
            )
        }

        assertEquals(MAX_TODO_ITEMS, full.size)
        assertTrue(full.all { it.status == TodoStatus.PENDING })
    }

    @Test
    fun `new task text is cut to the length limit`() {
        val result = emptyList<TodoItem>().apply(add(content = "x".repeat(MAX_TODO_TEXT_CHARS + 50)))

        assertEquals(MAX_TODO_TEXT_CHARS, result.todos.single().content.length)
    }

    @Test
    fun `each new task gets its own id`() {
        val result = emptyList<TodoItem>().apply(
            add(content = "a"),
            add(content = "b"),
        )

        val ids = result.todos.map { it.id }
        assertEquals(2, ids.toSet().size)
        assertFalse(ids.contains(null))
    }

    // ---------- 更新 ----------

    @Test
    fun `an update only changes the status of the addressed task`() {
        val result = sample.apply(TodoOperation(id = "id-test", status = TodoStatus.IN_PROGRESS))

        // 新的进行中顶掉原来那一项，这是清单「同一时刻只有一项进行中」的约定
        assertEquals(
            listOf(TodoStatus.COMPLETED, TodoStatus.PENDING, TodoStatus.IN_PROGRESS, TodoStatus.PENDING),
            statuses(result.todos),
        )
        assertEquals(listOf("read", "edit", "test", "ship"), result.todos.map { it.content })
        assertFalse(result.addedTasks)
    }

    @Test
    fun `a task can be marked completed or cancelled by id`() {
        assertEquals(TodoStatus.COMPLETED, sample.apply(TodoOperation(id = "id-read", status = TodoStatus.COMPLETED)).todos[0].status)
        assertEquals(TodoStatus.CANCELLED, sample.apply(TodoOperation(id = "id-read", status = TodoStatus.CANCELLED)).todos[0].status)
    }

    @Test
    fun `an index check outside the list is rejected even with a valid id`() {
        listOf(5, 0, -1).forEach { index ->
            assertThrows(IllegalArgumentException::class.java) {
                sample.apply(TodoOperation(id = "id-edit", index = index, status = TodoStatus.COMPLETED))
            }
        }
    }

    @Test
    fun `index-only updates are rejected with or without content`() {
        listOf(
            TodoOperation(index = 2, status = TodoStatus.COMPLETED),
            TodoOperation(index = 2, content = "renamed", status = TodoStatus.COMPLETED),
        ).forEach { operation ->
            val error = assertThrows(IllegalArgumentException::class.java) { sample.apply(operation) }
            assertTrue(error.message!!.contains("stable id"))
        }
        assertEquals("edit", sample[1].content)
        assertEquals(TodoStatus.IN_PROGRESS, sample[1].status)
    }

    @Test
    fun `id updates with matching index and content never append or replace existing ids`() {
        val original = sample.take(3)
        val operation = TodoOperation(id = "id-edit", index = 2, content = "edit again", status = TodoStatus.COMPLETED)
        val first = original.apply(operation)
        val repeated = first.todos.apply(operation)

        assertEquals(3, repeated.todos.size)
        assertEquals(original.map { it.id }, repeated.todos.map { it.id })
        assertEquals("edit again", repeated.todos[1].content)
        assertEquals(TodoStatus.COMPLETED, repeated.todos[1].status)
        assertEquals(first.todos, repeated.todos)
        assertFalse(first.addedTasks)
        assertFalse(repeated.addedTasks)
    }

    @Test
    fun `id updates with content are repeatable and keep omitted status`() {
        val operation = TodoOperation(id = "id-edit", content = "renamed")
        val first = sample.apply(operation)
        val repeated = first.todos.apply(operation)

        assertEquals(sample.size, repeated.todos.size)
        assertEquals(sample.map { it.id }, repeated.todos.map { it.id })
        assertEquals(TodoStatus.IN_PROGRESS, repeated.todos[1].status)
        assertEquals("renamed", repeated.todos[1].content)
        assertEquals(first.todos, repeated.todos)
        assertFalse(first.addedTasks)
    }

    @Test
    fun `updates with content still work when the list is full`() {
        val full = (1..MAX_TODO_ITEMS).map { item("task$it") }
        val result = full.apply(
            TodoOperation(id = "id-task1", content = "renamed", status = TodoStatus.COMPLETED),
        )

        assertEquals(MAX_TODO_ITEMS, result.todos.size)
        assertEquals(full.map { it.id }, result.todos.map { it.id })
        assertEquals("renamed", result.todos[0].content)
        assertEquals(TodoStatus.COMPLETED, result.todos[0].status)
        assertFalse(result.addedTasks)
    }

    @Test
    fun `unknown ids and conflicting locators never fall back to an append or index`() {
        listOf(
            TodoOperation(id = "unknown", content = "new text"),
            TodoOperation(id = "unknown", index = 2, status = TodoStatus.COMPLETED),
            TodoOperation(id = "id-edit", index = 1, content = "new text"),
        ).forEach { operation ->
            assertThrows(IllegalArgumentException::class.java) { sample.apply(operation) }
        }
        assertEquals("edit", sample[1].content)
    }

    @Test
    fun `matching id and index update the same task`() {
        val result = sample.apply(TodoOperation(id = "id-test", index = 3, status = TodoStatus.COMPLETED))

        assertEquals(TodoStatus.COMPLETED, result.todos[2].status)
        assertEquals(sample.map { it.id }, result.todos.map { it.id })
        assertFalse(result.addedTasks)
    }

    @Test
    fun `duplicate stored ids are ambiguous and must not be guessed`() {
        val duplicates = listOf(item("a"), item("b").copy(id = "id-a"))

        assertThrows(IllegalArgumentException::class.java) {
            duplicates.apply(TodoOperation(id = "id-a", status = TodoStatus.COMPLETED))
        }
    }

    @Test
    fun `legacy content-only rows and ambiguous additions are rejected`() {
        listOf(
            TodoOperation(content = "old snapshot"),
            TodoOperation(content = "text", id = "id-edit", action = TodoOperationAction.ADD),
            TodoOperation(content = "text", index = 2, action = TodoOperationAction.ADD),
        ).forEach { operation ->
            assertThrows(IllegalArgumentException::class.java) { sample.apply(operation) }
        }
    }

    @Test
    fun `legacy ids repaired before an update stay stable`() {
        val legacy = listOf(TodoItem("old"), item("keep"), TodoItem("also old", id = " "))
        val repaired = legacy.ensureTodoIds()
        val first = repaired.apply(TodoOperation(id = repaired[0].id, status = TodoStatus.COMPLETED))
        val repeated = first.todos.apply(TodoOperation(id = first.todos[0].id, status = TodoStatus.COMPLETED))

        assertEquals(repaired.map { it.id }, first.todos.map { it.id })
        assertEquals("id-keep", first.todos[1].id)
        assertTrue(first.todos.all { !it.id.isNullOrBlank() })
        assertEquals(3, first.todos.map { it.id }.toSet().size)
        assertEquals(first.todos, repeated.todos)
        assertFalse(first.addedTasks)
        assertEquals(null, legacy[0].id)
    }

    @Test
    fun `same text can be added twice when both additions are explicit`() {
        val result = emptyList<TodoItem>().apply(add("same"), add("same"))

        assertEquals(listOf("same", "same"), result.todos.map { it.content })
        assertEquals(2, result.todos.map { it.id }.toSet().size)
        assertTrue(result.addedTasks)
    }

    // ---------- 同一时刻只有一项进行中 ----------

    @Test
    fun `several in_progress tasks keep the last one marked`() {
        val result = sample.apply(
            TodoOperation(id = "id-test", status = TodoStatus.IN_PROGRESS),
            TodoOperation(id = "id-ship", status = TodoStatus.IN_PROGRESS),
        )

        assertEquals(listOf(TodoStatus.COMPLETED, TodoStatus.PENDING, TodoStatus.PENDING, TodoStatus.IN_PROGRESS), statuses(result.todos))
    }

    // ---------- 自动接续 ----------

    @Test
    fun `finishing the running task starts the next pending one`() {
        val result = sample.apply(TodoOperation(id = "id-edit", status = TodoStatus.COMPLETED))

        assertEquals(
            listOf(TodoStatus.COMPLETED, TodoStatus.COMPLETED, TodoStatus.IN_PROGRESS, TodoStatus.PENDING),
            statuses(result.todos),
        )
    }

    @Test
    fun `cancelling the running task also starts the next pending one`() {
        val result = sample.apply(TodoOperation(id = "id-edit", status = TodoStatus.CANCELLED))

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

        val result = list.apply(TodoOperation(id = "id-edit", status = TodoStatus.COMPLETED))

        assertEquals(TodoStatus.COMPLETED, result.todos[1].status)
        assertEquals(TodoStatus.CANCELLED, result.todos[2].status)
        assertEquals(TodoStatus.IN_PROGRESS, result.todos[3].status)
        assertEquals("next", result.todos[3].content)
    }

    @Test
    fun `finishing the last task leaves nothing in progress`() {
        val result = listOf(item("only", TodoStatus.IN_PROGRESS))
            .apply(TodoOperation(id = "id-only", status = TodoStatus.COMPLETED))

        assertEquals(listOf(TodoStatus.COMPLETED), statuses(result.todos))
    }

    @Test
    fun `a list with no pending task stays without one in progress after finishing`() {
        val list = listOf(
            item("edit", TodoStatus.IN_PROGRESS),
            item("dropped", TodoStatus.CANCELLED),
        )

        val result = list.apply(TodoOperation(id = "id-edit", status = TodoStatus.COMPLETED))

        assertEquals(listOf(TodoStatus.COMPLETED, TodoStatus.CANCELLED), statuses(result.todos))
    }

    @Test
    fun `a running task set back to pending is started again`() {
        // 模型改主意：把正在做的那一项退回未开始。它仍是第一条未开始的，重新成为当前任务
        val result = sample.apply(TodoOperation(id = "id-edit", status = TodoStatus.PENDING))

        assertEquals(TodoStatus.IN_PROGRESS, result.todos[1].status)
        assertEquals(TodoStatus.PENDING, result.todos[2].status)
    }

    @Test
    fun `updating a task that is not the running one does not start another`() {
        val result = sample.apply(TodoOperation(id = "id-test", status = TodoStatus.CANCELLED))

        // 正在做的没动，别的项不许把进行中抢走
        assertEquals(TodoStatus.IN_PROGRESS, result.todos[1].status)
        assertEquals(TodoStatus.CANCELLED, result.todos[2].status)
        assertEquals(TodoStatus.PENDING, result.todos[3].status)
    }

    @Test
    fun `adding a task does not start the next pending one`() {
        val list = listOf(item("done", TodoStatus.COMPLETED), item("later"))

        val result = list.apply(add(content = "added"))

        assertEquals(
            listOf(TodoStatus.COMPLETED, TodoStatus.PENDING, TodoStatus.PENDING),
            statuses(result.todos),
        )
    }

    // ---------- 混合与空操作 ----------

    @Test
    fun `updates and additions in one call are applied in order`() {
        val result = sample.apply(
            TodoOperation(id = "id-edit", status = TodoStatus.COMPLETED),
            add(content = "extra"),
            TodoOperation(id = "id-ship", status = TodoStatus.IN_PROGRESS),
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
        sample.apply(TodoOperation(id = "id-edit", status = TodoStatus.COMPLETED), add(content = "x"))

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
    fun `the stable id in the reminder is directly usable by the update protocol`() {
        val prompt = sample.currentTaskPrompt()
        val id = Regex("\\[id=([^]]+)]").find(prompt)!!.groupValues[1]
        val result = sample.apply(TodoOperation(id = id, status = TodoStatus.COMPLETED))

        assertEquals("id-edit", id)
        assertEquals(TodoStatus.COMPLETED, result.todos[1].status)
        assertEquals(sample.map { it.id }, result.todos.map { it.id })
        assertFalse(result.addedTasks)
    }

    @Test
    fun `legacy reminders do not generate unpersisted ids`() {
        val legacy = listOf(TodoItem("old", TodoStatus.IN_PROGRESS))
        assertEquals("Current task: 1. old", legacy.currentTaskPrompt())
        assertEquals(null, legacy.single().id)
    }

    @Test
    fun `the reminder carries the running task position and stable id`() {
        assertEquals("Current task: 2. edit [id=id-edit]", sample.currentTaskPrompt())
    }

    @Test
    fun `without a running task the first pending one is announced instead`() {
        // 用户手动删掉了正在做的那一项：还有活要干，模型得知道从哪一项接
        assertEquals("Current task: 1. a [id=id-a]", listOf(item("a"), item("b", TodoStatus.COMPLETED)).currentTaskPrompt())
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
    fun `the number in the reminder is only a consistency check alongside its id`() {
        val list = listOf(item("a"), item("b", TodoStatus.IN_PROGRESS), item("c"))
        val prompt = list.currentTaskPrompt()
        val shown = Regex("Current task: (\\d+)\\.").find(prompt)!!.groupValues[1].toInt()
        val id = Regex("\\[id=([^]]+)]").find(prompt)!!.groupValues[1]

        val result = list.apply(TodoOperation(id = id, index = shown, status = TodoStatus.COMPLETED))

        assertEquals(TodoStatus.COMPLETED, result.todos[1].status)
        assertEquals("b", result.todos[1].content)
    }

    @Test
    fun `a task announced without one in progress can be completed by its id`() {
        // 没有进行中时提醒报的是第一条未开始的；按 ID 完成后下一条接上
        val list = listOf(item("a"), item("b"), item("c"))

        val id = Regex("\\[id=([^]]+)]").find(list.currentTaskPrompt())!!.groupValues[1]
        val result = list.apply(TodoOperation(id = id, status = TodoStatus.COMPLETED))

        assertEquals("id-a", id)
        assertEquals(
            listOf(TodoStatus.COMPLETED, TodoStatus.IN_PROGRESS, TodoStatus.PENDING),
            statuses(result.todos),
        )
    }
}
