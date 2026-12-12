package me.rerere.rikkahub.ui.pages.setting

import android.content.ActivityNotFoundException
import android.content.Intent
import android.view.View
import android.widget.Toast
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Alert01
import me.rerere.hugeicons.stroke.Moon02
import me.rerere.hugeicons.stroke.SmartPhone01
import me.rerere.hugeicons.stroke.Sun01
import me.rerere.hugeicons.stroke.Tiktok
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.datastore.isNotConfigured
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.ui.activity.rememberSettingsCardLauncher
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceButtons
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceLabel
import me.rerere.rikkahub.ui.components.ui.GridCardGap
import me.rerere.rikkahub.ui.components.ui.UIAvatar
import me.rerere.rikkahub.ui.components.ui.permission.LocalNetworkPermissionCard
import me.rerere.rikkahub.ui.components.ui.permission.NotificationPermissionCard
import me.rerere.rikkahub.ui.components.ui.permission.rememberLocalNetworkPermissionState
import me.rerere.rikkahub.ui.components.ui.permission.rememberNotificationPermissionState
import me.rerere.rikkahub.ui.components.ui.shadow.Button
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.hooks.rememberColorMode
import me.rerere.rikkahub.ui.style.IconButton
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.rikkahub.ui.style.TopAppBar
import me.rerere.rikkahub.ui.theme.ColorMode
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.joinQQGroup
import me.rerere.rikkahub.utils.openUrl
import me.rerere.rikkahub.utils.plus
import me.rerere.rikkahub.utils.writeClipboardText
import me.rerere.ui.components.AnimatedAlertDialog
import me.rerere.ui.components.SaltModalSheet
import me.rerere.ui.icons.DiscordIcon
import me.rerere.ui.icons.TencentQQIcon
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

