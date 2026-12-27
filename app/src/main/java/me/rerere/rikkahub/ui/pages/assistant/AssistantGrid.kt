package me.rerere.rikkahub.ui.pages.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.ui.components.dock.PageDockClearance
import me.rerere.rikkahub.ui.components.ui.GridCardGap
import me.rerere.rikkahub.ui.components.ui.longPressReorder
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.ScrollMoveMode
import sh.calvin.reorderable.rememberReorderableLazyGridState
import kotlin.uuid.Uuid

/** 管理页始终用单列，搜索或筛选标签时维持原有的禁用排序行为。 */
@Composable
internal fun AssistantManagementList(
    assistants: List<Assistant>,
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
                assistant.tags.containsAll(selectedTagIds)
        }
    }
    AssistantGrid(
        assistants = visible,
        columns = GridCells.Fixed(1),
        state = rememberLazyGridState(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp + PageDockClearance),
        onMove = onMove,
        modifier = modifier,
        reorderEnabled = !filtering,
        content = content,
    )
}

/** IM 和管理页共用稳定的助手 ID，标题、筛选栏等非助手项不参与拖排。 */
@Composable
internal fun AssistantGrid(
    assistants: List<Assistant>,
    columns: GridCells,
    state: LazyGridState,
    contentPadding: PaddingValues,
    onMove: (Uuid, Uuid) -> Unit,
    modifier: Modifier = Modifier,
    reorderEnabled: Boolean = true,
    itemGap: Dp = GridCardGap,
    header: LazyGridScope.() -> Unit = {},
    content: @Composable (Assistant, Modifier) -> Unit,
) {
    val canReorder = reorderEnabled && assistants.size > 1
    val reorder = rememberReorderableLazyGridState(
        lazyGridState = state,
        scrollThresholdPadding = contentPadding,
        scrollMoveMode = ScrollMoveMode.INSERT,
    ) { from, to ->
        val source = from.key as? Uuid
        val target = to.key as? Uuid
        if (canReorder && source != null && target != null) onMove(source, target)
    }
    LazyVerticalGrid(
        columns = columns,
        state = state,
        modifier = modifier,
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(itemGap),
        verticalArrangement = Arrangement.spacedBy(itemGap),
    ) {
        header()
        items(assistants, key = { it.id }) { assistant ->
            ReorderableItem(
                state = reorder,
                key = assistant.id,
                enabled = canReorder,
                animateItemModifier = if (LocalAnimationsEnabled.current) Modifier.animateItem() else Modifier,
            ) { dragging ->
                content(assistant, longPressReorder(dragging, enabled = canReorder))
            }
        }
    }
}
