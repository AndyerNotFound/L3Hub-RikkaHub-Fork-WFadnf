package me.rerere.rikkahub.data.ai

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelPricing
import me.rerere.ai.provider.Provider
import me.rerere.ai.provider.ProviderGuard
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.provider.TextGenerationResult
import me.rerere.ai.ui.StreamChunk
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.db.dao.DayCount
import me.rerere.rikkahub.data.db.dao.ModelUsage
import me.rerere.rikkahub.data.db.dao.ProviderUsageEvent
import me.rerere.rikkahub.data.db.dao.SourceModelUsage
import me.rerere.rikkahub.data.db.dao.TimeBucketUsage
import me.rerere.rikkahub.data.db.dao.UnpricedUsageRow
import me.rerere.rikkahub.data.db.dao.UsageRecordDAO
import me.rerere.rikkahub.data.db.dao.UsageTotals
import me.rerere.rikkahub.data.db.entity.UsageRecordEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class UsageRecorderTest {
    private val dao = FakeUsageRecordDAO()
    private val setting = ProviderSetting.OpenAI()
    private val model = Model(modelId = "gpt-test", displayName = "Test")
    private val params = TextGenerationParams(model = model)
    private val tag = UsageTag(UsageSource.CHAT, assistantId = Uuid.random(), conversationId = Uuid.random())

    private fun TestScope.recorder() = UsageRecorder(dao, this, ProviderGate(dao))

    @Test
    fun `generateText records the usage with its tag`() = runTest {
        val provider = FakeProvider(result = TokenUsage(promptTokens = 10, completionTokens = 2, cachedTokens = 4))

        recorder().wrap(provider, tag).generateText(setting, emptyList(), params)
        testScheduler.advanceUntilIdle()

        val record = dao.records.single()
        assertEquals(UsageSource.CHAT.name, record.source)
        assertEquals(setting.id.toString(), record.providerId)
        assertEquals(model.id.toString(), record.modelId)
        assertEquals("gpt-test", record.modelName)
        assertEquals(tag.assistantId.toString(), record.assistantId)
        assertEquals(tag.conversationId.toString(), record.conversationId)
        assertEquals(listOf(10, 2, 4), listOf(record.promptTokens, record.completionTokens, record.cachedTokens))
    }

    @Test
    fun `generateText records the cost calculated from the model price`() = runTest {
        val pricedModel = Model(
            modelId = "gpt-priced",
            pricing = ModelPricing(input = 3.0, output = 15.0),
        )
        val provider = FakeProvider(result = TokenUsage(promptTokens = 1_000_000, completionTokens = 100_000))

        recorder().wrap(provider, tag)
            .generateText(setting, emptyList(), TextGenerationParams(model = pricedModel))
        testScheduler.advanceUntilIdle()

        // 每 1M token：输入 3、输出 15
        assertEquals(4.5, dao.records.single().cost!!, 1e-9)
    }

    @Test
    fun `stream records the merged usage once`() = runTest {
        val provider = FakeProvider(
            chunks = flow {
                emit(StreamChunk.Usage(TokenUsage(promptTokens = 10)))
                emit(StreamChunk.TextDelta("text", "hi"))
                emit(StreamChunk.Usage(TokenUsage(completionTokens = 5, cachedTokens = 3)))
            }
        )

        val chunks = recorder().wrap(provider, tag).streamText(setting, emptyList(), params).toList()
        testScheduler.advanceUntilIdle()

        assertEquals(3, chunks.size)
        val record = dao.records.single()
        assertEquals(listOf(10, 5, 3), listOf(record.promptTokens, record.completionTokens, record.cachedTokens))
    }

    @Test
    fun `stream cancelled midway still records usage received so far`() = runTest {
        val provider = FakeProvider(
            chunks = flow {
                emit(StreamChunk.Usage(TokenUsage(promptTokens = 10)))
                emit(StreamChunk.TextDelta("text", "hi"))
                awaitCancellation()
            }
        )

        recorder().wrap(provider, tag).streamText(setting, emptyList(), params).take(2).toList()
        testScheduler.advanceUntilIdle()

        assertEquals(10, dao.records.single().promptTokens)
    }

    @Test
    fun `requests without usage are not recorded`() = runTest {
        val recorder = recorder()
        recorder.wrap(FakeProvider(result = null), tag).generateText(setting, emptyList(), params)
        recorder.wrap(FakeProvider(chunks = flow { emit(StreamChunk.TextDelta("text", "hi")) }), tag)
            .streamText(setting, emptyList(), params).toList()
        testScheduler.advanceUntilIdle()

        assertTrue(dao.records.isEmpty())
    }

    @Test
    fun `a failed request releases its slot instead of holding the estimate`() = runTest {
        // RPM 只留 1 次：失败的请求不能占掉这一格，否则断网重试一次就被自己锁住
        val guard = ProviderGuard(rpmLimit = 1)
        val limited = setting.copy(guard = guard)
        val gate = ProviderGate(dao)
        val recorder = UsageRecorder(dao, this, gate)

        val failing = recorder.wrap(FakeProvider(failure = IllegalStateException("offline")), tag)
        val error = runCatching { failing.generateText(limited, emptyList(), params) }.exceptionOrNull()
        assertTrue(error is IllegalStateException)

        // 闸门里不该留下任何占位：同一分钟内下一次请求仍然放行
        assertTrue(runCatching { gate.begin(limited, emptyList(), params) }.isSuccess)
        assertTrue(dao.records.isEmpty())
    }

    @Test
    fun `a stream that throws before emitting releases its slot`() = runTest {
        val guard = ProviderGuard(rpmLimit = 1)
        val limited = setting.copy(guard = guard)
        val gate = ProviderGate(dao)
        val recorder = UsageRecorder(dao, this, gate)

        val failing = recorder.wrap(
            FakeProvider(failure = IllegalStateException("bad request")),
            tag,
        )
        val error = runCatching {
            failing.streamText(limited, emptyList(), params).toList()
        }.exceptionOrNull()
        assertTrue(error is IllegalStateException)

        assertTrue(runCatching { gate.begin(limited, emptyList(), params) }.isSuccess)
        assertTrue(dao.records.isEmpty())
    }
}

