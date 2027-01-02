package me.rerere.rikkahub.ui.pages.chat

import me.rerere.ai.ui.ServerToolStatus
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.ToolCallLocation
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.ConversationConfig
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.service.InboxState
import me.rerere.rikkahub.service.QueuedMessage
import me.rerere.rikkahub.service.TaskDetails
import me.rerere.rikkahub.service.TaskNode
import me.rerere.rikkahub.service.assembleTaskTree
import me.rerere.rikkahub.service.taskNode
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.uuid.Uuid

class TaskTreeRowsTest {
    private fun node(children: List<TaskNode> = emptyList(), vararg names: String) = Conversation(
        assistantId = Uuid.random(), messageNodes = emptyList(),
    ).taskNode().copy(
        children = children,
        tools = names.map { UIMessagePart.Tool(toolCallId = "", toolName = it, input = "{}") },
    )

    @Test
    fun buildsFromLinksEvenWhenTheParentHasNoDispatchToolInItsCurrentMessages() {
        val root = node()
        val child = node().copy(parentId = root.id)
        val grandchild = node().copy(parentId = child.id)
        val cyclic = root.copy(parentId = grandchild.id)
        val tree = requireNotNull(assembleTaskTree(root.id, listOf(cyclic, node(), grandchild, child, child)))
        assertEquals(listOf(root.id, child.id, grandchild.id), tree.rows(emptySet()).map { it.agent.id })
        assertEquals(listOf(root.id, child.id), tree.rows(setOf(child.id)).map { it.agent.id })
    }

