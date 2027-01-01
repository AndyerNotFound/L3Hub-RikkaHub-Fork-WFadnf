package me.rerere.rikkahub.data.ai.transformers

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.injectedStep
import me.rerere.rikkahub.data.ai.isInjectedTool
import me.rerere.rikkahub.data.ai.todoReminderText
import me.rerere.rikkahub.data.ai.tools.local.buildTodoPrompt
import me.rerere.rikkahub.data.model.TodoItem

private const val REQUEST_TODO_STATE = "request_todo_state"

/**
 * 任务清单只进请求尾部，不进系统提示词、工具定义或真实 user 消息，避免改写缓存前缀。
 *
 * todos 由请求组装入口每步读取最新值；todo_write 的固定回执不能代替当前任务。
 * 只有本次请求、当前工具批次尾部的提醒才参与去重，历史提醒不能挡住最新状态。
 * 同批提醒在请求副本中校对正文并去重，保持「通知 → 清单 → 引导」的顺序；
 * 没有同批提醒时追加独立的合成 user 消息。真实消息与历史提醒不变，不写回会话。
 */
object TodoStateTransformer : InputMessageTransformer {
    override suspend fun transform(
        ctx: TransformerContext,
        messages: List<UIMessage>,
    ): List<UIMessage> = messages.withTodoState(ctx.todos)
}

/** 纯函数版本，方便单测；注入规则见 [TodoStateTransformer]。 */
internal fun List<UIMessage>.withTodoState(todos: List<TodoItem>): List<UIMessage> {
    // 只识别本转换器自己的请求期消息，不按正文猜测，不吞掉用户或引导写下的相同文本。
    val previousState = lastOrNull { it.isRequestTodoState() }
    val messages = filterNot { it.isRequestTodoState() }
    val lastUserIndex = messages.indexOfLast { it.role == MessageRole.USER && !it.isSynthetic }
    if (lastUserIndex < 0) return messages

    val prompt = buildTodoPrompt(todos)
    val currentIndex = messages.indexOfLast { it.role == MessageRole.ASSISTANT && !it.isSynthetic }
        .takeIf { it > lastUserIndex } ?: -1
    val current = messages.getOrNull(currentIndex)
    val reminderIndices = current?.currentTodoReminderIndices().orEmpty()
    if (current != null && reminderIndices.isNotEmpty()) {
        var kept = false
        val parts = current.parts.mapIndexedNotNull { index, part ->
            when {
                index !in reminderIndices -> part
                prompt.isBlank() || kept -> null
                else -> {
                    kept = true
                    (part as UIMessagePart.Tool).copy(output = listOf(UIMessagePart.Text(prompt)))
                }
            }
        }
        // 全部完成或取消时移除同批过时提醒，不能留下空的 assistant 消息。
        return messages.mapIndexedNotNull { index, message ->
            when {
                index != currentIndex -> message
                parts.isEmpty() -> null
                parts == current.parts -> current
                else -> current.copy(parts = parts)
            }
        }
    }
    if (prompt.isBlank()) return messages

    // 内部 metadata 仅用于请求期幂等；模型仍只看到正文，不会收到额外的提示文本。
    val state = previousState?.takeIf {
        (it.parts.single() as UIMessagePart.Text).text == prompt
    } ?: UIMessage.user(prompt).copy(
        isSynthetic = true,
        parts = listOf(
            UIMessagePart.Text(prompt, metadata = buildJsonObject { put(REQUEST_TODO_STATE, true) }),
        ),
    )
    return messages + state
}

/** 只认同一步且位于当前批次尾部的应用提醒；后续模型正文或真实工具意味着它已是历史。 */
private fun UIMessage.currentTodoReminderIndices(): Set<Int> {
    val start = parts.indexOfLast { !it.isInjectedTool() && it !is UIMessagePart.Notice } + 1
    return (start until parts.size).filterTo(mutableSetOf()) { index ->
        val tool = parts[index] as? UIMessagePart.Tool ?: return@filterTo false
        tool.todoReminderText() != null && tool.injectedStep() == (stepCount ?: 0)
    }
}

internal fun UIMessage.isRequestTodoState(): Boolean =
    isSynthetic && role == MessageRole.USER &&
        (parts.singleOrNull() as? UIMessagePart.Text)?.metadata?.get(REQUEST_TODO_STATE) == JsonPrimitive(true)
