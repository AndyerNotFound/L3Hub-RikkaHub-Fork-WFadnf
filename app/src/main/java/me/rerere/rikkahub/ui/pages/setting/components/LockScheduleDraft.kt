package me.rerere.rikkahub.ui.pages.setting.components

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import me.rerere.ai.provider.ProviderLockRepeat
import me.rerere.ai.provider.ProviderLockSchedule

private val DRAFT_DATE_FORMAT = DateTimeFormatter.ISO_LOCAL_DATE
private val DRAFT_TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

/**
 * 自动锁定抽屉的纯表单草稿。
 *
 * 抽屉每次打开都从 [from] 新建一份，草稿只在点「确认」时通过 [toSchedule] 落成
 * [ProviderLockSchedule]；取消或改到一半关掉都不会污染下一次打开。
 */
internal data class LockScheduleDraft(
    val startDate: LocalDate,
    val startTime: LocalTime,
    val durationInHours: Boolean,
    val durationText: String,
    val repeat: ProviderLockRepeat,
    val repeatUntil: LocalDate?,
    val selectedWeekdays: Set<DayOfWeek>,
    val weekdayPicked: Boolean,
    val enabled: Boolean,
) {
    val durationValue: Int
        get() = durationText.toIntOrNull() ?: 0

    val totalMinutes: Int
        get() {
            val minutes = if (durationInHours) durationValue.toLong() * 60L else durationValue.toLong()
            return minutes.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        }

    val isValid: Boolean
        get() = totalMinutes > 0

    /** 每周重复时第一次触发不一定落在开始日期当天 */
    val firstStartDate: LocalDate
        get() = if (repeat == ProviderLockRepeat.WEEKLY) {
            (0L..6L).map { startDate.plusDays(it) }
                .firstOrNull { it.dayOfWeek in selectedWeekdays }
                ?: startDate
        } else {
            startDate
        }

    fun withStartDate(picked: LocalDate): LockScheduleDraft = copy(
        startDate = picked,
        selectedWeekdays = if (weekdayPicked) selectedWeekdays else setOf(picked.dayOfWeek),
    ).normalizeRepeatUntil()

    fun withWeekdayToggled(day: DayOfWeek): LockScheduleDraft {
        val next = when {
            day !in selectedWeekdays -> selectedWeekdays + day
            selectedWeekdays.size > 1 -> selectedWeekdays - day
            else -> selectedWeekdays
        }
        return copy(selectedWeekdays = next, weekdayPicked = true).normalizeRepeatUntil()
    }

    fun withRepeat(next: ProviderLockRepeat): LockScheduleDraft {
        // weekdayPicked 为 true 说明用户在本次编辑里显式选过星期，来回切换重复方式不能把它冲掉
        val nextWeekdays = if (next == ProviderLockRepeat.WEEKLY && !weekdayPicked) {
            setOf(startDate.dayOfWeek)
        } else {
            selectedWeekdays
        }
        return copy(
            repeat = next,
            repeatUntil = if (next == ProviderLockRepeat.ONCE) null else repeatUntil,
            selectedWeekdays = nextWeekdays,
        ).normalizeRepeatUntil()
    }

    fun withRepeatUntil(until: LocalDate?): LockScheduleDraft = copy(
        repeatUntil = until,
    ).normalizeRepeatUntil()

    fun withDurationInHours(hours: Boolean): LockScheduleDraft {
        val currentTotal = if (durationInHours) durationValue.toLong() * 60L else durationValue.toLong()
        return copy(
            durationInHours = hours,
            durationText = if (hours) {
                (currentTotal / 60L).coerceAtLeast(1L).toString()
            } else {
                currentTotal.coerceAtLeast(1L).toString()
            },
        )
    }

    fun toSchedule(initial: ProviderLockSchedule?): ProviderLockSchedule {
        // 截止日期早于首次触发日时钳到首次触发日，绝不静默退成空串（空串 = 永久重复）
        val safeUntil = if (repeat != ProviderLockRepeat.ONCE) {
            repeatUntil?.let { if (it.isBefore(firstStartDate)) firstStartDate else it }
        } else {
            null
        }
        return (initial ?: ProviderLockSchedule()).copy(
            enabled = enabled,
            startDate = startDate.format(DRAFT_DATE_FORMAT),
            startTime = startTime.format(DRAFT_TIME_FORMAT),
            durationMinutes = totalMinutes,
            repeat = repeat,
            repeatWeekdays = selectedWeekdays.map { it.value }.sorted(),
            repeatWeekday = selectedWeekdays.minOfOrNull { it.value } ?: 1,
            repeatUntil = safeUntil?.format(DRAFT_DATE_FORMAT).orEmpty(),
        )
    }

    private fun normalizeRepeatUntil(): LockScheduleDraft {
        if (repeat == ProviderLockRepeat.ONCE) {
            return if (repeatUntil != null) copy(repeatUntil = null) else this
        }
        val until = repeatUntil ?: return this
        return if (until.isBefore(firstStartDate)) copy(repeatUntil = firstStartDate) else this
    }

    companion object {
        fun from(
            initial: ProviderLockSchedule?,
            nowDate: LocalDate = LocalDate.now(),
        ): LockScheduleDraft {
            val base = initial ?: ProviderLockSchedule(
                startDate = nowDate.toString(),
                startTime = "23:00",
                durationMinutes = 8 * 60,
            )
            val startDate = runCatching { LocalDate.parse(base.startDate) }.getOrDefault(nowDate)
            val startTime = runCatching { LocalTime.parse(base.startTime) }
                .getOrDefault(LocalTime.of(23, 0))
            val durationInHours = base.durationMinutes >= 60 && base.durationMinutes % 60 == 0
            val draft = LockScheduleDraft(
                startDate = startDate,
                startTime = startTime,
                durationInHours = durationInHours,
                durationText = if (durationInHours) {
                    (base.durationMinutes / 60).toString()
                } else {
                    base.durationMinutes.coerceAtLeast(1).toString()
                },
                repeat = base.repeat,
                repeatUntil = base.parsedRepeatUntil(),
                selectedWeekdays = base.weekdays(startDate).toSet(),
                weekdayPicked = base.repeat == ProviderLockRepeat.WEEKLY &&
                    (base.repeatWeekdays.any { it in 1..7 } || base.repeatWeekday in 1..7),
                enabled = base.enabled,
            )
            return draft.normalizeRepeatUntil()
        }
    }
}
