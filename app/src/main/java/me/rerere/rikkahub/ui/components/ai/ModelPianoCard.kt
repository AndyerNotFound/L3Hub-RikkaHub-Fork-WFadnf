package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.ui.AutoAIIcon

@Composable
internal fun ModelPianoCard(
    model: Model,
    title: String,
    groupName: String?,
    modifier: Modifier = Modifier,
    action: Modifier = Modifier,
    provider: ProviderSetting? = null,
    providerName: String? = null,
    selected: Boolean = false,
    background: Color = MaterialTheme.colorScheme.surface,
    tail: @Composable RowScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val effectiveProvider = model.providerOverwrite ?: provider
    val groups = remember(model, effectiveProvider) { model.pianoGroups(effectiveProvider) }
    val description = pianoDescription(effectiveProvider, groups)
    val keyWidth = 4.dp
    val width = groups.pianoWidth(keyWidth.value)
    val inset = width.coerceAtMost(32f).dp
    val detail = modelCardDetail(providerName, groupName)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) colors.primaryContainer else background,
        contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().then(action).heightIn(min = 56.dp)
                .semantics { this.selected = selected }
                .drawBehind {
                    val unit = inset.toPx() / width
                    var x = if (layoutDirection == LayoutDirection.Ltr) size.width - width * unit else 0f
                    for (group in groups) {
                        if (group.isEmpty()) continue
                        for (key in group) {
                            val pos = Offset(x, 0f)
                            val extent = Size(keyWidth.value * unit, size.height)
                            val tone = key.tone
                            val neutral = tone == PianoTone.WHITE || tone == PianoTone.BLACK
                            drawRect(tone.color, pos, extent, alpha = if (neutral) 0.68f else 0.85f)
                            x += (keyWidth.value + 1) * unit
                        }
                        x += 3 * unit
                    }
                }
                .padding(start = 8.dp),
        ) {
            AutoAIIcon(
                name = model.modelId,
                modifier = Modifier.size(32.dp).semantics { contentDescription = description },
                color = Color.Transparent,
            )
            Column(Modifier.weight(1f).padding(start = 8.dp, top = 4.dp, bottom = 4.dp)) {
                Text(
                    text = title.ifBlank { model.modelId },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (detail.isNotEmpty()) {
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            // 操作区与底层色条共用宽度；没有按钮时也避免文字压住色条。
            Row(
                modifier = Modifier.widthIn(min = inset + 4.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
                content = tail,
            )
        }
    }
}

internal fun modelCardDetail(providerName: String?, groupName: String?): String =
    listOfNotNull(providerName, groupName).filter { it.isNotBlank() }.distinct().joinToString(" · ")

@Composable
private fun pianoDescription(provider: ProviderSetting?, groups: List<List<PianoKey>>): String {
    val labels = mutableListOf<String>()
    if (provider != null && groups.first().isNotEmpty()) {
        labels += if (provider is ProviderSetting.OpenAI && provider.useResponseApi) "Responses" else provider.name
    }
    for (i in 1..4) {
        val names = mutableListOf<String>()
        for (key in groups[i]) names += stringResource(key.label)
        if (names.isEmpty()) continue
        val prefix = when (i) {
            2 -> stringResource(R.string.setting_provider_page_input_modality) + ": "
            3 -> stringResource(R.string.setting_provider_page_output_modality) + ": "
            else -> ""
        }
        labels += prefix + names.joinToString()
    }
    return labels.joinToString()
}
