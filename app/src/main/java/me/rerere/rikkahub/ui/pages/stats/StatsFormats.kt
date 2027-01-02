package me.rerere.rikkahub.ui.pages.stats

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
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

/** 两张图以同一时段的起点标注横轴。日期相近时加时分，跨年时保留年份。 */
internal fun trendAxisLabels(points: List<UsagePoint>): List<Pair<Int, String>> {
    if (points.isEmpty()) return emptyList()
    val start = points.first().start.toLocalDate()
    val last = points.last().start.toLocalDate()
    val pattern = when {
        start == last -> "HH:mm"
        ChronoUnit.DAYS.between(start, last) == 1L -> "M/d HH:mm"
        start.year != last.year -> "yy/M/d"
        else -> "M/d"
    }
    val formatter = DateTimeFormatter.ofPattern(pattern)
    return listOf(0, points.size / 2, points.lastIndex).distinct().map { index ->
        index to points[index].start.format(formatter)
    }
}

/** 一个节点可能跨天，或跨过夏令时回拨的同名小时。 */
internal fun UsagePoint.intervalLabel(): String {
    val date = if (start.year != endExclusive.year) "yyyy/M/d " else "M/d "
    val time = if (start.second != 0 || endExclusive.second != 0) "HH:mm:ss" else "HH:mm"
    val clock = if (start.offset != endExclusive.offset) "$time XXX" else time
    val from = start.format(DateTimeFormatter.ofPattern(date + clock))
    val endDate = if (start.toLocalDate() == endExclusive.toLocalDate()) "" else date
    val to = endExclusive.format(DateTimeFormatter.ofPattern(endDate + clock))
    return "$from – $to"
}
