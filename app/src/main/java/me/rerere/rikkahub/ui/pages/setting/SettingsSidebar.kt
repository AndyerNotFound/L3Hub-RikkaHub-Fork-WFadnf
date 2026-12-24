package me.rerere.rikkahub.ui.pages.setting

import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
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
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import java.util.Locale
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
import me.rerere.rikkahub.ui.modifier.MotionExpandCollapse
import me.rerere.rikkahub.ui.theme.ColorMode
import me.rerere.rikkahub.ui.theme.adaptiveShape
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberFixedSpec
import me.rerere.rikkahub.ui.theme.rememberSlideSpec
import me.rerere.rikkahub.utils.openUrl

private val SETTINGS_COLLAPSED_WIDTH = 56.dp
private val SETTINGS_EXPANDED_WIDTH = 236.dp
private val SETTINGS_RAIL_LIST_BOTTOM_PADDING_DP = 12.dp
private val SettingsMotionEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/**
 * 设置侧边栏壳（对齐 OpenAGW）：内容宽度固定为窗口宽减 56dp，展开时整体右推而不重排；
 * 遮罩盖在内容之上、侧边栏之下。内容组合位置不随侧边栏显隐切换，NavDisplay 不会被拆毁重建。
 */
@Composable
internal fun SettingsSidebarShell(
    backStack: List<Screen>,
    isSettingsWindow: Boolean,
    onSelectScreen: (Screen) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val visible = shouldShowSettingsSidebar(backStack, isSettingsWindow)
    val isWide = LocalConfiguration.current.screenWidthDp >= 840
    val expandedPref = rememberSharedPreferenceBoolean(SETTINGS_SIDEBAR_EXPANDED_KEY, defaultValue = false)
    val expanded = visible && expandedPref.value
    val activeKey = activeSettingsSidebarKey(backStack)
    val railWidth = animateDpAsState(
        targetValue = if (expanded) SETTINGS_EXPANDED_WIDTH else SETTINGS_COLLAPSED_WIDTH,
        animationSpec = rememberSlideSpec(easing = SettingsMotionEasing),
        label = "settingsRailWidth",
    )
    val scrimAlpha = animateFloatAsState(
        targetValue = if (expanded) 0.38f else 0f,
        animationSpec = rememberEffectsSpec(),
        label = "settingsRailScrim",
    )
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val directionSign = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f
    val context = LocalContext.current
    val selectScreen = rememberUpdatedState(onSelectScreen)

    BackHandler(enabled = expanded) { expandedPref.value = false }

    val onRowAction: (String) -> Unit = remember(context, isWide, expandedPref, visible) {
        { key ->
            when (key) {
                SETTINGS_DOCUMENTATION_KEY -> openSettingsDocs(context)
                SETTINGS_SHARE_KEY -> shareSettingsApp(context)
                else -> {
                    val target = SettingsEntry.entries.firstOrNull { it.name == key }?.screen
                    if (target != null) selectScreen.value(target)
                }
            }
            if (!isWide && expandedPref.value) expandedPref.value = false
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .onKeyEvent { event ->
                if (event.key == Key.Escape && expandedPref.value) {
                    expandedPref.value = false
                    true
                } else {
                    false
                }
            },
    ) {
        // 固定让出 56dp 收起栏，展开部分用 translationX 推出去：列表、顶栏和卡片在动画中不重新排版。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = if (visible) SETTINGS_COLLAPSED_WIDTH else 0.dp)
                .graphicsLayer {
                    translationX = if (visible) {
                        directionSign * (railWidth.value.toPx() - SETTINGS_COLLAPSED_WIDTH.toPx())
                    } else {
                        0f
                    }
                },
        ) { content() }

        if (visible) {
            val scrimInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = scrimAlpha.value }
                    .background(Color.Black)
                    .then(
                        if (expanded) {
                            Modifier.clickable(
                                indication = null,
                                interactionSource = scrimInteraction,
                            ) { expandedPref.value = false }
                        } else {
                            Modifier.clearAndSetSemantics {}
                        },
                    ),
            )
        }

        AnimatedVisibility(
            visible = visible,
            modifier = Modifier.align(Alignment.CenterStart),
            enter = slideInHorizontally(
                animationSpec = rememberSlideSpec<IntOffset>(easing = SettingsMotionEasing),
            ) { -it } + fadeIn(rememberEffectsSpec()),
            exit = slideOutHorizontally(
                animationSpec = rememberSlideSpec<IntOffset>(easing = SettingsMotionEasing),
            ) { -it } + fadeOut(rememberEffectsSpec()),
        ) {
            SettingsRail(
                width = railWidth,
                expanded = expanded,
                activeKey = activeKey,
                onToggle = { expandedPref.value = !expandedPref.value },
                onRowAction = onRowAction,
            )
        }
    }
}

