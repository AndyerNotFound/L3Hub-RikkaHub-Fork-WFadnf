package me.rerere.rikkahub.ui.pages.home

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.Clock01
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.rikkahub.R

@Composable
internal fun HomeSortButton(filter: HomeFilter, onChange: (HomeFilter) -> Unit) {
    Row(
        modifier = Modifier.size(48.dp).clip(CircleShape).combinedClickable(
            role = Role.Button,
            onClick = { onChange(filter.copy(byFolder = !filter.byFolder)) },
            onLongClickLabel = stringResource(R.string.home_page_reverse),
            onLongClick = { onChange(filter.copy(ascending = !filter.ascending)) },
        ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
    ) {
        Icon(
            if (filter.byFolder) HugeIcons.Folder01 else HugeIcons.Clock01,
            stringResource(if (filter.byFolder) R.string.home_page_by_folder else R.string.home_page_by_time),
            Modifier.size(21.dp),
        )
        Icon(
            HugeIcons.ArrowDown01,
            stringResource(if (filter.ascending) R.string.home_page_ascending else R.string.home_page_descending),
            Modifier.size(15.dp).rotate(if (filter.ascending) 180f else 0f),
        )
    }
}

// Material 以 UTC 零点编码日期；只有查询边界才使用设备时区。
private const val UTC_DAY_MS = 86_400_000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeDateDialog(
    dates: ClosedRange<LocalDate>?,
    onDismiss: () -> Unit,
    onSelect: (ClosedRange<LocalDate>?) -> Unit,
) {
    val state = rememberDateRangePickerState(
        initialSelectedStartDateMillis = dates?.start?.toEpochDay()?.times(UTC_DAY_MS),
        initialSelectedEndDateMillis = dates?.endInclusive?.toEpochDay()?.times(UTC_DAY_MS),
    )
    val start = state.selectedStartDateMillis
    val end = state.selectedEndDateMillis
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(enabled = start != null && end != null, onClick = {
                if (start != null && end != null) {
                    onSelect(LocalDate.ofEpochDay(start / UTC_DAY_MS)..LocalDate.ofEpochDay(end / UTC_DAY_MS))
                }
            }) { Text(stringResource(R.string.confirm)) }
        },
        dismissButton = {
            Row {
                if (dates != null) {
                    TextButton(onClick = { onSelect(null) }) { Text(stringResource(R.string.clear)) }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    ) { DateRangePicker(state = state) }
}
