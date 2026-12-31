package me.rerere.rikkahub.ui.pages.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.subagent.SEND_SUBAGENT_TOOL_NAME
import me.rerere.rikkahub.data.ai.subagent.firstString
import me.rerere.rikkahub.data.ai.subagent.waitsForSubAgentResult
import me.rerere.rikkahub.service.TaskDetails
import me.rerere.rikkahub.service.TaskNode
import kotlin.uuid.Uuid

internal data class TaskTreeRow(
    val key: String,
    val agent: TaskNode,
    val tool: UIMessagePart.Tool?,
    // 每层是否还有后续兄弟，决定竖线是否穿过本行。
    val continues: List<Boolean>,
    val ancestors: List<Uuid>,
)

/** 只在已有的直属子会话里配对，工具输出不能引入别的会话。每个分支只归属一个位置。 */
private fun TaskNode.childrenByDispatch(): Map<Int?, List<TaskNode>> {
    if (children.isEmpty()) return emptyMap()
    val receipts = mutableMapOf<Uuid, Int>()
    if (children.any { it.origin == null }) {
        tools.forEachIndexed { index, tool ->
            tool.spawnReceipt()?.let { receipts.putIfAbsent(it, index) }
        }
    }
    return children.groupBy { child ->
        val origin = child.origin
        if (origin != null) dispatchSlots[origin] else receipts[child.id]
    }
}

// 旧版异步创建返回裸 UUID；追问也会返回同一 UUID，同步回答则可能恰好是 UUID。
private fun UIMessagePart.Tool.spawnReceipt(): Uuid? {
    if (executionError || (toolName != SEND_SUBAGENT_TOOL_NAME && toolName != "dispatch_sub_agent")) return null
    val text = (output.singleOrNull() as? UIMessagePart.Text)?.text?.trim() ?: return null
    if (toolName == "dispatch_sub_agent") {
        val header = text.lineSequence().first()
        if (!header.startsWith("Sub-agent \"")) return null
        return Uuid.parseOrNull(header.substringAfterLast("Conversation ID: ", "").removeSuffix("."))
    }
    val id = Uuid.parseOrNull(text) ?: return null
    val args = runCatching { Json.parseToJsonElement(input) }.getOrNull() as? JsonObject ?: return null
    if (args.firstString("conversation_id", "id") != null || args.waitsForSubAgentResult()) return null
    return id
}

internal fun TaskNode.rows(collapsed: Set<Uuid>): List<TaskTreeRow> = buildList {
    fun visit(node: TaskNode, path: List<Boolean>, ancestors: List<Uuid>) {
        val id = node.id
        add(TaskTreeRow(id.toString(), node, null, path, ancestors))
        // 摘要已有自身的派发来源，但尚无自己的工具位置。不要先把后代画成兄弟行再移动。
        // 读取失败则继续向下，保留仍可打开的子会话。
        if (id in collapsed || node.details == TaskDetails.Loading) return
        val owners = ancestors + id
        val branches = node.childrenByDispatch()
        // 派发消息被删、切到别的版本或旧回执无法定位时，子树仍直接挂在所属代理下。
        val unlinked = branches[null].orEmpty()
        unlinked.forEachIndexed { index, child ->
            visit(child, path + (index < unlinked.lastIndex || node.tools.isNotEmpty()), owners)
        }
        // 最新调用在前。工具详情的开关只控制输入输出，不隐藏它派出的子树。
        for (index in node.tools.indices.reversed()) {
            val tool = node.tools[index]
            val toolPath = path + (index > 0)
            add(TaskTreeRow("$id:$index:${tool.toolCallId}", node, tool, toolPath, owners))
            val dispatched = branches[index].orEmpty()
            dispatched.forEachIndexed { childIndex, child ->
                visit(child, toolPath + (childIndex < dispatched.lastIndex), owners)
            }
        }
    }
    visit(this@rows, emptyList(), emptyList())
}

internal fun List<TaskTreeRow>.visibleDepth(): Int = maxOfOrNull { it.continues.size } ?: 0
