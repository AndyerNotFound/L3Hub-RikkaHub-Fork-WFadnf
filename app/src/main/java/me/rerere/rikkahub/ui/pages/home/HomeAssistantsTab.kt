package me.rerere.rikkahub.ui.pages.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.ui.components.ui.gridIconShape
import me.rerere.rikkahub.ui.pages.assistant.AssistantGrid
import me.rerere.rikkahub.utils.plus
import kotlin.uuid.Uuid

// 每个助手按 ID 固定分到一种形状，同一个助手在哪里看到都是同一个形状
internal fun Assistant.expressiveShape() = gridIconShape(id.hashCode())

/** IM 的两种布局共享滚动位置、标签选择和助手顺序。 */
@Composable
fun AssistantsTab(
    settings: Settings,
    gridState: LazyGridState,
    contentPadding: PaddingValues,
    onStartChat: (Assistant) -> Unit,
    onEdit: (Assistant, Boolean) -> Unit,
    onMove: (Uuid, Uuid, Set<Uuid>?) -> Unit,
) {
    // 存 tag 的字符串形式，rememberSaveable 才能直接保存
    var selectedTagIds by rememberSaveable { mutableStateOf(emptyList<String>()) }
    // 编辑助手时没人用的标签会被删掉，去掉已不存在的选中项，否则网格为空且可能没有筛选栏来取消
    LaunchedEffect(settings.assistantTags, settings.init) {
        if (settings.init) return@LaunchedEffect
        val validIds = settings.assistantTags.map { it.id.toString() }.toSet()
        if (selectedTagIds.any { it !in validIds }) selectedTagIds = selectedTagIds.filter { it in validIds }
    }
    val assistants = remember(settings.assistants, selectedTagIds) {
        settings.assistants.filterByTags(selectedTagIds)
    }

    val visibleIds = remember(assistants, selectedTagIds) {
        if (selectedTagIds.isEmpty()) null else assistants.mapTo(mutableSetOf()) { it.id }
    }
    val cards = settings.displaySetting.settingsCardLayout
    // 360dp 默认三列，每列 104dp。给像素取整留余量，大字时按比例增宽。
    val columns = if (cards) {
        GridCells.Adaptive(100.dp * LocalDensity.current.fontScale.coerceAtLeast(1f))
    } else {
        GridCells.Fixed(1)
    }
    AssistantGrid(
        assistants = assistants,
        state = gridState,
        columns = columns,
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding + PaddingValues(horizontal = 16.dp),
        onMove = { from, to -> onMove(from, to, visibleIds) },
        header = {
            if (settings.assistantTags.isNotEmpty()) {
                item(key = "tags", span = { GridItemSpan(maxLineSpan) }, contentType = "tags") {
                    AssistantTagFilter(
                        settings = settings,
                        selectedTagIds = selectedTagIds,
                        onChange = { selectedTagIds = it },
                    )
                }
            }
        },
    ) { assistant, dragModifier ->
        HomeAssistantItem(
            assistant = assistant,
            settings = settings,
            cardLayout = cards,
            onClick = { onStartChat(assistant) },
            onEdit = { onEdit(assistant, cards) },
            modifier = dragModifier,
        )
    }
}

/** 按标签筛选助手，[tagIds] 为空时不筛选 */
internal fun List<Assistant>.filterByTags(tagIds: List<String>): List<Assistant> {
    if (tagIds.isEmpty()) return this
    val selected = tagIds.map { Uuid.parseOrNull(it) ?: return emptyList() }
    return filter { it.tags.containsAll(selected) }
}

/** 助手标签筛选条：可多选，选中时按钮从胶囊变成圆角方形 */
@Composable
internal fun AssistantTagFilter(
    settings: Settings,
    selectedTagIds: List<String>,
    onChange: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
) {
    LazyRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = contentPadding,
    ) {
        items(settings.assistantTags, key = { it.id }) { tag ->
            val id = tag.id.toString()
            ToggleButton(
                checked = id in selectedTagIds,
                onCheckedChange = { checked ->
                    onChange(if (checked) selectedTagIds + id else selectedTagIds - id)
                },
            ) {
                Text(tag.name)
            }
        }
    }
}
