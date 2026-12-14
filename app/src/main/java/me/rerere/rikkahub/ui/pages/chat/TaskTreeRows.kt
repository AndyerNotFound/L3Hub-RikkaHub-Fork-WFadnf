package me.rerere.rikkahub.ui.pages.chat

import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.Conversation
import kotlin.uuid.Uuid

internal data class TaskNode(
    val conversation: Conversation,
    val children: List<TaskNode>,
    val tools: List<UIMessagePart.Tool>,
)

internal data class TaskTreeRow(
    val key: String,
    val agent: TaskNode,
    val tool: UIMessagePart.Tool?,
    // 每层是否还有后续兄弟，决定竖线是否穿过本行。
    val continues: List<Boolean>,
    val ancestors: List<Uuid>,
)

internal fun TaskNode.rows(collapsed: Set<Uuid>): List<TaskTreeRow> = buildList {
    fun visit(node: TaskNode, path: List<Boolean>, ancestors: List<Uuid>) {
        val id = node.conversation.id
        add(TaskTreeRow(id.toString(), node, null, path, ancestors))
        if (id in collapsed) return
        val owners = ancestors + id
        node.children.forEachIndexed { index, child ->
            visit(child, path + (index < node.children.lastIndex || node.tools.isNotEmpty()), owners)
        }
        // 最新调用在前。用正序位置区分空或重复的调用 ID，追加调用时旧行保持稳定。
        for (index in node.tools.indices.reversed()) {
            val tool = node.tools[index]
            add(TaskTreeRow("$id:$index:${tool.toolCallId}", node, tool, path + (index > 0), owners))
        }
    }
    visit(this@rows, emptyList(), emptyList())
}

internal fun List<TaskTreeRow>.visibleDepth(): Int = maxOfOrNull { it.continues.size } ?: 0
