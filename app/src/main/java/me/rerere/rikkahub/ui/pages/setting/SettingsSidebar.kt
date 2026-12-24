package me.rerere.rikkahub.ui.pages.setting

import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.roundToInt
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Book01
import me.rerere.hugeicons.stroke.Menu03
import me.rerere.hugeicons.stroke.Moon02
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.Share04
import me.rerere.hugeicons.stroke.SmartPhone01
import me.rerere.hugeicons.stroke.Sun01
import me.rerere.rikkahub.BuildConfig
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.hooks.rememberColorMode
import me.rerere.rikkahub.ui.hooks.rememberSharedPreferenceBoolean
import me.rerere.rikkahub.ui.theme.ColorMode
import me.rerere.rikkahub.ui.theme.adaptiveShape
import me.rerere.rikkahub.ui.theme.motionDpAsState
import me.rerere.rikkahub.ui.theme.motionFloatAsState
import me.rerere.rikkahub.utils.openUrl

private val SETTINGS_COLLAPSED_WIDTH = 56.dp
private val SETTINGS_EXPANDED_WIDTH = 236.dp

/**
 * 设置体系的 OpenAGW 侧边栏壳：包住 NavDisplay，切换设置子页时侧边栏自身不重建。
 * 手机（<840dp）展开为浮层 + 遮罩；宽屏展开右推内容区。
 */
@Composable
internal fun SettingsSidebarShell(
    backStack: List<Screen>,
    isSettingsWindow: Boolean,
    onSelectScreen: (Screen) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (!shouldShowSettingsSidebar(backStack, isSettingsWindow)) {
        Box(modifier = modifier.fillMaxSize()) { content() }
        return
    }

    val isWide = LocalConfiguration.current.screenWidthDp >= 840
    val expandedPref = rememberSharedPreferenceBoolean(SETTINGS_SIDEBAR_EXPANDED_KEY, defaultValue = false)
    val expanded = expandedPref.value
    val activeKey = activeSettingsSidebarKey(backStack)
    val railWidth by motionDpAsState(
        targetValue = if (expanded) SETTINGS_EXPANDED_WIDTH else SETTINGS_COLLAPSED_WIDTH,
        label = "settingsRailWidth",
    )
    val context = LocalContext.current

    val onRowAction: (String) -> Unit = { key ->
        when (key) {
            SETTINGS_OVERVIEW_KEY -> onSelectScreen(Screen.Setting)
            SETTINGS_DOCUMENTATION_KEY -> openSettingsDocs(context)
            SETTINGS_SHARE_KEY -> shareSettingsApp(context)
            else -> {
                val target = SettingsEntry.entries.firstOrNull { it.name == key }?.screen
                if (target != null) onSelectScreen(target)
            }
        }
        // 手机上点完即收起，把页面完整露出来；宽屏保留展开状态方便连续切换
        if (!isWide && expanded) expandedPref.value = false
    }

    if (isWide) {
        Row(modifier = modifier.fillMaxSize()) {
            SettingsRail(
                width = railWidth,
                expanded = expanded,
                activeKey = activeKey,
                onToggle = { expandedPref.value = !expanded },
                onRowAction = onRowAction,
            )
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) { content() }
        }
    } else {
        Box(modifier = modifier.fillMaxSize()) {
            Box(modifier = Modifier.fillMaxSize().padding(start = SETTINGS_COLLAPSED_WIDTH)) {
                content()
            }
            val scrimAlpha by motionFloatAsState(
                targetValue = if (expanded) 0.38f else 0f,
                label = "settingsRailScrim",
            )
            if (scrimAlpha > 0.001f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = scrimAlpha))
                        .clickable(
                            enabled = expanded,
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() },
                        ) { expandedPref.value = false },
                )
            }
            SettingsRail(
                width = railWidth,
                expanded = expanded,
                activeKey = activeKey,
                onToggle = { expandedPref.value = !expanded },
                onRowAction = onRowAction,
                modifier = Modifier.align(Alignment.CenterStart),
            )
        }
    }
}

