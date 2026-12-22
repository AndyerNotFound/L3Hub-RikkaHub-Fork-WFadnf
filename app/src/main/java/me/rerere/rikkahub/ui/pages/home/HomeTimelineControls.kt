package me.rerere.rikkahub.ui.pages.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.Clock01
import me.rerere.hugeicons.stroke.Filter
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.hugeicons.stroke.Notification01
import me.rerere.hugeicons.stroke.NotificationOff01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.ui.AnimatedDatePickerDialog
import me.rerere.rikkahub.ui.modifier.MotionScrollSwap
import me.rerere.rikkahub.ui.theme.motionColorAsState
import me.rerere.rikkahub.ui.theme.rememberFastSpatialSpec
import me.rerere.ui.components.rememberDialogDismiss

@Composable
internal fun HomeIconButton(
    onClick: () -> Unit,
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    selected: Boolean? = null,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val shape = IconButtonDefaults.standardShape
    val defaultContentColor = LocalContentColor.current
    val contentColor by motionColorAsState(
        targetValue = if (selected == true) MaterialTheme.colorScheme.primary else defaultContentColor,
        label = "homeIconButtonColor",
    )
    val interaction = if (onLongClick != null) Modifier.combinedClickable(
        interactionSource = interactionSource,
        indication = ripple(focusRingShape = shape),
        role = if (selected != null) Role.Checkbox else Role.Button,
        onClick = onClick,
        onLongClickLabel = onLongClickLabel,
        onLongClick = onLongClick,
    ) else Modifier.clickable(
        interactionSource = interactionSource,
        indication = ripple(focusRingShape = shape),
        role = Role.Button,
        onClick = onClick,
    )
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(IconButtonDefaults.smallContainerSize())
            .clip(shape)
            .background(Color.Transparent)
            .then(interaction)
            .semantics {
                contentDescription = label
                if (selected != null) {
                    role = Role.Checkbox
                    this.selected = selected
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        // Standard icon button: no tonal fill or chip outline, so adjacent controls match.
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            MotionScrollSwap(
                targetState = icon,
                enterTravel = 8.dp,
                contentAlignment = Alignment.Center,
                label = "homeIconButtonContent",
            ) { glyph ->
                Icon(glyph, contentDescription = null, modifier = Modifier.size(24.dp))
            }
        }
    }
}

@Composable
internal fun HomeSortButton(filter: HomeFilter, onChange: (HomeFilter) -> Unit) {
    val byFolder = filter.byFolder
    val ascending = filter.ascending
    val label = stringResource(if (byFolder) R.string.home_page_by_folder else R.string.home_page_by_time) +
        " · " + stringResource(if (ascending) R.string.home_page_ascending else R.string.home_page_descending)
    Box(Modifier.minimumInteractiveComponentSize()) {
        HomeIconButton(
            onClick = { onChange(filter.copy(byFolder = !byFolder)) },
            label = label,
            icon = if (byFolder) HugeIcons.Folder01 else HugeIcons.Clock01,
            modifier = Modifier.testTag("homeSortButton"),
            onLongClick = { onChange(filter.copy(ascending = !ascending)) },
            onLongClickLabel = stringResource(R.string.home_page_reverse),
        )
        val arrowRotation by animateFloatAsState(
            targetValue = if (ascending) 180f else 0f,
            animationSpec = rememberFastSpatialSpec<Float>(),
            label = "homeSortArrow",
        )
        // The direction rides on the standard glyph instead of occupying a second icon button.
        Icon(
            HugeIcons.ArrowDown01,
            contentDescription = null,
            modifier = Modifier.align(Alignment.Center).offset(x = 9.dp, y = 9.dp)
                .size(14.dp).rotate(arrowRotation),
        )
    }
}

@Composable
internal fun HomeUnreadButton(selected: Boolean, onClick: () -> Unit) {
    val label = stringResource(R.string.home_page_unread)
    val icon = if (selected) HugeIcons.Notification01 else HugeIcons.NotificationOff01
    HomeIconButton(
        onClick = onClick,
        label = label,
        icon = icon,
        selected = selected,
        modifier = Modifier.testTag("homeUnreadButton"),
    )
}

@Composable
internal fun HomeFilterButton(selected: Boolean, onClick: () -> Unit) {
    HomeIconButton(
        onClick = onClick,
        label = stringResource(R.string.home_page_filter),
        icon = HugeIcons.Filter,
        selected = selected,
        modifier = Modifier.testTag("homeFilterButton"),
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
