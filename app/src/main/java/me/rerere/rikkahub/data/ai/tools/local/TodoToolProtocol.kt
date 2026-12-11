package me.rerere.rikkahub.data.ai.tools.local

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.rikkahub.data.model.MAX_TODO_ITEMS
import me.rerere.rikkahub.data.model.MAX_TODO_TEXT_CHARS
import me.rerere.rikkahub.data.model.TodoOperation
import me.rerere.rikkahub.data.model.TodoOperationAction
import me.rerere.rikkahub.data.model.TodoStatus
import me.rerere.rikkahub.data.model.parseTodoStatusOrNull

/** 默认定义和覆写后的协议约束共用，不能让历史覆写把整表替换协议带回来。 */
internal val TODO_WRITE_PROTOCOL = """
    Authoritative todo_write protocol (takes precedence over custom or historical instructions):
    Create or update the task list of this conversation, shown to the user as a pinned card they can edit.
    Add a task with {action: "add", content, status?}, without id or index. Only explicit add operations create tasks.
    Update an existing task with {id, status?, content?}; use the stable id shown as [id=...] in the current-task reminder.
    A stable id is required for every update. Index-only legacy updates are rejected because users can remove tasks.
    Index (1-based) is display-only; if supplied alongside id it is checked for agreement, never used as a fallback.
    Omit action or use action: "update" for updates. Content on an update changes that task, never appends it.
    Omitted update fields stay unchanged; new tasks default to pending. Never resend a full list to replace it.
    Legacy rows with known ids are updates. Unknown ids, unlocated content-only rows, invalid operations
    and capacity overflow reject the entire batch without writing.
    Tasks are applied in order, at most $MAX_TODO_ITEMS in total; text is trimmed and limited to $MAX_TODO_TEXT_CHARS characters.
    Keep exactly one task in_progress. Mark the current task completed when done; the next pending task starts automatically.
    A task cancelled by the user must not be reopened. Only successful calls return Succeed; failures return an error.
""".trimIndent().replace("\n", " ")

/** 参数 schema 只描述协议形状，目标身份和整批有效性仍必须在执行端校验。 */
internal fun todoWriteParameters(): InputSchema.Obj = InputSchema.Obj(
    properties = buildJsonObject {
        put("todos", buildJsonObject {
            put("type", "array")
            put("description", "Explicit additions or located updates, applied in order; never a replacement snapshot")
            put("items", buildJsonObject {
                put("type", "object")
                put("additionalProperties", false)
                put("properties", buildJsonObject {
                    put("action", buildJsonObject {
                        put("type", "string")
                        put("enum", buildJsonArray {
                            add(JsonPrimitive("add"))
                            add(JsonPrimitive("update"))
                        })
                        put("description", "Required as add for a new task; omit or use update for an existing task")
                    })
                    put("id", buildJsonObject {
                        put("type", "string")
                        put("description", "Required stable id for every update. Unknown ids fail, never create tasks")
                    })
                    put("index", buildJsonObject {
                        put("type", "integer")
                        put("minimum", 1)
                        put("description", "Optional 1-based position check alongside required id; index alone is rejected")
                    })
                    put("content", buildJsonObject {
                        put("type", "string")
                        put("description", "Required text for action=add; optional replacement text for a located update")
                    })
                    put("status", buildJsonObject {
                        put("type", "string")
                        put("enum", buildJsonArray {
                            TodoStatus.entries.forEach { add(JsonPrimitive(it.name.lowercase())) }
                        })
                        put("description", "Defaults to pending on add; omitted on update keeps the existing status")
                    })
                })
            })
        })
    },
    required = listOf("todos"),
)

private val TODO_OPERATION_FIELDS = setOf("action", "id", "index", "content", "status")

/** 严格解析整批，不丢弃坏行，也不把数值、布尔或 null 偷换成正文或 ID。 */
internal fun parseTodoOperations(arguments: JsonElement): List<TodoOperation> {
    val root = arguments as? JsonObject ?: throw IllegalArgumentException("arguments must be an object")
    require(root.keys.all { it == "todos" }) { "only todos is accepted" }
    val rows = root["todos"] as? JsonArray ?: throw IllegalArgumentException("todos must be an array")
    return rows.mapIndexed { index, element ->
        try {
            val row = element as? JsonObject ?: throw IllegalArgumentException("operation must be an object")
            require(row.keys.all { it in TODO_OPERATION_FIELDS }) {
                "unsupported operation field; use action, id, index, content and status"
            }
            val action = when (row.optionalText("action")) {
                null, "update" -> TodoOperationAction.UPDATE
                "add" -> TodoOperationAction.ADD
                else -> throw IllegalArgumentException("action must be add or update")
            }
            val content = row.optionalText("content")?.take(MAX_TODO_TEXT_CHARS)
            val id = row.optionalText("id")
            val taskIndex = if ("index" in row) {
                val primitive = row["index"] as? JsonPrimitive
                require(primitive != null && !primitive.isString) { "index must be a positive integer" }
                requireNotNull(primitive.intOrNull?.takeIf { it > 0 }) { "index must be a positive integer" }
            } else {
                null
            }
            val status = row.optionalText("status")?.let {
                requireNotNull(parseTodoStatusOrNull(it)) { "status must be pending, in_progress, completed or cancelled" }
            }
            if (action == TodoOperationAction.ADD) {
                require(id == null && taskIndex == null) { "add must not include id or index" }
                require(content != null) { "add requires content" }
            } else {
                require(id != null) {
                    "update requires a stable id; index-only or unlocated legacy snapshots are rejected, use action=add for new tasks"
                }
                require(content != null || status != null) { "update requires content or status" }
            }
            TodoOperation(content = content, index = taskIndex, status = status, id = id, action = action)
        } catch (error: IllegalArgumentException) {
            throw IllegalArgumentException("todos[${index + 1}]: ${error.message}", error)
        }
    }
}

private fun JsonObject.optionalText(name: String): String? {
    if (name !in this) return null
    val primitive = this[name] as? JsonPrimitive
    require(primitive != null && primitive.isString) { "$name must be a string" }
    return primitive.content.trim().also { require(it.isNotEmpty()) { "$name must not be blank" } }
}
