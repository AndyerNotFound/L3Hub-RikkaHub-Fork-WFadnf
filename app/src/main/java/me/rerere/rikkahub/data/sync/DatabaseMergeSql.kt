package me.rerere.rikkahub.data.sync

/**
 * 合并恢复用到的 SQL 语句。
 *
 * 单独拆出来只为一件事：这几条语句曾经漏列（`usage_record.cost` 没抄，合并恢复后历史账单
 * 全部变成 NULL），而 [DatabaseMerge] 要 `Context` 与 requery 原生库，只能在 instrumented
 * 测试里跑，CI 碰不到。把语句文本放进纯函数，就能在 JVM 单测里钉住列清单与覆盖范围。
 */
internal object DatabaseMergeSql {
    /**
     * 用量流水：按「时间戳 + 维度」判重后补入。
     *
     * 覆盖三类来源：备份里新增的会话、对端更新过的会话（本地旧流水还在，靠判重跳过重复）、
     * 以及不挂在任何会话上的独立调用（标题、翻译、记忆整理）。
     */
    fun insertUsageRecords(): String =
        """
        INSERT INTO main.`usage_record`(created_at, source, provider_id, model_id, model_name,
                                        assistant_id, conversation_id, prompt_tokens,
                                        completion_tokens, cached_tokens, cost)
        SELECT b.created_at, b.source, b.provider_id, b.model_id, b.model_name,
               b.assistant_id, b.conversation_id, b.prompt_tokens, b.completion_tokens,
               b.cached_tokens, b.cost
        FROM backup.`usage_record` AS b
        WHERE (
                b.conversation_id IN (SELECT id FROM temp.restored_conversations)
                OR b.conversation_id IN (SELECT id FROM temp.refreshed_conversations)
                OR b.conversation_id IS NULL
              )
          AND NOT EXISTS (
                SELECT 1 FROM main.`usage_record` AS m
                WHERE m.created_at = b.created_at
                  AND COALESCE(m.source, '') = COALESCE(b.source, '')
                  AND COALESCE(m.provider_id, '') = COALESCE(b.provider_id, '')
                  AND COALESCE(m.model_id, '') = COALESCE(b.model_id, '')
                  AND COALESCE(m.conversation_id, '') = COALESCE(b.conversation_id, '')
                  AND m.prompt_tokens = b.prompt_tokens
                  AND m.completion_tokens = b.completion_tokens
              )
        """.trimIndent()

    /** 记忆文件：对端更新的整条替换（复合主键 assistant_id + path），本地缺的补上 */
    fun refreshMemoryFiles(): String =
        """
        DELETE FROM main.`memory_file` WHERE EXISTS (
            SELECT 1 FROM backup.`memory_file` AS b
            WHERE b.assistant_id = main.`memory_file`.`assistant_id`
              AND b.path = main.`memory_file`.`path`
              AND b.updated_at > main.`memory_file`.`updated_at`)
        """.trimIndent()

    fun insertMemoryFiles(): String =
        "INSERT OR IGNORE INTO main.`memory_file` SELECT * FROM backup.`memory_file`"

    /** 收藏：按 id 取新。`ref_key` 有唯一索引，只删更新的那条不会撞索引 */
    fun refreshFavorites(): String =
        """
        DELETE FROM main.`favorites` WHERE EXISTS (
            SELECT 1 FROM backup.`favorites` AS b
            WHERE b.id = main.`favorites`.`id`
              AND b.updated_at > main.`favorites`.`updated_at`)
        """.trimIndent()

    fun insertFavorites(): String =
        "INSERT OR IGNORE INTO main.`favorites` SELECT * FROM backup.`favorites`"
}
