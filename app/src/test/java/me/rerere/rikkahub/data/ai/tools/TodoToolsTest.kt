package me.rerere.rikkahub.data.ai.tools

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.hasToolError
import me.rerere.rikkahub.data.ai.expandInjectedTools
import me.rerere.rikkahub.data.ai.todoReminderDue
import me.rerere.rikkahub.data.ai.todoReminderToolPart
import me.rerere.rikkahub.data.ai.tools.local.TODO_WRITE_RESULT
import me.rerere.rikkahub.data.ai.tools.local.buildTodoPrompt
import me.rerere.rikkahub.data.ai.tools.local.executeTodoWrite
import me.rerere.rikkahub.data.ai.tools.local.parseTodoOperations
import me.rerere.rikkahub.data.ai.tools.local.todoWriteParameters
import me.rerere.rikkahub.data.ai.transformers.withTodoState
import me.rerere.rikkahub.data.model.MAX_TODO_ITEMS
import me.rerere.rikkahub.data.model.TodoItem
import me.rerere.rikkahub.data.model.TodoStatus
import me.rerere.rikkahub.data.model.removeTodoAt
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TodoToolsTest {
    private val original = listOf(
        TodoItem("a", TodoStatus.IN_PROGRESS, id = "a"),
        TodoItem("b", id = "b"),
        TodoItem("c", id = "c"),
    )

    private class Store(initial: List<TodoItem>) {
        var todos = initial
        val keepOwnerOnWrites = mutableListOf<Boolean>()

        suspend fun execute(raw: String): List<UIMessagePart> = executeTodoWrite(
            arguments = JsonInstant.parseToJsonElement(raw),
            readTodos = { todos },
            writeTodos = { updated, keepOwner ->
                todos = updated
                keepOwnerOnWrites += keepOwner
            },
        )
    }

    private fun assertSucceeded(output: List<UIMessagePart>) {
        assertFalse(hasToolError(output))
        assertEquals(TODO_WRITE_RESULT, (output.single() as UIMessagePart.Text).text)
    }

    @Test
    fun `the prompt only tells the model about the task in progress`() {
        val todos = listOf(
            TodoItem("读代码", TodoStatus.COMPLETED),
            TodoItem("改实现", TodoStatus.IN_PROGRESS, id = "t2"),
            TodoItem("跑测试", TodoStatus.PENDING),
            TodoItem("不做的", TodoStatus.CANCELLED),
        )

        val prompt = buildTodoPrompt(todos)

        // 只回传进行中的那一项，序号是它在整张清单里的位置
        assertEquals("Current task: 2. 改实现 [id=t2]", prompt)
        assertFalse(prompt.contains("读代码"))
        assertFalse(prompt.contains("跑测试"))
        assertFalse(prompt.contains("不做的"))
    }

    @Test
    fun `a list with nothing in progress yields no prompt`() {
        assertEquals("", buildTodoPrompt(emptyList()))
        assertEquals("", buildTodoPrompt(listOf(TodoItem("做完的", TodoStatus.COMPLETED))))
    }

    @Test
    fun `the tool result is a fixed acknowledgement`() {
        // 清单正文不回传，回执固定一句
        assertEquals("Succeed", TODO_WRITE_RESULT)
    }

    @Test
    fun `todo item round trips through json with snake case status`() {
        val todos = listOf(
            TodoItem("a", TodoStatus.IN_PROGRESS),
            TodoItem("b", TodoStatus.COMPLETED),
            TodoItem("c", TodoStatus.CANCELLED),
        )

        val json = JsonInstant.encodeToString(todos)
        val decoded = JsonInstant.decodeFromString<List<TodoItem>>(json)

        assertEquals(todos, decoded)
        assertTrue(json.contains("in_progress"))
        assertTrue(json.contains("completed"))
        // 新加的 cancelled 也要钉住线上格式：旧的存量数据靠它判断降级后还能不能读
        assertTrue(json.contains("cancelled"))
    }

    @Test
    fun `status synonyms are accepted`() {
        fun status(value: String?): TodoStatus? = parseTodoOperations(buildJsonObject {
            put("todos", buildJsonArray {
                add(buildJsonObject {
                    put("id", "a")
                    put("content", "a")
                    if (value != null) put("status", value)
                })
            })
        }).single().status

        assertEquals(TodoStatus.IN_PROGRESS, status("in_progress"))
        assertEquals(TodoStatus.IN_PROGRESS, status("In-Progress"))
        assertEquals(TodoStatus.IN_PROGRESS, status("  doing  "))
        assertEquals(TodoStatus.IN_PROGRESS, status("running"))
        assertEquals(TodoStatus.COMPLETED, status("done"))
        assertEquals(TodoStatus.COMPLETED, status("FINISHED"))
        assertEquals(TodoStatus.COMPLETED, status("completed"))
        assertEquals(TodoStatus.CANCELLED, status("cancelled"))
        assertEquals(TodoStatus.CANCELLED, status("Canceled"))
        assertEquals(TodoStatus.CANCELLED, status("dropped"))
        assertEquals(TodoStatus.PENDING, status("pending"))
        assertNull(status(null))
        assertThrows(IllegalArgumentException::class.java) { status("whatever") }
    }

    @Test
    fun `id index content status is an update even when submitted repeatedly`() = runTest {
        val store = Store(original)
        repeat(3) {
            assertSucceeded(store.execute("""{"todos":[{"id":"b","index":2,"content":"renamed","status":"completed"}]}"""))
        }

        assertEquals(3, store.todos.size)
        assertEquals(original.map { it.id }, store.todos.map { it.id })
        assertEquals("renamed", store.todos[1].content)
        assertEquals(TodoStatus.COMPLETED, store.todos[1].status)
        assertEquals(listOf(true), store.keepOwnerOnWrites)
    }

    @Test
    fun `legacy id content status snapshots update without replacing or appending`() = runTest {
        val store = Store(original)
        val snapshot = """{"todos":[
            {"id":"a","content":"a","status":"completed"},
            {"id":"b","content":"b","status":"pending"},
            {"id":"c","content":"c","status":"pending"}
        ]}"""
        repeat(3) { assertSucceeded(store.execute(snapshot)) }

        assertEquals(3, store.todos.size)
        assertEquals(original.map { it.id }, store.todos.map { it.id })
        assertEquals(TodoStatus.COMPLETED, store.todos[0].status)
        assertEquals(TodoStatus.IN_PROGRESS, store.todos[1].status)
        assertEquals(listOf(true), store.keepOwnerOnWrites)
    }

    @Test
    fun `explicit additions are the only operations that claim a new owner`() = runTest {
        val store = Store(original)
        assertSucceeded(store.execute("""{"todos":[
            {"id":"a","status":"completed"},
            {"action":"add","content":"new"}
        ]}"""))

        assertEquals(4, store.todos.size)
        assertEquals(original.map { it.id }, store.todos.take(3).map { it.id })
        assertEquals(TodoStatus.PENDING, store.todos.last().status)
        assertEquals(listOf(false), store.keepOwnerOnWrites)
    }

    @Test
    fun `full task list still accepts an id update with content`() = runTest {
        val full = (1..MAX_TODO_ITEMS).map { TodoItem("task$it", id = "id$it") }
        val store = Store(full)
        assertSucceeded(store.execute("""{"todos":[{"id":"id1","content":"renamed","status":"completed"}]}"""))

        assertEquals(MAX_TODO_ITEMS, store.todos.size)
        assertEquals(full.map { it.id }, store.todos.map { it.id })
        assertEquals("renamed", store.todos[0].content)
        assertEquals(listOf(true), store.keepOwnerOnWrites)
    }

    @Test
    fun `unlocated legacy snapshots fail instead of initializing or appending`() = runTest {
        listOf(emptyList(), original).forEach { initial ->
            val store = Store(initial)
            val output = store.execute("""{"todos":[{"content":"a","status":"completed"},{"content":"b"}]}""")

            assertTrue(hasToolError(output))
            assertTrue((output.single() as UIMessagePart.Text).text.contains("action=add"))
            assertEquals(initial, store.todos)
            assertTrue(store.keepOwnerOnWrites.isEmpty())
        }
    }

    @Test
    fun `bad rows fail the whole batch without a success receipt or write`() = runTest {
        val invalidRows = listOf(
            "null", "[]", "42", "{}",
            """{"id":"unknown","content":"a","status":"completed"}""",
            """{"id":"unknown","index":1,"status":"completed"}""",
            """{"id":"a","index":2,"status":"completed"}""",
            """{"index":2,"status":"completed"}""",
            """{"index":2,"content":"renamed","status":"completed"}""",
            """{"index":4,"status":"completed"}""",
            """{"action":"add","id":"a","content":"a"}""",
            """{"action":"add","index":1,"content":"a"}""",
            """{"action":"replace","content":"a"}""",
            """{"action":"add","content":123}""",
            """{"action":"add","content":" "}""",
            """{"action":"add"}""",
            """{"id":123,"status":"completed"}""",
            """{"id":null,"content":"a"}""",
            """{"id":"a","status":"bogus"}""",
            """{"id":"a","status":false}""",
            """{"id":"a","status":null}""",
            """{"index":"1","status":"completed"}""",
            """{"index":1.5,"status":"completed"}""",
            """{"index":0,"status":"completed"}""",
            """{"id":"a"}""",
            """{"id":"a","status":"completed","replace":true}""",
        )
        invalidRows.forEach { row ->
            val store = Store(original)
            val output = store.execute("""{"todos":[{"id":"a","status":"completed"},$row]}""")

            assertTrue("must fail: $row", hasToolError(output))
            assertFalse(output.any { it is UIMessagePart.Text && it.text == TODO_WRITE_RESULT })
            assertEquals(original, store.todos)
            assertTrue(store.keepOwnerOnWrites.isEmpty())
        }
    }

    @Test
    fun `capacity overflow rolls back earlier valid operations`() = runTest {
        val full = (1..MAX_TODO_ITEMS).map { TodoItem("task$it", id = "id$it") }
        val store = Store(full)
        val output = store.execute("""{"todos":[{"id":"id1","status":"completed"},{"action":"add","content":"extra"}]}""")

        assertTrue(hasToolError(output))
        assertEquals(full, store.todos)
        assertTrue(store.keepOwnerOnWrites.isEmpty())
    }

    @Test
    fun `invalid argument containers return marked errors without writing`() = runTest {
        listOf("[]", "null", "{}", """{"todos":null}""", """{"todos":{}}""", """{"todos":[],"replace":true}""")
            .forEach { raw ->
                val store = Store(original)
                assertTrue(hasToolError(store.execute(raw)))
                assertEquals(original, store.todos)
                assertTrue(store.keepOwnerOnWrites.isEmpty())
            }
    }

    @Test
    fun `content-only located updates preserve status and ownership`() = runTest {
        val store = Store(original)
        assertSucceeded(store.execute("""{"todos":[{"action":"update","id":"a","content":"renamed"}]}"""))

        assertEquals(TodoStatus.IN_PROGRESS, store.todos[0].status)
        assertEquals("a", store.todos[0].id)
        assertEquals("renamed", store.todos[0].content)
        assertEquals(listOf(true), store.keepOwnerOnWrites)
    }

    @Test
    fun `id update takes effect after earlier rows are removed`() = runTest {
        val store = Store(original.drop(1))
        assertSucceeded(store.execute("""{"todos":[{"id":"b","status":"completed"}]}"""))

        assertEquals(listOf("b", "c"), store.todos.map { it.id })
        assertEquals(TodoStatus.COMPLETED, store.todos[0].status)
        assertEquals(TodoStatus.IN_PROGRESS, store.todos[1].status)
    }

    @Test
    fun `an unmigrated legacy row cannot be updated by position`() = runTest {
        val store = Store(listOf(TodoItem("legacy")))
        val output = store.execute("""{"todos":[{"index":1,"content":"legacy","status":"completed"}]}""")

        assertTrue(hasToolError(output))
        assertTrue((output.single() as UIMessagePart.Text).text.contains("stable id"))
        assertNull(store.todos.single().id)
        assertEquals(TodoStatus.PENDING, store.todos.single().status)
        assertTrue(store.keepOwnerOnWrites.isEmpty())
    }

    @Test
    fun `a stale position after user removal returns an error and writes nothing`() = runTest {
        val initial = original.map {
            it.copy(status = if (it.id == "b") TodoStatus.IN_PROGRESS else TodoStatus.PENDING)
        }
        val requestPrompt = buildTodoPrompt(initial)
        assertEquals("Current task: 2. b [id=b]", requestPrompt)

        listOf(
            """{"index":2,"status":"completed"}""",
            """{"index":2,"content":"b","status":"completed"}""",
            """{"id":"b","index":2,"status":"completed"}""",
        ).forEach { row ->
            val store = Store(initial)
            // 模型已经看到旧提醒，用户此时从 UI 删除前面的 a。
            store.todos = store.todos.removeTodoAt(0)
            val afterUserRemoval = store.todos
            val output = store.execute("""{"todos":[{"id":"c","content":"must roll back"},$row]}""")

            assertTrue(hasToolError(output))
            assertFalse(output.any { it is UIMessagePart.Text && it.text == TODO_WRITE_RESULT })
            assertEquals(afterUserRemoval, store.todos)
            assertEquals(TodoStatus.PENDING, store.todos[1].status)
            assertTrue(store.keepOwnerOnWrites.isEmpty())
        }
    }

    @Test
    fun `a deleted target cannot fall back to its former position or identical text`() = runTest {
        val sameText = listOf(TodoItem("same", id = "a"), TodoItem("same", id = "b"))
        val store = Store(sameText.removeTodoAt(0))
        val output = store.execute("""{"todos":[{"id":"a","index":1,"content":"same","status":"completed"}]}""")

        assertTrue(hasToolError(output))
        assertEquals(sameText.drop(1), store.todos)
        assertTrue(store.keepOwnerOnWrites.isEmpty())
    }

    @Test
    fun `empty operations succeed without a redundant write`() = runTest {
        val store = Store(original)
        assertSucceeded(store.execute("""{"todos":[]}"""))
        assertEquals(original, store.todos)
        assertTrue(store.keepOwnerOnWrites.isEmpty())
    }

    @Test
    fun `the request after completing A includes user-added B and its stable identity`() = runTest {
        val store = Store(listOf(TodoItem("A", TodoStatus.IN_PROGRESS, id = "task-a")))
        val oldReminder = todoReminderToolPart(store.todos, step = 1)!!
        // 请求发出后用户补了 B；完成 A 的工具执行必须接住最新清单，而不是轮次开始时的快照。
        store.todos = store.todos + TodoItem("B", TodoStatus.PENDING, id = "task-b")
        val arguments = """{"todos":[{"id":"task-a","status":"completed"}]}"""
        val output = store.execute(arguments)
        assertSucceeded(output)
        val write = UIMessagePart.Tool(
            toolCallId = "write-a", toolName = "todo_write", input = arguments, output = output,
        )
        val messages = listOf(
            UIMessage.user("先做 A"),
            UIMessage(role = MessageRole.ASSISTANT, parts = listOf(oldReminder, write), stepCount = 2),
        )

        listOf(1, 4).forEach { interval ->
            val current = messages.last()
            // 覆盖服务端本批已插提醒，以及间隔未到、由转换器兜底的两条路径。
            val batch = if (current.todoReminderDue(interval)) {
                current.copy(parts = current.parts + todoReminderToolPart(store.todos, step = 2)!!)
            } else {
                current
            }
            val request = (messages.dropLast(1) + batch).withTodoState(store.todos).expandInjectedTools()
            assertEquals("Current task: 2. B [id=task-b]", request.last().toText())
            assertEquals(1, request.count { it.toText() == "Current task: 2. B [id=task-b]" })
        }
        assertEquals(listOf("task-a", "task-b"), store.todos.map { it.id })
        assertEquals(TodoStatus.IN_PROGRESS, store.todos.last().status)
        // 这一轮后面再执行普通工具，历史 todo_write 也不能让提醒再次断档。
        val read = UIMessagePart.Tool(
            toolCallId = "read", toolName = "read", input = "{}", output = listOf(UIMessagePart.Text("ok")),
        )
        val later = messages.dropLast(1) + messages.last().copy(parts = messages.last().parts + read, stepCount = 3)
        assertEquals("Current task: 2. B [id=task-b]", later.withTodoState(store.todos).last().toText())
    }

    @Test
    fun `a persistence failure cannot produce a success receipt`() = runTest {
        try {
            executeTodoWrite(
                arguments = JsonInstant.parseToJsonElement("""{"todos":[{"id":"a","status":"completed"}]}"""),
                readTodos = { original },
                writeTodos = { _, _ -> error("persistence failed") },
            )
            fail("persistence failure must propagate to the agent error handler")
        } catch (error: IllegalStateException) {
            assertEquals("persistence failed", error.message)
        }
    }

    @Test
    fun `schema advertises explicit additions and stable ids`() {
        val schema = todoWriteParameters()
        val properties = schema.properties.getValue("todos").jsonObject.getValue("items").jsonObject
            .getValue("properties").jsonObject

        assertEquals(listOf("todos"), schema.required)
        assertTrue(properties.keys.containsAll(listOf("action", "id", "index", "content", "status")))
        assertTrue(properties.getValue("id").jsonObject.getValue("description").toString().contains("Required stable id"))
        assertTrue(properties.getValue("index").jsonObject.getValue("description").toString().contains("index alone is rejected"))
    }
}
