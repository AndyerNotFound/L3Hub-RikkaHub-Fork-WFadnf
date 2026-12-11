package me.rerere.rikkahub.data.ai.tools.local

import kotlinx.serialization.json.JsonElement
import me.rerere.ai.core.Tool
import me.rerere.ai.core.ToolResultType
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.toolFailureOutput
import me.rerere.rikkahub.data.model.TodoItem
import me.rerere.rikkahub.data.model.applyTodoOperations
import me.rerere.rikkahub.data.model.currentTaskPrompt
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.service.ChatService
import org.koin.java.KoinJavaComponent.getKoin
import kotlin.uuid.Uuid

const val TODO_WRITE_TOOL_NAME = "todo_write"

/** 仅成功时使用这一句；拒绝写入必须回传带错误标记的原因。 */
const val TODO_WRITE_RESULT = "Succeed"

/**
 * 会话级任务清单工具，助手设置「本地工具」里的一个开关。
 *
 * 清单存在 conversation 表里而不是消息历史里，上下文压缩不会把它删掉。
 * 协议定义与解析在 TodoToolProtocol，状态变换在模型层；这里只连接读写入口。
 */
fun buildTodoTool(
    conversationRepository: ConversationRepository,
    conversationId: Uuid,
): Tool = Tool(
    name = TODO_WRITE_TOOL_NAME,
    resultType = ToolResultType.WRITE,
    description = TODO_WRITE_PROTOCOL,
    parameters = ::todoWriteParameters,
    needsApproval = { false },
    execute = { arguments ->
        executeTodoWrite(
            arguments = arguments,
            readTodos = { currentTodos(conversationRepository, conversationId) },
            writeTodos = { todos, keepOwner -> updateTodos(conversationRepository, conversationId, todos, keepOwner) },
        )
    },
)

/** 与实际工具共用的可测试执行入口。解析或变换失败时，写回回调一次也不会调用。 */
internal suspend fun executeTodoWrite(
    arguments: JsonElement,
    readTodos: suspend () -> List<TodoItem>,
    writeTodos: suspend (todos: List<TodoItem>, keepOwner: Boolean) -> Unit,
): List<UIMessagePart> {
    val operations = try {
        parseTodoOperations(arguments)
    } catch (error: IllegalArgumentException) {
        return toolFailureOutput("todo_write rejected; no changes applied: ${error.message}")
    }
    val before = readTodos()
    val result = try {
        before.applyTodoOperations(operations)
    } catch (error: IllegalArgumentException) {
        return toolFailureOutput("todo_write rejected; no changes applied: ${error.message}")
    }
    // 重复提交同一更新是成功的无操作；不重复 flush，也不迁移归属。
    if (result.todos != before) writeTodos(result.todos, !result.addedTasks)
    return listOf(UIMessagePart.Text(TODO_WRITE_RESULT))
}

/** 清单当前值：先取会话内存里的（用户可能刚手改过），会话没加载才读库。 */
private suspend fun currentTodos(
    conversationRepository: ConversationRepository,
    conversationId: Uuid,
): List<TodoItem> = chatService()?.currentTodos(conversationId)
    ?: conversationRepository.getConversationById(conversationId)?.todos
    ?: error("Conversation not found")

/**
 * 清单写入口。会话在内存里也有一份状态，只写库的话聊天页要等重新加载才更新；
 * 只改内存的话归属节点要等下一次整条保存才落库。两者都交给 ChatService 处理。
 *
 * 更新已有项（包括附带正文）沿用原归属；只有明确新增时才按原规则绑定来源节点。
 */
private suspend fun updateTodos(
    conversationRepository: ConversationRepository,
    conversationId: Uuid,
    todos: List<TodoItem>,
    keepOwner: Boolean,
) {
    val chatService = chatService()
    if (chatService != null) {
        chatService.updateTodos(conversationId, todos, keepOwner = keepOwner)
    } else {
        val owner = if (keepOwner) {
            conversationRepository.getConversationSummary(conversationId)?.todosOwnerNodeId
        } else {
            null
        }
        conversationRepository.updateTodos(conversationId, todos, owner)
    }
}

private fun chatService(): ChatService? =
    runCatching { getKoin().get<ChatService>() }.getOrNull()

/** 清单提醒只写当前任务；正文本身在模型层生成，已有 ID 也一并提供给模型。 */
fun buildTodoPrompt(todos: List<TodoItem>): String = todos.currentTaskPrompt()
