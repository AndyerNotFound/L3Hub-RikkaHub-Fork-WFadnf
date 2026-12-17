package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import me.rerere.rikkahub.ui.components.fab.FabScaffold as Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.CloudServer
import me.rerere.hugeicons.stroke.Notification01
import me.rerere.hugeicons.stroke.PaintBoard
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.Sun01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.style.LargeFlexibleTopAppBar
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.plus

/**
 * 偏好设置：分类入口页。每一类点击后进入对应子页（多级设置）。
 */
@Composable
fun SettingPreferencesPage() {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val navController = LocalNavController.current

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = {
                    Text(stringResource(R.string.setting_page_preferences))
                },
                navigationIcon = {
                    BackButton()
                },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor
    ) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding + PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item("preferences") {
                SettingsLinkGroup(
                    SettingsLink(
                        R.string.setting_page_preferences_general,
                        stringResource(R.string.setting_page_preferences_general_desc),
                        HugeIcons.Settings03,
                    ) { navController.navigate(Screen.SettingPreferencesGeneral) },
                    SettingsLink(
                        R.string.setting_page_preferences_theme,
                        stringResource(R.string.setting_page_preferences_theme_desc),
                        HugeIcons.Sun01,
                    ) { navController.navigate(Screen.SettingPreferencesTheme) },
                    SettingsLink(
                        R.string.setting_page_preferences_ui,
                        stringResource(R.string.setting_page_preferences_ui_desc),
                        HugeIcons.PaintBoard,
                    ) { navController.navigate(Screen.SettingPreferencesUI) },
                    SettingsLink(
                        R.string.setting_page_preferences_notification,
                        stringResource(R.string.setting_page_preferences_notification_desc),
                        HugeIcons.Notification01,
                    ) { navController.navigate(Screen.SettingPreferencesNotification) },
                    SettingsLink(
                        R.string.setting_page_preferences_network,
                        stringResource(R.string.setting_page_preferences_network_desc),
                        HugeIcons.CloudServer,
                    ) { navController.navigate(Screen.SettingPreferencesNetwork) },
                )
            }
        }
    }
}
