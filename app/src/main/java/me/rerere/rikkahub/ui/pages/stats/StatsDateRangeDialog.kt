package me.rerere.rikkahub.ui.pages.stats

import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import java.time.LocalDate
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.ui.AnimatedDatePickerDialog
import me.rerere.ui.components.rememberDialogDismiss

// Material 以 UTC 零点编码日期；查询边界才转设备时区。
private const val UTC_DAY_MS = 86_400_000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StatsDateRangeDialog(
    initialRange: ClosedRange<LocalDate>?,
    onDismiss: () -> Unit,
    onSelect: (ClosedRange<LocalDate>) -> Unit,
) {
    val todayUtc = LocalDate.now().toEpochDay() * UTC_DAY_MS
    val state = rememberDateRangePickerState(
        initialSelectedStartDateMillis = initialRange?.start?.toEpochDay()?.times(UTC_DAY_MS),
        initialSelectedEndDateMillis = initialRange?.endInclusive?.toEpochDay()?.times(UTC_DAY_MS),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis <= todayUtc
        },
    )
    val start = state.selectedStartDateMillis
    val end = state.selectedEndDateMillis ?: start
    AnimatedDatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            val dismissThen = rememberDialogDismiss()
            TextButton(
                enabled = start != null,
                onClick = {
                    if (start != null && end != null) {
                        dismissThen {
                            onSelect(
                                LocalDate.ofEpochDay(start / UTC_DAY_MS)..
                                    LocalDate.ofEpochDay(end / UTC_DAY_MS)
                            )
                        }
                    }
                },
            ) { Text(stringResource(R.string.confirm)) }
        },
        dismissButton = {
            val dismissThen = rememberDialogDismiss()
            TextButton(onClick = { dismissThen { onDismiss() } }) {
                Text(stringResource(R.string.cancel))
            }
        },
    ) { DateRangePicker(state = state) }
}
