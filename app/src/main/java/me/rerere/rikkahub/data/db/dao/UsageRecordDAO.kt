package me.rerere.rikkahub.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import me.rerere.rikkahub.data.db.entity.UsageRecordEntity

@Dao
interface UsageRecordDAO {
    @Insert
    suspend fun insert(record: UsageRecordEntity)

    /** 某个提供商在时间范围内的请求流水，用来恢复本机内存里的限流窗口 */
    @Query(
        "SELECT created_at AS createdAt, (prompt_tokens + completion_tokens) AS tokens, " +
            "prompt_tokens AS promptTokens, completion_tokens AS completionTokens, " +
            "cached_tokens AS cachedTokens, model_id AS modelId, cost AS cost " +
            "FROM usage_record WHERE provider_id = :providerId AND created_at >= :since " +
            "AND created_at < :before ORDER BY created_at"
    )
    suspend fun getProviderUsageEvents(
        providerId: String,
        since: Long,
        before: Long,
    ): List<ProviderUsageEvent>

    @Query(
        "SELECT COALESCE(SUM(prompt_tokens), 0) AS promptTokens, " +
            "COALESCE(SUM(completion_tokens), 0) AS completionTokens, " +
            "COALESCE(SUM(cached_tokens), 0) AS cachedTokens, " +
            "COALESCE(SUM(cost), 0) AS cost " +
            "FROM usage_record WHERE created_at >= :since AND created_at < :before"
    )
    suspend fun getTotals(since: Long = 0, before: Long = Long.MAX_VALUE): UsageTotals

    /** 按本地时间分桶、再按模型拆开汇总；[format] 是 strftime 格式，比如按天用 `%Y-%m-%d`、按月用 `%Y-%m` */
    @Query(
        "SELECT strftime(:format, created_at / 1000, 'unixepoch', 'localtime') AS bucket, " +
            "model_id AS modelId, MAX(model_name) AS modelName, " +
            "SUM(prompt_tokens) AS promptTokens, SUM(completion_tokens) AS completionTokens, " +
            "SUM(cached_tokens) AS cachedTokens, COALESCE(SUM(cost), 0) AS cost " +
            "FROM usage_record WHERE created_at >= :since AND created_at < :before " +
            "GROUP BY bucket, COALESCE(model_id, model_name) ORDER BY bucket"
    )
    suspend fun getTotalsByModelBucket(
        format: String,
        since: Long,
        before: Long = Long.MAX_VALUE,
    ): List<ModelBucketUsage>

    /** 每天（本地日期 `yyyy-MM-dd`）某类请求的次数 */
    @Query(
        "SELECT strftime('%Y-%m-%d', created_at / 1000, 'unixepoch', 'localtime') AS day, COUNT(*) AS count " +
            "FROM usage_record WHERE source = :source AND created_at >= :since GROUP BY day"
    )
    suspend fun getRequestCountPerDay(source: String, since: Long): List<DayCount>

    // 回填的旧记录可能只有 model_id 没有 model_name，按 model_id 归并，名称取任意一条非空的
    @Query(
        "SELECT model_id AS modelId, MAX(model_name) AS modelName, " +
            "SUM(prompt_tokens) AS promptTokens, SUM(completion_tokens) AS completionTokens, " +
            "SUM(cached_tokens) AS cachedTokens, COALESCE(SUM(cost), 0) AS cost " +
            "FROM usage_record WHERE created_at >= :since AND created_at < :before " +
            "GROUP BY COALESCE(model_id, model_name) " +
            "ORDER BY SUM(prompt_tokens + completion_tokens) DESC"
    )
    suspend fun getTotalsByModel(
        since: Long,
        before: Long = Long.MAX_VALUE,
    ): List<ModelUsage>

    /** 按来源拆开、再按模型拆开 */
    @Query(
        "SELECT source, model_id AS modelId, MAX(model_name) AS modelName, " +
            "SUM(prompt_tokens) AS promptTokens, SUM(completion_tokens) AS completionTokens, " +
            "SUM(cached_tokens) AS cachedTokens, COALESCE(SUM(cost), 0) AS cost " +
            "FROM usage_record WHERE created_at >= :since AND created_at < :before " +
            "GROUP BY source, COALESCE(model_id, model_name)"
    )
    suspend fun getTotalsBySourceModel(
        since: Long,
        before: Long = Long.MAX_VALUE,
    ): List<SourceModelUsage>

    /** 账本上线前的流水没有费用快照，按条取出来补算一次 */
    @Query(
        "SELECT id, created_at AS createdAt, model_id AS modelId, " +
            "prompt_tokens AS promptTokens, completion_tokens AS completionTokens, " +
            "cached_tokens AS cachedTokens " +
            "FROM usage_record WHERE cost IS NULL AND created_at >= :since " +
            "AND created_at < :before AND id > :afterId " +
            "ORDER BY id LIMIT :limit"
    )
    suspend fun getUnpricedUsageRows(
        limit: Int,
        since: Long,
        before: Long,
        afterId: Long,
    ): List<UnpricedUsageRow>

    @Query("UPDATE usage_record SET cost = :cost WHERE id = :id")
    suspend fun updateCost(id: Long, cost: Double)
}

data class ProviderUsageEvent(
    val createdAt: Long,
    val tokens: Long,
    val promptTokens: Int,
    val completionTokens: Int,
    val cachedTokens: Int,
    val modelId: String?,
    val cost: Double? = null,
)

data class UsageTotals(
    val promptTokens: Long = 0,
    val completionTokens: Long = 0,
    val cachedTokens: Long = 0,
    val cost: Double = 0.0,
)

data class DayCount(
    val day: String,
    val count: Int,
)

data class ModelBucketUsage(
    val bucket: String,
    val modelId: String?,
    val modelName: String?,
    val promptTokens: Long,
    val completionTokens: Long,
    val cachedTokens: Long,
    val cost: Double,
)

data class ModelUsage(
    val modelId: String?,
    val modelName: String?,
    val promptTokens: Long,
    val completionTokens: Long,
    val cachedTokens: Long,
    val cost: Double,
)

data class SourceModelUsage(
    val source: String,
    val modelId: String?,
    val modelName: String?,
    val promptTokens: Long,
    val completionTokens: Long,
    val cachedTokens: Long,
    val cost: Double,
)

data class UnpricedUsageRow(
    val id: Long,
    val createdAt: Long,
    val modelId: String?,
    val promptTokens: Int,
    val completionTokens: Int,
    val cachedTokens: Int,
)
