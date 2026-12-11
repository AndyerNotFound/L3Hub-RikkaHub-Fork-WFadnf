package me.rerere.rikkahub.data.repository

import me.rerere.rikkahub.data.model.TodoItem
import me.rerere.rikkahub.data.model.TodoOperation
import me.rerere.rikkahub.data.model.TodoStatus
import me.rerere.rikkahub.data.model.applyTodoOperations
import me.rerere.rikkahub.data.model.ensureTodoIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/** 直接覆盖仓储实际使用的编解码入口，不用另一套 JSON 解析假装验证过存储兼容。 */
class ConversationTodoStorageTest {
    private val owner = Uuid.parse("11111111-2222-3333-4444-555555555555")

    @Test
    fun `legacy array and owner envelope keep ids across repeated content updates`() {
        val original = listOf(
            TodoItem("a", TodoStatus.IN_PROGRESS, id = "old-a"),
            TodoItem("b", id = "old-b"),
            TodoItem("c", id = "old-c"),
        )
        listOf<Uuid?>(null, owner).forEach { storedOwner ->
            var encoded = encodeTodos(original, storedOwner)
            repeat(3) {
                val (items, decodedOwner) = decodeTodos(encoded)
                val result = items.applyTodoOperations(
                    listOf(TodoOperation(id = "old-a", content = "renamed", status = TodoStatus.COMPLETED)),
                )
                assertFalse(result.addedTasks)
                assertEquals(storedOwner, decodedOwner)
                encoded = encodeTodos(result.todos, decodedOwner)
            }
            val (reloaded, reloadedOwner) = decodeTodos(encoded)
            assertEquals(3, reloaded.size)
            assertEquals(original.map { it.id }, reloaded.map { it.id })
            assertEquals("renamed", reloaded[0].content)
            assertEquals(TodoStatus.COMPLETED, reloaded[0].status)
            assertEquals(storedOwner, reloadedOwner)
        }
    }

    @Test
    fun `both legacy formats keep assigned ids across persistence and tool updates`() {
        val array = """[{"content":"legacy","status":"pending"},{"content":"keep","id":"existing"}]"""
        listOf(array, """{"owner":"$owner","items":$array}""").forEach { raw ->
            val (loaded, decodedOwner) = decodeTodos(raw)
            assertNull(loaded[0].id)
            val repaired = loaded.ensureTodoIds()
            val persisted = encodeTodos(repaired, decodedOwner)
            val (reloaded, reloadedOwner) = decodeTodos(persisted)
            val repeated = reloaded.applyTodoOperations(
                listOf(TodoOperation(id = reloaded[0].id, status = TodoStatus.COMPLETED)),
            )

            assertEquals(2, reloaded.size)
            assertTrue(reloaded.all { !it.id.isNullOrBlank() })
            assertEquals("existing", reloaded[1].id)
            assertEquals(repaired, reloaded)
            assertEquals(reloaded.map { it.id }, repeated.todos.map { it.id })
            assertEquals(TodoStatus.COMPLETED, repeated.todos[0].status)
            assertEquals(decodedOwner, reloadedOwner)
            assertFalse(repeated.addedTasks)
        }
    }
}
