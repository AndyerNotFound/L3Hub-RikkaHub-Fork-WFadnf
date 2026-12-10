package me.rerere.rikkahub.data.ai.tools.local

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.core.ToolResultType
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.MAX_TODO_ITEMS
import me.rerere.rikkahub.data.model.MAX_TODO_TEXT_CHARS
import me.rerere.rikkahub.data.model.TodoItem
import me.rerere.rikkahub.data.model.TodoOperation
import me.rerere.rikkahub.data.model.TodoUpdateResult
import me.rerere.rikkahub.data.model.TodoStatus
import me.rerere.rikkahub.data.model.applyTodoOperations
import me.rerere.rikkahub.data.model.currentTaskPrompt
import me.rerere.rikkahub.data.model.parseTodoStatus
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.service.ChatService
import org.koin.java.KoinJavaComponent.getKoin
import kotlin.uuid.Uuid

const val TODO_WRITE_TOOL_NAME = "todo_write"

/** 工具回执固定为这一句：清单正文不回传，模型下一步从清单提醒里读到当前任务 */
const val TODO_WRITE_RESULT = "Succeed"

/** 参数里共用的状态枚举，加新状态只改这一处 */
private val TODO_STATUS_ENUM: JsonArray = buildJsonArray {
    TodoStatus.entries.forEach { add(JsonPrimitive(it.name.lowercase())) }
}

/**
 * 会话级任务清单工具，助手设置「本地工具」里的一个开关。
 *
 * 清单存在 conversation 表里而不是消息历史里，上下文压缩不会把它删掉。
 *
 * 一次调用里可以混用两种写法：
 * - 新增：`{content, status?}`，按给出顺序追加到清单末尾；
 * - 更新已有项：`{index, status}`，`index` 是清单提醒里给出的序号。
 *
 * 回执只有一句 [TODO_WRITE_RESULT]。清单正文不回传：模型每一步都会从清单提醒里读到当前任务，
 * 把整张清单再塞回工具结果只是重复，这段历史还会随清单变化而失去缓存。
 */
fun buildTodoTool(
    conversationRepository: ConversationRepository,
    conversationId: Uuid,
): Tool = Tool(
    name = TODO_WRITE_TOOL_NAME,
    resultType = ToolResultType.WRITE,
    description = """
        Create or update the task list of this conversation. The list is shown to the user as a pinned card, and the user can edit it by hand.
        To add tasks pass `{content}` (one short line each, at most $MAX_TODO_ITEMS tasks in total, extra ones are dropped).
        To update tasks you already created pass only `{index, status}`. The index is the number shown before the current task.
        Keep exactly one task in_progress. When the in_progress task is done mark it completed; the next pending task then starts automatically.
        A task cancelled by the user must not be reopened.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("todos", buildJsonObject {
                    put("type", "array")
                    put("description", "Operations on the task list, applied in order")
                    put("items", buildJsonObject {
                        put("type", "object")
                        put("properties", buildJsonObject {
                            put("content", buildJsonObject {
                                put("type", "string")
                                put("description", "Text of a new task. Send this to add the task, omit it to update an existing one")
                            })
                            put("index", buildJsonObject {
                                put("type", "integer")
                                put("minimum", JsonPrimitive(1))
                                put("description", "Number of an existing task, as shown before the current task. Send it to update that task")
                            })
                            put("status", buildJsonObject {
                                put("type", "string")
                                put("enum", TODO_STATUS_ENUM)
                                put("description", "Status to set. Defaults to pending")
                            })
                        })
                    })
                })
            },
            required = listOf("todos"),
        )
    },
    needsApproval = { false },
    execute = { arguments ->
        val rawOperations = (arguments.jsonObject["todos"] as? JsonArray)
            ?: error("todos is required")

        // 应用规则（顺序、上限、单一进行中、自动接续）在纯函数里，这里只管取值和写回
        val result = currentTodos(conversationRepository, conversationId)
            .applyTodoOperations(rawOperations.mapNotNull { it.parseOperation() })

        updateTodos(conversationRepository, conversationId, result)
        listOf(UIMessagePart.Text(TODO_WRITE_RESULT))
    },
)

/** 取出一条操作；既没有可用正文也没有序号的项当没这一条 */
private fun JsonElement.parseOperation(): TodoOperation? {
    val operation = this as? JsonObject ?: return null
    val content = operation["content"]?.jsonPrimitive?.contentOrNull
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
    val index = operation["index"]?.jsonPrimitive?.intOrNull
    if (content == null && index == null) return null
    return TodoOperation(
        content = content?.take(MAX_TODO_TEXT_CHARS),
        index = index,
        status = operation.parseStatus(),
    )
}

/** 清单当前值：先取会话内存里的（用户可能刚手改过），会话没加载才读库 */
private suspend fun currentTodos(
    conversationRepository: ConversationRepository,
    conversationId: Uuid,
): List<TodoItem> = chatService()?.currentTodos(conversationId)
    ?: conversationRepository.getConversationById(conversationId)?.todos
    ?: emptyList()

/**
 * 清单写入口。会话在内存里也有一份状态，只写库的话聊天页要等重新加载才更新；
 * 只改内存的话归属节点要等下一次整条保存才落库。两者都交给 ChatService 处理。
 *
 * 只改状态时沿用原归属（[ChatService.updateTodos] 的 keepOwner）：这一批没有写下新内容，
 * 不该把清单的归属搬到当前这条消息上。有新增时才算模型写下了一份清单。
 */
private suspend fun updateTodos(
    conversationRepository: ConversationRepository,
    conversationId: Uuid,
    result: TodoUpdateResult,
) {
    val chatService = chatService()
    if (chatService != null) {
        chatService.updateTodos(conversationId, result.todos, keepOwner = !result.addedTasks)
    } else {
        val owner = if (result.addedTasks) {
            null
        } else {
            conversationRepository.getConversationSummary(conversationId)?.todosOwnerNodeId
        }
        conversationRepository.updateTodos(conversationId, result.todos, owner)
    }
}

private fun chatService(): ChatService? =
    runCatching { getKoin().get<ChatService>() }.getOrNull()

/** 模型的输出不一定守规矩，常见的同义写法都收下；拼写规则见 [parseTodoStatus] */
internal fun JsonObject.parseStatus(): TodoStatus =
    parseTodoStatus(this["status"]?.jsonPrimitive?.contentOrNull)

/**
 * 清单提醒的正文，只写当前正在进行的那一项；规则见 [currentTaskPrompt]。
 * 名字沿用旧调用方，正文本身在模型层生成。
 */
fun buildTodoPrompt(todos: List<TodoItem>): String = todos.currentTaskPrompt()
