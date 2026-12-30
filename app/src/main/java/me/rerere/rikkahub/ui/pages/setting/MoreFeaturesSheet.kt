package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Menu03
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.model.FAB_WHEEL_LIMIT
import me.rerere.rikkahub.data.model.FloatingBarItem
import me.rerere.rikkahub.data.model.moveFeature
import me.rerere.rikkahub.data.model.setFeatureEnabled
import me.rerere.rikkahub.ui.components.ai.icon
import me.rerere.rikkahub.ui.components.ai.label
import me.rerere.rikkahub.ui.components.ui.AppSwitch
import me.rerere.ui.components.SaltModalSheet
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
internal fun MoreFeaturesSheet(
    visible: Boolean,
    configured: List<FloatingBarItem>,
    wheel: Boolean = false,
    onDismiss: (List<FloatingBarItem>) -> Unit,
) {
    val limit = if (wheel) FAB_WHEEL_LIMIT else Int.MAX_VALUE
    // Keep one draft per opening. Never write the full settings store on each drag step.
    var enabled by rememberSaveable(visible) { mutableStateOf(ArrayList(configured.distinct())) }
    SaltModalSheet(
        visible = visible,
        title = stringResource(if (wheel) R.string.fab_wheel_title else R.string.manage_more_features),
        onDismissRequest = { onDismiss(enabled) },
    ) {
        // Salt retains hidden sheets. Dispose the drag session even when dismissed mid-gesture.
        key(visible) {
            val list = rememberLazyListState()
            val reorder = rememberReorderableLazyListState(list) { from, to ->
                val source = from.key as? FloatingBarItem ?: return@rememberReorderableLazyListState
                val target = to.key as? FloatingBarItem ?: return@rememberReorderableLazyListState
                enabled = ArrayList(enabled.moveFeature(source, target))
            }
            val selected = enabled
            // IMAGE_GEN 只为旧菜单保留；入口统一落到媒体创作，不再出现在可选列表里
            val available = FloatingBarItem.entries.filterNot {
                it == FloatingBarItem.IMAGE_GEN || it == FloatingBarItem.TASK_TREE || it in selected
            }
            val up = stringResource(R.string.setting_display_page_floating_bar_move_up)
            val down = stringResource(R.string.setting_display_page_floating_bar_move_down)
            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                item(key = "enabled") {
                    FeatureHeading(
                        if (wheel) stringResource(R.string.fab_wheel_summary, selected.size, limit)
                        else stringResource(R.string.more_features_enabled, selected.size),
                    )
                }
                itemsIndexed(selected, key = { _, feature -> feature }) { index, feature ->
                    ReorderableItem(state = reorder, key = feature) { dragging ->
                        val actions = buildList<CustomAccessibilityAction> {
                            fun move(label: String, target: FloatingBarItem) {
                                add(CustomAccessibilityAction(label) {
                                    enabled = ArrayList(enabled.moveFeature(feature, target))
                                    true
                                })
                            }
                            selected.getOrNull(index - 1)?.let { move(up, it) }
                            selected.getOrNull(index + 1)?.let { move(down, it) }
                        }
                        FeatureRow(
                            feature, index, selected.size, checked = true,
                            modifier = Modifier.semantics { customActions = actions },
                            onChange = { enabled = ArrayList(enabled.setFeatureEnabled(feature, it)) },
                        ) {
                            Icon(
                                HugeIcons.Menu03,
                                contentDescription = stringResource(R.string.more_features_drag),
                                modifier = Modifier.size(48.dp).draggableHandle().padding(12.dp),
                                tint = if (dragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (available.isNotEmpty()) {
                    item(key = "available") { FeatureHeading(stringResource(R.string.more_features_available)) }
                    itemsIndexed(available, key = { _, feature -> feature }) { index, feature ->
                        FeatureRow(
                            feature, index, available.size, checked = false,
                            modifier = Modifier.animateItem(),
                            available = selected.size < limit,
                            onChange = { enabled = ArrayList(enabled.setFeatureEnabled(feature, it, limit)) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FeatureHeading(title: String) {
    Text(
        title,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun FeatureRow(
    feature: FloatingBarItem,
    index: Int,
    count: Int,
    checked: Boolean,
    modifier: Modifier,
    onChange: (Boolean) -> Unit,
    available: Boolean = true,
    handle: @Composable () -> Unit = {},
) {
    SegmentedListItem(
        checked = checked,
        onCheckedChange = onChange,
        enabled = available,
        modifier = modifier,
        shapes = ListItemDefaults.segmentedShapes(index, count),
        leadingContent = { Icon(feature.icon, null) },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                handle()
                AppSwitch(checked = checked, onCheckedChange = null, enabled = available)
            }
        },
    ) { Text(feature.label()) }
}
