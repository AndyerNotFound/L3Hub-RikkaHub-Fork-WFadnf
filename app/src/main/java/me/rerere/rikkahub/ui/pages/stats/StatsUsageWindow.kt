package me.rerere.rikkahub.ui.pages.stats

import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * 当前统计查询窗口。
 * [start] 为空表示从最早一条流水开始（「全部」）；[byMonth] 决定图表按天还是按月分桶。
 */
internal data class UsageWindow(
    val start: LocalDate?,
    val end: LocalDate,
    val byMonth: Boolean,
) {
    fun sinceMillis(zone: ZoneId): Long =
        start?.atStartOfDay(zone)?.toInstant()?.toEpochMilli() ?: 0L

    fun beforeMillis(zone: ZoneId): Long =
        end.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
}

/** 预设范围从今天往前倒数；自定义范围按选中的起止日期并裁到不晚于今天。 */
internal fun resolveUsageWindow(
    range: UsageRange,
    customRange: ClosedRange<LocalDate>?,
    today: LocalDate = LocalDate.now(),
): UsageWindow {
    if (customRange != null) {
        val end = if (customRange.endInclusive > today) today else customRange.endInclusive
        val start = if (customRange.start > end) end else customRange.start
        val days = ChronoUnit.DAYS.between(start, end) + 1
        return UsageWindow(start = start, end = end, byMonth = days > 31)
    }
    return UsageWindow(
        start = range.days?.let { today.minusDays(it - 1L) },
        end = today,
        byMonth = range.days == null,
    )
}
