package me.rerere.rikkahub.ui.pages.assistant.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastForEach
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Brain02
import me.rerere.hugeicons.stroke.Clock01
import me.rerere.hugeicons.stroke.Code
import me.rerere.hugeicons.stroke.McpServer
import me.rerere.hugeicons.stroke.Message02
import me.rerere.hugeicons.stroke.Puzzle
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.Wrench01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Tag as DataTag
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.UIAvatar
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.pages.assistant.assistantCardBounds
import me.rerere.rikkahub.ui.pages.setting.SettingsLink
import me.rerere.rikkahub.ui.pages.setting.SettingsLinkGroup
import me.rerere.rikkahub.ui.pages.setting.SettingsSection
import me.rerere.rikkahub.ui.style.TopAppBar
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberSpatialSpec
import me.rerere.rikkahub.utils.plus
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun AssistantDetailPage(id: String) {
    val vm: AssistantDetailVM = koinViewModel(
        parameters = {
            parametersOf(id)
        }
    )
    val assistant by vm.assistant.collectAsStateWithLifecycle()
    val tags by vm.tags.collectAsStateWithLifecycle()
    val navController = LocalNavController.current
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val listState = rememberLazyListState()
    // 头部滚出屏幕后，名字改在顶栏里显示
    val showTitle by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
    val name = assistant.name.ifBlank { stringResource(R.string.assistant_page_default_assistant) }

    val containerModifier = if (LocalSettings.current.displaySetting.settingsCardLayout) {
        Modifier.assistantCardBounds(id)
    } else {
        Modifier
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    AnimatedVisibility(
                        visible = showTitle,
                        enter = fadeIn(rememberEffectsSpec<Float>()) + slideInVertically(rememberSpatialSpec<IntOffset>()) { it / 2 },
                        exit = fadeOut(rememberEffectsSpec<Float>()) + slideOutVertically(rememberSpatialSpec<IntOffset>()) { it / 2 },
                    ) {
                        Text(
                            text = name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    BackButton()
                },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors
            )
        },
        modifier = containerModifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            contentPadding = innerPadding + PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                AssistantHeader(
                    assistant = assistant,
                    name = name,
                    tags = tags.filter { it.id in assistant.tags },
                    modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 16.dp)
                )
            }

            item {
                SettingsLinkGroup(
                    SettingsLink(
                        R.string.assistant_page_tab_basic,
                        stringResource(R.string.assistant_detail_basic_desc),
                        HugeIcons.Settings03,
                    ) { navController.navigate(Screen.AssistantBasic(id)) },
                    SettingsLink(
                        R.string.assistant_page_tab_prompt,
                        stringResource(R.string.assistant_detail_prompt_desc),
                        HugeIcons.Message02,
                    ) { navController.navigate(Screen.AssistantPrompt(id)) },
                )
            }

            item {
                SettingsLinkGroup(
                    SettingsLink(
                        R.string.assistant_page_tab_extensions,
                        stringResource(R.string.assistant_detail_extensions_desc),
                        HugeIcons.Puzzle,
                    ) { navController.navigate(Screen.AssistantInjections(id)) },
                    SettingsLink(
                        R.string.assistant_page_tab_memory,
                        stringResource(R.string.assistant_detail_memory_desc),
                        HugeIcons.Brain02,
                    ) { navController.navigate(Screen.AssistantMemory(id)) },
                    SettingsLink(
                        R.string.assistant_page_tab_mcp,
                        stringResource(R.string.assistant_detail_mcp_desc),
                        HugeIcons.McpServer,
                    ) { navController.navigate(Screen.AssistantMcp(id)) },
                    SettingsLink(
                        R.string.assistant_page_tab_local_tools,
                        stringResource(R.string.assistant_detail_local_tools_desc),
                        HugeIcons.Wrench01,
                    ) { navController.navigate(Screen.AssistantLocalTool(id)) },
                    SettingsLink(
                        R.string.assistant_page_tab_heartbeat,
                        stringResource(R.string.assistant_detail_heartbeat_desc),
                        HugeIcons.Clock01,
                    ) { navController.navigate(Screen.AssistantHeartbeat(id)) },
                    section = SettingsSection.Models,
                    shapeOffset = 2,
                )
            }

            item {
                SettingsLinkGroup(
                    SettingsLink(
                        R.string.assistant_page_tab_request,
                        stringResource(R.string.assistant_detail_request_desc),
                        HugeIcons.Code,
                    ) { navController.navigate(Screen.AssistantRequest(id)) },
                    section = SettingsSection.Data,
                    shapeOffset = 7,
                )
            }
        }
    }
}

@Composable
private fun AssistantHeader(
    assistant: Assistant,
    name: String,
    tags: List<DataTag>,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        UIAvatar(
            value = assistant.avatar,
            name = name,
            shape = MaterialShapes.Cookie12Sided.toShape(),
            onUpdate = null,
            modifier = Modifier
                .size(136.dp),
        )

        Text(
            text = name,
            // 名字长短不一，放不下两行时自动缩小字号
            autoSize = TextAutoSize.StepBased(minFontSize = 22.sp, maxFontSize = 32.sp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.headlineLargeEmphasized.copy(
                fontWeight = FontWeight.Black,
                lineHeight = 1.2.em,
                lineBreak = LineBreak.Heading,
            ),
        )

        if (tags.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                tags.fastForEach { tag ->
                    HeaderChip(text = tag.name)
                }
            }
        }

        if (assistant.systemPrompt.isNotBlank()) {
            Text(
                text = assistant.systemPrompt.take(100),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun HeaderChip(text: String) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceBright,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
