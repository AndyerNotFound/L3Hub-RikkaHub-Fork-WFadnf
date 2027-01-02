package me.rerere.rikkahub.ui.pages.assistant.detail

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.Brain02
import me.rerere.hugeicons.stroke.Clock01
import me.rerere.hugeicons.stroke.Code
import me.rerere.hugeicons.stroke.McpServer
import me.rerere.hugeicons.stroke.Message02
import me.rerere.hugeicons.stroke.Package
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.Tick01
import me.rerere.hugeicons.stroke.Wrench01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.components.dock.DockScaffold as Scaffold
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.UIAvatar
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.style.LargeFlexibleTopAppBar
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.ui.components.SaltModalSheet
import kotlin.uuid.Uuid

/** 分类顺序与旧子页路由的 initialTab 索引对应，兼容已保存的深链路由。 */
internal enum class AssistantSettingsTab(
    val icon: ImageVector,
    @param:StringRes private val labelRes: Int,
) {
    BASIC(HugeIcons.Settings03, R.string.assistant_page_tab_basic),
    PROMPT(HugeIcons.Message02, R.string.assistant_page_tab_prompt),
    EXTENSIONS(HugeIcons.Package, R.string.assistant_page_tab_extensions),
    MEMORY(HugeIcons.Brain02, R.string.assistant_page_tab_memory),
    MCP(HugeIcons.McpServer, R.string.assistant_page_tab_mcp),
    LOCAL_TOOL(HugeIcons.Wrench01, R.string.assistant_page_tab_local_tools),
    HEARTBEAT(HugeIcons.Clock01, R.string.assistant_page_tab_heartbeat),
    REQUEST(HugeIcons.Code, R.string.assistant_page_tab_request);

    @Composable
    fun label(): String = stringResource(labelRes)
}

/** 单助手设置直接呈现分类导航和表单；助手增删、复制、排序留在独立管理页。 */
@Composable
fun AssistantSettingsPage(
    id: String? = null,
    initialTab: Int = AssistantSettingsTab.BASIC.ordinal,
) {
    val settings = LocalSettings.current
    val navController = LocalNavController.current
    val assistants = settings.assistants
    val fallbackId = settings.assistantId
    val initialAssistantId = remember(assistants, id, fallbackId) {
        resolveInitialAssistantId(assistants, id, fallbackId)
    }
    var selectedIdString by rememberSaveable(id) {
        mutableStateOf(initialAssistantId?.toString())
    }
    val selectedUuid = selectedIdString?.let { raw -> runCatching { Uuid.parse(raw) }.getOrNull() }
        ?: initialAssistantId
    val currentAssistant = resolveDisplayedAssistant(assistants, selectedUuid, fallbackId) ?: return
    val currentAssistantId = currentAssistant.id
    val defaultAssistantName = stringResource(R.string.assistant_page_default_assistant)
    val assistantName = currentAssistant.name.ifBlank { defaultAssistantName }
    var showAssistantSwitcher by rememberSaveable { mutableStateOf(false) }
    var selectedTab by rememberSaveable(id) {
        mutableStateOf(AssistantSettingsTab.entries[initialTab.coerceIn(0, AssistantSettingsTab.entries.lastIndex)])
    }
    Scaffold(
        topBar = {
            // 仅向当前页的导航胶囊提供分类，切助手、切表单都不改页面返回栈。
            val menu = AssistantSettingsMenu(assistantName, selectedTab) { tab -> selectedTab = tab }
            CompositionLocalProvider(LocalAssistantSettingsMenu provides menu) {
                LargeFlexibleTopAppBar(
                    title = { Text(selectedTab.label(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = { BackButton() },
                    colors = CustomColors.topBarColors,
                )
            }
        },
        containerColor = CustomColors.pageContainerColor,
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            CardGroup(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                item(
                    onClick = { showAssistantSwitcher = true },
                    leadingContent = {
                        UIAvatar(
                            name = assistantName,
                            value = currentAssistant.avatar,
                            avatarSize = 40.dp,
                            onClick = { showAssistantSwitcher = true },
                        )
                    },
                    headlineContent = {
                        Text(text = assistantName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    supportingContent = { Text(stringResource(R.string.safe_mode_switch_assistant)) },
                    trailingContent = {
                        Icon(
                            imageVector = HugeIcons.ArrowDown01,
                            contentDescription = stringResource(R.string.safe_mode_switch_assistant),
                        )
                    },
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            ) {
                key(currentAssistantId) {
                    val editorId = currentAssistantId.toString()
                    when (selectedTab) {
                        AssistantSettingsTab.BASIC -> AssistantBasicPage(editorId, embedded = true)
                        AssistantSettingsTab.PROMPT -> AssistantPromptPage(editorId, embedded = true)
                        AssistantSettingsTab.EXTENSIONS -> AssistantExtensionsPage(editorId, embedded = true)
                        AssistantSettingsTab.MEMORY -> AssistantMemoryPage(editorId, embedded = true)
                        AssistantSettingsTab.MCP -> AssistantMcpPage(editorId, embedded = true)
                        AssistantSettingsTab.LOCAL_TOOL -> AssistantLocalToolPage(editorId, embedded = true)
                        AssistantSettingsTab.HEARTBEAT -> AssistantHeartbeatPage(editorId, embedded = true)
                        AssistantSettingsTab.REQUEST -> AssistantRequestPage(editorId, embedded = true)
                    }
                }
            }
        }
    }

    SaltModalSheet(
        visible = showAssistantSwitcher,
        onDismissRequest = { showAssistantSwitcher = false },
        title = stringResource(R.string.safe_mode_switch_assistant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CardGroup {
                assistants.forEach { item ->
                    val name = item.name.ifBlank { defaultAssistantName }
                    val selectItem = {
                        selectedIdString = item.id.toString()
                        showAssistantSwitcher = false
                    }
                    item(
                        onClick = selectItem,
                        leadingContent = {
                            UIAvatar(name = name, value = item.avatar, avatarSize = 36.dp, onClick = selectItem)
                        },
                        headlineContent = {
                            Text(text = name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        trailingContent = if (item.id == currentAssistantId) {
                            {
                                Icon(
                                    imageVector = HugeIcons.Tick01,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        } else null,
                    )
                }
            }
            CardGroup {
                item(
                    onClick = {
                        showAssistantSwitcher = false
                        navController.navigate(Screen.Assistant)
                    },
                    headlineContent = { Text(stringResource(R.string.assistant_settings_manage)) },
                )
            }
        }
    }
}
