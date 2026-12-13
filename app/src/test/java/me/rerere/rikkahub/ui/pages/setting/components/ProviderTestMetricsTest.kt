package me.rerere.rikkahub.ui.pages.setting.components

import me.rerere.ai.core.TokenUsage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProviderTestMetricsTest {
    @Test
    fun streamingMergesUsageAndExcludesTrailingMetadataFromIntervals() {
        var time = 50L
        val timer = ProbeTimer { time }
        timer.record(TokenUsage(promptTokens = 7))
        timer.delta("")
        time += 100
        timer.delta("hello")
        time += 80
        timer.delta(" world")
        timer.record(TokenUsage(completionTokens = 5))
        time += 20
        val metrics = timer.metrics()
        assertEquals(ProviderTestMetrics(200, 100, 7, 5, 20.0), metrics)
        assertEquals(25.0, requireNotNull(metrics.tps), 0.001)
    }

    @Test
    fun bufferedResponseHasNoStreamingTimings() {
        var time = 0L
        val timer = ProbeTimer { time }
        time = 500
        timer.record(TokenUsage(4, 2))
        assertEquals(ProviderTestMetrics(500, null, 4, 2, null), timer.metrics())
    }

    @Test
    fun missingUsageAndSingleChunkDoNotInventRates() {
        val timer = ProbeTimer { 0L }
        timer.delta("abc")
        assertNull(timer.metrics().output)
        timer.record(TokenUsage(completionTokens = 2))
        assertNull(timer.metrics().interval)
        assertNull(timer.metrics().tps)
    }
}
