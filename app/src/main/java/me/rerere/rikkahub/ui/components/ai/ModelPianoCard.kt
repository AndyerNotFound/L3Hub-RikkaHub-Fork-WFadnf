package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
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
    compact: Boolean = false,
    selected: Boolean = false,
    shape: Shape = MaterialTheme.shapes.medium,
    background: Color = MaterialTheme.colorScheme.surface,
    subtitle: (@Composable () -> Unit)? = null,
    tail: @Composable RowScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val fill = if (selected) colors.primaryContainer else background
    val foreground = if (selected) colors.onPrimaryContainer else colors.onSurface
    val plate = Modifier
        .background(lerp(fill, foreground, 0.075f).copy(alpha = 0.90f), RoundedCornerShape(6.dp))
        .padding(horizontal = 6.dp, vertical = 1.dp)
    val logo = if (compact) 48.dp else 64.dp
    val groups = remember(model) { model.pianoGroups() }
    val description = pianoDescription(model, groups)
    val highlight = colors.onSurface.copy(alpha = 0.28f)
    val keyWidth = if (compact) 4.dp else 6.dp
    Surface(
        modifier = modifier,
        shape = shape,
        color = Color.Transparent,
        contentColor = foreground,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().drawWithCache {
                val end = logo.toPx()
                val gradient = Brush.horizontalGradient(
                    colors = listOf(fill.copy(alpha = 0f), fill),
                    startX = if (layoutDirection == LayoutDirection.Ltr) end * 0.35f else size.width - end * 0.35f,
                    endX = if (layoutDirection == LayoutDirection.Ltr) end else size.width - end,
                )
                onDrawBehind { drawRect(gradient) }
            }.padding(end = 4.dp),
        ) {
            Row(
                modifier = Modifier.weight(1f).then(action)
                    .semantics { this.selected = selected }
                    .drawBehind {
                        // 与文字共享整块空间，按正文实际高度绘制，不占排版宽度。
                        val width = groups.pianoWidth(keyWidth.value)
                        val unit = minOf(1.dp.toPx(), (size.width - logo.toPx()).coerceAtLeast(0f) / width)
                        if (unit <= 0f) return@drawBehind
                        var x = if (layoutDirection == LayoutDirection.Ltr) size.width - width * unit else 0f
                        for (group in groups) {
                            if (group.isEmpty()) continue
                            for (key in group) {
                                val pos = Offset(x, 0f)
                                val extent = Size(keyWidth.value * unit, size.height)
                                val tone = key.tone
                                val neutral = tone == PianoTone.WHITE || tone == PianoTone.BLACK
                                drawRect(tone.color, pos, extent, alpha = if (neutral) 0.68f else 0.85f)
                                if (neutral) drawRect(highlight, pos, extent, style = Stroke(1f))
                                x += (keyWidth.value + 1) * unit
                            }
                            x += 3 * unit
                        }
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AutoAIIcon(
                    name = model.modelId,
                    modifier = Modifier.size(logo).semantics { contentDescription = description },
                    color = Color.Transparent,
                )
                Column(
                    modifier = Modifier.weight(1f).padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        modifier = plate,
                        text = title.ifBlank { model.modelId },
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!groupName.isNullOrBlank()) {
                        Text(
                            modifier = plate,
                            text = groupName,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (subtitle != null) {
                        Box(modifier = plate) { subtitle() }
                    }
                }
            }
            tail()
        }
    }
}

@Composable
private fun pianoDescription(model: Model, groups: List<List<PianoKey>>): String {
    val labels = mutableListOf<String>()
    val provider = model.providerOverwrite
    if (provider != null) {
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
