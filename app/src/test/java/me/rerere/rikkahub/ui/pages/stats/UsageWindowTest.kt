package me.rerere.rikkahub.ui.pages.stats

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageWindowTest {
    private val today = LocalDate.of(2026, 3, 15)

    @Test
    fun `day range covers today only`() {
        val window = resolveUsageWindow(UsageRange.DAY, null, today)
        assertEquals(today, window.start)
        assertEquals(today, window.end)
        assertFalse(window.byMonth)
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
    fun `all range has no lower bound and buckets by month`() {
        val window = resolveUsageWindow(UsageRange.ALL, null, today)
        assertNull(window.start)
        assertEquals(today, window.end)
        assertTrue(window.byMonth)
    }

    @Test
    fun `custom range is clamped to today and chooses monthly buckets when long`() {
        val window = resolveUsageWindow(
            range = UsageRange.WEEK,
            customRange = LocalDate.of(2026, 1, 1)..LocalDate.of(2026, 4, 30),
            today = today,
        )
        assertEquals(LocalDate.of(2026, 1, 1), window.start)
        assertEquals(today, window.end)
        assertTrue(window.byMonth)

        val short = resolveUsageWindow(
            range = UsageRange.ALL,
            customRange = LocalDate.of(2026, 3, 1)..LocalDate.of(2026, 3, 7),
            today = today,
        )
        assertEquals(LocalDate.of(2026, 3, 1), short.start)
        assertEquals(LocalDate.of(2026, 3, 7), short.end)
        assertFalse(short.byMonth)
    }
}
