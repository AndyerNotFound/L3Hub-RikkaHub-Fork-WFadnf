package me.rerere.rikkahub.ui.pages.chat

import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.Conversation
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.uuid.Uuid

class TaskTreeRowsTest {
    private fun node(children: List<TaskNode> = emptyList(), vararg names: String) = TaskNode(
        conversation = Conversation(assistantId = Uuid.random(), messageNodes = emptyList()),
        children = children,
        tools = names.map { UIMessagePart.Tool(toolCallId = "", toolName = it, input = "{}") },
    )

    @Test
    fun nestedToolsKeepTheirOwnerAndAncestorLines() {
        val child = node(emptyList(), "search")
        val root = node(listOf(child), "read", "write")
        val rows = root.rows(emptySet())
        assertEquals(listOf(root, child, child, root, root), rows.map { it.agent })
        assertEquals(listOf(null, null, "search", "write", "read"), rows.map { it.tool?.toolName })
        assertEquals(
            listOf(emptyList(), listOf(true), listOf(true, false), listOf(true), listOf(false)),
            rows.map { it.continues },
        )
        assertEquals(rows.size, rows.map { it.key }.toSet().size)
    }

    @Test
    fun collapsingOneBranchPreservesSiblingAndStopsLastLine() {
        val first = node(listOf(node()), "read")
        val last = node()
        val root = node(listOf(first, last))
        val rows = root.rows(setOf(first.conversation.id))
        assertEquals(listOf(root, first, last), rows.map { it.agent })
        assertEquals(listOf(false), rows.last().continues)
        assertEquals(root, root.rows(setOf(root.conversation.id)).single().agent)
    }

    @Test
    fun horizontalExtentTracksVisibleToolDepth() {
        val child = node(emptyList(), "read")
        val root = node(listOf(child))
        assertEquals(2, root.rows(emptySet()).visibleDepth())
        assertEquals(1, root.rows(setOf(child.conversation.id)).visibleDepth())
        assertEquals(0, root.rows(setOf(root.conversation.id)).visibleDepth())
    }

    @Test
    fun branchMotionIncludesOwnedToolsButNotHeaderOrSibling() {
        val child = node(emptyList(), "read")
        val root = node(listOf(child, node()), "write")
        val rows = root.rows(emptySet())
        val parent = listOf(root.conversation.id)
        assertEquals(
            listOf(emptyList(), parent, parent + child.conversation.id, parent, parent),
            rows.map { it.ancestors },
        )
        val closing = setOf(child.conversation.id)
        assertEquals(rows.filterNot { child.conversation.id in it.ancestors }, root.rows(closing))
    }

    @Test
    fun pinchAccumulatesWithinBoundsAndRejectsInvalidFactors() {
        assertEquals(1.5f, taskTreeZoom(1.25f, 1.2f), 0.0001f)
        assertEquals(0.65f, taskTreeZoom(1f, 0.1f), 0f)
        assertEquals(2f, taskTreeZoom(1.5f, 2f), 0f)
        for (factor in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertEquals(1.5f, taskTreeZoom(1.5f, factor), 0f)
        }
    }
}