@Composable
fun SettingPage(vm: SettingVM = koinViewModel()) {
    val navController = LocalNavController.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val localNetworkPermission = rememberLocalNetworkPermissionState()
    val notificationPermission = rememberNotificationPermissionState()

    val cards = settings.displaySetting.settingsCardLayout
    val barColors = if (cards) {
        TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
    } else {
        CustomColors.topBarColors
    }
    var colorMode by rememberColorMode()
    var showColorModeDialog by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val launchCard = rememberSettingsCardLauncher()

    fun openEntry(entry: SettingsEntry, source: View?) {
        when (entry) {
            SettingsEntry.Appearance -> showColorModeDialog = true
            SettingsEntry.Documentation -> {
                val language = if (java.util.Locale.getDefault().language == "zh") "zh/" else ""
                context.openUrl("https://docs.rikka-ai.com/${language}introduction")
            }
            SettingsEntry.Share -> {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, context.getString(R.string.setting_page_share_text))
                }
                try {
                    context.startActivity(Intent.createChooser(intent, context.getString(R.string.setting_page_share)))
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, R.string.setting_page_no_share_app, Toast.LENGTH_SHORT).show()
                }
            }
            else -> if (source != null) launchCard(entry, source) else navController.navigate(requireNotNull(entry.screen))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(text = stringResource(R.string.settings))
                },
                navigationIcon = {
                    BackButton()
                },
                colors = barColors,
            )
        },
        containerColor = barColors.containerColor,
    ) { innerPadding ->
        LazyVerticalGrid(
            columns = if (cards) SettingsGridColumns else GridCells.Fixed(1),
            modifier = Modifier.fillMaxSize(),
            contentPadding = innerPadding + PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(GridCardGap),
            verticalArrangement = Arrangement.spacedBy(if (cards) GridCardGap else 16.dp),
        ) {
            item("profile", span = { GridItemSpan(maxLineSpan) }) {
                val nickname = settings.displaySetting.userNickname.ifBlank {
                    stringResource(R.string.user_default_name)
                }
                var showNicknameDialog by remember { mutableStateOf(false) }
                var nicknameDraft by remember(settings.displaySetting.userNickname) {
                    mutableStateOf(settings.displaySetting.userNickname)
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    UIAvatar(
                        name = nickname,
                        value = settings.displaySetting.userAvatar,
                        avatarSize = 88.dp,
                        onUpdate = { avatar ->
                            vm.updateSettings {
                                it.copy(displaySetting = it.displaySetting.copy(userAvatar = avatar))
                            }
                        },
                    )
                    Text(
                        text = nickname,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                nicknameDraft = settings.displaySetting.userNickname
                                showNicknameDialog = true
                            }
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
                if (showNicknameDialog) {
                    AnimatedAlertDialog(
                        onDismissRequest = { showNicknameDialog = false },
                        title = { Text(stringResource(R.string.chat_page_edit_nickname)) },
                        text = {
                            OutlinedTextField(
                                value = nicknameDraft,
                                onValueChange = { nicknameDraft = it },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                placeholder = { Text(stringResource(R.string.chat_page_nickname_placeholder)) },
                            )
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    vm.updateSettings {
                                        it.copy(
                                            displaySetting = it.displaySetting.copy(
                                                userNickname = nicknameDraft.trim()
                                            )
                                        )
                                    }
                                    showNicknameDialog = false
                                }
                            ) {
                                Text(stringResource(R.string.chat_page_save))
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showNicknameDialog = false }) {
                                Text(stringResource(R.string.chat_page_cancel))
                            }
                        },
                    )
                }
            }

            if (settings.isNotConfigured()) {
                item("setup", span = { GridItemSpan(maxLineSpan) }) {
                    ProviderConfigWarningCard(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        onClick = { navController.navigate(Screen.QuickStart) }
                    )
                }
            }

            if (localNetworkPermission?.allRequiredPermissionsGranted == false) {
                item("localNetworkPermission", span = { GridItemSpan(maxLineSpan) }) {
                    Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                        LocalNetworkPermissionCard(permissionState = localNetworkPermission)
                    }
                }
            }

            if (notificationPermission?.allRequiredPermissionsGranted == false) {
                item("notificationPermission", span = { GridItemSpan(maxLineSpan) }) {
                    Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                        NotificationPermissionCard(permissionState = notificationPermission)
                    }
                }
            }

            settingsSections.forEach { (section, entries) ->
                if (cards) {
                    item(key = section, span = { GridItemSpan(maxLineSpan) }) {
                        SettingsSectionHeader(section.title) {
                            if (section == SettingsSection.About) CommunityActions()
                        }
                    }
                    items(entries, key = { it }) { entry ->
                        SettingsGridCard(
                            entry = entry,
                            icon = entry.icon ?: colorMode.icon(),
                            subtitle = entry.subtitle(colorMode),
                            onClick = { source -> openEntry(entry, source) },
                        )
                    }
                } else {
                    item(key = section) {
                        SettingsListGroup(
                            section = section,
                            entries = entries,
                            colorMode = colorMode,
                            onColorModeChange = { mode ->
                                colorMode = mode
                                navController.navigate(Screen.Setting) {
                                    popUpTo(Screen.Setting) { inclusive = true }
                                }
                            },
                            onClick = { openEntry(it, null) },
                        )
                    }
                }
            }
        }
    }

    if (showColorModeDialog) {
        AnimatedAlertDialog(
            onDismissRequest = { showColorModeDialog = false },
            title = { Text(stringResource(R.string.setting_page_color_mode)) },
            text = {
                ColorModeChoices(colorMode) {
                    colorMode = it
                    showColorModeDialog = false
                }
            },
            confirmButton = {
                TextButton(onClick = { showColorModeDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun SettingsListGroup(
    section: SettingsSection,
    entries: List<SettingsEntry>,
    colorMode: ColorMode,
    onColorModeChange: (ColorMode) -> Unit,
    onClick: (SettingsEntry) -> Unit,
) {
    val (background, foreground) = section.iconColors()
    CardGroup(title = { Text(stringResource(section.title)) }) {
        entries.forEach { entry ->
            val leading: @Composable () -> Unit = {
                CardGroupIcon(entry.icon ?: colorMode.icon(), containerColor = background, contentColor = foreground)
            }
            val headline: @Composable () -> Unit = { Text(stringResource(entry.title)) }
            if (entry == SettingsEntry.Appearance) {
                formItem(leadingContent = leading, headlineContent = headline) {
                    ColorModeChoices(colorMode, onColorModeChange)
                }
            } else {
                item(
                    onClick = { onClick(entry) },
                    leadingContent = leading,
                    headlineContent = headline,
                    supportingContent = { Text(entry.subtitle(colorMode)) },
                    trailingContent = if (entry == SettingsEntry.About) ({ CommunityActions() }) else null,
                )
            }
        }
    }
}

@Composable
private fun SettingsEntry.subtitle(colorMode: ColorMode): String = when (this) {
    SettingsEntry.Appearance -> colorMode.label()
    SettingsEntry.Files -> {
        val filesManager: FilesManager = koinInject()
        val owner = LocalLifecycleOwner.current
        // 卡片子页返回时首页不会销毁；重新统计，避免仍显示清理前的空间占用。
        val storage by produceState<Pair<Int, Long>?>(null, owner, filesManager) {
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                value = filesManager.countChatFiles()
            }
        }
        storage?.let { (count, bytes) ->
            stringResource(R.string.setting_page_chat_storage_desc, count, bytes / 1024 / 1024.0)
        } ?: stringResource(R.string.calculating)
    }
    else -> stringResource(requireNotNull(description))
}

@Composable
private fun ColorModeChoices(colorMode: ColorMode, onSelect: (ColorMode) -> Unit) {
    ConnectedChoiceButtons(options = ColorMode.entries, selected = colorMode, onSelect = onSelect) { mode, selected ->
        ConnectedChoiceLabel(text = mode.label(), selected = selected, icon = mode.icon())
    }
}

@Composable
private fun ColorMode.label(): String = when (this) {
    ColorMode.SYSTEM -> stringResource(R.string.setting_page_color_mode_system)
    ColorMode.LIGHT -> stringResource(R.string.setting_page_color_mode_light)
    ColorMode.DARK -> stringResource(R.string.setting_page_color_mode_dark)
}

@Composable
internal fun CommunityActions() {
    val context = LocalContext.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        var showQQGroupSheet by remember { mutableStateOf(false) }
        IconButton(
            onClick = { showQQGroupSheet = true }
        ) {
            Icon(
                imageVector = TencentQQIcon,
                contentDescription = "QQ",
                tint = MaterialTheme.colorScheme.secondary
            )
        }
        QQGroupBottomSheet(
            visible = showQQGroupSheet,
            onDismiss = { showQQGroupSheet = false }
        )
        IconButton(
            onClick = {
                context.openUrl("https://discord.gg/9weBqxe5c4")
            }
        ) {
            Icon(
                imageVector = DiscordIcon,
                contentDescription = "Discord",
                tint = MaterialTheme.colorScheme.secondary
            )
        }
    }
}

private fun ColorMode.icon(): ImageVector = when (this) {
    ColorMode.SYSTEM -> HugeIcons.SmartPhone01
    ColorMode.LIGHT -> HugeIcons.Sun01
    ColorMode.DARK -> HugeIcons.Moon02
}

@Composable
private fun ProviderConfigWarningCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .background(MaterialTheme.colorScheme.error, MaterialShapes.Cookie9Sided.toShape()),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = HugeIcons.Alert01,
                        contentDescription = null,
                        modifier = Modifier.size(28.dp),
                        tint = MaterialTheme.colorScheme.onError,
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.setting_page_config_api_title),
                        style = MaterialTheme.typography.titleMediumEmphasized,
                    )
                    Text(
                        text = stringResource(R.string.setting_page_config_api_desc),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            Button(
                onClick = onClick,
                modifier = Modifier.align(Alignment.End),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) {
                Text(stringResource(R.string.setting_page_config))
            }
        }
    }
}

