package me.rerere.rikkahub.ui.pages.setting.components

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.time.Instant
import me.rerere.ai.provider.ProviderLockRepeat
import me.rerere.ai.provider.ProviderLockSchedule
import me.rerere.ai.provider.activeWindowAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LockScheduleDraftTest {
    private val zone = ZoneId.of("Asia/Shanghai")

    private fun at(text: String): Instant = Instant.fromEpochMilliseconds(
        LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli(),
    )

    @Test
    fun `new draft defaults are clean and enabled`() {
        val now = LocalDate.of(2026, 11, 14)
        val draft = LockScheduleDraft.from(null, now)

        assertEquals(now, draft.startDate)
        assertEquals(LocalTime.of(23, 0), draft.startTime)
        assertTrue(draft.durationInHours)
        assertEquals("8", draft.durationText)
        assertEquals(480, draft.totalMinutes)
        assertTrue(draft.isValid)
        assertTrue(draft.enabled)
        assertEquals(ProviderLockRepeat.ONCE, draft.repeat)
        assertNull(draft.repeatUntil)
        assertEquals(setOf(DayOfWeek.SATURDAY), draft.selectedWeekdays)
    }

    @Test
    fun `from initial preserves disabled state and odd minute duration`() {
        val initial = ProviderLockSchedule(
            enabled = false,
            startDate = "2026-11-20",
            startTime = "08:30",
            durationMinutes = 90,
            repeat = ProviderLockRepeat.DAILY,
            repeatUntil = "2026-12-01",
        )
        val draft = LockScheduleDraft.from(initial, LocalDate.of(2026, 11, 14))

        assertFalse(draft.enabled)
        assertFalse(draft.durationInHours)
        assertEquals("90", draft.durationText)
        assertEquals(90, draft.totalMinutes)
        assertEquals(LocalDate.of(2026, 12, 1), draft.repeatUntil)
    }

    @Test
    fun `cancelled edits never leak into a reopened or sibling draft`() {
        val first = ProviderLockSchedule(
            enabled = false,
            startDate = "2026-11-20",
            startTime = "22:00",
            durationMinutes = 60,
        )
        val now = LocalDate.of(2026, 11, 14)
        val opened = LockScheduleDraft.from(first, now)

        // 模拟抽屉里拨开关、改日期后点取消（只改草稿，不写回 ProviderLockSchedule）
        val edited = opened.copy(enabled = true).withStartDate(LocalDate.of(2026, 12, 1))
        assertTrue(edited.enabled)

        assertFalse(first.enabled)
        assertFalse(LockScheduleDraft.from(first, now).enabled)
        assertEquals(LocalDate.of(2026, 11, 20), LockScheduleDraft.from(first, now).startDate)
        assertEquals(LocalTime.of(23, 0), LockScheduleDraft.from(null, now).startTime)
    }

    @Test
    fun `daily repeatUntil earlier than first start is clamped never forever`() {
        val start = LocalDate.of(2026, 12, 20)
        val draft = LockScheduleDraft.from(null, start).withRepeat(ProviderLockRepeat.DAILY)

        val pickedEarlier = draft.withRepeatUntil(LocalDate.of(2026, 12, 10))
        assertEquals(start, pickedEarlier.repeatUntil)
        assertEquals("2026-12-20", pickedEarlier.toSchedule(null).repeatUntil)

        // 即使调用方绕过 withRepeatUntil 直接改了字段，toSchedule 也兜底钳住，不落空串
        val bypassed = draft.copy(repeatUntil = LocalDate.of(2026, 12, 1)).toSchedule(null)
        assertEquals("2026-12-20", bypassed.repeatUntil)
        assertEquals(start, bypassed.parsedRepeatUntil())

        // 用户明确点「不限」时仍然允许保存为空串
        assertEquals("", draft.withRepeatUntil(null).toSchedule(null).repeatUntil)
    }

    @Test
    fun `weekly repeatUntil clamps to first matching weekday so schedule still fires`() {
        val now = LocalDate.of(2026, 11, 14) // 周六
        val weekly = LockScheduleDraft.from(null, now)
            .withRepeat(ProviderLockRepeat.WEEKLY)
            .withWeekdayToggled(DayOfWeek.MONDAY)
            .withWeekdayToggled(DayOfWeek.WEDNESDAY)
            .withWeekdayToggled(DayOfWeek.SATURDAY)

        assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY), weekly.selectedWeekdays)
        assertEquals(LocalDate.of(2026, 11, 16), weekly.firstStartDate)

        // 截止日期选到首次触发日之前，钳到 11-16（周一）本身，保证至少能触发一次
        val saved = weekly.withRepeatUntil(LocalDate.of(2026, 11, 15)).toSchedule(null)
        assertEquals("2026-11-16", saved.repeatUntil)
        assertEquals(listOf(1, 3), saved.repeatWeekdays)
        assertEquals(
            at("2026-11-16T23:00:00") to at("2026-11-17T07:00:00"),
            saved.activeWindowAt(at("2026-11-16T23:30:00"), zone),
        )
        assertNull(saved.activeWindowAt(at("2026-11-18T23:30:00"), zone))
    }

    @Test
    fun `once never persists repeatUntil even when draft carries one`() {
        val draft = LockScheduleDraft.from(null, LocalDate.of(2026, 11, 14))
            .withRepeat(ProviderLockRepeat.DAILY)
            .withRepeatUntil(LocalDate.of(2026, 11, 20))
            .withRepeat(ProviderLockRepeat.ONCE)

        assertNull(draft.repeatUntil)
        assertEquals("", draft.toSchedule(null).repeatUntil)
        assertEquals(
            "",
            draft.copy(repeatUntil = LocalDate.of(2026, 11, 20)).toSchedule(null).repeatUntil,
        )
    }

    @Test
    fun `explicit weekly weekdays survive repeat type switches on a new draft`() {
        val weekly = LockScheduleDraft.from(null, LocalDate.of(2026, 11, 14))
            .withRepeat(ProviderLockRepeat.WEEKLY)
            .withWeekdayToggled(DayOfWeek.MONDAY)
            .withWeekdayToggled(DayOfWeek.WEDNESDAY)
            .withWeekdayToggled(DayOfWeek.SATURDAY)

        val roundTrip = weekly
            .withRepeat(ProviderLockRepeat.DAILY)
            .withRepeat(ProviderLockRepeat.WEEKLY)
            .withRepeat(ProviderLockRepeat.ONCE)
            .withRepeat(ProviderLockRepeat.WEEKLY)

        assertTrue(roundTrip.weekdayPicked)
        assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY), roundTrip.selectedWeekdays)

        // 已显式选过星期后改开始日期，星期集合不跟着被覆盖；首次触发日按新日期重算
        val moved = roundTrip.withStartDate(LocalDate.of(2026, 11, 20)) // 周五
        assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY), moved.selectedWeekdays)
        assertEquals(LocalDate.of(2026, 11, 23), moved.firstStartDate)
    }

    @Test
    fun `unpicked weekly weekdays follow start date and last weekday cannot be removed`() {
        val draft = LockScheduleDraft.from(null, LocalDate.of(2026, 11, 14))
            .withRepeat(ProviderLockRepeat.WEEKLY)
        assertFalse(draft.weekdayPicked)

        val moved = draft.withStartDate(LocalDate.of(2026, 11, 18)) // 周三
        assertEquals(setOf(DayOfWeek.WEDNESDAY), moved.selectedWeekdays)
        assertEquals(LocalDate.of(2026, 11, 18), moved.firstStartDate)

        val toggledLast = moved.withWeekdayToggled(DayOfWeek.WEDNESDAY)
        assertEquals(setOf(DayOfWeek.WEDNESDAY), toggledLast.selectedWeekdays)
    }

    @Test
    fun `duration conversion and overflow stay safe`() {
        val draft = LockScheduleDraft.from(null, LocalDate.of(2026, 11, 14))

        val minutes = draft.withDurationInHours(false)
        assertFalse(minutes.durationInHours)
        assertEquals("480", minutes.durationText)
        assertEquals(480, minutes.totalMinutes)

        val hours = minutes.withDurationInHours(true)
        assertEquals("8", hours.durationText)
        assertEquals(480, hours.totalMinutes)

        assertFalse(draft.copy(durationText = "").isValid)
        assertFalse(draft.copy(durationText = "0").isValid)

        val huge = draft.copy(durationText = "999999999", durationInHours = true)
        assertEquals(Int.MAX_VALUE, huge.totalMinutes)
        assertTrue(huge.isValid)
    }
}
