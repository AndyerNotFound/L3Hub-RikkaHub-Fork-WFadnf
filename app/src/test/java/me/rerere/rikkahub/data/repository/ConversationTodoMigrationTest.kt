package me.rerere.rikkahub.data.repository

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import me.rerere.rikkahub.data.db.entity.ConversationEntity
import me.rerere.rikkahub.data.model.TodoItem
import me.rerere.rikkahub.data.model.TodoOperation
import me.rerere.rikkahub.data.model.TodoStatus
import me.rerere.rikkahub.data.model.applyTodoOperations
import me.rerere.rikkahub.data.model.currentTaskPrompt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/** 覆盖仓储完整加载实际调用的迁移入口；读写回调可精确控制删行与并发加载的时序。 */
class ConversationTodoMigrationTest {
    private val owner = Uuid.parse("11111111-2222-3333-4444-555555555555")
    private val array = """[
        {"content":"same","status":"pending"},
        {"content":"same","status":"in_progress","id":" "},
        {"content":"keep","status":"cancelled","id":"existing"}
    ]"""

    private fun entity(raw: String) = ConversationEntity(
        id = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee",
        assistantId = "0950e2dc-9bd5-4801-afa3-aa887aa36b4e",
        title = "keep title",
        nodes = "[]",
        createAt = 1L,
        updateAt = 2L,
        chatSuggestions = "[]",
        isPinned = true,
        todos = raw,
    )

    private class Store(initial: ConversationEntity) {
        var value: ConversationEntity? = initial
        var successfulWrites = 0
        val attempts = mutableListOf<Pair<String, String>>()

        fun compareAndSet(expected: String, updated: String): Boolean {
            attempts += expected to updated
            val current = value ?: return false
            if (current.todos != expected) return false
            value = current.copy(todos = updated)
            successfulWrites++
            return true
        }

        suspend fun load(): ConversationEntity? = loadConversationWithTodoIds(
            read = { value },
            compareAndSetTodos = { expected, updated -> compareAndSet(expected, updated) },
        )
    }

    @Test
    fun `both storage formats persist missing ids before returning and never reassign them on reload`() = runTest {
        listOf(array, """{"owner":"$owner","items":$array}""").forEach { raw ->
            val initial = entity(raw)
            val store = Store(initial)
            val loaded = store.load()!!
            val (todos, decodedOwner) = decodeTodos(loaded.todos)
            val expectedOwner = if (raw.trimStart().startsWith("{")) owner else null

            assertEquals(store.value, loaded)
            assertEquals(initial.copy(todos = loaded.todos), loaded)
            assertEquals(expectedOwner, decodedOwner)
            assertEquals(listOf("same", "same", "keep"), todos.map { it.content })
            assertEquals(listOf(TodoStatus.PENDING, TodoStatus.IN_PROGRESS, TodoStatus.CANCELLED), todos.map { it.status })
            assertTrue(todos.all { !it.id.isNullOrBlank() })
            assertEquals(3, todos.map { it.id }.toSet().size)
            assertEquals("existing", todos.last().id)
            assertEquals("Current task: 2. same [id=${todos[1].id}]", todos.currentTaskPrompt())

            repeat(3) { assertEquals(loaded, store.load()) }
            assertEquals(1, store.successfulWrites)
            assertEquals(1, store.attempts.size)

            val updated = todos.applyTodoOperations(listOf(TodoOperation(id = todos[1].id, status = TodoStatus.COMPLETED)))
            val (reloaded, reloadedOwner) = decodeTodos(encodeTodos(updated.todos, decodedOwner))
            assertEquals(todos.map { it.id }, reloaded.map { it.id })
            assertEquals(expectedOwner, reloadedOwner)
            assertFalse(updated.addedTasks)
        }
    }