private class FakeUsageRecordDAO : UsageRecordDAO {
    val records = mutableListOf<UsageRecordEntity>()

    override suspend fun insert(record: UsageRecordEntity) {
        records += record
    }

    override suspend fun getTotals(since: Long, before: Long) = UsageTotals()

    override suspend fun getTotalsByTimeBucket(since: Long, before: Long, bucketCount: Int) =
        emptyList<TimeBucketUsage>()

    override suspend fun getTotalsByModel(since: Long, before: Long) = emptyList<ModelUsage>()

    override suspend fun getRequestCountPerDay(source: String, since: Long) = emptyList<DayCount>()

    override suspend fun getTotalsBySourceModel(since: Long, before: Long) = emptyList<SourceModelUsage>()

    override suspend fun getUnpricedUsageRows(limit: Int, since: Long, before: Long, afterId: Long) = emptyList<UnpricedUsageRow>()

    override suspend fun updateCost(id: Long, cost: Double) = Unit

    override suspend fun getProviderUsageEvents(
        providerId: String,
        since: Long,
        before: Long,
    ) = emptyList<ProviderUsageEvent>()
}

private class FakeProvider(
    private val result: TokenUsage? = null,
    private val chunks: Flow<StreamChunk> = flow {},
    private val failure: Throwable? = null,
) : Provider<ProviderSetting.OpenAI> {
    override suspend fun listModels(providerSetting: ProviderSetting.OpenAI): List<Model> = emptyList()

    override suspend fun generateText(
        providerSetting: ProviderSetting.OpenAI,
        messages: List<UIMessage>,
        params: TextGenerationParams,
    ): TextGenerationResult {
        failure?.let { throw it }
        return TextGenerationResult(
        id = "result",
        model = params.model.modelId,
        message = UIMessage.assistant(""),
        usage = result
        )
    }

    override suspend fun streamText(
        providerSetting: ProviderSetting.OpenAI,
        messages: List<UIMessage>,
        params: TextGenerationParams,
    ): Flow<StreamChunk> {
        failure?.let { throw it }
        return chunks
    }
}
