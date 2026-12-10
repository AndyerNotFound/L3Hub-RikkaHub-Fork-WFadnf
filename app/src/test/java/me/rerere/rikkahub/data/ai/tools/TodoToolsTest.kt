package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.rikkahub.data.ai.tools.local.TODO_WRITE_RESULT
import me.rerere.rikkahub.data.ai.tools.local.buildTodoPrompt
import me.rerere.rikkahub.data.ai.tools.local.parseStatus
import me.rerere.rikkahub.data.model.TodoItem
import me.rerere.rikkahub.data.model.TodoStatus
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TodoToolsTest {

    @Test
    fun `the prompt only tells the model about the task in progress`() {
        val todos = listOf(
            TodoItem("读代码", TodoStatus.COMPLETED),
            TodoItem("改实现", TodoStatus.IN_PROGRESS),
            TodoItem("跑测试", TodoStatus.PENDING),
            TodoItem("不做的", TodoStatus.CANCELLED),
        )

        val prompt = buildTodoPrompt(todos)

        // 只回传进行中的那一项，序号是它在整张清单里的位置
        assertEquals("Current task: 2. 改实现", prompt)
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
        fun status(value: String?): TodoStatus = buildJsonObject {
            if (value != null) put("status", value)
        }.parseStatus()

        assertEquals(TodoStatus.IN_PROGRESS, status("in_progress"))
        assertEquals(TodoStatus.IN_PROGRESS, status("In-Progress"))
        assertEquals(TodoStatus.IN_PROGRESS, status("  doing  "))
        assertEquals(TodoStatus.IN_PROGRESS, status("running"))
        assertEquals(TodoStatus.COMPLETED, status("done"))
        assertEquals(TodoStatus.COMPLETED, status("FINISHED"))
        assertEquals(TodoStatus.COMPLETED, status("completed"))
        // 认不出来的写法一律当未开始, 不要猜成进行中
        assertEquals(TodoStatus.CANCELLED, status("cancelled"))
        assertEquals(TodoStatus.CANCELLED, status("Canceled"))
        assertEquals(TodoStatus.CANCELLED, status("dropped"))
        assertEquals(TodoStatus.PENDING, status("whatever"))
        assertEquals(TodoStatus.PENDING, status(null))
    }
}
