package me.rerere.rikkahub.ui.pages.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.ui.components.ui.GridCardGap
import me.rerere.rikkahub.ui.components.ui.longPressReorder
import me.rerere.rikkahub.ui.pages.setting.SettingsGridColumns
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.ScrollMoveMode
import sh.calvin.reorderable.rememberReorderableLazyGridState
import kotlin.uuid.Uuid

/** 两种布局共用滚动位置、筛选规则和插入式排序。 */
@Composable
internal fun AssistantGrid(
    assistants: List<Assistant>,
    cardLayout: Boolean,
    searchQuery: String,
    selectedTagIds: Set<Uuid>,
    onMove: (Uuid, Uuid) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (Assistant, Modifier) -> Unit,
) {
    val filtering = selectedTagIds.isNotEmpty() || searchQuery.isNotBlank()
    val visible = remember(assistants, selectedTagIds, searchQuery) {
        if (!filtering) assistants else assistants.filter { assistant ->
            (searchQuery.isBlank() || assistant.name.contains(searchQuery, ignoreCase = true)) &&
                (selectedTagIds.isEmpty() || assistant.tags.any { it in selectedTagIds })
        }
    }
    val state = rememberLazyGridState()
    val reorder = rememberReorderableLazyGridState(
        lazyGridState = state,
        scrollMoveMode = ScrollMoveMode.INSERT,
    ) { from, to ->
        // 手势中途也可能切换筛选，不能拿局部下标写回完整列表。
        if (!filtering) onMove(from.key as Uuid, to.key as Uuid)
    }
    LazyVerticalGrid(
        columns = if (cardLayout) SettingsGridColumns else GridCells.Fixed(1),
        state = state,
        modifier = modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(GridCardGap),
        verticalArrangement = Arrangement.spacedBy(GridCardGap),
    ) {
        items(visible, key = { it.id }) { assistant ->
            ReorderableItem(
                state = reorder,
                key = assistant.id,
                enabled = !filtering,
                animateItemModifier = if (LocalAnimationsEnabled.current) Modifier.animateItem() else Modifier,
            ) { dragging ->
                content(assistant, longPressReorder(dragging, enabled = !filtering))
            }
        }
    }
}
