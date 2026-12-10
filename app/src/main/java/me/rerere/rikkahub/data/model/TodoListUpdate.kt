package me.rerere.rikkahub.data.model

/**
 * todo_write 的一项操作，已经从 JSON 里取好值。
 *
 * 有 [content] 是新增；没有 [content] 只有 [index] 是更新清单里已有的那一条。
 * 两者都没有的项在解析时就丢掉，不会走到这里。
 */
data class TodoOperation(
    val content: String? = null,
    val index: Int? = null,
    val status: TodoStatus = TodoStatus.PENDING,
)

/** [applyTodoOperations] 的结果：新清单，以及这一批有没有新增任务 */
data class TodoUpdateResult(
    val todos: List<TodoItem>,
    val addedTasks: Boolean,
)

/**
 * 把一批 todo_write 的操作应用到清单上。纯函数，不读库、不碰会话。
 *
 * 操作按给出顺序生效：
 * - 新增的追加到末尾，清单满了就不再加；
 * - 更新只认清单里已有的序号（1 起），越界的当没有这一条。
 *
 * 之后统一两条清单约定：
 * - 同一时刻只有一项进行中。模型一次写了几项进行中时，保留它最后标记的那一项；
 * - 提醒里报的那一项（见 [currentTaskPrompt]）被改状态后，如果清单里没有进行中的项了，
 *   下一条未开始的自动接上。模型只看得到当前任务，不替它推进的话它做完一项就没有下一项可做。
 *   只是新增任务、或者改的是别的项时不推进。
 */
fun List<TodoItem>.applyTodoOperations(operations: List<TodoOperation>): TodoUpdateResult {
    val currentBefore = currentTaskIndex()
    val items = toMutableList()
    var added = false
    var currentChanged = false

    operations.forEach { operation ->
        val content = operation.content
        if (content != null) {
            if (items.size < MAX_TODO_ITEMS) {
                items += TodoItem(
                    content = content.take(MAX_TODO_TEXT_CHARS),
                    status = operation.status,
                    id = newTodoId(),
                )
                added = true
            }
            return@forEach
        }

        val index = operation.index ?: return@forEach
        if (index !in 1..items.size) return@forEach
        if (index - 1 == currentBefore) currentChanged = true
        items[index - 1] = items[index - 1].copy(status = operation.status)
    }

    val normalized = items.withSingleTaskInProgress()
    val advanced = if (currentChanged) normalized.withNextTaskStarted() else normalized
    return TodoUpdateResult(todos = advanced, addedTasks = added)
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
fun parseTodoStatus(value: String?): TodoStatus {
    val normalized = value
        ?.trim()
        ?.lowercase()
        ?.replace('-', '_')
        ?.replace(' ', '_')
        ?: return TodoStatus.PENDING
    return when (normalized) {
        "in_progress", "inprogress", "running", "doing", "active", "current" -> TodoStatus.IN_PROGRESS
        "completed", "complete", "done", "finished", "resolved" -> TodoStatus.COMPLETED
        "cancelled", "canceled", "cancel", "dropped", "skipped", "abandoned" -> TodoStatus.CANCELLED
        else -> TodoStatus.PENDING
    }
}

/**
 * 清单提醒的正文：只有当前正在进行的那一项。
 *
 * 序号是它在整张清单里的位置，模型拿着它调 todo_write 更新这一项。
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
    return "Current task: ${index + 1}. ${this[index].content}"
}
