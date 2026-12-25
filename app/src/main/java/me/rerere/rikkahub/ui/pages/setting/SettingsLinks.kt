package me.rerere.rikkahub.ui.pages.setting

import androidx.annotation.StringRes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon

internal class SettingsLink(
    @StringRes val title: Int,
    val subtitle: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

@Composable
internal fun SettingsSection.iconColors(): Pair<Color, Color> = with(MaterialTheme.colorScheme) {
    when (this@iconColors) {
        SettingsSection.General, SettingsSection.About -> primaryContainer to onPrimaryContainer
        SettingsSection.Models -> tertiaryContainer to onTertiaryContainer
        SettingsSection.Data -> secondaryContainer to onSecondaryContainer
    }
}

@Composable
internal fun SettingsLinkGroup(
    vararg links: SettingsLink,
    @StringRes title: Int? = null,
    section: SettingsSection = SettingsSection.General,
) {
    val (background, foreground) = section.iconColors()
    CardGroup(title = if (title != null) ({ Text(stringResource(title)) }) else null) {
        links.forEach { link ->
            item(
                onClick = link.onClick,
                leadingContent = {
                    CardGroupIcon(link.icon, containerColor = background, contentColor = foreground)
                },
                headlineContent = { Text(stringResource(link.title)) },
                supportingContent = { Text(link.subtitle) },
            )
        }
    }
}
