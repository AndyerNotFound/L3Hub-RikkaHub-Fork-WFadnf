package me.rerere.rikkahub.ui.pages.setting

import android.view.View
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.ui.components.ui.ExpressiveGridCard
import me.rerere.rikkahub.ui.components.ui.gridIconShape
import me.rerere.rikkahub.ui.components.ui.settingsCardBorder

@Composable
internal fun SettingsSection.iconColors(): Pair<Color, Color> = with(MaterialTheme.colorScheme) {
    when (this@iconColors) {
        SettingsSection.General, SettingsSection.About -> primaryContainer to onPrimaryContainer
        SettingsSection.Models -> tertiaryContainer to onTertiaryContainer
        SettingsSection.Data -> secondaryContainer to onSecondaryContainer
    }
}

@Composable
internal fun SettingsSectionHeader(@StringRes title: Int, actions: @Composable () -> Unit = {}) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp).heightIn(min = 32.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(title),
            style = MaterialTheme.typography.titleSmallEmphasized,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        actions()
    }
}

@Composable
internal fun SettingsGridCard(
    entry: SettingsEntry,
    icon: ImageVector,
    subtitle: String,
    onClick: (View?) -> Unit,
) {
    val content: @Composable () -> Unit = {
        SettingsGridCardContent(entry.section, entry.ordinal, entry.title, icon, subtitle)
    }
    if (entry.screen == null) {
        ExpressiveGridCard(onClick = { onClick(null) }, border = settingsCardBorder(), content = content)
    } else {
        SettingsCardSource(
            transitionName = entry.transitionName,
            label = "${stringResource(entry.title)}, $subtitle",
            onClick = onClick,
            content = content,
        )
    }
}

// 子页在已有导航栈内下钻，只复用卡片本身，不为每张卡额外创建 AndroidView。
@Composable
internal fun SettingsGridCard(
    section: SettingsSection,
    shapeIndex: Int,
    @StringRes title: Int,
    icon: ImageVector,
    subtitle: String,
    onClick: () -> Unit,
) {
    ExpressiveGridCard(onClick = onClick, border = settingsCardBorder()) {
        SettingsGridCardContent(section, shapeIndex, title, icon, subtitle)
    }
}

@Composable
private fun SettingsGridCardContent(
    section: SettingsSection,
    shapeIndex: Int,
    @StringRes title: Int,
    icon: ImageVector,
    subtitle: String,
) {
    val (background, foreground) = section.iconColors()
    val titleStyle = MaterialTheme.typography.titleMediumEmphasized
    val labelStyle = MaterialTheme.typography.labelMedium
    // 为标题、说明各预留两行，跟随系统字号；字体实际更高时允许继续撑开。
    val textHeight = with(LocalDensity.current) {
        titleStyle.lineHeight.toDp() * 2 + labelStyle.lineHeight.toDp() * 2 + 4.dp
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(72.dp).background(background, gridIconShape(shapeIndex).toShape()),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(32.dp), tint = foreground)
        }
        Spacer(Modifier.height(12.dp))
        Column(
            modifier = Modifier.heightIn(min = textHeight),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            Text(
                text = stringResource(title),
                style = titleStyle,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            Text(
                text = subtitle,
                style = labelStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}
