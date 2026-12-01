package me.rerere.rikkahub.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowDpSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.arkivanov.decompose.extensions.compose.stack.Children
import com.arkivanov.decompose.extensions.compose.stack.animation.StackAnimation
import com.arkivanov.decompose.extensions.compose.subscribeAsState
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.db.DatabaseMigrationTracker
import me.rerere.rikkahub.data.db.MigrationState
import me.rerere.rikkahub.nav.DetailDestination
import me.rerere.rikkahub.nav.NavChild
import me.rerere.rikkahub.nav.RootComponent
import me.rerere.rikkahub.ui.components.ui.ColumnResizeHandle
import me.rerere.rikkahub.ui.components.ui.TTSController
import me.rerere.rikkahub.ui.context.LocalASRState
import me.rerere.rikkahub.ui.theme.LocalButtonShadow
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalTTSState
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.context.Navigator
import me.rerere.rikkahub.ui.hooks.CustomAsrState
import me.rerere.rikkahub.ui.hooks.CustomTtsState
import me.rerere.rikkahub.ui.hooks.rememberCustomAsrState
import me.rerere.rikkahub.ui.hooks.rememberCustomTtsState
import me.rerere.rikkahub.ui.pages.setting.SettingRail
import me.rerere.rikkahub.ui.pages.setting.isSettingBoard
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.slideDurationMillis
import me.rerere.rikkahub.utils.getActivity
import me.rerere.ui.toast.Toaster
import me.rerere.ui.toast.rememberToasterState

/**
 * 一条 Decompose 栈的完整外壳：CompositionLocal、两列铺开、返回处理、迁移遮罩、Toast。
 *
 * <p>抽出来是为了让两个 Activity 复用同一份：[me.rerere.rikkahub.RouteActivity] 跑整条
 * 主历史，[me.rerere.rikkahub.ui.activity.SettingsActivity] 只跑设置那一段。
 * 两边要的是同一套观感——横屏两列、返回归属、转场曲线——各写一遍必然分叉。
 *
 * <p>为什么不是把整个 `AppRoutes` 抽成 composable 就完事：`AppRoutes` 里还缠着
 * 应用锁、TTS/ASR 事件总线、图片加载器这些**进程级**的东西，它们属于宿主 Activity。
 * 这里只收「页面怎么排」，收不到的那些由调用方在外面套好。
 *
 * @param component 这条外壳要渲染的导航栈
 * @param navigator 导航器。设置页里是它自己的那一个
 * @param settings  当前设置。设置页里由它自己的 Store 提供
 * @param allowSettingRail 要不要显示设置左栏。设置页自己那一段不需要再来一条
 * @param tts  语音朗读状态。宿主已经有一份时必须传进来 —— 这里再 new 一份，
 *             事件总线把话送进 A 那份、页面读的是 B 那份，按了播放没声音
 * @param asr  语音识别状态，理由同上
 */
