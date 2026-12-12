package me.rerere.rikkahub.ui.components.richtext

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import me.rerere.ui.charts.ChartCard
import me.rerere.ui.charts.ChartSpec

@Composable
internal fun richContentHeaderColor(): Color = MaterialTheme.colorScheme.surfaceContainerHighest

@Composable
internal fun Modifier.richContentFrame(): Modifier {
    val scheme = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    return border(1.dp, scheme.outlineVariant, shape).clip(shape).background(scheme.surfaceContainer)
}

@Composable
internal fun RichChartCard(spec: ChartSpec, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    ChartCard(
        spec = spec,
        modifier = modifier,
        containerColor = scheme.surface,
        border = BorderStroke(1.dp, scheme.outlineVariant),
    )
}
