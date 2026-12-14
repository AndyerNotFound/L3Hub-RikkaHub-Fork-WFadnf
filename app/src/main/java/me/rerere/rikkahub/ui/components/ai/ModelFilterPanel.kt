package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.ProviderSetting
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowLeft01
import me.rerere.hugeicons.stroke.Settings02
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.ui.AutoAIIcon

@Composable
internal fun ModelFilterPanel(
    providers: List<ProviderSetting>,
    assignments: Map<String, String>,
    maximum: Int,
    filters: ModelFilters,
    onChange: (ModelFilters) -> Unit,
    count: Int,
    onClose: () -> Unit,
    onOpenProvider: (ProviderSetting) -> Unit,
    onOpenProviderSettings: () -> Unit,
) {
    // ModelListState 已按设置页顺序排列，未分组在最后。
    val sections = remember(providers, assignments) { providers.groupBy { assignments[it.id.toString()] } }
    val collapsed = remember { mutableStateMapOf<String?, Boolean>() }
    val grid = rememberLazyGridState()
    Column(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(HugeIcons.ArrowLeft01, stringResource(R.string.back)) }
            Text(stringResource(R.string.model_list_filters), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = onOpenProviderSettings) {
                Icon(HugeIcons.Settings02, stringResource(R.string.setting_provider_page_title))
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            state = grid,
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            sections.forEach { (group, members) ->
                val folded = collapsed[group] == true
                item(key = if (group == null) "none" else "group:$group", span = { GridItemSpan(maxLineSpan) }) {
                    ProviderGroupHeader(group, members.size, folded, Modifier.fillMaxWidth()) {
                        collapsed[group] = !folded
                    }
                }
                if (!folded) {
                    items(members, key = { it.id.toString() }) { provider ->
                        FilterProviderCard(
                            provider, maximum, provider.id in filters.providers,
                            onClick = { onChange(filters.toggleProvider(provider.id)) },
                            onLongClick = { onOpenProvider(provider) },
                        )
                    }
                }
            }
            item(key = "attributes", span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    FilterSection(R.string.model_list_favorite) {
                        Choice(filters.favoritesOnly, stringResource(R.string.model_list_favorite)) {
                            onChange(filters.copy(favoritesOnly = !filters.favoritesOnly))
                        }
                    }
                    FilterSection(R.string.setting_provider_page_abilities) {
                        for (ability in ModelAbility.entries) {
                            val label = when (ability) {
                                ModelAbility.REASONING -> R.string.setting_provider_page_reasoning
                                ModelAbility.TOOL -> R.string.setting_provider_page_tool
                            }
                            Choice(ability in filters.abilities, stringResource(label)) {
                                onChange(filters.copy(abilities = filters.abilities.toggled(ability)))
                            }
                        }
                    }
                    Modalities(R.string.setting_provider_page_input_modality, filters.inputs) {
                        onChange(filters.copy(inputs = it))
                    }
                    Modalities(R.string.setting_provider_page_output_modality, filters.outputs) {
                        onChange(filters.copy(outputs = it))
                    }
                    FilterSection(R.string.setting_provider_page_context_length) {
                        for (k in listOf(32, 128, 200, 1000)) {
                            val selected = filters.minimumContext == k * 1000
                            Choice(selected, if (k == 1000) "≥ 1M" else "≥ ${k}K") {
                                onChange(filters.copy(minimumContext = if (selected) 0 else k * 1000))
                            }
                        }
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { onChange(ModelFilters()) }) { Text(stringResource(R.string.model_list_clear_filters)) }
            Button(onClick = onClose, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.model_list_results, count))
            }
        }
    }
}

@Composable
private fun FilterProviderCard(
    provider: ProviderSetting,
    maximum: Int,
    checked: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val fraction = modelBandFraction(provider.models.size, maximum)
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (checked) colors.primaryContainer else colors.surface,
        contentColor = if (checked) colors.onPrimaryContainer else colors.onSurface,
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(min = 76.dp)
                .semantics { selected = checked }
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .drawBehind {
                    val stripe = 4.dp.toPx()
                    val band = 16.dp.toPx() * fraction
                    val end = size.width - stripe
                    drawRect(Color(0xFF90CAF9), Offset(end - band, 0f), Size(band, size.height))
                    drawRect(PianoTone.GREEN.color, Offset(end, 0f), Size(stripe, size.height))
                }.padding(start = 4.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        ) {
            AutoAIIcon(provider.name, Modifier.size(28.dp), color = Color.Transparent)
            Text(provider.name, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun FilterSection(title: Int, content: @Composable () -> Unit) {
    Text(stringResource(title), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { content() }
}

@Composable
private fun Modalities(title: Int, values: Set<Modality>, onChange: (Set<Modality>) -> Unit) {
    FilterSection(title) {
        for (value in Modality.entries) {
            val label = when (value) {
                Modality.TEXT -> R.string.setting_provider_page_text
                Modality.IMAGE -> R.string.setting_provider_page_image
                Modality.VIDEO -> R.string.video
                Modality.AUDIO -> R.string.audio
            }
            Choice(value in values, stringResource(label)) { onChange(values.toggled(value)) }
        }
    }
}

@Composable
private fun Choice(checked: Boolean, text: String, onClick: () -> Unit) {
    FilterChip(selected = checked, onClick = onClick, label = { Text(text) })
}
