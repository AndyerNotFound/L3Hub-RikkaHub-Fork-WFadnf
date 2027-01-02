package me.rerere.rikkahub.ui.pages.stats

import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import me.rerere.rikkahub.data.db.dao.TimeBucketUsage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageWindowTest {
    private val today = LocalDate.of(2026, 3, 15)
    private val zone = ZoneId.of("Asia/Shanghai")

    @Test
    fun `day range covers today only`() {
        val window = resolveUsageWindow(UsageRange.DAY, null, today)
        assertEquals(today, window.start)
        assertEquals(today, window.end)
    }

    @Test
    fun `week and month ranges count today as the last day`() {
        val week = resolveUsageWindow(UsageRange.WEEK, null, today)
        assertEquals(LocalDate.of(2026, 3, 9), week.start)
        assertEquals(today, week.end)

        val month = resolveUsageWindow(UsageRange.MONTH, null, today)
        assertEquals(LocalDate.of(2026, 2, 14), month.start)
        assertEquals(today, month.end)
    }

    @Test
    fun `all starts the trend at local midnight of the first record or today if empty`() {
        val window = resolveUsageWindow(UsageRange.ALL, null, today)
        assertNull(window.start)
        assertEquals(today, window.end)
        val first = today.minusDays(60).atTime(1, 30).atZone(zone)
        val midnight = first.toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals(midnight, window.trendStartMillis(first.toInstant().toEpochMilli(), zone))
        assertEquals(today.atStartOfDay(zone).toInstant().toEpochMilli(), window.trendStartMillis(null, zone))
    }

    @Test
    fun `custom range keeps its start and is clamped to today`() {
        val window = resolveUsageWindow(
            range = UsageRange.WEEK,
            customRange = LocalDate.of(2026, 1, 1)..LocalDate.of(2026, 4, 30),
            today = today,
        )
        assertEquals(LocalDate.of(2026, 1, 1), window.start)
        assertEquals(today, window.end)
        assertEquals(window.sinceMillis(zone), window.trendStartMillis(null, zone))
        val points = usageTrendPoints(window.sinceMillis(zone), window.beforeMillis(zone), zone, emptyList())
        assertEquals(24, points.size)
        assertEquals(window.start, points.first().start.toLocalDate())
        assertEquals(today.plusDays(1), points.last().endExclusive.toLocalDate())

        val short = resolveUsageWindow(
            range = UsageRange.ALL,
            customRange = LocalDate.of(2026, 3, 1)..LocalDate.of(2026, 3, 7),
            today = today,
        )
        assertEquals(LocalDate.of(2026, 3, 1), short.start)
        assertEquals(LocalDate.of(2026, 3, 7), short.end)
    }

    @Test
    fun `presets split evenly and keep empty intervals and exact totals`() {
        for ((range, hours) in listOf(UsageRange.DAY to 1L, UsageRange.WEEK to 7L, UsageRange.MONTH to 30L)) {
            val window = resolveUsageWindow(range, null, today)
            val points = usageTrendPoints(
                window.sinceMillis(zone), window.beforeMillis(zone), zone,
                listOf(TimeBucketUsage(2, 30, 4, 5, 0.25), TimeBucketUsage(23, 14, 8, 3, 0.5)),
            )
            assertEquals(24, points.size)
            assertTrue(points.all { Duration.between(it.start, it.endExclusive) == Duration.ofHours(hours) })
            assertEquals(22, points.count { it.totalTokens == 0L })
            assertEquals(34L, points[2].totalTokens)
            assertEquals(56L, points.sumOf { it.totalTokens })
            assertEquals(8L, points.sumOf { it.cachedTokens })
            assertEquals(0.75, points.sumOf { it.cost }, 0.0)
            if (range == UsageRange.DAY) {
                assertEquals(listOf("00:00", "12:00", "23:00"), trendAxisLabels(points).map { it.second })
            }
            if (range == UsageRange.WEEK) assertEquals("3/9 21:00 – 3/10 04:00", points[3].intervalLabel())
        }
    }

    @Test
    fun `short and long daylight saving days have 24 contiguous intervals`() {
        val local = ZoneId.of("America/New_York")
        for (date in listOf(LocalDate.of(2026, 3, 8), LocalDate.of(2026, 11, 1))) {
            val window = resolveUsageWindow(UsageRange.DAY, null, date)
            val start = window.sinceMillis(local)
            val end = window.beforeMillis(local)
            val points = usageTrendPoints(start, end, local, emptyList())
            assertEquals(24, points.size)
            assertEquals(start, points.first().start.toInstant().toEpochMilli())
            assertEquals(end, points.last().endExclusive.toInstant().toEpochMilli())
            assertTrue(points.zipWithNext().all { (a, b) -> a.endExclusive == b.start })
            assertTrue(points.all { Duration.between(it.start, it.endExclusive).toMillis() == (end - start) / 24 })
        }
    }
}
