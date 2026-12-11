package me.rerere.rikkahub.data.repository

import me.rerere.rikkahub.data.db.entity.ConversationEntity
import me.rerere.rikkahub.data.model.ensureTodoIds

/**
 * 完整加载旧会话时，先把缺失的任务 ID 落库，再把身份交给会话和模型。
 *
 * 只改清单列，不改消息、状态、正文和归属，不需要数据库版本迁移。
 * 条件写失败说明清单已被修改或会话已删除，必须重读；不能发布未成功落库的随机 ID，
 * 也不能把旧快照写回去恢复用户刚删掉的任务。摘要等只读入口不触发迁移。
 */
internal suspend fun loadConversationWithTodoIds(
    read: suspend () -> ConversationEntity?,
    compareAndSetTodos: suspend (expected: String, updated: String) -> Boolean,
): ConversationEntity? {
    while (true) {
        val entity = read() ?: return null
        val (todos, owner) = decodeTodos(entity.todos)
        val repaired = todos.ensureTodoIds()
        if (repaired == todos) return entity

        val encoded = encodeTodos(repaired, owner)
        if (compareAndSetTodos(entity.todos, encoded)) {
            return entity.copy(todos = encoded)
        }
    }
}
