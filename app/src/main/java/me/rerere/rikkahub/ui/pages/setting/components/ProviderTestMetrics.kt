package me.rerere.rikkahub.ui.pages.setting.components

import me.rerere.ai.core.TokenUsage
import me.rerere.ai.core.merge

internal data class ProviderTestMetrics(
    val latency: Long,
    val ttft: Long?,
    val input: Int?,
    val output: Int?,
    val interval: Double?,
) {
    // End-to-end throughput includes time waiting for the first token.
    val tps = output?.takeIf { latency > 0 }?.let { it * 1000.0 / latency }
}

internal class ProbeTimer(private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val start = now()
    private var first: Long? = null
    private var last: Long? = null
    private var usage: TokenUsage? = null

    fun record(snapshot: TokenUsage) {
        usage = usage.merge(snapshot)
    }

    fun delta(text: String) {
        if (text.isEmpty()) return
        val elapsed = now() - start
        if (first == null) first = elapsed
        last = elapsed
    }

    fun metrics(): ProviderTestMetrics {
        val count = usage?.completionTokens?.takeIf { it > 0 }
        val span = (last ?: 0) - (first ?: 0)
        return ProviderTestMetrics(
            latency = now() - start,
            ttft = first,
            input = usage?.promptTokens?.takeIf { it > 0 },
            output = count,
            interval = if (span > 0 && count != null && count > 1) span.toDouble() / (count - 1) else null,
        )
    }
}
