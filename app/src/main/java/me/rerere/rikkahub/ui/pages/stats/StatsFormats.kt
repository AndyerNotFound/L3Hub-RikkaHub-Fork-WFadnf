package me.rerere.rikkahub.ui.pages.stats

import java.math.BigDecimal
import java.math.RoundingMode
import me.rerere.rikkahub.utils.compactMagnitude

// 坐标轴上限取 (1, 1.5, 2, 2.5, 3, 4, 5, 6, 8, 10) × 10^n 里不小于最大值的那个
internal fun niceCeil(value: Long): Long {
    if (value <= 0) return 0
    var magnitude = 1L
    while (magnitude * 10 <= value) magnitude *= 10
    return listOf(10L, 15L, 20L, 25L, 30L, 40L, 50L, 60L, 80L, 100L)
        .map { it * magnitude / 10 }
        .first { it >= value }
}

internal fun formatAxis(count: Long, binary: Boolean): String {
    val (value, unit) = compactMagnitude(count, binary) ?: (count.toDouble() to "")
    return BigDecimal(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + unit
}

internal fun formatCount(count: Long, binary: Boolean): String =
    compactMagnitude(count, binary)?.let { (value, unit) -> "%.1f%s".format(value, unit) }
        ?: count.toString()

internal fun formatTokens(count: Long, binary: Boolean): String =
    compactMagnitude(count, binary)?.let { (value, unit) ->
        val digits = if (unit == "K" || unit == "Ki") 1 else 2
        "%.${digits}f%s".format(value, unit)
    } ?: count.toString()

/** 热力图统计窗口内有过请求的天数。 */
internal fun activeRequestDays(requestsPerDay: Map<java.time.LocalDate, Int>): Int =
    requestsPerDay.count { (_, requests) -> requests > 0 }
