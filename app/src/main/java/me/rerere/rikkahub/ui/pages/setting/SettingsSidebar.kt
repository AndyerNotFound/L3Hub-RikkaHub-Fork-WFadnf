package me.rerere.rikkahub.ui.pages.setting

import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowLeft01
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Book01
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.LookTop
import me.rerere.hugeicons.stroke.Menu03
import me.rerere.hugeicons.stroke.Moon02
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.Share04
import me.rerere.hugeicons.stroke.SmartPhone01
import me.rerere.hugeicons.stroke.Sun01
import me.rerere.rikkahub.BuildConfig
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.context.LocalSharedTransitionScope
import me.rerere.rikkahub.ui.hooks.rememberColorMode
import me.rerere.rikkahub.ui.pages.assistant.detail.AssistantSettingsMenu
import me.rerere.rikkahub.ui.pages.assistant.detail.AssistantSettingsRail
import me.rerere.rikkahub.ui.pages.assistant.detail.LocalAssistantSettingsMenu
import me.rerere.rikkahub.ui.style.FloatingNavigation
import me.rerere.rikkahub.ui.style.LocalFloatingNavigation
import me.rerere.rikkahub.ui.theme.ColorMode
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import me.rerere.rikkahub.ui.theme.rememberContentTransition
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberFixedSpec
import me.rerere.rikkahub.ui.theme.rememberSpatialSpec
import me.rerere.rikkahub.ui.theme.separationBorder
import me.rerere.rikkahub.utils.openUrl

private val SettingsNavigationShape = RoundedCornerShape(24.dp)
private val SettingsMotionEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

private class SettingsSidebarState {
    var expanded by mutableStateOf(false)
        private set

    // 页面转场时同时存在两枚导航胶囊。只配对用户实际点击的那枚，收起动画结束前保留它的 key。
    var source: Any = Any()
        private set

    var assistantMenu: AssistantSettingsMenu? = null
        private set

    fun open(key: Any, menu: AssistantSettingsMenu?) {
        source = key
        assistantMenu = menu
        expanded = true
    }

    fun dismiss() {
        expanded = false
        assistantMenu = null
    }
}

/** 页面和 Dock 始终以整窗测量。侧栏是临时浮层，不把上次打开的状态写入偏好设置。 */
@Composable
internal fun SettingsSidebarShell(
    backStack: List<Screen>,
    isSettingsWindow: Boolean,
    onSelectScreen: (Screen) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val hasMainMenu = shouldShowSettingsSidebar(backStack, isSettingsWindow)
    val visible = hasMainMenu || isAssistantSettingsEditor(backStack.lastOrNull())
    val sidebar = remember(visible) { SettingsSidebarState() }
    val expanded = sidebar.expanded
    val navigation: FloatingNavigation? = if (visible) {
        { back -> SettingsNavigationPill(sidebar, hasMainMenu, back) }
    } else {
        null
    }
    Box(
        modifier = modifier.fillMaxSize().onPreviewKeyEvent { event ->
            if (event.key == Key.Escape && sidebar.expanded) {
                sidebar.dismiss()
                true
            } else {
                false
            }
        },
    ) {
        CompositionLocalProvider(LocalFloatingNavigation provides navigation) {
            Box(
                modifier = Modifier.fillMaxSize().then(
                    if (expanded) Modifier.clearAndSetSemantics {} else Modifier,
                ),
                content = content,
            )
        }
        if (visible) {
            val context = LocalContext.current
            val listScroll = rememberScrollState()
            val effects = rememberEffectsSpec<Float>()
            AnimatedVisibility(visible = expanded, enter = fadeIn(effects), exit = fadeOut(effects)) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = sidebar::dismiss,
                        )
                        .clearAndSetSemantics {},
                )
            }
            AnimatedVisibility(
                visible = expanded,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .safeDrawingPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                enter = EnterTransition.None,
                exit = ExitTransition.None,
            ) {
                // 后注册，优先于 NavDisplay 和详情页的局部返回处理。
                BackHandler(enabled = expanded) { sidebar.dismiss() }
                // 收起时宿主立即释放表单回调；卡片退场期间仍绘制打开时的那一层。
                val assistantMenu = remember(sidebar.source) { sidebar.assistantMenu }
                SettingsRail(
                    assistantMenu = assistantMenu,
                    hasMainMenu = hasMainMenu,
                    modifier = Modifier
                        .navigationBounds(this, sidebar.source)
                        .width(288.dp)
                        .fillMaxHeight(),
                    activeKey = activeSettingsSidebarKey(backStack),
                    scrollState = listScroll,
                    onDismiss = sidebar::dismiss,
                    onRowAction = { key ->
                        if (sidebar.expanded) {
                            sidebar.dismiss()
                            when (key) {
                                SETTINGS_DOCUMENTATION_KEY -> openSettingsDocs(context)
                                SETTINGS_SHARE_KEY -> shareSettingsApp(context)
                                else -> SettingsEntry.valueOf(key).screen?.let(onSelectScreen)
                            }
                        }
                    },
                )
            }
        }
    }
}

