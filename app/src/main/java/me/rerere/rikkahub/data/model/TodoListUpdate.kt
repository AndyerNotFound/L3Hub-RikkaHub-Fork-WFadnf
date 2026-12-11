package me.rerere.rikkahub.data.model

enum class TodoOperationAction { ADD, UPDATE }

/**
 * todo_write 的一项操作，已经从 JSON 里取好值。
 *
 * 新增必须明确指定 [TodoOperationAction.ADD]，不能把旧协议的整表提交猜成一批新增。
 * 更新优先用 [id]，兼容 [index]；附带 [content] 仍是更新，省略的字段保持原值。
 * [index] 暂时仅作旧调用的兼容入口，不提供跨请求的版本校验。
 */
data class TodoOperation(
    val content: String? = null,
    val index: Int? = null,
    val status: TodoStatus? = null,
    val id: String? = null,
    val action: TodoOperationAction = TodoOperationAction.UPDATE,
)

/** [applyTodoOperations] 的结果：新清单，以及这一批有没有新增任务 */
data class TodoUpdateResult(
    val todos: List<TodoItem>,
    val addedTasks: Boolean,
)

/**
 * 把一批 todo_write 的操作应用到清单上。纯函数，不读库、不碰会话。
 *
 * 操作按给出顺序在局部副本上生效；任一操作非法就抛出异常，不交付半份结果。
 * 新增超上限、目标不存在或定位歧义均明确拒绝，绝不降级成追加。
 *
 * 之后统一两条清单约定：
 * - 同一时刻只有一项进行中，沿用现有的清单归一化规则；
 * - 提醒里报的那一项（见 [currentTaskPrompt]）被改状态后，如果清单里没有进行中的项了，
 *   下一条未开始的自动接上。只是新增、改正文或重复提交原状态时不推进。
 */
fun List<TodoItem>.applyTodoOperations(operations: List<TodoOperation>): TodoUpdateResult {
    if (operations.isEmpty()) return TodoUpdateResult(todos = this, addedTasks = false)
    val currentBefore = currentTaskIndex()
    val items = toMutableList()
    var added = false
    var currentChanged = false

    operations.forEach { operation ->
        val content = operation.content?.trim()?.take(MAX_TODO_TEXT_CHARS)
        require(content == null || content.isNotEmpty()) { "content must not be blank" }
        when (operation.action) {
            TodoOperationAction.ADD -> {
                require(operation.id == null && operation.index == null) { "add must not include id or index" }
                require(content != null) { "add requires content" }
                require(items.size < MAX_TODO_ITEMS) { "task list is full (maximum $MAX_TODO_ITEMS)" }
                // 一批全部成功后统一补 ID，避免新 ID 与旧项碰撞。
                items += TodoItem(
                    content = content,
                    status = operation.status ?: TodoStatus.PENDING,
                )
                added = true
            }

            TodoOperationAction.UPDATE -> {
                require(content != null || operation.status != null) { "update requires content or status" }
                val index = items.resolveTodoIndex(operation)
                val item = items[index]
                if (index == currentBefore && operation.status != null && operation.status != item.status) {
                    currentChanged = true
                }
                items[index] = item.copy(
                    content = content ?: item.content,
                    status = operation.status ?: item.status,
                )
            }
        }
    }

    val normalized = items.withSingleTaskInProgress()
    val advanced = if (currentChanged) normalized.withNextTaskStarted() else normalized
    return TodoUpdateResult(todos = advanced.ensureTodoIds(), addedTasks = added)
}

/** ID 不存在或不唯一都拒绝；同时给序号时必须指向同一项，不做兜底匹配。 */
private fun List<TodoItem>.resolveTodoIndex(operation: TodoOperation): Int {
    val byId = operation.id?.let { id ->
        require(id.isNotBlank()) { "id must not be blank" }
        val matches = indices.filter { this[it].id == id }
        require(matches.size == 1) { "id must identify exactly one existing task; unknown or ambiguous id" }
        matches.single()
    }
    val byIndex = operation.index?.let { index ->
        require(index in 1..size) { "index does not identify an existing task" }
        index - 1
    }
    require(byId != null || byIndex != null) { "update requires id or index; additions require action=add" }
    require(byId == null || byIndex == null || byId == byIndex) { "id and index identify different tasks" }
    return byId ?: requireNotNull(byIndex)
}

