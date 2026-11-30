@file:OptIn(ExperimentalDecomposeApi::class)

package me.rerere.rikkahub

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.network.cachecontrol.CacheControlCacheStrategy
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import com.arkivanov.decompose.DecomposeSettings
import com.arkivanov.decompose.ExperimentalDecomposeApi
import com.arkivanov.decompose.retainedComponent
import com.google.android.material.transition.platform.MaterialContainerTransform
import com.google.android.material.transition.platform.MaterialContainerTransformSharedElementCallback
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import me.rerere.rikkahub.data.datastore.AppLockStateStore
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.event.AppEvent
import me.rerere.rikkahub.data.event.AppEventBus
import me.rerere.rikkahub.data.repository.MediaCreationRepository
import me.rerere.rikkahub.service.MediaCreationForegroundService
import me.rerere.rikkahub.ui.activity.AppLockActivity
import me.rerere.rikkahub.ui.activity.AppLockScreen
import me.rerere.rikkahub.ui.activity.EXTRA_REPLACE_STACK
import me.rerere.rikkahub.ui.activity.EXTRA_ROUTE_SCREEN
import me.rerere.rikkahub.ui.activity.SafeModeActivity
import me.rerere.rikkahub.ui.activity.VolumeKeyDispatch
import me.rerere.rikkahub.ui.activity.activityOrientation
import me.rerere.rikkahub.ui.context.AppNavigator
import me.rerere.rikkahub.nav.NavStack
import me.rerere.rikkahub.nav.RootComponent
import me.rerere.rikkahub.ui.hooks.readBooleanPreference
import me.rerere.rikkahub.ui.hooks.readStringPreference
import me.rerere.rikkahub.ui.hooks.rememberCustomAsrState
import me.rerere.rikkahub.ui.hooks.rememberCustomTtsState
import me.rerere.rikkahub.ui.navigation.NavScaffold
import me.rerere.rikkahub.ui.pages.setting.isSettingSectionPage
import me.rerere.rikkahub.ui.theme.RikkahubTheme
import me.rerere.rikkahub.utils.AppLanguage
import me.rerere.rikkahub.utils.CrashHandler
import me.rerere.rikkahub.utils.JsonInstant
import me.rerere.rikkahub.utils.openUsageAccessSettings
import okhttp3.OkHttpClient
import org.koin.android.ext.android.inject
import org.koin.compose.koinInject
import kotlin.uuid.Uuid

private const val TAG = "RouteActivity"

/** M3 容器变换的标准时长。与 NavActivity 里那个常量同一个值 —— 两边必须一致。 */
private const val CONTAINER_TRANSFORM_MS = 300L
private const val ACTION_TRANSLATE = "me.rerere.rikkahub.action.TRANSLATE"
private const val ACTION_MEDIA_CREATION = "me.rerere.rikkahub.action.MEDIA_CREATION"
private const val EXTRA_CONVERSATION_ID = "conversationId"

/** 打开指定会话的聊天页 */
fun conversationIntent(context: Context, conversationId: String): Intent =
    Intent(context, RouteActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        putExtra(EXTRA_CONVERSATION_ID, conversationId)
    }

/**
 * 带着一条路由打开主窗口。
 *
 * <p>给进程外的入口用：通知、分享、快捷方式。这些 Intent 进来时主窗口可能还没起来，
 * 也可能已经在后台 —— 路由整条序列化过去，[handleIntent] 那边解出来再入栈。
 *
 * <p>不拆成「type + 若干字段」：目的地一多，字段表就要跟着改两处，迟早对不上。
 *
 * @param replaceStack 要不要把整条历史换掉。打开一个会话要换（从历史点进来的会话
 *                     不该把历史留在下面），打开一个设置分区是往上加
 */
fun routeIntent(context: Context, screen: Screen, replaceStack: Boolean = false): Intent =
    Intent(context, RouteActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        putExtra(EXTRA_ROUTE_SCREEN, JsonInstant.encodeToString<Screen>(screen))
        putExtra(EXTRA_REPLACE_STACK, replaceStack)
    }

class RouteActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    private val okHttpClient by inject<OkHttpClient>()
    private val settingsStore by inject<SettingsStore>()
    private val appLockState by lazy { AppLockStateStore(this) }
    private val mediaCreationRepository by inject<MediaCreationRepository>()
    private val rootComponent: RootComponent by lazy {
        retainedComponent { context ->
            RootComponent(
                componentContext = context,
                initialScreens = startScreens(),
                // 能当中列分区首屏的页：设置首页与各分区首屏（判据在 SettingRail.kt）
                isColumnHost = { it.isSettingSectionPage() },
            )
        }
    }

    /**
     * 唯一的导航器：Activity 级入口（通知、分享、快捷方式）与页面共用同一个。
     *
     * <p>主窗口不套 [WindowAwareNavigator]：它的路由语义就是「往这条栈里加一页」，
     * 横屏的设置板要靠这一点把分区页放进中列。要去独立窗口的入口（侧边栏那几行、
     * 快捷栏那几颗）是直接 startActivity 的，不经过这里。
     */
    private val navigator: AppNavigator by lazy { AppNavigator(rootComponent) }

    /**
     * 初始栈：首页在栈底，聊天页压在它上面。
     *
     * 打开 APP 第一眼是聊天界面（栈顶），从会话返回落回首页 —— 首页仍是逻辑根，
     * 首页再返回才退出。两层是「首页是根」这条不变式的自然结果，不是特例：
     * 栈根永远在 index 0，栈顶才是用户看到的那一页。
     *
     * 「启动时新建会话」那条偏好管聊天页这一层：开着就开一个新会话，
     * 关掉就回到上次那个会话。
     *
     * 进程死亡后整条栈走 Decompose stateKeeper 恢复，这里的返回值只在冷启动用一次。
     */
    private fun startScreens(): List<Screen> = listOf(
        NavStack.home(),
        Screen.Chat(
            id = if (readBooleanPreference("create_new_conversation_on_start", true)) {
                Uuid.random().toString()
            } else {
                readStringPreference("lastConversationId") ?: Uuid.random().toString()
            }
        ),
    )


    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            val isVolumeUp = when (event.keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> true
                KeyEvent.KEYCODE_VOLUME_DOWN -> false
                else -> return super.dispatchKeyEvent(event)
            }
            // 注册表在进程级（VolumeKeyDispatch）：会话页会跑在独立窗口里，
            // 那种窗口也得能接管音量键，挂在某一个 Activity 上就漏了
            if (VolumeKeyDispatch.dispatch(isVolumeUp)) return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // 起点这一侧也要开着窗口级转场，否则出发那一段没有，只有到达那一段
        window.requestFeature(Window.FEATURE_ACTIVITY_TRANSITIONS)
        enableEdgeToEdge()
        disableNavigationBarContrast()
        // 这一侧是「起点」：首页里点一行会话 / 一颗设置按钮，容器变换从这里长出去。
        // 两个回调都要挂：
        //  - exit：进去时把共享元素的快照对上；
        //  - enter：返回时**这边是接收方**，系统要在这一侧找到那一行，
        //    映射不到动画就退化成硬切。
        //
        // 还要自己设 sharedElementReturnTransition：系统把「把共享元素送回调用方」
        // 这件事交给调用方播，读的是**调用方**窗口上的这一条。留空的话，
        // 进去有容器变换、回来只剩一帧生硬跳回 —— 也就是「返回效果没了」。
        //
        // 必须在 super.onCreate 之前挂上：恢复现场时系统照当时的回调重建转场对象，
        // 晚一步，进程被回收后重进就只剩硬跳
        setEnterSharedElementCallback(ReturnReceiverCallback())
        setExitSharedElementCallback(MaterialContainerTransformSharedElementCallback())
        window.sharedElementEnterTransition = buildContainerTransform(true)
        window.sharedElementReturnTransition = buildContainerTransform(false)
        super.onCreate(savedInstanceState)
        if (CrashHandler.hasCrashed(this)) {
            startActivity(Intent(this, SafeModeActivity::class.java))
            finish()
            return
        }
        // 同一 Screen 可能重复入栈（popUpTo 原地重进、会话重开等）
        DecomposeSettings.update { it.copy(duplicateConfigurationsEnabled = true) }
        if (savedInstanceState == null) {
            handleIntent(intent)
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

                // 「离开前台」只认进程级的 ON_STOP，不认 Activity 的。
                // 设置页现在是独立窗口，盖上来时这个 Activity 也会 onStop，
                // 但人根本没离开应用 —— 按 Activity 算的话，进去看一眼设置再回来就被锁了。
                DisposableEffect(Unit) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_STOP) {
                            val current = settingsStore.settingsFlow.value
                            if (!current.init && current.appLockEnabled) {
                                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                            }
                            if (!appLockState.locked) {
                                if (current.init) {
                                    appLockState.markLeft(null)
                                } else if (current.appLockEnabled) {
                                    appLockState.markLeft(current.appLockTimeoutMinutes)
                                }
                            }
                        }
                    }
                    ProcessLifecycleOwner.get().lifecycle.addObserver(observer)
                    onDispose { ProcessLifecycleOwner.get().lifecycle.removeObserver(observer) }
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
                if (locked) {
                    Dialog(
                        onDismissRequest = {},
                        properties = DialogProperties(
                            usePlatformDefaultWidth = false,
                            dismissOnBackPress = false,
                            dismissOnClickOutside = false,
                            decorFitsSystemWindows = false,
                        ),
                    ) {
                        AppLockScreen(onUnlock = ::launchLockActivity)
                    }
                }
            }
        }
    }

    /**
     * 容器变换：起点是点的那一行 / 那颗按钮，终点是本窗口的 content。
     *
     * <p>与 [me.rerere.rikkahub.ui.activity.NavActivity] 里那份逐字一致 ——
     * 两个窗口要播的是同一条变换，任何一边的参数不同，进出两个方向就对不上。
     *
     * <p>不铺 scrim：窗口里没有露出下面那一层的时刻（Compose 自己铺满底色），
     * 默认那层 32% 黑只会把整屏压暗一下。
     *
     * <p>容器色也不单独设：终点内容是不透明的整页，遮不住任何缝隙，
     * 而起点多半是文字行、本来就没有底色，硬填一层色反而会先冒出一块方块。
     */
    /**
     * 接收方回调：返回动画收尾时，把那一行借出去的 transitionName 还回来。
     *
     * <p>名字是 {@code NavActivity.launch} 里 {@code makeSceneTransitionAnimation}
     * 顺手写在被点的那一行上的，用完之后一直留着。留着的话，下一次点另一行时，
     * 首页里就有两个 View 同名 —— 系统靠名字配对，挑到旧的那个就会收错行。
     *
     * <p>只在**接收方**这一侧清。退出方（点某一行进会话）不能清：
     * 清掉之后返回时系统在首页里就找不到那一行了，容器变换直接退化成硬切。
     */
    private class ReturnReceiverCallback : MaterialContainerTransformSharedElementCallback() {
        override fun onSharedElementEnd(
            sharedElementNames: MutableList<String>,
            sharedElements: MutableList<View>,
            sharedElementSnapshots: MutableList<View>,
        ) {
            // super 先跑：它要把这一行的 bounds 记进 returnEndBounds，供反向使用
            super.onSharedElementEnd(sharedElementNames, sharedElements, sharedElementSnapshots)
            // 返回已经落地，名字用完了 —— 留给下一次点击重新挂
            sharedElements.firstOrNull()?.transitionName = null
        }
    }

    private fun buildContainerTransform(entering: Boolean) =
        MaterialContainerTransform(this, entering).apply {
            addTarget(android.R.id.content)
            duration = CONTAINER_TRANSFORM_MS
            scrimColor = Color.TRANSPARENT
        }

    private fun disableNavigationBarContrast() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent) {
        val destination = when (intent.action) {
            ACTION_TRANSLATE -> Screen.Translator
            ACTION_MEDIA_CREATION -> {
                openNewMediaCreation()
                null
            }
            Intent.ACTION_SEND -> Screen.ShareHandler(
                text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty(),
                streamUri = intent.getStringExtra(Intent.EXTRA_STREAM),
            )
            Intent.ACTION_PROCESS_TEXT -> Screen.ShareHandler(
                text = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString().orEmpty(),
            )
            else -> routeScreenExtra(intent)
                ?: mediaCreationDestination(intent)
                ?: intent.getStringExtra(EXTRA_CONVERSATION_ID)?.let { Screen.Chat(it) }
        }
        if (destination != null) {
            if (intent.getBooleanExtra(EXTRA_REPLACE_STACK, false)) {
                navigator.clearAndNavigate(destination)
            } else {
                navigator.navigate(destination) { launchSingleTop = true }
            }
        }
    }

    /**
     * 独立窗口交还回来的那一页。
     *
     * <p>解不开就当没带：路由是我们自己序列化的，解不开说明是旧版本留下的 Intent，
     * 那时候多带一个陌生 extra 也不该让应用开不了。
     */
    private fun routeScreenExtra(intent: Intent): Screen? {
        val raw = intent.getStringExtra(EXTRA_ROUTE_SCREEN) ?: return null
        return runCatching { JsonInstant.decodeFromString<Screen>(raw) }.getOrNull()
    }

    // 快捷方式没有指定会话，打开一个空会话
    private fun openNewMediaCreation() {
        lifecycleScope.launch {
            val destination = Screen.MediaCreation(mediaCreationRepository.newSession().id.toString())
            navigator.navigate(destination) { launchSingleTop = true }
        }
    }

    // 媒体创作的通知带着会话 ID，点击后直接打开那个会话
    private fun mediaCreationDestination(intent: Intent): Screen? {
        val sessionId = intent.getStringExtra(MediaCreationForegroundService.EXTRA_MEDIA_SESSION_ID) ?: return null
        return runCatching { Uuid.parse(sessionId) }.getOrNull()?.let { Screen.MediaCreation(it.toString()) }
    }

    @Composable
    fun AppRoutes() {
        // 进程级的东西留在宿主这一层：应用锁、TTS/ASR 事件总线、图片加载器。
        // 页面怎么排（两列铺开、返回归属、转场曲线）全在 NavScaffold 里，
        // 设置页那个 Activity 复用的也是同一份。
        val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle()
        val tts = rememberCustomTtsState()
        val asr = rememberCustomAsrState()
        val eventBus = koinInject<AppEventBus>()
        LaunchedEffect(tts) {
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
        // TTS/ASR 由这里造、交给 NavScaffold 铺下去：事件总线在上面的 LaunchedEffect 里
        // 把话送进这一份 tts，页面读的必须也是同一份，否则按了播放没声音
        NavScaffold(
            component = rootComponent,
            navigator = navigator,
            settings = settings,
            tts = tts,
            asr = asr,
        )
    }

}