@Composable
fun NavScaffold(
    component: RootComponent,
    navigator: Navigator,
    settings: Settings,
    modifier: Modifier = Modifier,
    allowSettingRail: Boolean = true,
    tts: CustomTtsState = rememberCustomTtsState(),
    asr: CustomAsrState = rememberCustomAsrState(),
) {
    val toastState = rememberToasterState()
    val migrationState by DatabaseMigrationTracker.state.collectAsStateWithLifecycle()

    val backStack by component.childStack.subscribeAsState()
    val sideStack by component.sideStack.subscribeAsState()

    CompositionLocalProvider(
        LocalNavController provides navigator,
        LocalSettings provides settings,
        LocalButtonShadow provides settings.displaySetting.buttonShadow,
        LocalToaster provides toastState,
        LocalTTSState provides tts,
        LocalASRState provides asr,
        // 行点下去时把这一行的矩形记到窗口的账本上（见 ContainerTransform.kt）
        LocalContainerTransform provides component.containerTransform,
    ) {
        TTSController()
        Box(
            modifier = modifier
                .fillMaxSize()
                .semantics { testTagsAsResourceId = true }
                .background(MaterialTheme.colorScheme.background)
        ) {
            // 根栈带预测性返回；右列详情页不接手势，走同一套 fade + slide + scale
            val pageAnimMillis = slideDurationMillis()
            // 只有设置页的进出场走容器变换：别的页没有「从哪一行长出来」这回事。
            // lambda 只闭包住账本本身，所以 remember 之后照样读到最新的记录
            val containerTransform = component.containerTransform
            val containerOriginOf: (Screen) -> ContainerTransformOrigin? = { screen ->
                if (screen.isSettingBoard()) containerTransform.originOf(screen) else null
            }
            val rootAnimation: StackAnimation<Screen, NavChild> =
                remember(component, pageAnimMillis) {
                    l3HubStackAnimation(
                        backHandler = component.backHandler,
                        onBack = component::pop,
                        durationMillis = pageAnimMillis,
                        // 侧边栏相关的页面沿同一条水平轴移动：
                        // 聊天↔侧边栏 反向（侧边栏在左，从左边推入），
                        // 侧边栏↔其他页 正向（往里走一层）。
                        sharedAxisMode = { newScreen, oldScreen, _ ->
                            homeAxisMode(newScreen, oldScreen)
                        },
                        containerOriginOf = containerOriginOf,
                    )
                }
            val sideAnimation: StackAnimation<DetailDestination, NavChild> =
                remember(pageAnimMillis) {
                    l3HubDetailAnimation(
                        durationMillis = pageAnimMillis,
                        containerOriginOf = { destination ->
                            (destination as? DetailDestination.Page)?.screen?.let(containerOriginOf)
                        },
                    )
                }

            val windowDpSize = currentWindowDpSize()
            val landscape = windowDpSize.width > windowDpSize.height
            val expanded = landscape && windowDpSize.width >= 600.dp
            SideEffect { component.setColumnsExpanded(expanded) }
            val currentScreen = backStack.active.configuration
            // 设置板：左列常驻一级选项，中列放分区页
            val showSettingRail = allowSettingRail && expanded && currentScreen.isSettingBoard()
            val showSideColumn = expanded && sideStack.items.size > 1

            NavigationBackHandler(
                component = component,
                depth = component.depth,
                ownsBack = sideStack.items.size > 1,
            )
            HideStatusBarInLandscape(landscape)

            val settingRailWidth by animateDpAsState(
                targetValue = if (showSettingRail) 224.dp else 0.dp,
                animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                label = "settingRailWidth",
            )
            var settingSplit by rememberSaveable { mutableStateOf(0.42f) }
            val settingContentWidth = (windowDpSize.width - 224.dp).coerceAtLeast(1.dp)
            var rightColumnResizing by remember { mutableStateOf(false) }
            val rightColumnFraction by animateFloatAsState(
                targetValue = if (showSideColumn) 1f - settingSplit else 0f,
                animationSpec = if (rightColumnResizing) {
                    snap()
                } else {
                    MaterialTheme.motionScheme.defaultSpatialSpec()
                },
                label = "settingRightColumn",
            )

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    // 横屏的挖孔在侧边：整块内容让开它，insets 被消费后子页面里的顶栏
                    // 不会再各自让一遍（否则三栏里中列会离左栏多出一段刘海宽的空当）
                    .then(
                        if (landscape) {
                            Modifier.windowInsetsPadding(
                                WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal),
                            )
                        } else {
                            Modifier
                        },
                    ),
            ) {
                if (settingRailWidth > 0.dp) {
                    Box(
                        modifier = Modifier
                            .width(settingRailWidth)
                            .fillMaxHeight()
                            .clipToBounds(),
                    ) {
                        SettingRailAppearance {
                            SettingRail(
                                current = currentScreen,
                                // 换分区时退到设置首页再入栈，上一分区的下钻页一起收掉
                                onNavigate = { target ->
                                    navigator.navigate(target) {
                                        popUpTo(Screen.Setting)
                                        launchSingleTop = true
                                    }
                                },
                            )
                        }
                    }
                }
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    val contentWidth = maxWidth
                    val minRightFraction = 0.34f
                    val middleTargetWidth = if (showSideColumn) {
                        contentWidth * (1f - minRightFraction)
                    } else {
                        contentWidth
                    }
                    val middleColumnWidth by animateDpAsState(
                        targetValue = middleTargetWidth,
                        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                        label = "settingMiddleWidth",
                    )
                    val rightColumnWidth = (contentWidth * rightColumnFraction)
                        .coerceIn(1.dp, contentWidth)

                    Children(
                        stack = backStack,
                        modifier = Modifier
                            .width(middleColumnWidth)
                            .fillMaxHeight(),
                        animation = rootAnimation,
                    ) { child ->
                        NavChildContent(child.instance, navigator)
                    }

                    // 右列：只放主列之后的下钻页；宽度超出中列留出的那部分时，
                    // 从右边盖住中列，而不是把中列压窄
                    if (rightColumnFraction > 0.001f) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .width(rightColumnWidth)
                                .fillMaxHeight(),
                        ) {
                            ColumnResizeHandle(
                                onDrag = { delta ->
                                    settingSplit = (settingSplit + delta.value / settingContentWidth.value)
                                        .coerceIn(0.28f, 0.66f)
                                },
                                onDragStart = { rightColumnResizing = true },
                                onDragEnd = { rightColumnResizing = false },
                            )
                            Children(
                                stack = sideStack,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                animation = sideAnimation,
                            ) { child ->
                                NavChildContent(child.instance, navigator)
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = migrationState is MigrationState.Migrating,
                enter = fadeIn(rememberEffectsSpec<Float>()),
                exit = fadeOut(rememberEffectsSpec<Float>()),
                modifier = Modifier.fillMaxSize()
            ) {
                val state = migrationState as? MigrationState.Migrating
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        CircularProgressIndicator()
                        Text(
                            text = stringResource(R.string.db_migrating),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        if (state != null) {
                            Text(
                                text = "v${state.from} → ${state.to}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            Toaster(
                state = toastState,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
    }
}

/**
 * 栈顶内容渲染：每页拿到自己的 [NavChild] 当 ViewModelStoreOwner
 * （koinViewModel 默认读 LocalViewModelStoreOwner，作用域与 nav3 的
 * ViewModelStore decorator 对齐），路由分发见 `ui/navigation/ScreenPages.kt`。
 */
@Composable
internal fun NavChildContent(child: NavChild, navigator: Navigator) {
    val screen = child.screen
    if (screen == null) {
        // 右列的空槽位（DetailDestination.None）：右列可见但还没有详情页
        Box(modifier = Modifier.fillMaxSize())
    } else {
        // 页面拿自己那一列的导航器与自己的 ViewModelStore：返回不跨列，store 随栈位置销毁
        CompositionLocalProvider(
            LocalNavController provides navigator,
            androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner provides child,
        ) {
            RouteAppearance(screen) {
                ScreenContent(screen)
            }
        }
    }
}

/**
 * 横屏隐藏状态栏，让页面顶栏直接贴到屏幕顶边；回到竖屏再显示出来。
 *
 * 判据用窗口尺寸而不是 Configuration：Activity 的 configChanges 含 orientation，转屏不重建，
 * 只能听测量结果。onResume 再补一次，转屏发生在后台时回来也能对上。
 */
@Composable
private fun HideStatusBarInLandscape(landscape: Boolean) {
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val controller = remember(view) {
        view.context.getActivity()?.let { WindowCompat.getInsetsController(it.window, view) }
    }
    DisposableEffect(controller, lifecycleOwner, landscape) {
        val applyBars = {
            val bars = controller
            if (bars != null) {
                if (landscape) {
                    bars.systemBarsBehavior =
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    bars.hide(WindowInsetsCompat.Type.statusBars())
                } else {
                    bars.show(WindowInsetsCompat.Type.statusBars())
                }
            }
        }
        applyBars()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) applyBars()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

