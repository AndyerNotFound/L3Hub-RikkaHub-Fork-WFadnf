package me.rerere.rikkahub.ui.pages.setting

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.GridCardGap
import me.rerere.rikkahub.ui.theme.LocalSettingsCards

// 首页与助手管理页共用。两侧各留 16dp、列间留 8dp，312dp 起两列、456dp 起三列。
internal val SettingsGridColumns = GridCells.Adaptive(136.dp)

internal class SettingsLink(
    @StringRes val title: Int,
    val subtitle: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

/** 小型入口组嵌在原有滚动容器内，按首页的实际像素宽度算列数，不嵌套纵向滚动。 */
@Composable
internal fun SettingsInlineGrid(count: Int, content: @Composable (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        val density = LocalDensity.current
        val columns = if (!constraints.hasBoundedWidth) 1 else with(SettingsGridColumns) {
            with(density) { calculateCrossAxisCellSizes(width, GridCardGap.roundToPx()).size }
        }
        Column(verticalArrangement = Arrangement.spacedBy(GridCardGap)) {
            for (start in 0 until count step columns) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GridCardGap)) {
                    repeat(columns) { offset ->
                        val index = start + offset
                        if (index < count) {
                            Box(Modifier.weight(1f)) { content(index) }
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SettingsLinkGroup(
    vararg links: SettingsLink,
    @StringRes title: Int? = null,
    section: SettingsSection = SettingsSection.General,
    shapeOffset: Int = 0,
) {
    if (LocalSettingsCards.current) {
        Column(verticalArrangement = Arrangement.spacedBy(GridCardGap)) {
            if (title != null) SettingsSectionHeader(title)
            SettingsInlineGrid(links.size) { index ->
                val link = links[index]
                SettingsGridCard(section, shapeOffset + index, link.title, link.icon, link.subtitle, link.onClick)
            }
        }
    } else {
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
}
