package me.rerere.rikkahub

import me.rerere.rikkahub.ui.navigation.migrateRetiredNavigationState
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigation.BackNavigationBehavior
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.network.cachecontrol.CacheControlCacheStrategy
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import com.google.android.material.transition.platform.MaterialContainerTransformSharedElementCallback
import kotlin.uuid.Uuid
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.datastore.AppLockStateStore
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.db.DatabaseMigrationTracker
import me.rerere.rikkahub.data.db.MigrationState
import me.rerere.rikkahub.data.event.AppEvent
import me.rerere.rikkahub.data.event.AppEventBus
import me.rerere.rikkahub.data.repository.MediaCreationRepository
import me.rerere.rikkahub.service.MediaCreationForegroundService
import me.rerere.rikkahub.ui.activity.AppLockActivity
import me.rerere.rikkahub.ui.activity.AppLockScreen
import me.rerere.rikkahub.ui.activity.SafeModeActivity
import me.rerere.rikkahub.ui.activity.activityOrientation
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.BubbleChat
import me.rerere.hugeicons.stroke.ChartColumn
import me.rerere.hugeicons.stroke.ImageToVideo
import me.rerere.hugeicons.stroke.LanguageCircle
import me.rerere.hugeicons.stroke.LookTop
import me.rerere.hugeicons.stroke.MessageAdd01
import me.rerere.hugeicons.stroke.Search01
import me.rerere.hugeicons.stroke.UserCircle
import me.rerere.rikkahub.ui.components.fab.AppFabSide
import me.rerere.rikkahub.ui.components.fab.AppFabSpec
import me.rerere.rikkahub.ui.components.fab.AppFabWheelItem
import me.rerere.rikkahub.ui.components.fab.SpectrumColors
import me.rerere.rikkahub.ui.components.fab.AppFabHost
import me.rerere.rikkahub.ui.components.ai.LocalNewChatReveal
import me.rerere.rikkahub.ui.components.ai.rememberNewChatRevealModifier
import me.rerere.rikkahub.ui.components.ai.NewChatReveal
import me.rerere.rikkahub.ui.components.fab.AppFabState
import me.rerere.rikkahub.ui.components.fab.LocalAppFab
import me.rerere.rikkahub.ui.components.fab.LocalFabRoute
import me.rerere.rikkahub.ui.components.fab.rememberAppFabHider
import me.rerere.rikkahub.ui.components.fab.rememberAppFabScrollModifier
import me.rerere.rikkahub.ui.components.ui.TTSController
import me.rerere.rikkahub.ui.context.LocalASRState
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalSharedTransitionScope
import me.rerere.rikkahub.ui.context.LocalTTSState
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.context.Navigator
import me.rerere.rikkahub.ui.hooks.rememberCustomAsrState
import me.rerere.rikkahub.ui.hooks.rememberCustomTtsState
import me.rerere.rikkahub.ui.navigation.ScreenContent
import me.rerere.rikkahub.ui.pages.assistant.rememberAssistantDetailTransitions
import me.rerere.rikkahub.ui.pages.home.HomeDetailPlaceholder
import me.rerere.rikkahub.ui.pages.home.homePaneDirective
import me.rerere.rikkahub.ui.theme.LocalButtonShadow
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import me.rerere.rikkahub.ui.theme.RikkahubTheme
import me.rerere.rikkahub.ui.theme.SettingsSubpageTheme
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberFadeEnter
import me.rerere.rikkahub.ui.theme.rememberFadeExit
import me.rerere.rikkahub.ui.theme.rememberSlideSpec
import me.rerere.rikkahub.utils.AppLanguage
import me.rerere.rikkahub.utils.CrashHandler
import me.rerere.rikkahub.utils.SavedStateBudget
import me.rerere.rikkahub.utils.openUsageAccessSettings
import me.rerere.ui.toast.ToasterWindow
import me.rerere.ui.toast.rememberToasterState
import okhttp3.OkHttpClient
import org.koin.android.ext.android.inject
import org.koin.compose.koinInject

