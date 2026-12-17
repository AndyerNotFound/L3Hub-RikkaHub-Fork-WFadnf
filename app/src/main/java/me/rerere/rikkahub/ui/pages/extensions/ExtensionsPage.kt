package me.rerere.rikkahub.ui.pages.extensions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.LargeFlexibleTopAppBar
import me.rerere.rikkahub.ui.components.fab.FabScaffold as Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Book03
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.hugeicons.stroke.Puzzle
import me.rerere.hugeicons.stroke.Zap
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.pages.setting.SettingsLink
import me.rerere.rikkahub.ui.pages.setting.SettingsLinkGroup
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.plus

@Composable
fun ExtensionsPage() {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val navController = LocalNavController.current

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.extensions_page_title)) },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = innerPadding + PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                SettingsLinkGroup(
                    SettingsLink(
                        R.string.assistant_page_quick_messages,
                        stringResource(R.string.extensions_page_quick_messages_desc),
                        HugeIcons.Zap,
                    ) { navController.navigate(Screen.QuickMessages) },
                    SettingsLink(
                        R.string.extensions_page_prompts,
                        stringResource(R.string.extensions_page_prompts_desc),
                        HugeIcons.Book03,
                    ) { navController.navigate(Screen.Prompts) },
                    SettingsLink(
                        R.string.extensions_page_agent_skills,
                        stringResource(R.string.extensions_page_agent_skills_desc),
                        HugeIcons.Puzzle,
                    ) { navController.navigate(Screen.Skills) },
                    SettingsLink(
                        R.string.extensions_page_workspace,
                        stringResource(R.string.extensions_page_workspace_desc),
                        HugeIcons.Folder01,
                    ) { navController.navigate(Screen.Workspaces) },
                    title = R.string.extensions_page_section_extensions,
                )
            }
        }
    }
}
