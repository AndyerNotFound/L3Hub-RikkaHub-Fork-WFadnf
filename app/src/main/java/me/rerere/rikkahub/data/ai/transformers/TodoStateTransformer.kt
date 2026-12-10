package me.rerere.rikkahub.data.ai.transformers

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.hasTodoReminder
import me.rerere.rikkahub.data.ai.tools.local.TODO_WRITE_TOOL_NAME
import me.rerere.rikkahub.data.ai.tools.local.buildTodoPrompt
import me.rerere.rikkahub.data.model.TodoItem

/**
 * 任务清单注入。
 *
 * 清单不能放进系统提示词，也不能进工具定义：那两块在请求最前面，改一个字节整段前缀缓存就作废，
 * 而清单每写一次就变一次。
 *
 * 也不能并进最后一条真实 user 消息：那条消息的文本每一轮都会被改写，前缀里凡是包含它的部分
 * 全部失去缓存。所以清单只作为一条独立的合成 user 消息追加到请求末尾——已有消息一个字节都不动，
 * 跨轮时前缀完整保留。它只在组装请求时存在，不落库。
 *
 * 同一个请求里只出现一份清单：
 * - 本轮刚调过 todo_write 时跳过，那条工具结果和紧随其后的提醒已经带着最新状态，而这里的 todos
 *   可能是这一步开始时的快照，再贴一份会出现两份不一样的清单；
 * - 末尾已经有这一步插入的清单提醒（合成的 todo_reminder 调用）时也跳过，那一份来自会话的实时值。
 */
object TodoStateTransformer : InputMessageTransformer {
    override suspend fun transform(
        ctx: TransformerContext,
        messages: List<UIMessage>,
    ): List<UIMessage> = messages.withTodoState(ctx.todos)
}

/** 纯函数版本，方便单测；注入规则见 [TodoStateTransformer] 的类注释 */
internal fun List<UIMessage>.withTodoState(todos: List<TodoItem>): List<UIMessage> {
    if (todos.isEmpty()) return this
    val lastUserIndex = indexOfLast { it.role == MessageRole.USER }
    if (lastUserIndex < 0) return this

    // 本轮（最后一条真实 user 消息之后）已经调过 todo_write：旧清单快照和工具结果对不上，不要再贴；
    // 上一轮调用的那份留在历史里，不影响这一轮
    val alreadyInContext = drop(lastUserIndex + 1).any { message ->
        message.parts.any { part ->
            part is UIMessagePart.Tool && part.toolName == TODO_WRITE_TOOL_NAME
        }
    }
    if (alreadyInContext) return this

    val prompt = buildTodoPrompt(todos)
    if (prompt.isBlank()) return this

    // 这一步在工具间隙已经插过清单提醒，那一份是实时值
    if (lastOrNull()?.hasTodoReminder() == true) return this

    // 模型最后看到的是清单，下一步直接照着它干活
    return this + UIMessage.user(prompt).copy(isSynthetic = true)
}
