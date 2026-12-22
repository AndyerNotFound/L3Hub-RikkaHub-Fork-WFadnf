package me.rerere.rikkahub.ui.pages.home

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.Clock01
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.ui.AnimatedDatePickerDialog
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberSpatialSpec
import me.rerere.ui.components.rememberDialogDismiss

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
        Crossfade(
            targetState = filter.byFolder,
            animationSpec = rememberEffectsSpec<Float>(),
            label = "homeSortIcon",
        ) { byFolder ->
            Icon(
                if (byFolder) HugeIcons.Folder01 else HugeIcons.Clock01,
                stringResource(if (byFolder) R.string.home_page_by_folder else R.string.home_page_by_time),
                Modifier.size(21.dp),
            )
        }
        val arrowRotation by animateFloatAsState(
            targetValue = if (filter.ascending) 180f else 0f,
            animationSpec = rememberSpatialSpec<Float>(),
            label = "homeSortArrow",
        )
        Icon(
            HugeIcons.ArrowDown01,
            stringResource(if (filter.ascending) R.string.home_page_ascending else R.string.home_page_descending),
            Modifier.size(15.dp).rotate(arrowRotation),
        )
    }
}

@Composable
internal fun HomeFilterChip(selected: Boolean, label: String, onClick: () -> Unit) {
    val progress by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = rememberEffectsSpec(),
        label = "homeFilterSelection",
    )
    val defaults = FilterChipDefaults.filterChipColors()
    val fill = defaults.selectedContainerColor
    val container = fill.copy(alpha = fill.alpha * progress)
    val text = lerp(defaults.labelColor, defaults.selectedLabelColor, progress)
    val outline = MaterialTheme.colorScheme.outlineVariant
    // 两种状态用同一帧颜色，选中语义和点击反馈仍由 FilterChip 立即更新。
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        colors = defaults.copy(
            containerColor = container,
            selectedContainerColor = container,
            labelColor = text,
            selectedLabelColor = text,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = false,
            borderColor = outline.copy(alpha = outline.alpha * (1f - progress)),
        ),
    )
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
    AnimatedDatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            val dismissThen = rememberDialogDismiss()
            TextButton(enabled = start != null && end != null, onClick = {
                if (start != null && end != null) {
                    dismissThen {
                        onSelect(LocalDate.ofEpochDay(start / UTC_DAY_MS)..LocalDate.ofEpochDay(end / UTC_DAY_MS))
                    }
                }
            }) { Text(stringResource(R.string.confirm)) }
        },
        dismissButton = {
            val dismissThen = rememberDialogDismiss()
            Row {
                if (dates != null) {
                    TextButton(onClick = { dismissThen { onSelect(null) } }) { Text(stringResource(R.string.clear)) }
                }
                TextButton(onClick = { dismissThen { onDismiss() } }) { Text(stringResource(R.string.cancel)) }
            }
        },
    ) { DateRangePicker(state = state) }
}
