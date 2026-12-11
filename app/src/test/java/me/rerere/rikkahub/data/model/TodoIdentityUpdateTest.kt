package me.rerere.rikkahub.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

/** 请求发出后用户删行：身份不能由列表位置或正文重新推测。 */
class TodoIdentityUpdateTest {
    private val original = listOf(
        TodoItem("A", id = "a"),
        TodoItem("B", TodoStatus.IN_PROGRESS, id = "b"),
        TodoItem("C", id = "c"),
    )

    @Test
    fun `stale index-only updates cannot complete the task now occupying that position`() {
        val stale = TodoOperation(index = 2, status = TodoStatus.COMPLETED)
        val current = original.removeTodoAt(0)

        assertThrows(IllegalArgumentException::class.java) {
            current.applyTodoOperations(listOf(stale))
        }
        assertEquals(original.drop(1), current)
    }

    @Test
    fun `a stable id still updates the intended task after earlier rows are removed`() {
        val id = Regex("\\[id=([^]]+)]").find(original.currentTaskPrompt())!!.groupValues[1]
        val current = original.removeTodoAt(0)
        val result = current.applyTodoOperations(listOf(TodoOperation(id = id, status = TodoStatus.COMPLETED)))

        assertEquals(listOf("b", "c"), result.todos.map { it.id })
        assertEquals(TodoStatus.COMPLETED, result.todos[0].status)
        // 只沿用既有的自动接续，不能错误完成 C。
        assertEquals(TodoStatus.IN_PROGRESS, result.todos[1].status)
        assertFalse(result.addedTasks)
    }

    @Test
    fun `id with stale index rejects the batch including earlier additions and edits`() {
        val current = original.removeTodoAt(0)
        val operations = listOf(
            TodoOperation(content = "new", action = TodoOperationAction.ADD),
            TodoOperation(id = "c", content = "must roll back"),
            TodoOperation(id = "b", index = 2, status = TodoStatus.COMPLETED),
        )

        assertThrows(IllegalArgumentException::class.java) { current.applyTodoOperations(operations) }
        assertEquals(original.drop(1), current)
    }

    @Test
    fun `a deleted id never targets the next task even when text is identical`() {
        val sameText = original.map { it.copy(content = "same") }
        val current = sameText.removeTodoAt(1)
        listOf(
            TodoOperation(id = "b", status = TodoStatus.COMPLETED),
            TodoOperation(id = "b", index = 2, content = "same", status = TodoStatus.COMPLETED),
        ).forEach { operation ->
            assertThrows(IllegalArgumentException::class.java) { current.applyTodoOperations(listOf(operation)) }
        }
        assertEquals(listOf("a", "c"), current.map { it.id })
        assertEquals(listOf(TodoStatus.PENDING, TodoStatus.PENDING), current.map { it.status })
    }

    @Test
    fun `an id remains valid across reordering and content changes`() {
        val current = listOf(original[2], original[1].copy(content = "renamed"), original[0])
        val result = current.applyTodoOperations(listOf(TodoOperation(id = "b", status = TodoStatus.COMPLETED)))

        assertEquals(current.map { it.id }, result.todos.map { it.id })
        assertEquals("renamed", result.todos[1].content)
        assertEquals(TodoStatus.COMPLETED, result.todos[1].status)
        assertEquals(TodoStatus.IN_PROGRESS, result.todos[0].status)
        assertFalse(result.addedTasks)
    }

    @Test
    fun `id updates after removal remain repeatable and do not restore deleted rows`() {
        val current = original.removeTodoAt(0)
        val operation = TodoOperation(id = "b", content = "renamed", status = TodoStatus.COMPLETED)
        val first = current.applyTodoOperations(listOf(operation))
        val repeated = first.todos.applyTodoOperations(listOf(operation))

        assertEquals(listOf("b", "c"), repeated.todos.map { it.id })
        assertEquals(first.todos, repeated.todos)
        assertFalse(repeated.addedTasks)
    }
}