@Composable
private fun SettingsRail(
    width: androidx.compose.ui.unit.Dp,
    expanded: Boolean,
    activeKey: String?,
    onToggle: () -> Unit,
    onRowAction: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.width(width).fillMaxHeight(),
        color = colors.surfaceContainerLow,
        shadowElevation = if (expanded) 6.dp else 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // 头部：收起时只有居中的 44×44 菜单钮；展开时带图标、名称、版本与收起钮
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 6.dp),
                contentAlignment = if (expanded) Alignment.CenterStart else Alignment.Center,
            ) {
                if (expanded) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(
                            shape = adaptiveShape(8.dp),
                            color = colors.primaryContainer,
                            contentColor = colors.onPrimaryContainer,
                        ) {
                            Icon(
                                imageVector = HugeIcons.Settings03,
                                contentDescription = null,
                                modifier = Modifier.padding(6.dp).size(18.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings),
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "v${BuildConfig.VERSION_NAME}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        RailIconButton(
                            icon = HugeIcons.Menu03,
                            label = stringResource(R.string.settings_sidebar_collapse),
                            onClick = onToggle,
                        )
                    }
                } else {
                    RailIconButton(
                        icon = HugeIcons.Menu03,
                        label = stringResource(R.string.settings_sidebar_expand),
                        onClick = onToggle,
                    )
                }
            }

            // 控制行（对应 OpenAGW rail-ctl / thBtn）：主题循环胶囊
            if (expanded) {
                val colorModeState = rememberColorMode()
                val mode = colorModeState.value
                Surface(
                    onClick = {
                        colorModeState.value = when (mode) {
                            ColorMode.SYSTEM -> ColorMode.LIGHT
                            ColorMode.LIGHT -> ColorMode.DARK
                            ColorMode.DARK -> ColorMode.SYSTEM
                        }
                    },
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp).fillMaxWidth(),
                    shape = CircleShape,
                    color = colors.secondaryContainer,
                    contentColor = colors.onSecondaryContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 6.dp, horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = when (mode) {
                                ColorMode.SYSTEM -> HugeIcons.SmartPhone01
                                ColorMode.LIGHT -> HugeIcons.Sun01
                                ColorMode.DARK -> HugeIcons.Moon02
                            },
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(
                                when (mode) {
                                    ColorMode.SYSTEM -> R.string.setting_page_color_mode_system
                                    ColorMode.LIGHT -> R.string.setting_page_color_mode_light
                                    ColorMode.DARK -> R.string.setting_page_color_mode_dark
                                }
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            SettingsRailList(
                expanded = expanded,
                activeKey = activeKey,
                onRowAction = onRowAction,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SettingsRailList(
    expanded: Boolean,
    activeKey: String?,
    onRowAction: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val specs = settingsRailRowSpecs(expanded)
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    val gliderOffsetDp = sidebarGliderOffsetDp(specs, activeKey)

    Box(modifier = modifier.fillMaxWidth()) {
        // 先画胶囊、后画列表项，让文字和图标压在胶囊上面；列表滚动时胶囊同步位移
        if (gliderOffsetDp != null) {
            val targetYPx = with(density) { gliderOffsetDp.dp.toPx() }
            val animatedYPx by motionFloatAsState(targetYPx, label = "settingsRailGlider")
            Box(
                modifier = Modifier
                    .offset { IntOffset(x = 0, y = (animatedYPx - scrollState.value).roundToInt()) }
                    .padding(horizontal = 6.dp)
                    .fillMaxWidth()
                    .height(44.dp)
                    .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(vertical = SETTINGS_RAIL_LIST_TOP_PADDING_DP.dp),
        ) {
            specs.forEach { spec ->
                val section = spec.section
                if (section != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(SETTINGS_RAIL_HEADER_HEIGHT_DP.dp)
                            .padding(start = 12.dp, end = 8.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            text = stringResource(section.title),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    val key = spec.key.orEmpty()
                    val entry = SettingsEntry.entries.firstOrNull { it.name == key }
                    val labelRes = when (key) {
                        SETTINGS_OVERVIEW_KEY -> R.string.settings_sidebar_overview
                        SETTINGS_DOCUMENTATION_KEY -> SettingsEntry.Documentation.title
                        SETTINGS_SHARE_KEY -> SettingsEntry.Share.title
                        else -> entry?.title ?: R.string.settings_sidebar_overview
                    }
                    val icon: ImageVector = when (key) {
                        SETTINGS_OVERVIEW_KEY -> HugeIcons.Settings03
                        SETTINGS_DOCUMENTATION_KEY -> HugeIcons.Book01
                        SETTINGS_SHARE_KEY -> HugeIcons.Share04
                        else -> entry?.icon ?: HugeIcons.Settings03
                    }
                    val selected = activeKey == key
                    Row(
                        modifier = Modifier
                            .padding(horizontal = 6.dp)
                            .fillMaxWidth()
                            .height(SETTINGS_RAIL_ITEM_HEIGHT_DP.dp)
                            .clip(CircleShape)
                            .clickable { onRowAction(key) }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = if (selected) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp),
                        )
                        if (expanded) {
                            Text(
                                text = stringResource(labelRes),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RailIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

private fun openSettingsDocs(context: android.content.Context) {
    val language = if (Locale.getDefault().language == "zh") "zh/" else ""
    context.openUrl("https://docs.rikka-ai.com/${language}introduction")
}

private fun shareSettingsApp(context: android.content.Context) {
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
