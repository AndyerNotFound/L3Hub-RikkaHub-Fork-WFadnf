package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import me.rerere.rikkahub.R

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
    val logo = if (compact) 48.dp else 64.dp
    val groups = remember(model) { model.pianoGroups() }
    val highlight = colors.onSurface.copy(alpha = 0.28f)
    val keyWidth = if (compact) 4.dp else 6.dp
    PianoCardFrame(
        iconName = model.modelId,
        description = pianoDescription(model, groups),
        title = title,
        groupName = groupName,
        modifier = modifier,
        action = action,
        selected = selected,
        shape = shape,
        background = background,
        logo = logo,
        tailInset = (groups.pianoWidth(keyWidth.value) + 4).dp,
        drawAttributes = keys@{
            val width = groups.pianoWidth(keyWidth.value)
            val unit = minOf(1.dp.toPx(), (size.width - logo.toPx()).coerceAtLeast(0f) / width)
            if (unit <= 0f) return@keys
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
        subtitle = subtitle,
        tail = tail,
    )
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