private const val TAG = "RouteActivity"
private const val ACTION_TRANSLATE = "me.rerere.rikkahub.action.TRANSLATE"
private const val ACTION_MEDIA_CREATION = "me.rerere.rikkahub.action.MEDIA_CREATION"
private const val EXTRA_CONVERSATION_ID = "conversationId"

/** 打开指定会话的聊天页 */
fun conversationIntent(context: Context, conversationId: String): Intent =
    Intent(context, RouteActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        putExtra(EXTRA_CONVERSATION_ID, conversationId)
    }

internal fun shouldShowGenericFallbackFab(route: NavKey?): Boolean =
    route != Screen.SettingPreferencesGeneral

open class RouteActivity : ComponentActivity() {
    private val childHost = this as? Navigator.ChildHost

    // 切换到另一个 RouteActivity 时新窗口先 START，旧窗口再 STOP。最后一个窗口离开才计时上锁。
    private companion object {
        var startedRoutes = 0
    }

    override fun onStart() {
        super.onStart()
        startedRoutes++
    }

    override fun onStop() {
        startedRoutes--
        val current = settingsStore.settingsFlow.value
        if (!current.init && current.appLockEnabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        if (startedRoutes == 0 && !appLockState.locked) {
            if (current.init) {
                appLockState.markLeft(null)
            } else if (current.appLockEnabled) {
                appLockState.markLeft(current.appLockTimeoutMinutes)
            }
        }
        super.onStop()
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    private val okHttpClient by inject<OkHttpClient>()
    private val settingsStore by inject<SettingsStore>()
    private val appLockState by lazy { AppLockStateStore(this) }
    private val mediaCreationRepository by inject<MediaCreationRepository>()
    private var navStack: MutableList<NavKey>? = null
    private val pendingIntents = ArrayDeque<Intent>()

    protected fun replaceChatRoot(chat: Screen.Chat) {
        val stack = navStack ?: return
        Navigator(stack).clearAndNavigate(chat)
    }

    // Volume key listener registry — last registered handler wins
    internal val volumeKeyListeners = mutableListOf<(isVolumeUp: Boolean) -> Boolean>()

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            val isVolumeUp = when (event.keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> true
                KeyEvent.KEYCODE_VOLUME_DOWN -> false
                else -> return super.dispatchKeyEvent(event)
            }
            if (volumeKeyListeners.lastOrNull()?.invoke(isVolumeUp) == true) return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        window.requestFeature(Window.FEATURE_ACTIVITY_TRANSITIONS)
        enableEdgeToEdge()
        disableNavigationBarContrast()
        migrateRetiredNavigationState(savedInstanceState)
        super.onCreate(savedInstanceState)
        if (CrashHandler.hasCrashed(this)) {
            startActivity(Intent(this, SafeModeActivity::class.java))
            finish()
            return
        }
        // 单栏聊天和设置首页也可以继续打开下一级共享元素窗口。
        if (childHost == null || childHost.root == Screen.Setting || childHost.root is Screen.Chat) {
            setExitSharedElementCallback(MaterialContainerTransformSharedElementCallback())
            window.exitTransition = null
            window.reenterTransition = null
            // 缩回由子页的 Material 动画负责；首页卡片不再跑默认 Move 或切到 GhostView。
            window.sharedElementReenterTransition = null
            window.sharedElementsUseOverlay = false
        }
        if (childHost == null) {
            if (savedInstanceState == null) handleIntent(intent)
        } else if (childHost.root == null) {
            finish()
            return
        }
        setContent {
            RikkahubTheme {
                setSingletonImageLoaderFactory { context ->
                    ImageLoader.Builder(context)
                        .crossfade(true)
                        .components {
                            add(
                                OkHttpNetworkFetcherFactory(
                                    callFactory = { okHttpClient },
                                    cacheStrategy = { CacheControlCacheStrategy() },
                                )
                            )
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                                add(AnimatedImageDecoder.Factory())
                            } else {
                                add(GifDecoder.Factory())
                            }
                            add(SvgDecoder.Factory(scaleToDensity = true))
                        }
                        .build()
                }
                var locked by remember { mutableStateOf(appLockState.shouldLock()) }
                val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle()
                val awaitingSettings = settings.init && !locked && appLockState.leftAt != 0L

                // 显示模式：竖屏 / 横屏 / 自动 / 跟随系统。改动即时生效；
                // 大屏机型上系统会忽略固定方向，见 DisplayModeOrientation.kt
                LaunchedEffect(settings.displaySetting.displayMode) {
                    requestedOrientation = settings.displaySetting.displayMode.activityOrientation
                }

                fun launchLockActivity() {
                    if (isFinishing || isDestroyed) return
                    startActivity(
                        Intent(this@RouteActivity, AppLockActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
                            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    )
                }

                fun evaluateLock() {
                    val current = settingsStore.settingsFlow.value
                    if (current.init) return
                    if (!current.appLockEnabled) {
                        if (appLockState.locked || appLockState.pendingLockAt != 0L || appLockState.leftAt != 0L) {
                            appLockState.clear()
                        }
                        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        locked = false
                        return
                    }
                    if (appLockState.locked) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        locked = true
                        return
                    }
                    val deadline = appLockState.lockDeadline(current.appLockTimeoutMinutes)
                    if (deadline > 0L && System.currentTimeMillis() >= deadline) {
                        appLockState.markLocked()
                        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        locked = true
                    } else {
                        if (appLockState.pendingLockAt != 0L || appLockState.leftAt != 0L) {
                            appLockState.clearPending()
                        }
                        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        locked = false
                    }
                }

                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_START) evaluateLock()
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                LaunchedEffect(settings.init, settings.appLockEnabled) {
                    evaluateLock()
                }

                LaunchedEffect(locked) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        setRecentsScreenshotEnabled(!locked)
                    }
                    if (locked) launchLockActivity()
                }