    @Test
    fun liveStateWinsOverStaleRunningAndOnlySelectedToolsAreShown() {
        val call = UIMessagePart.Tool(toolCallId = "same", toolName = "search", input = "{}")
        val pending = call.copy(approvalState = ToolApprovalState.Pending())
        val messages = listOf(call, pending).map { UIMessage.assistant("").copy(parts = listOf(it)) }
        val row = MessageNode(messages = messages, selectIndex = 0)
        val chat = Conversation(assistantId = Uuid.random(), messageNodes = listOf(row), subAgentState = "running")
        assertEquals("interrupted", chat.taskNode().status)
        assertEquals("running", chat.taskNode(running = true).status)
        val queue = InboxState(items = listOf(QueuedMessage(parts = emptyList())))
        assertEquals("queued", chat.taskNode(inbox = queue).status)
        assertEquals("stopped", chat.taskNode(inbox = queue.copy(paused = true)).status)
        val awaiting = chat.copy(messageNodes = listOf(row.copy(selectIndex = 1))).taskNode()
        assertEquals("awaiting_approval", awaiting.status)
        assertEquals(listOf(pending), awaiting.tools)
        assertEquals("failed", taskToolStatus(call.copy(executionError = true), "running"))
        assertEquals("completed", taskToolStatus(call.copy(executionCompleted = true), "running"))
        assertEquals("interrupted", taskToolStatus(call, "completed"))
    }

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
    fun runningDispatchNestsEachGenerationUnderItsOwnToolBeforeAnyReceipt() {
        val send = UIMessagePart.Tool("same", "send_subagent", """{"message":"work","bypass":false}""")
        val write = UIMessagePart.Tool("w", "write", "{}")
        val rootMessage = UIMessage.assistant("").copy(parts = listOf(write, UIMessagePart.Text("plan"), send))
        val root = Conversation(
            assistantId = Uuid.random(), messageNodes = listOf(MessageNode.of(rootMessage)),
        )
        val childMessage = UIMessage.assistant("").copy(parts = listOf(send))
        val child = root.copy(
            id = Uuid.random(), parentConversationId = root.id,
            config = ConversationConfig(subAgentOrigin = ToolCallLocation(rootMessage.id, 2)),
            messageNodes = listOf(MessageNode.of(childMessage)),
        )
        val search = UIMessagePart.ServerTool("s", "search", status = ServerToolStatus.COMPLETED)
        val grandchild = child.copy(
            id = Uuid.random(), parentConversationId = child.id,
            config = ConversationConfig(subAgentOrigin = ToolCallLocation(childMessage.id, 0)),
            messageNodes = listOf(MessageNode.of(UIMessage.assistant("").copy(parts = listOf(search)))),
        )
        val nodes = listOf(grandchild.taskNode(), root.taskNode(true), child.taskNode(true))
        val tree = requireNotNull(assembleTaskTree(root.id, nodes))
        val rows = tree.rows(emptySet())
        assertEquals(listOf(null, "send_subagent", null, "send_subagent", null, "search", "write"),
            rows.map { it.tool?.toolName })
        assertEquals(listOf(root.id, root.id, child.id, child.id, grandchild.id, grandchild.id, root.id),
            rows.map { it.agent.id })
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 1), rows.map { it.continues.size })
        assertEquals(listOf(true, false, false, false, false), rows[5].continues)
        assertEquals(listOf(root.id, child.id, grandchild.id), rows[5].ancestors)
        assertEquals("completed", taskToolStatus(requireNotNull(rows[5].tool), "running"))
        assertEquals(listOf(rows[0], rows[1], rows[2], rows[6]), tree.rows(setOf(child.id)))
        assertEquals(2, tree.rows(setOf(child.id)).visibleDepth())
    }

    @Test
    fun coldParentDoesNotTemporarilyPlaceGrandchildrenBesideTheDispatchTool() {
        val send = UIMessagePart.Tool("send", "send_subagent", "{}")
        val message = UIMessage.assistant("").copy(parts = listOf(send))
        val grandchild = node().copy(origin = ToolCallLocation(message.id, 0))
        val parent = Conversation(assistantId = Uuid.random(), messageNodes = listOf(MessageNode.of(message)))
            .taskNode().copy(children = listOf(grandchild))
        val summary = parent.copy(tools = emptyList(), dispatchSlots = emptyMap(), details = TaskDetails.Loading)
        val sibling = node(emptyList(), "read")
        val root = node(listOf(summary, sibling))
        fun rowsWith(branch: TaskNode) = root.copy(children = listOf(branch, sibling)).rows(emptySet())
        assertEquals(listOf(root.id, parent.id, sibling.id, sibling.id), rowsWith(summary).map { it.agent.id })
        val ready = rowsWith(parent)
        assertEquals(send, ready[2].tool)
        assertEquals(grandchild.id, ready[3].agent.id)
        assertEquals(3, ready[3].continues.size)
        val failed = rowsWith(summary.copy(details = TaskDetails.Unavailable))
        assertEquals(grandchild.id, failed[2].agent.id)
        assertEquals(2, failed[2].continues.size)
    }

    @Test
    fun oldReceiptsMatchOnceWithoutMovingChildrenToFollowUpsOrSyncAnswers() {
        val first = node(emptyList(), "read")
        val second = node()
        val orphan = node()
        val create = UIMessagePart.Tool("", "send_subagent", """{"message":"work"}""",
            output = listOf(UIMessagePart.Text(first.id.toString())))
        val followUp = create.copy(input = """{"conversation_id":"${first.id}","message":"more"}""")
        val sync = create.copy(input = """{"message":"work","bypass":false}""",
            output = listOf(UIMessagePart.Text(orphan.id.toString())))
        val legacy = create.copy(toolName = "dispatch_sub_agent",
            output = listOf(UIMessagePart.Text("Sub-agent \"B\" is running. Conversation ID: ${second.id}.")))
        val root = node(listOf(first, orphan, second)).copy(tools = listOf(followUp, sync, create, legacy))
        val rows = root.rows(emptySet())
        assertEquals(listOf(root, orphan, root, second, root, first, first, root, root), rows.map { it.agent })
        assertEquals(listOf(null, null, legacy, null, create, null, first.tools.single(), sync, followUp),
            rows.map { it.tool })
        assertEquals(listOf(true, false, false), rows[6].continues)
        assertEquals(rows.size, rows.map { it.key }.toSet().size)
    }

    @Test
    fun switchingAwayFromTheSpawningMessageKeepsTheSubtreeButNeverRebindsByCallId() {
        val send = UIMessagePart.Tool("same", "send_subagent", "{}")
        val source = UIMessage.assistant("").copy(parts = listOf(send))
        val other = source.copy(id = Uuid.random())
        val child = node(emptyList(), "read").copy(origin = ToolCallLocation(source.id, 0))
        val root = Conversation(assistantId = Uuid.random(),
            messageNodes = listOf(MessageNode(messages = listOf(source, other), selectIndex = 1)))
            .taskNode().copy(children = listOf(child))
        val rows = root.rows(emptySet())
        assertEquals(listOf(root, child, child, root), rows.map { it.agent })
        assertEquals(listOf(0, 1, 2, 1), rows.map { it.continues.size })
    }

    @Test
    fun collapsingOneBranchPreservesSiblingAndStopsLastLine() {
        val first = node(listOf(node()), "read")
        val last = node()
        val root = node(listOf(first, last))
        val rows = root.rows(setOf(first.id))
        assertEquals(listOf(root, first, last), rows.map { it.agent })
        assertEquals(listOf(false), rows.last().continues)
        assertEquals(root, root.rows(setOf(root.id)).single().agent)
    }

    @Test
    fun horizontalExtentTracksVisibleToolDepth() {
        val child = node(emptyList(), "read")
        val root = node(listOf(child))
        assertEquals(2, root.rows(emptySet()).visibleDepth())
        assertEquals(1, root.rows(setOf(child.id)).visibleDepth())
        assertEquals(0, root.rows(setOf(root.id)).visibleDepth())
    }

    @Test
    fun branchMotionIncludesOwnedToolsButNotHeaderOrSibling() {
        val child = node(emptyList(), "read")
        val root = node(listOf(child, node()), "write")
        val rows = root.rows(emptySet())
        val parent = listOf(root.id)
        assertEquals(
            listOf(emptyList(), parent, parent + child.id, parent, parent),
            rows.map { it.ancestors },
        )
        val closing = setOf(child.id)
        assertEquals(rows.filterNot { child.id in it.ancestors }, root.rows(closing))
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
