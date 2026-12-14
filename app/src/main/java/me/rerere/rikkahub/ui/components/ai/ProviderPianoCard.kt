package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.rerere.ai.provider.ProviderSetting
import me.rerere.rikkahub.R

internal val ProviderLogoSize = 64.dp

internal fun List<ProviderSetting>.maxEnabledModels(): Int =
    maxOfOrNull { if (it.enabled) it.models.size else 0 } ?: 0

internal fun modelBandFraction(count: Int, maximum: Int): Float =
    if (maximum <= 0) 0f else 0.5f * count.coerceIn(0, maximum) / maximum

@Composable
internal fun ProviderPianoCard(
    provider: ProviderSetting,
    group: String?,
    maximum: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    subtitle: (@Composable () -> Unit)? = null,
    tail: (@Composable RowScope.() -> Unit)? = null,
) {
    val count = stringResource(R.string.setting_provider_page_model_count, provider.models.size)
    val status = stringResource(
        if (provider.enabled) R.string.setting_provider_page_enabled else R.string.setting_provider_page_disabled,
    )
    val fraction = modelBandFraction(provider.models.size, maximum)
    val statusColor = if (provider.enabled) PianoTone.GREEN.color else Color(0xFFE53935)
    PianoCardFrame(
        iconName = provider.name,
        description = status,
        title = provider.name,
        groupName = (group ?: stringResource(R.string.setting_provider_group_none)) + " · " + count,
        modifier = modifier,
        action = Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick),
        selected = selected,
        shape = RoundedCornerShape(20.dp),
        background = MaterialTheme.colorScheme.surfaceContainerHigh,
        logo = ProviderLogoSize,
        drawAttributes = {
            val stripe = 6.dp.toPx()
            val right = size.width - stripe
            val band = size.width * fraction
            drawRect(Color(0xFF90CAF9), Offset(right - band, 0f), Size(band, size.height), alpha = 0.76f)
            drawRect(statusColor, Offset(right, 0f), Size(stripe, size.height))
        },
        subtitle = subtitle,
        tail = tail,
    )
}
