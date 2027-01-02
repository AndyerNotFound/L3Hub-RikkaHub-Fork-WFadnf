package me.rerere.rikkahub.ui.pages.assistant.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.LookTop
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.pages.setting.SETTINGS_RAIL_ITEM_SPACING_DP
import me.rerere.rikkahub.ui.pages.setting.SETTINGS_RAIL_LIST_TOP_PADDING_DP
import me.rerere.rikkahub.ui.pages.setting.SettingsMenuRow

/** 打开菜单时由当前胶囊交给宿主，避免页面转场时两个助手互相覆盖分类和回调。 */
internal class AssistantSettingsMenu(
    val assistantName: String,
    val selectedTab: AssistantSettingsTab,
    val onSelectTab: (AssistantSettingsTab) -> Unit,
)

internal val LocalAssistantSettingsMenu = compositionLocalOf<AssistantSettingsMenu?> { null }

/** 仅绘制分类列表。独立和嵌套入口共用外层的同一张悬浮卡片、遮罩和返回处理。 */
@Composable
internal fun AssistantSettingsRail(
    selectedTab: AssistantSettingsTab,
    onSelectTab: (AssistantSettingsTab) -> Unit,
    onManage: (() -> Unit)?,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(top = SETTINGS_RAIL_LIST_TOP_PADDING_DP.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(SETTINGS_RAIL_ITEM_SPACING_DP.dp),
    ) {
        AssistantSettingsTab.entries.forEach { tab ->
            val selected = selectedTab == tab
            SettingsMenuRow(
                icon = tab.icon,
                label = tab.label(),
                isSelected = selected,
                modifier = if (selected) {
                    Modifier.background(MaterialTheme.colorScheme.secondaryContainer, CircleShape)
                } else {
                    Modifier
                },
                onClick = { onSelectTab(tab) },
            )
        }
        if (onManage != null) {
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            SettingsMenuRow(
                icon = HugeIcons.LookTop,
                label = stringResource(R.string.assistant_settings_manage),
                isSelected = false,
                onClick = onManage,
            )
        }
    }
}