    @Test
    fun `existing ids empty lists and undecodable data are not rewritten`() = runTest {
        val alreadyAssigned = encodeTodos(listOf(TodoItem("keep", id = "fixed")), owner)
        listOf("", "[]", """{"owner":"$owner","items":[]}""", alreadyAssigned, "not json").forEach { raw ->
            val initial = entity(raw)
            val store = Store(initial)
            assertEquals(initial, store.load())
            assertTrue(store.attempts.isEmpty())
            assertEquals(0, store.successfulWrites)
        }
    }

    @Test
    fun `a user removal during migration is reread instead of restored from the old snapshot`() = runTest {
        val store = Store(entity(array))
        val kept = decodeTodos(array).first.drop(1)
        val afterRemoval = encodeTodos(kept, owner)
        var interrupted = false
        val loaded = loadConversationWithTodoIds(
            read = { store.value },
            compareAndSetTodos = { expected, updated ->
                if (!interrupted) {
                    interrupted = true
                    store.value = store.value!!.copy(todos = afterRemoval)
                }
                store.compareAndSet(expected, updated)
            },
        )!!

        val (todos, decodedOwner) = decodeTodos(loaded.todos)
        assertEquals(2, todos.size)
        assertEquals(listOf("same", "keep"), todos.map { it.content })
        assertEquals(listOf(TodoStatus.IN_PROGRESS, TodoStatus.CANCELLED), todos.map { it.status })
        assertEquals("existing", todos.last().id)
        assertEquals(owner, decodedOwner)
        assertEquals(store.value, loaded)
        assertEquals(2, store.attempts.size)
        assertEquals(afterRemoval, store.attempts[1].first)
        assertEquals(1, store.successfulWrites)
    }

    @Test
    fun `clearing the last task or deleting the conversation during migration never resurrects it`() = runTest {
        listOf(false, true).forEach { deleteConversation ->
            val store = Store(entity("""[{"content":"old"}]"""))
            val loaded = loadConversationWithTodoIds(
                read = { store.value },
                compareAndSetTodos = { expected, updated ->
                    store.value = if (deleteConversation) null else store.value!!.copy(todos = "[]")
                    store.compareAndSet(expected, updated)
                },
            )

            if (deleteConversation) {
                assertNull(loaded)
            } else {
                assertNotNull(loaded)
                assertTrue(decodeTodos(loaded!!.todos).first.isEmpty())
            }
            assertEquals(store.value, loaded)
            assertEquals(1, store.attempts.size)
            assertEquals(0, store.successfulWrites)
        }
    }

    @Test
    fun `two concurrent loaders publish only the ids that won persistence`() = runTest {
        val store = Store(entity(array))
        val firstReady = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        var firstAttempt = true
        val first = async {
            loadConversationWithTodoIds(
                read = { store.value },
                compareAndSetTodos = { expected, updated ->
                    if (firstAttempt) {
                        firstAttempt = false
                        firstReady.complete(Unit)
                        releaseFirst.await()
                    }
                    store.compareAndSet(expected, updated)
                },
            )
        }
        firstReady.await()
        val second = try {
            store.load()
        } finally {
            releaseFirst.complete(Unit)
        }

        assertEquals(second, first.await())
        assertEquals(store.value, second)
        assertEquals(1, store.successfulWrites)
        assertEquals(2, store.attempts.size)
        assertEquals(second, store.load())
    }

    @Test
    fun `a failed persistence does not return or publish generated ids`() = runTest {
        val initial = entity(array)
        var writes = 0
        val result = runCatching {
            loadConversationWithTodoIds(
                read = { initial },
                compareAndSetTodos = { _, _ ->
                    writes++
                    error("disk failure")
                },
            )
        }

        assertEquals("disk failure", result.exceptionOrNull()?.message)
        assertEquals(1, writes)
        assertNull(decodeTodos(initial.todos).first[0].id)
        assertEquals(" ", decodeTodos(initial.todos).first[1].id)
    }

    @Test
    fun `a missing conversation is never created by id migration`() = runTest {
        val loaded = loadConversationWithTodoIds(
            read = { null },
            compareAndSetTodos = { _, _ -> error("must not write") },
        )
        assertNull(loaded)
    }
}
