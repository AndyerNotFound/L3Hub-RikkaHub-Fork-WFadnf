package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import me.rerere.rikkahub.ui.components.fab.FabScaffold as Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Colors
import me.rerere.hugeicons.stroke.PaintBoard
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupScope
import me.rerere.rikkahub.ui.components.ui.GridCardGap
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.hooks.rememberAmoledDarkMode
import me.rerere.rikkahub.ui.style.LargeFlexibleTopAppBar
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.LocalSettingsCards
import me.rerere.rikkahub.ui.theme.adaptiveHorizontalPadding
import org.koin.androidx.compose.koinViewModel

@Composable
fun SettingPreferencesThemePage(embedded: Boolean = false, vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    var amoledDarkMode by rememberAmoledDarkMode()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val navController = LocalNavController.current
    val cards = LocalSettingsCards.current

    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // 横向内距 16dp；全宽模式下改为只让出刘海安全区
                .adaptiveHorizontalPadding(16.dp)
                .padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(if (cards) GridCardGap else 16.dp),
        ) {
            val dynamicColorItem: CardGroupScope.() -> Unit = {
                switchItem(
                    checked = settings.dynamicColor,
                    onCheckedChange = { vm.updateSettings { latest -> latest.copy(dynamicColor = it) } },
                    supportingContent = { Text(stringResource(R.string.setting_page_dynamic_color_desc)) },
                    headlineContent = { Text(stringResource(R.string.setting_page_dynamic_color)) },
                )
            }
            val amoledItem: CardGroupScope.() -> Unit = {
                switchItem(
                    checked = amoledDarkMode,
                    onCheckedChange = { amoledDarkMode = it },
                    supportingContent = { Text(stringResource(R.string.setting_display_page_amoled_dark_mode_desc)) },
                    headlineContent = { Text(stringResource(R.string.setting_display_page_amoled_dark_mode_title)) },
                )
            }
            val links = arrayOf(
                SettingsLink(
                    R.string.setting_page_theme_setting,
                    stringResource(R.string.setting_page_theme_setting_desc),
                    HugeIcons.PaintBoard,
                ) { navController.navigate(Screen.SettingTheme) },
                SettingsLink(
                    R.string.setting_page_palette,
                    stringResource(R.string.setting_page_palette_desc),
                    HugeIcons.Colors,
                ) { navController.navigate(Screen.SettingPalette) },
            )
            if (cards) {
                CardGroup(content = dynamicColorItem)
                SettingsLinkGroup(*links)
                CardGroup(content = amoledItem)
            } else {
                CardGroup {
                    dynamicColorItem()
                    links.forEach { link ->
                        item(
                            onClick = link.onClick,
                            headlineContent = { Text(stringResource(link.title)) },
                            supportingContent = { Text(link.subtitle) },
                            trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = null) },
                        )
                    }
                    amoledItem()
                }
            }
            LauncherIconPicker()
        }
    }
    if (embedded) {
        content()
    } else {
        Scaffold(
            topBar = {
                LargeFlexibleTopAppBar(
                    title = {
                        Text(stringResource(R.string.setting_page_preferences_theme))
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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(contentPadding),
            ) {
                content()
            }
        }
    }
}