@Composable
private fun SettingsRail(
    width: State<androidx.compose.ui.unit.Dp>,
    expanded: Boolean,
    activeKey: String?,
    onToggle: () -> Unit,
    onRowAction: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val brandAlpha = animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = rememberEffectsSpec(),
        label = "settingsRailBrand",
    )
    val brandWidth = SETTINGS_EXPANDED_WIDTH - SETTINGS_COLLAPSED_WIDTH

    Surface(
        modifier = modifier
            .fillMaxHeight()
            .layout { measurable, constraints ->
                val targetWidth = width.value.roundToPx().coerceIn(constraints.minWidth, constraints.maxWidth)
                val childConstraints = constraints.copy(minWidth = targetWidth, maxWidth = targetWidth)
                val placeable = measurable.measure(childConstraints)
                layout(targetWidth, placeable.height) { placeable.place(0, 0) }
            },
        color = colors.surfaceContainerLow,
        shadowElevation = if (expanded) 6.dp else 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // 收起时品牌区自然压成 0 宽，44dp 菜单按钮贴右缘随宽度连续移动，不跳变也不换组件。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clipToBounds(),
                ) {
                    Row(
                        modifier = Modifier
                            .requiredWidth(brandWidth)
                            .fillMaxHeight()
                            .graphicsLayer { alpha = brandAlpha.value },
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
                                modifier = Modifier.padding(5.dp).size(18.dp),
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
                    }
                }
                RailIconButton(
                    icon = HugeIcons.Menu03,
                    label = stringResource(
                        if (expanded) R.string.settings_sidebar_collapse else R.string.settings_sidebar_expand,
                    ),
                    onClick = onToggle,
                )
            }

            // 控制区通过 MotionExpandCollapse 连续收放高度与透明度，展开状态不再瞬间插拔。
            MotionExpandCollapse(
                visible = expanded,
                modifier = Modifier.fillMaxWidth(),
            ) {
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
                    enabled = expanded,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp).fillMaxWidth(),
                    shape = CircleShape,
                    color = colors.secondaryContainer,
                    contentColor = colors.onSecondaryContainer,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp, horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = when (mode) {
                                ColorMode.SYSTEM -> HugeIcons.SmartPhone01
                                ColorMode.LIGHT -> HugeIcons.Sun01
                                ColorMode.DARK -> HugeIcons.Moon02
                            },
                            contentDescription = stringResource(R.string.settings_sidebar_switch_theme),
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(
                                when (mode) {
                                    ColorMode.SYSTEM -> R.string.setting_page_color_mode_system
                                    ColorMode.LIGHT -> R.string.setting_page_color_mode_light
                                    ColorMode.DARK -> R.string.setting_page_color_mode_dark
                                },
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
    // 行规格在展开/收起之间完全一致，分组标题不再中途插拔，胶囊不会跨段跳位。
    val specs = remember { settingsRailRowSpecs() }
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    val gliderOffsetDp = sidebarGliderOffsetDp(specs, activeKey)
    val targetYPx = with(density) {
        (gliderOffsetDp ?: SETTINGS_RAIL_LIST_TOP_PADDING_DP.toFloat()).dp.toPx()
    }
    val animatedYPx = animateFloatAsState(
        targetValue = targetYPx,
        animationSpec = rememberFixedSpec<Float>(200, SettingsMotionEasing),
        label = "settingsRailGlider",
    )
    val gliderAlpha = animateFloatAsState(
        targetValue = if (gliderOffsetDp != null) 1f else 0f,
        animationSpec = rememberEffectsSpec(),
        label = "settingsRailGliderAlpha",
    )
    val labelAlpha = animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = rememberEffectsSpec(),
        label = "settingsRailLabels",
    )

    Box(modifier = modifier.fillMaxWidth().clipToBounds()) {
        // 常驻单个胶囊，位移与透明度都在绘制阶段读取，滚动时与列表像素对齐。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp)
                .height(SETTINGS_RAIL_ITEM_HEIGHT_DP.dp)
                .graphicsLayer {
                    translationY = animatedYPx.value - scrollState.value
                    alpha = gliderAlpha.value
                }
                .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(
                    top = SETTINGS_RAIL_LIST_TOP_PADDING_DP.dp,
                    bottom = SETTINGS_RAIL_LIST_BOTTOM_PADDING_DP,
                ),
            verticalArrangement = Arrangement.spacedBy(SETTINGS_RAIL_ITEM_SPACING_DP.dp),
        ) {
            specs.forEach { spec ->
                val key = spec.key
                val entry = SettingsEntry.entries.firstOrNull { it.name == key }
                val labelRes = when (key) {
                    SETTINGS_DOCUMENTATION_KEY -> SettingsEntry.Documentation.title
                    SETTINGS_SHARE_KEY -> SettingsEntry.Share.title
                    else -> entry?.title ?: R.string.settings
                }
                val icon: ImageVector = when (key) {
                    SETTINGS_DOCUMENTATION_KEY -> HugeIcons.Book01
                    SETTINGS_SHARE_KEY -> HugeIcons.Share04
                    else -> entry?.icon ?: HugeIcons.Settings03
                }
                val label = stringResource(labelRes)
                val selected = activeKey == key
                Row(
                    modifier = Modifier
                        .padding(horizontal = 6.dp)
                        .fillMaxWidth()
                        .height(spec.heightDp.dp)
                        .clip(CircleShape)
                        .clickable { onRowAction(key) }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = if (expanded) null else label,
                        tint = if (selected) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = label,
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
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .graphicsLayer { alpha = labelAlpha.value }
                            .then(if (expanded) Modifier else Modifier.clearAndSetSemantics {}),
                    )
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
