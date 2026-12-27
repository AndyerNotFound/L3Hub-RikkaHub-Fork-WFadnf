package me.rerere.rikkahub.ui.pages.assistant.detail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItemDefaults
import me.rerere.rikkahub.ui.components.dock.PageDockClearance
import me.rerere.rikkahub.ui.components.dock.DockScaffold as Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.McpServer
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.components.ai.ExtensionEmptyState
import me.rerere.rikkahub.ui.components.ai.McpPicker
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun AssistantMcpPage(id: String, embedded: Boolean = false) {
    val vm: AssistantDetailVM = koinViewModel(
        key = "assistant-detail-$id",
        parameters = {
            parametersOf(id)
        }
    )
    val assistant by vm.assistant.collectAsStateWithLifecycle()
    val mcpServerConfigs by vm.mcpServerConfigs.collectAsStateWithLifecycle()
    val navController = LocalNavController.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val content: @Composable (PaddingValues) -> Unit = { contentPadding ->
        if (mcpServerConfigs.none { it.commonOptions.enable }) {
            Box(modifier = Modifier.fillMaxSize().padding(contentPadding)) {
                ExtensionEmptyState(
                    message = stringResource(R.string.setting_mcp_page_no_mcp_servers_found),
                    buttonText = stringResource(R.string.mcp_picker_title),
                    onAction = { navController.navigate(Screen.SettingMcp) },
                    icon = HugeIcons.McpServer,
                )
            }
        } else {
            val layoutDirection = LocalLayoutDirection.current
            McpPicker(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = contentPadding.calculateStartPadding(layoutDirection) + 16.dp,
                    top = contentPadding.calculateTopPadding(),
                    end = contentPadding.calculateEndPadding(layoutDirection) + 16.dp,
                    bottom = contentPadding.calculateBottomPadding() + 16.dp,
                ),
                colors = ListItemDefaults.segmentedColors(
                    containerColor = CustomColors.listItemColors.containerColor,
                ),
                assistant = assistant,
                servers = mcpServerConfigs,
                onUpdateAssistant = { vm.update(it) }
            )
        }
    }

    if (embedded) {
        content(PaddingValues(top = 8.dp, bottom = PageDockClearance))
        return
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = {
                    Text(stringResource(R.string.assistant_page_tab_mcp))
                },
                navigationIcon = {
                    BackButton()
                },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.pageContainerColor,
    ) { innerPadding ->
        content(innerPadding)
    }
}
