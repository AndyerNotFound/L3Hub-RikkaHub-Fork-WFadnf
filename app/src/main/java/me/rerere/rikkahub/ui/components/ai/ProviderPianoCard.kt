package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import me.rerere.ai.provider.ProviderSetting
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.ui.ProviderAvatar
import me.rerere.rikkahub.ui.theme.LocalUiSlots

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
    showGroup: Boolean = true,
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
    val detail = if (showGroup) {
        (group ?: stringResource(R.string.setting_provider_group_none)) + " · " + count
    } else {
        count
    }
    val stripe = 8.dp
    val band = 48.dp * fraction
    PianoCardFrame(
        icon = { ProviderAvatar(provider, it, color = Color.Transparent) },
        description = status,
        title = provider.name,
        groupName = detail,
        modifier = modifier,
        action = Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick),
        selected = selected,
        shape = MaterialTheme.shapes.medium,
        background = LocalUiSlots.current.card,
        tailInset = stripe + band + 4.dp,
        drawAttributes = {
            val ltr = layoutDirection == LayoutDirection.Ltr
            val statusX = if (ltr) size.width - stripe.toPx() else 0f
            val bandX = if (ltr) statusX - band.toPx() else stripe.toPx()
            drawRect(Color(0xFF90CAF9), Offset(bandX, 0f), Size(band.toPx(), size.height), alpha = 0.76f)
            drawRect(statusColor, Offset(statusX, 0f), Size(stripe.toPx(), size.height))
        },
        subtitle = subtitle,
        tail = tail,
    )
}