/** 两端边界共用 24dp 圆角：48dp 高时是胶囊，展开后是悬浮卡片。只变换外框，不缩放文字。 */
@Composable
private fun Modifier.navigationBounds(scope: AnimatedVisibilityScope, key: Any): Modifier {
    if (!LocalAnimationsEnabled.current) return this
    val spatial = rememberSpatialSpec<Rect>()
    val effects = rememberEffectsSpec<Float>()
    return with(LocalSharedTransitionScope.current) {
        sharedBounds(
            sharedContentState = rememberSharedContentState(key),
            animatedVisibilityScope = scope,
            boundsTransform = BoundsTransform { _, _ -> spatial },
            resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
            clipInOverlayDuringTransition = OverlayClip(SettingsNavigationShape),
            enter = fadeIn(effects),
            exit = fadeOut(effects),
        )
    }
}

// 变换时只裁剪内容：按钮不跟着外框移到卡片中央，长标签也不用逐帧换行。
@Composable
private fun Modifier.navigationContentSize(): Modifier {
    if (!LocalAnimationsEnabled.current) return this
    return with(LocalSharedTransitionScope.current) { skipToLookaheadSize() }
}

@Composable
private fun SettingsNavigationPill(
    sidebar: SettingsSidebarState,
    hasMainMenu: Boolean,
    back: @Composable () -> Unit,
) {
    val assistantMenu = LocalAssistantSettingsMenu.current
    if (!hasMainMenu && assistantMenu == null) {
        back()
        return
    }
    val key = remember { Any() }
    val colors = MaterialTheme.colorScheme
    // 把占位留在标题行里，展开时标题与操作不会重新居中。
    Box(modifier = Modifier.size(width = 96.dp, height = 48.dp)) {
        AnimatedVisibility(
            visible = !sidebar.expanded || sidebar.source !== key,
            enter = EnterTransition.None,
            exit = ExitTransition.None,
        ) {
            Surface(
                modifier = Modifier.navigationBounds(this, key).fillMaxSize(),
                shape = SettingsNavigationShape,
                color = colors.surfaceContainer,
                contentColor = colors.onSurface,
                border = separationBorder(colors.surfaceContainer),
                shadowElevation = 3.dp,
            ) {
                Row(
                    modifier = Modifier.navigationContentSize(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { sidebar.open(key, assistantMenu) }, modifier = Modifier.size(48.dp)) {
                        Icon(HugeIcons.Menu03, stringResource(R.string.settings_sidebar_expand))
                    }
                    back()
                }
            }
        }
    }
}

