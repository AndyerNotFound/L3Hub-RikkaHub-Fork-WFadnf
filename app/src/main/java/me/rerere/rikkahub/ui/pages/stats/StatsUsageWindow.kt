package me.rerere.rikkahub.ui.pages.stats

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import me.rerere.rikkahub.data.db.dao.TimeBucketUsage

internal const val TREND_BUCKET_COUNT = 24

/** [start] 为空表示「全部」，只在画趋势图时收窄到首条流水所在日。 */
internal data class UsageWindow(
    val start: LocalDate?,
    val end: LocalDate,
) {
    fun sinceMillis(zone: ZoneId): Long =
        start?.atStartOfDay(zone)?.toInstant()?.toEpochMilli() ?: 0L

    fun trendStartMillis(firstCreatedAt: Long?, zone: ZoneId): Long {
        val day = start ?: firstCreatedAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() } ?: end
        return day.atStartOfDay(zone).toInstant().toEpochMilli()
    }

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
        return UsageWindow(start = start, end = end)
    }
    return UsageWindow(
        start = range.days?.let { today.minusDays(it - 1L) },
        end = today,
    )
}

/** 把稀疏的数据库结果补齐；空时段不能压缩，否则两张图点击同一位置会读到不同时间。 */
internal fun usageTrendPoints(
    since: Long,
    before: Long,
    zone: ZoneId,
    rows: List<TimeBucketUsage>,
): List<UsagePoint> {
    val buckets = rows.associateBy { it.bucket }
    // SQL 对下标向下取整，对应的起点须向上取整。按时间戳计算，夏令时切换日也覆盖完整窗口。
    fun boundary(index: Int): ZonedDateTime {
        val offset = ((before - since) * index + TREND_BUCKET_COUNT - 1) / TREND_BUCKET_COUNT
        return Instant.ofEpochMilli(since + offset).atZone(zone)
    }
    return List(TREND_BUCKET_COUNT) { index ->
        val row = buckets[index]
        UsagePoint(
            start = boundary(index),
            endExclusive = boundary(index + 1),
            promptTokens = row?.promptTokens ?: 0L,
            completionTokens = row?.completionTokens ?: 0L,
            cachedTokens = row?.cachedTokens ?: 0L,
            cost = row?.cost ?: 0.0,
        )
    }
}
