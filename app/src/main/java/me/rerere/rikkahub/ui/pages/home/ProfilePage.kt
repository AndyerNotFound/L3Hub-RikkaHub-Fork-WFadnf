package me.rerere.rikkahub.ui.pages.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import me.rerere.rikkahub.ui.components.fab.FabScaffold as Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Database02
import me.rerere.hugeicons.stroke.Image02
import me.rerere.hugeicons.stroke.ImageToVideo
import me.rerere.hugeicons.stroke.InLove
import me.rerere.hugeicons.stroke.LanguageCircle
import me.rerere.hugeicons.stroke.PencilEdit01
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.TransactionHistory
import me.rerere.rikkahub.BuildConfig
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.datastore.DisplaySetting
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.activity.ContainerSource
import me.rerere.rikkahub.ui.activity.rememberSettingsLauncher
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.BackupReminderCard
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.Greeting
import me.rerere.rikkahub.ui.components.ui.UIAvatar
import me.rerere.rikkahub.ui.components.ui.UpdateCard
import me.rerere.rikkahub.ui.components.ui.cardGroupShapes
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.hooks.EditStateContent
import me.rerere.rikkahub.ui.hooks.useEditState
import me.rerere.rikkahub.ui.pages.stats.formatTokens
import me.rerere.rikkahub.ui.style.IconButton
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.LocalUiSlots
import me.rerere.rikkahub.ui.theme.adaptiveHorizontalPaddingValue
import me.rerere.rikkahub.ui.theme.adaptiveShape
import me.rerere.rikkahub.utils.plus
import me.rerere.ui.components.AnimatedAlertDialog
import me.rerere.ui.components.rememberDialogDismiss
import org.koin.androidx.compose.koinViewModel