                val lockFadeSpec = rememberEffectsSpec<Float>()
                val lockProgress = remember { Animatable(0f) }
                var lockDialogShown by remember { mutableStateOf(locked) }
                LaunchedEffect(locked) {
                    if (locked) {
                        lockDialogShown = true
                        lockProgress.animateTo(1f, lockFadeSpec)
                    } else if (lockDialogShown) {
                        lockProgress.animateTo(0f, lockFadeSpec)
                        lockDialogShown = false
                    }
                }

                // 启动占位与正式内容底色相同，直接切换能更早挂载首屏，不再加过渡。
                if (awaitingSettings) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                    )
                } else {
                    Box(
                        modifier = if (locked) {
                            Modifier
                                .fillMaxSize()
                                .clearAndSetSemantics {}
                        } else {
                            Modifier.fillMaxSize()
                        },
                    ) {
                        AppRoutes()
                    }
                }
                if (locked || lockDialogShown) {
                    Dialog(
                        onDismissRequest = {},
                        properties = DialogProperties(
                            usePlatformDefaultWidth = false,
                            dismissOnBackPress = false,
                            dismissOnClickOutside = false,
                            decorFitsSystemWindows = false,
                        ),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    val progress = lockProgress.value.coerceIn(0f, 1f)
                                    alpha = progress
                                    val scale = 0.94f + 0.06f * progress
                                    scaleX = scale
                                    scaleY = scale
                                },
                        ) {
                            AppLockScreen(onUnlock = ::launchLockActivity)
                        }
                    }
                }
            }
        }
    }

    private fun disableNavigationBarContrast() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
    }

    /**
     * 整包 saved state 跟着 activityStopped 走 Binder，单笔上限约 1MB。
     * 撑爆的后果不是「这一页状态没恢复」那么轻：整包作废之外，进程还常被系统收拾，
     * 切回来是冷启动，草稿、滚动位置、面板标签全丢。
     *
     * [super] 里 Compose 的 registry 已经写完，所以这里能看见最终体积；
     * 超预算就摘掉最大的几条叶子，宁可少恢复一点，也不让整包超限。
     */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        SavedStateBudget.trim(outState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent) {
        val backStack = navStack ?: run {
            // Compose 尚未创建导航栈，待就绪后处理。
            pendingIntents.addLast(intent)
            return
        }
        val destination = when (intent.action) {
            ACTION_TRANSLATE -> Screen.Translator
            ACTION_MEDIA_CREATION -> {
                openNewMediaCreation(backStack)
                null
            }
            Intent.ACTION_SEND -> Screen.ShareHandler(
                text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty(),
                streamUri = intent.getStringExtra(Intent.EXTRA_STREAM),
            )
            Intent.ACTION_PROCESS_TEXT -> Screen.ShareHandler(
                text = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString().orEmpty(),
            )
            else -> mediaCreationDestination(intent)
                ?: intent.getStringExtra(EXTRA_CONVERSATION_ID)?.let { conversationId ->
                    val chat = Screen.Chat(conversationId)
                    val navigator = Navigator(backStack)
                    // IM 模式下聊天页要紧挨着栈底的 Home，宽屏才能并排显示
                    if (navigator.isImMode) {
                        if (navigator.currentChat?.id != conversationId) navigator.navigateToChat(chat)
                        null
                    } else {
                        chat
                    }
                }
        }
        if (destination != null && backStack.lastOrNull() != destination) {
            backStack.add(destination)
        }
    }

    // 快捷方式没有指定会话，打开一个空会话
    private fun openNewMediaCreation(backStack: MutableList<NavKey>) {
        lifecycleScope.launch {
            val destination = Screen.MediaCreation(mediaCreationRepository.newSession().id.toString())
            if (backStack.lastOrNull() != destination) backStack.add(destination)
        }
    }

    // 媒体创作的通知带着会话 ID，点击后直接打开那个会话
    private fun mediaCreationDestination(intent: Intent): Screen? {
        val sessionId = intent.getStringExtra(MediaCreationForegroundService.EXTRA_MEDIA_SESSION_ID) ?: return null
        return runCatching { Uuid.parse(sessionId) }.getOrNull()?.let { Screen.MediaCreation(it.toString()) }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    fun AppRoutes() {
        val toastState = rememberToasterState()
        val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle()
        val tts = rememberCustomTtsState()
        val asr = rememberCustomAsrState()
        val eventBus = koinInject<AppEventBus>()
        LaunchedEffect(tts) {
            if (childHost != null) return@LaunchedEffect
            eventBus.events.collect { event ->
                when (event) {
                    is AppEvent.Speak -> tts.speak(event.text)
                    is AppEvent.OpenUsageAccessSettings -> this@RouteActivity.openUsageAccessSettings()
                    is AppEvent.ChatGenerationUpdate -> Unit // 由 ChatNotificationManager 消费
                    is AppEvent.ChatGenerationStatus -> Unit // 由 ChatNotificationManager 消费
                    is AppEvent.ChatGenerationEnded -> Unit // 由 ChatNotificationManager 消费
                }
            }
        }
        val migrationState by DatabaseMigrationTracker.state.collectAsStateWithLifecycle()

        // LWA 只有 IM 一种形态：主窗口永远从首页起步，聊天页压在它上面
        val startScreen = childHost?.root ?: Screen.Home

        val backStack = rememberNavBackStack(startScreen)
        val navigator = remember(backStack) { Navigator(backStack, childHost) }
        if (childHost != null) {
            BackHandler(enabled = backStack.size == 1) { childHost.close() }
        }
        val imMode by remember(backStack) { derivedStateOf { backStack.firstOrNull() == Screen.Home } }
        // IM 模式宽屏时首页和聊天页并排；返回键先关掉右侧的会话，和手机上从聊天页返回首页一致
        val listDetailStrategy = rememberListDetailSceneStrategy<NavKey>(
            backNavigationBehavior = BackNavigationBehavior.PopLatest,
            directive = homePaneDirective(),
        )
        SideEffect {
            navStack = backStack
            while (pendingIntents.isNotEmpty()) {
                handleIntent(pendingIntents.removeFirst())
            }
        }

        val assistantTransitions = rememberAssistantDetailTransitions()
        val routeMotion = rememberRouteMotionSpecs()
        val revealClock = rememberSlideSpec<Float>(easing = LinearEasing)
        val chatTransitions = rememberChatRouteTransitions()
        val appFab = remember(backStack) { AppFabState { backStack.lastOrNull() } }
        val animationsEnabled = LocalAnimationsEnabled.current
        val newChatReveal = remember(animationsEnabled) { NewChatReveal(animationsEnabled) }
        val destinationNow = backStack.lastOrNull()
        // 快速返回或跳转到另一页时，即便原目标尚未进入组合，也要交还全局按钮。
        newChatReveal.current?.takeUnless { it.matches(destinationNow) }?.let { pending ->
            SideEffect { newChatReveal.finish(pending) }
        }

        fun goHomeTab(index: Int) {
            appFab.requestHomeTab(index)
            navigator.navigate(Screen.Home) {
                popUpTo(Screen.Home)
                launchSingleTop = true
            }
        }

        fun openScreenFromFab(screen: Screen) {
            newChatReveal.start(screen, appFab.takeTransitionSource())
            navigator.navigate(screen)
        }

        val fallbackFab = AppFabSpec(
            icon = HugeIcons.MessageAdd01,
            label = stringResource(R.string.history_page_new_conversation),
            onClick = {
                appFab.requestNewChat()
                navigator.navigate(Screen.Home) {
                    popUpTo(Screen.Home)
                    launchSingleTop = true
                }
            },
            sides = listOf(
                AppFabSide(HugeIcons.ChartColumn, stringResource(R.string.stats_page_title), SpectrumColors[0]) { goHomeTab(0) },
                AppFabSide(HugeIcons.BubbleChat, stringResource(R.string.home_page_tab_conversations), SpectrumColors[1]) { goHomeTab(1) },
                AppFabSide(HugeIcons.LookTop, stringResource(R.string.home_page_tab_assistants), SpectrumColors[5]) { goHomeTab(2) },
                AppFabSide(HugeIcons.UserCircle, stringResource(R.string.home_page_tab_mine), SpectrumColors[6]) { goHomeTab(3) },
            ),
            highlight = 1f,
            wheel = listOf(
                AppFabWheelItem(HugeIcons.ChartColumn, stringResource(R.string.stats_page_title), SpectrumColors[0]) { goHomeTab(0) },
                AppFabWheelItem(HugeIcons.BubbleChat, stringResource(R.string.home_page_tab_conversations), SpectrumColors[1]) { goHomeTab(1) },
                AppFabWheelItem(HugeIcons.LanguageCircle, stringResource(R.string.floating_bar_item_translator), SpectrumColors[2]) {
                    openScreenFromFab(Screen.Translator)
                },
                AppFabWheelItem(HugeIcons.ImageToVideo, stringResource(R.string.floating_bar_item_media_creation), SpectrumColors[3]) {
                    openScreenFromFab(Screen.MediaCreationSessions)
                },
                AppFabWheelItem(HugeIcons.Search01, stringResource(R.string.floating_bar_item_search), SpectrumColors[4]) {
                    openScreenFromFab(Screen.MessageSearch)
                },
                AppFabWheelItem(HugeIcons.LookTop, stringResource(R.string.home_page_tab_assistants), SpectrumColors[5]) { goHomeTab(2) },
                AppFabWheelItem(HugeIcons.UserCircle, stringResource(R.string.home_page_tab_mine), SpectrumColors[6]) { goHomeTab(3) },
            ),
        )
        SideEffect {
            appFab.presentFallback(
                fallbackFab.takeIf { shouldShowGenericFallbackFab(destinationNow) }
            )
        }
        val fabHider = rememberAppFabHider()
        val fabScroll = rememberAppFabScrollModifier(fabHider)
        SharedTransitionLayout {
            CompositionLocalProvider(
                LocalNavController provides navigator,
                LocalSharedTransitionScope provides this,
                LocalSettings provides settings,
                LocalButtonShadow provides settings.displaySetting.buttonShadow,
                LocalToaster provides toastState,
                LocalTTSState provides tts,
                LocalASRState provides asr,
                LocalAppFab provides appFab,
                LocalNewChatReveal provides newChatReveal,
            ) {
                // FloatingX 同名窗口互相替换；聊天窗口退出不能把首页的播放控制器一并注销。
                if (childHost == null) {
                    TTSController()
                } else if (childHost.root is Screen.Chat) {
                    TTSController(windowTag = "home_chat_tts_controller")
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .semantics { testTagsAsResourceId = true }
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .then(fabScroll)
                        ) {
                            NavDisplay(
                                backStack = backStack,
                                sharedTransitionScope = this@SharedTransitionLayout,
                                entryDecorators = listOf(
                                    rememberSaveableStateHolderNavEntryDecorator(),
                                    rememberViewModelStoreNavEntryDecorator(),
                                ),
                                modifier = Modifier.fillMaxSize(),
                                sceneStrategies = listOf(listDetailStrategy),
                                // 同一帧内连续两次返回时 NavDisplay 的返回状态还没更新，会多回调一次，不加判断会把栈弹空
                                onBack = { if (backStack.size > 1) backStack.removeLastOrNull() },
                                // 连续导航时栈可能已经变了，转场只看这一段的目标场景。
                                transitionSpec = {
                                    // 新页由格子轮廓揭开，旧页在同一档时长内退后，不提前卸载或叠加横滑。
                                    val destination = backStack.lastOrNull()
                                    if (newChatReveal.reveals(destination)) {
                                        EnterTransition.None togetherWith (
                                            scaleOut(revealClock, targetScale = 0.96f) + fadeOut(revealClock)
                                        )
                                    } else {
                                        routeEnter(targetState.previousEntries.isEmpty(), routeMotion)
                                    }
                                },
                                popTransitionSpec = { routeReturn(routeMotion) },
                                predictivePopTransitionSpec = { routeReturn(routeMotion) },
                                entryProvider = { key ->
                                    val screen = key as Screen
                                    val metadata = when (screen) {
                                        is Screen.AssistantDetail -> if (screen.fromHomeCard) assistantTransitions else emptyMap()
                                        Screen.Home -> ListDetailSceneStrategy.listPane(
                                            detailPlaceholder = { HomeDetailPlaceholder() },
                                        )
                                        is Screen.Chat -> if (imMode) {
                                            ListDetailSceneStrategy.detailPane()
                                        } else if (newChatReveal.reveals(screen)) {
                                            emptyMap()
                                        } else {
                                            chatTransitions
                                        }
                                        else -> emptyMap()
                                    }
                                    NavEntry<NavKey>(screen, metadata = metadata) {
                                        // 按 entry 记住来源，返回动画期间即使栈已弹出也不切换布局。
                                        val settingsPage = remember(navigator, screen) { navigator.isSettingsSubpage(screen) }
                                        val reveal = rememberNewChatRevealModifier(screen, revealClock)
                                        CompositionLocalProvider(LocalFabRoute provides screen) {
                                            Box(Modifier.fillMaxSize().then(reveal)) {
                                                if (settingsPage) {
                                                    SettingsSubpageTheme { ScreenContent(screen) }
                                                } else {
                                                    ScreenContent(screen)
                                                }
                                            }
                                        }
                                    }
                                },
                            )
                        }
                    }
                    AppFabHost(appFab, hidden = fabHider.hidden)
                    if (BuildConfig.DEBUG) {
                        Text(
                            text = "[开发模式]",
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.7f)
                        )
                    }
                    AnimatedVisibility(
                        visible = migrationState is MigrationState.Migrating,
                        enter = rememberFadeEnter(),
                        exit = rememberFadeExit(),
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
                                        text = "v${state.from} → v${state.to}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    ToasterWindow(
                        state = toastState,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                }
            }
        }
    }
}

