package me.rerere.rikkahub.ui.pages.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.uuid.Uuid
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.ui.components.ui.gridIconShape

// 同一个助手在列表、选择器里的形状保持稳定。
internal fun Assistant.expressiveShape() = gridIconShape(id.hashCode())

/** 按标签筛选助手；多个标签采用 AND 语义，空集合不过滤。 */
internal fun List<Assistant>.filterByTags(tagIds: List<String>): List<Assistant> {
    if (tagIds.isEmpty()) return this
    val selected = tagIds.map { Uuid.parseOrNull(it) ?: return emptyList() }
    return filter { it.tags.containsAll(selected) }
}

/** 助手标签筛选条：可多选。 */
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