/** 首页「我的」：OpenAGW 概览骨架——简介 → 提供商运行概览 → 累计统计 → 快捷工具。 */
@Composable
fun ProfilePage(
    vm: ProfileVM = koinViewModel(),
    embedded: Boolean = false,
    onOpenStats: (() -> Unit)? = null,
) {
    val settings = LocalSettings.current
    val pageBackground = LocalUiSlots.current.pageBackground
    val navController = LocalNavController.current
    val openSettings = rememberSettingsLauncher()
    val settingsSource = remember { ContainerSource(CircleShape) }
    val updateState by vm.updateState.collectAsStateWithLifecycle()
    val overviewStats by vm.overviewStats.collectAsStateWithLifecycle()
    val onUpdateDisplaySetting = vm::updateDisplaySetting
    val nicknameEditState = useEditState<String> { nickname ->
        onUpdateDisplaySetting { it.copy(userNickname = nickname) }
    }
    val horizontalPadding = adaptiveHorizontalPaddingValue(16.dp)

    LifecycleResumeEffect(vm) {
        vm.refreshOverviewStats()
        onPauseOrDispose { }
    }

    val openStats: () -> Unit = {
        if (onOpenStats != null) onOpenStats() else navController.navigate(Screen.Stats)
    }

    Scaffold(
        topBar = {
            if (embedded) {
                HomeTabHeader(
                    title = stringResource(R.string.home_page_tab_mine),
                    modifier = Modifier.statusBarsPadding(),
                    actions = {
                        IconButton(
                            onClick = { openSettings(settingsSource) },
                            modifier = settingsSource.modifier,
                        ) {
                            Icon(
                                imageVector = HugeIcons.Settings03,
                                contentDescription = stringResource(R.string.settings),
                            )
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = { Text(stringResource(R.string.home_page_tab_mine)) },
                    navigationIcon = { BackButton() },
                    colors = CustomColors.topBarColors,
                )
            }
        },
        containerColor = if (embedded) Color.Transparent else pageBackground,
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets,
    ) { contentPadding ->
        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = contentPadding + PaddingValues(start = horizontalPadding, end = horizontalPadding, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "profile") {
                    ProfileSummaryCard(
                        settings = settings,
                        overview = overviewStats,
                        onEditNickname = { nicknameEditState.open(settings.displaySetting.userNickname) },
                        onUpdateDisplaySetting = onUpdateDisplaySetting,
                    )
                }

                // 提醒卡片大多数时候为空；单独占一项但空着时不撑出卡片背景
                item(key = "notices") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!BuildConfig.IS_PLAY_STORE) {
                            UpdateCard(updateState)
                        }
                        BackupReminderCard(
                            settings = settings,
                            onClick = { navController.navigate(Screen.Backup) },
                        )
                    }
                }

                item(key = "providers_overview") {
                    ProfileProvidersOverviewCard(
                        settings = settings,
                        groupOf = { settings.providerGroupAssignments[it.id.toString()] },
                        onOpenProvider = { target ->
                            navController.navigate(Screen.SettingProviderDetail(providerId = target.id.toString()))
                        },
                        onManageProviders = {
                            navController.navigate(Screen.SettingProvider)
                        },
                    )
                }

                item(key = "usage_overview") {
                    ProfileUsageOverviewCard(
                        stats = overviewStats,
                        onOpenStats = openStats,
                    )
                }

                item(key = "tools") {
                    ProfileAgwSectionCard(
                        title = stringResource(R.string.profile_page_tools),
                        subtitle = stringResource(R.string.profile_page_tools_subtitle),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                ToolGridItem(
                                    icon = HugeIcons.TransactionHistory,
                                    label = stringResource(R.string.chat_page_history),
                                    onClick = { navController.navigate(Screen.History) },
                                    modifier = Modifier.weight(1f),
                                )
                                ToolGridItem(
                                    icon = HugeIcons.InLove,
                                    label = stringResource(R.string.favorite_page_title),
                                    onClick = { navController.navigate(Screen.Favorite) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                ToolGridItem(
                                    icon = HugeIcons.ImageToVideo,
                                    label = stringResource(R.string.media_creation_title),
                                    onClick = { navController.navigate(Screen.MediaCreationSessions) },
                                    modifier = Modifier.weight(1f),
                                )
                                ToolGridItem(
                                    icon = HugeIcons.Image02,
                                    label = stringResource(R.string.chat_page_menu_image_generation),
                                    onClick = { navController.navigate(Screen.ImageGen) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                ToolGridItem(
                                    icon = HugeIcons.LanguageCircle,
                                    label = stringResource(R.string.chat_page_menu_ai_translator),
                                    onClick = { navController.navigate(Screen.Translator) },
                                    modifier = Modifier.weight(1f),
                                )
                                ToolGridItem(
                                    icon = HugeIcons.Database02,
                                    label = stringResource(R.string.backup_page_title),
                                    onClick = { navController.navigate(Screen.Backup) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                item(key = "settings") {
                    val shape = cardGroupShapes(0, 1).shape
                    val source = remember(shape) { ContainerSource(shape) }
                    CardGroup {
                        item(
                            modifier = source.modifier,
                            onClick = { openSettings(source) },
                            leadingContent = { CardGroupIcon(HugeIcons.Settings03) },
                            headlineContent = { Text(stringResource(R.string.settings)) },
                        )
                    }
                }
            }
            if (embedded) {
                HomeHeaderScrim(
                    color = pageBackground,
                    height = contentPadding.calculateTopPadding() + 12.dp,
                )
            }
        }
    }

    nicknameEditState.EditStateContent { nickname, onUpdate ->
        AnimatedAlertDialog(
            onDismissRequest = { nicknameEditState.dismiss() },
            title = { Text(stringResource(R.string.chat_page_edit_nickname)) },
            text = {
                OutlinedTextField(
                    value = nickname,
                    onValueChange = onUpdate,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.chat_page_nickname_placeholder)) },
                )
            },
            confirmButton = {
                val dismissThen = rememberDialogDismiss()
                TextButton(onClick = { dismissThen { nicknameEditState.confirm() } }) {
                    Text(stringResource(R.string.chat_page_save))
                }
            },
            dismissButton = {
                val dismissThen = rememberDialogDismiss()
                TextButton(onClick = { dismissThen { nicknameEditState.dismiss() } }) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
            },
        )
    }
}

@Composable
private fun ProfileSummaryCard(
    settings: Settings,
    overview: ProfileOverviewStats,
    onEditNickname: () -> Unit,
    onUpdateDisplaySetting: ((DisplaySetting) -> DisplaySetting) -> Unit,
) {
    val nickname = settings.displaySetting.userNickname.ifBlank { stringResource(R.string.user_default_name) }
    val colors = MaterialTheme.colorScheme
    ProfileAgwSectionCard(
        title = stringResource(R.string.profile_page_about_title),
        trailing = {
            Surface(
                shape = adaptiveShape(6.dp),
                color = colors.primaryContainer,
                contentColor = colors.onPrimaryContainer,
            ) {
                Text(
                    text = "v${BuildConfig.VERSION_NAME}",
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            UIAvatar(
                name = nickname,
                value = settings.displaySetting.userAvatar,
                shape = adaptiveShape(24.dp),
                onUpdate = { avatar -> onUpdateDisplaySetting { it.copy(userAvatar = avatar) } },
                modifier = Modifier.size(72.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onEditNickname)
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = nickname,
                        style = MaterialTheme.typography.titleLargeEmphasized,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Icon(
                        imageVector = HugeIcons.PencilEdit01,
                        contentDescription = stringResource(R.string.chat_page_edit_nickname),
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Greeting(
                    style = MaterialTheme.typography.bodyMedium.copy(
                        color = colors.onSurfaceVariant,
                    ),
                )
            }
        }

        HorizontalDivider(color = colors.outlineVariant)

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ProfileAboutText(
                template = stringResource(R.string.profile_page_about_channels_line),
                values = listOf(
                    settings.providers.count { it.enabled }.toString(),
                    settings.providers.size.toString(),
                    settings.assistants.size.toString(),
                ),
            )
            ProfileAboutText(
                template = stringResource(R.string.profile_page_about_usage_line),
                values = if (overview.loaded) {
                    listOf(overview.conversations.toString(), overview.messages.toString())
                } else {
                    listOf("···", "···")
                },
            )
            ProfileAboutText(
                template = stringResource(R.string.profile_page_about_tokens_line),
                values = if (overview.loaded) {
                    listOf(
                        formatTokens(overview.promptTokens + overview.completionTokens, false),
                        formatCacheHitRate(overview.promptTokens, overview.cachedTokens),
                    )
                } else {
                    listOf("···", "···")
                },
            )
        }
    }
}

@Composable
private fun ToolGridItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(adaptiveShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CardGroupIcon(icon = icon)
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