private data class QQGroup(
    val name: String,
    val key: String? = null,
    val number: String? = null,
    val icon: ImageVector = TencentQQIcon,
)

private val QQ_GROUPS = listOf(
    QQGroup("RikkaHub 一群", "4POE46u9e_zoy1TkNfWdCvueR9CKFJdk"),
    QQGroup("RikkaHub 二群", "Qsm0whzbPsm1UyNpR683ulLyMZ2Pqrw0"),
    QQGroup("RikkaHub 三群", "Qc9oP-9tXioZeQEvEvI2_owWtBAIx3lS"),
    QQGroup("抖音一群", number = "569655479852", icon = HugeIcons.Tiktok),
)

@Composable
private fun QQGroupBottomSheet(visible: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    SaltModalSheet(
        visible = visible,
        onDismissRequest = onDismiss,
        title = stringResource(R.string.qq_group_title),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            QQ_GROUPS.forEach { group ->
                ListItem(
                    onClick = {
                        if (group.number != null) {
                            context.writeClipboardText(group.number)
                            Toast.makeText(context, "群号已复制", Toast.LENGTH_SHORT).show()
                        } else {
                            context.joinQQGroup(group.key)
                        }
                        onDismiss()
                    },
                    supportingContent = group.number?.let { number ->
                        { Text(number) }
                    },
                    leadingContent = {
                        Icon(
                            imageVector = group.icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                    },
                ) {
                    Text(group.name)
                }
            }
        }
    }
}