@Composable
private fun SettingsRail(
    assistantMenu: AssistantSettingsMenu?,
    hasMainMenu: Boolean,
    activeKey: String?,
    scrollState: ScrollState,
    onDismiss: () -> Unit,
    onRowAction: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    var showAssistant by remember(assistantMenu) { mutableStateOf(assistantMenu != null) }
    val title = stringResource(if (showAssistant) R.string.assistant_page_title else R.string.settings)
    val levelTransition = rememberContentTransition()
    val closeFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { closeFocus.requestFocus() }
    Surface(
        modifier = modifier.semantics { paneTitle = title },
        shape = SettingsNavigationShape,
        color = colors.surfaceContainer,
        contentColor = colors.onSurface,
        border = separationBorder(colors.surfaceContainer),
        shadowElevation = 10.dp,
    ) {
        Column(modifier = Modifier.navigationContentSize().fillMaxSize().padding(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (showAssistant && hasMainMenu) {
                    IconButton(onClick = { showAssistant = false }) {
                        Icon(HugeIcons.ArrowLeft01, stringResource(R.string.back))
                    }
                } else {
                    Icon(
                        imageVector = if (showAssistant) HugeIcons.LookTop else HugeIcons.Settings03,
                        contentDescription = null,
                        tint = colors.primary,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (showAssistant && assistantMenu != null) {
                            assistantMenu.assistantName
                        } else {
                            "v${BuildConfig.VERSION_NAME}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.focusRequester(closeFocus)) {
                    Icon(HugeIcons.Cancel01, stringResource(R.string.settings_sidebar_collapse))
                }
            }
            // 只替换卡片里的列表，层级切换不走 Navigator，表单及其助手选择保持原样。
            AnimatedContent(
                targetState = showAssistant,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                transitionSpec = { levelTransition },
                label = "settingsMenuLevel",
            ) { assistantLevel ->
                if (assistantLevel && assistantMenu != null) {
                    AssistantSettingsRail(
                        selectedTab = assistantMenu.selectedTab,
                        onSelectTab = { tab ->
                            if (showAssistant) {
                                assistantMenu.onSelectTab(tab)
                                onDismiss()
                            }
                        },
                        onManage = if (hasMainMenu) {
                            { if (showAssistant) onRowAction(SettingsEntry.Assistants.name) }
                        } else {
                            null
                        },
                    )
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        SettingsThemePill()
                        SettingsRailList(
                            activeKey = activeKey,
                            scrollState = scrollState,
                            hasAssistantSubmenu = assistantMenu != null,
                            onRowAction = { key ->
                                if (!showAssistant) {
                                    if (key == SettingsEntry.Assistants.name && assistantMenu != null) {
                                        showAssistant = true
                                    } else {
                                        onRowAction(key)
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsThemePill() {
    var mode by rememberColorMode()
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = {
            mode = when (mode) {
                ColorMode.SYSTEM -> ColorMode.LIGHT
                ColorMode.LIGHT -> ColorMode.DARK
                ColorMode.DARK -> ColorMode.SYSTEM
            }
        },
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        shape = CircleShape,
        color = colors.tertiaryContainer,
        contentColor = colors.onTertiaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = when (mode) {
                    ColorMode.SYSTEM -> HugeIcons.SmartPhone01
                    ColorMode.LIGHT -> HugeIcons.Sun01
                    ColorMode.DARK -> HugeIcons.Moon02
                },
                contentDescription = stringResource(R.string.settings_sidebar_switch_theme),
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = stringResource(
                    when (mode) {
                        ColorMode.SYSTEM -> R.string.setting_page_color_mode_system
                        ColorMode.LIGHT -> R.string.setting_page_color_mode_light
                        ColorMode.DARK -> R.string.setting_page_color_mode_dark
                    },
                ),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SettingsRailList(
    activeKey: String?,
    hasAssistantSubmenu: Boolean,
    scrollState: ScrollState,
    onRowAction: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val specs = remember { settingsRailRowSpecs() }
    val density = LocalDensity.current
    val gliderOffsetDp = sidebarGliderOffsetDp(specs, activeKey)
    val targetYPx = with(density) {
        (gliderOffsetDp ?: SETTINGS_RAIL_LIST_TOP_PADDING_DP.toFloat()).dp.toPx()
    }
    // 再次展开尽量留在原滚动位置；从别处直达靠后分区时，把选中行带入视口。
    val viewport = scrollState.viewportSize
    LaunchedEffect(viewport) {
        if (viewport > 0 && gliderOffsetDp != null) {
            val top = targetYPx.toInt()
            val bottom = top + with(density) { SETTINGS_RAIL_ITEM_HEIGHT_DP.dp.roundToPx() }
            if (top < scrollState.value || bottom > scrollState.value + viewport) {
                scrollState.scrollTo(((top + bottom - viewport) / 2).coerceAtLeast(0))
            }
        }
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

    Box(modifier = modifier.fillMaxWidth().clipToBounds()) {
        // 常驻单个胶囊，位移与透明度都在绘制阶段读取，滚动时与列表像素对齐。
        Box(
            modifier = Modifier
                .fillMaxWidth()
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
                    bottom = 12.dp,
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
                SettingsMenuRow(
                    icon = icon,
                    label = stringResource(labelRes),
                    isSelected = activeKey == key,
                    hasSubmenu = hasAssistantSubmenu && entry == SettingsEntry.Assistants,
                    heightDp = spec.heightDp,
                    onClick = { onRowAction(key) },
                )
            }
        }
    }
}

@Composable
internal fun SettingsMenuRow(
    icon: ImageVector,
    label: String,
    isSelected: Boolean,
    modifier: Modifier = Modifier,
    heightDp: Int = SETTINGS_RAIL_ITEM_HEIGHT_DP,
    hasSubmenu: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tint = if (isSelected) colors.onSecondaryContainer else colors.onSurfaceVariant
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .clip(CircleShape)
            .semantics { selected = isSelected }
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (hasSubmenu) {
            Icon(HugeIcons.ArrowRight01, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        }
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