/**
 * 清单提醒里报的那一项在清单里的位置，没有可报的项时为 -1。
 *
 * 优先是在进行的那一项；没有时是第一条未开始的（见 [currentTaskPrompt]）。
 */
private fun List<TodoItem>.currentTaskIndex(): Int =
    indexOfFirst { it.status == TodoStatus.IN_PROGRESS }
        .takeIf { it >= 0 }
        ?: indexOfFirst { it.status == TodoStatus.PENDING }

/** 同一时刻只留一项进行中：多项时保留最后一项，前面的退回未开始 */
private fun List<TodoItem>.withSingleTaskInProgress(): List<TodoItem> {
    var kept = false
    return asReversed().map { item ->
        when {
            item.status != TodoStatus.IN_PROGRESS -> item
            kept -> item.copy(status = TodoStatus.PENDING)
            else -> {
                kept = true
                item
            }
        }
    }.asReversed()
}

/** 没有任务在进行时，把第一条未开始的提为进行中；没有未开始的就原样返回 */
private fun List<TodoItem>.withNextTaskStarted(): List<TodoItem> {
    if (any { it.status == TodoStatus.IN_PROGRESS }) return this
    val next = indexOfFirst { it.status == TodoStatus.PENDING }
    if (next < 0) return this
    return mapIndexed { index, item ->
        if (index == next) item.copy(status = TodoStatus.IN_PROGRESS) else item
    }
}

/**
 * 模型写的状态不一定是枚举里的拼写。认不出来的写法一律当未开始，不猜成进行中：
 * 猜成进行中会顶掉真正在做的那一项。
 */
fun parseTodoStatus(value: String?): TodoStatus =
    parseTodoStatusOrNull(value) ?: TodoStatus.PENDING

/** 工具写入使用严格版本：省略状态由调用方处理，拼写错误不能静默重置为 pending。 */
internal fun parseTodoStatusOrNull(value: String?): TodoStatus? {
    val normalized = value
        ?.trim()
        ?.lowercase()
        ?.replace('-', '_')
        ?.replace(' ', '_')
        ?: return null
    return when (normalized) {
        "pending" -> TodoStatus.PENDING
        "in_progress", "inprogress", "running", "doing", "active", "current" -> TodoStatus.IN_PROGRESS
        "completed", "complete", "done", "finished", "resolved" -> TodoStatus.COMPLETED
        "cancelled", "canceled", "cancel", "dropped", "skipped", "abandoned" -> TodoStatus.CANCELLED
        else -> null
    }
}

/**
 * 清单提醒的正文：只有当前正在进行的那一项。
 *
 * 已有稳定 ID 时一并给模型；序号仍保留给展示和旧数据兼容，不在读取提醒时临时分配 ID。
 *
 * 有待办却没有一项在进行中时（用户手动删掉了正在做的那一项，或把它退回未开始），
 * 把第一条未开始的当作当前任务告诉模型：否则它既不知道还有活要干，也拿不到可以下手的序号。
 * 这只是提醒里的说法，清单本身不动，等模型真的按这个序号更新时才落下状态。
 *
 * 没有进行中也没有未开始的项时返回空串，调用方据此不注入。
 */
fun List<TodoItem>.currentTaskPrompt(): String {
    val index = currentTaskIndex()
    if (index < 0) return ""
    val item = this[index]
    val identity = item.id?.takeIf { it.isNotBlank() }?.let { " [id=$it]" }.orEmpty()
    return "Current task: ${index + 1}. ${item.content}$identity"
}
