package me.rerere.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.svg.css
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.Tick01
import me.rerere.rikkahub.ui.components.ui.ActionMenuItemShapes
import me.rerere.rikkahub.ui.components.ui.AnchoredActionMenu
import me.rerere.rikkahub.ui.components.ui.CardGroupScope
import me.rerere.rikkahub.ui.theme.motionFastFloatAsState
import me.rerere.rikkahub.utils.toCssHex

internal fun CardGroupScope.providerTypeItem(
    options: List<ProviderEditorType>,
    selected: ProviderEditorType,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSelect: (ProviderEditorType) -> Unit,
) = item(
    onClick = { onExpandedChange(true) },
    modifier = Modifier.semantics { role = Role.DropdownList },
    leadingContent = { ProviderTypeIcon(selected) },
    headlineContent = { Text(selected.displayName) },
    trailingContent = {
        val rotation by motionFastFloatAsState(if (expanded) 180f else 0f, label = "Provider type arrow")
        Box {
            Icon(HugeIcons.ArrowDown01, contentDescription = null, modifier = Modifier.rotate(rotation))
            if (expanded) {
                ProviderTypeMenu(options, selected, onDismiss = { onExpandedChange(false) }, onSelect = onSelect)
            }
        }
    },
)

@Composable
private fun ProviderTypeMenu(
    options: List<ProviderEditorType>,
    selected: ProviderEditorType,
    onDismiss: () -> Unit,
    onSelect: (ProviderEditorType) -> Unit,
) {
    AnchoredActionMenu(onDismissRequest = onDismiss) { runAfterDismiss ->
        val colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            selectedContainerColor = Color.Transparent,
            selectedContentColor = MaterialTheme.colorScheme.primary,
            selectedTrailingContentColor = MaterialTheme.colorScheme.primary,
        )
        Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
            options.forEach { type ->
                val isSelected = type == selected
                ListItem(
                    selected = isSelected,
                    onClick = { runAfterDismiss { if (!isSelected) onSelect(type) } },
                    modifier = Modifier.fillMaxWidth(),
                    shapes = ActionMenuItemShapes,
                    colors = colors,
                    leadingContent = { ProviderTypeIcon(type) },
                    trailingContent = if (isSelected) ({ Icon(HugeIcons.Tick01, null) }) else null,
                ) {
                    Text(type.displayName)
                }
            }
        }
    }
}

@Composable
internal fun ProviderTypeIcon(type: ProviderEditorType, contentDescription: String? = null) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val request = remember(context, type, colors.onSurface, colors.inverseOnSurface) {
        val ink = colors.onSurface.toCssHex()
        val (asset, style) = when (type) {
            ProviderEditorType.OPENAI -> "openai.svg" to "fill: $ink;"
            // 反色图标不铺底，用细描边让浅色和深色主题下的轮廓都清晰。
            ProviderEditorType.RESPONSE -> "openai.svg" to
                "fill: ${colors.inverseOnSurface.toCssHex()}; stroke: $ink; stroke-width: 0.6; stroke-linejoin: round;"
            ProviderEditorType.CLAUDE -> "claude-color.svg" to null
            ProviderEditorType.GOOGLE -> "google-color.svg" to null
        }
        val builder = ImageRequest.Builder(context)
            .data("file:///android_asset/icons/$asset")
            .crossfade(false)
        if (style != null) {
            // OpenAI 和 Responses 共用资源，但不能共用着色缓存。
            builder.css("path { $style }").memoryCacheKey("provider-type:$asset:$style")
        }
        builder.build()
    }
    AsyncImage(model = request, contentDescription = contentDescription, modifier = Modifier.size(24.dp))
}
