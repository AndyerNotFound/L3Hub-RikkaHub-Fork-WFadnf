@file:OptIn(ExperimentalDecomposeApi::class)

package me.rerere.rikkahub.ui.activity

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arkivanov.decompose.DecomposeSettings
import com.arkivanov.decompose.ExperimentalDecomposeApi
import com.arkivanov.decompose.retainedComponent
import com.google.android.material.transition.platform.MaterialContainerTransform
import com.google.android.material.transition.platform.MaterialContainerTransformSharedElementCallback
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import me.rerere.rikkahub.RouteActivity
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.datastore.AppLockStateStore
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.nav.RootComponent
import me.rerere.rikkahub.ui.context.AppNavigator
import me.rerere.rikkahub.ui.context.Navigator
import me.rerere.rikkahub.ui.navigation.NavScaffold
import me.rerere.rikkahub.ui.theme.RikkahubTheme
import me.rerere.rikkahub.utils.AppLanguage
import me.rerere.rikkahub.utils.JsonInstant
import org.koin.android.ext.android.inject

/**
 * 从主界面点开、但不属于主界面的那些页，各自住一个独立窗口。
 *
 * <p>为什么拆：容器变换跨不过 Activity 边界。要「这一行长成这一页」，两端必须是两个
 * 真实窗口，系统才有东西可变换。Compose 里的一层栈只能在同一个窗口里淡入淡出。
 *
 * <p>为什么抽成基类：这些窗口要的是同一套东西 —— 共享元素进出场、应用锁、显示方向、
 * 首帧放行、进程级的 Decompose 开关、跨窗口的路由归属。各写一遍，第一个改了就分叉。
 * 子类只回答两件事：这个窗口的栈底是哪一页，它属于哪一类。
 *
 * <p>每个窗口有自己的 [RootComponent]：页面内部还有下钻（助手详情、媒体创作、搜索……），
 * 没有栈的话点一下就退出窗口。外壳与主界面共用 [NavScaffold]，
 * 所以返回归属、转场曲线与主界面一致。
 *
 * <p>与 [RouteActivity] 的分工：这是它的出口。两边共享同一份 [SettingsStore]（Koin 单例），
 * 这里改的设置回去立刻生效。不属于本窗口的页由 [WindowAwareNavigator] 交给该去的窗口，
 * 自己不硬撑 —— 会话页要读 [RouteActivity] 上的键盘音量滚动注册表、语音浮窗也挂在那里。
 *
 * <p>进程死亡后的恢复：这些窗口都不写 stateKeeper。被系统回收后重进是回到栈底那一页，
 * 而不是死在前一个下钻页 —— 对「随时可以重新点开」的地方，这比维护第二份持久化栈更简单。
 */
abstract class NavActivity : ComponentActivity() {

    /** 这个窗口属于哪一类。只用来判断「往别的窗口交还」，不决定界面长什么样。 */
    protected abstract val kind: WindowOwner

    /** 这个窗口的栈底。子类读 extra，读不到给一个默认值。 */
    protected abstract val initialScreen: Screen

    /**
     * 横屏时能不能当中列的分区首屏。
     *
     * <p>默认不给：这些窗口横屏也按单列走。要两列的窗口自己覆盖。
     */
    protected open val isColumnHost: (Screen) -> Boolean = { false }

    /**
     * 要不要挂设置左栏。
     *
     * <p>默认不挂：这些窗口的一整页就是一个分区，再挂一条等于把同一份选项摆两遍。
     * 设置窗口也一样 —— 它本身就是设置，左栏里列的仍是同一批分区。
     *
     * <p>代价是设置窗口横屏只有一列。横屏多栏这块整体待重做（要摘出去再以分支加回），
     * 到时候这里跟着改一处就够。
     */
    protected open val allowSettingRail: Boolean = false

    /**
     * 要不要把「不属于本窗口的顶层入口」交给别的窗口。
     *
     * <p>默认要：从历史里点设置，该开设置窗口，而不是把设置塞进历史那条栈。
     *
     * <p>设置窗口关掉它：它的左栏本身就是换分区的开关，从设置里点「助手」必须留在同一个
     * 窗口里换中列 —— 开一个新窗口的话，左栏还在背后指着原来的分区，两层界面互相矛盾。
     */
    protected open val crossWindow: Boolean = true

    private val settingsStore by inject<SettingsStore>()

    /** 应用锁的运行状态。这些窗口里有 API Key、会话正文，不能成为绕锁的旁路。 */
    private val appLockState by lazy { AppLockStateStore(this) }

    /** 进程回前台时补查应用锁的观察者；在 onDestroy 里摘掉，不留悬挂引用 */
    private var lockObserver: LifecycleEventObserver? = null

    /**
     * 这个窗口自己的导航栈。
     *
     * <p>用 [retainedComponent]：转屏不重建、Activity 重建时保住栈。
     */
    protected val rootComponent: RootComponent by lazy {
        retainedComponent { context ->
            RootComponent(
                componentContext = context,
                initialScreens = listOf(initialScreen),
                isColumnHost = isColumnHost,
            )
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    final override fun onCreate(savedInstanceState: Bundle?) {
        // 窗口级转场是特性开关：主题里没写 windowActivityTransitions 时它是关的，
        // 关着的话下面那些 transition 一个都不会跑，只剩一次硬跳。显式要一次，重复请求无害。
        // 必须在任何 setContentView / decorView 取用之前
        window.requestFeature(Window.FEATURE_ACTIVITY_TRANSITIONS)
        enableEdgeToEdge()

        // 下面这一整段必须在 super.onCreate 之前：恢复现场时系统会照着当时的回调与
        // 共享元素名把转场对象建出来，晚一步挂上去，进程被回收后重进就只剩硬跳
        configureTransitions()
        super.onCreate(savedInstanceState)

        // 与主界面同一条规矩：同一页可以重复入栈（原地重进等）。
        // Decompose 默认会为重复配置抛异常，这里是进程级的开关，写两次无害
        DecomposeSettings.update { it.copy(duplicateConfigurationsEnabled = true) }

        // 内容要等变换开始才画：先把进场推后，等第一帧真正画出来再放行
        postponeEnterTransition()

        setContent {
            RikkahubTheme {
                val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle()
                // 开了应用锁就禁止截屏与最近任务缩略图：这些页里有明文密钥与会话正文。
                // 跟着开关走两个方向：在这里关掉应用锁，flag 得当场撤掉
                LaunchedEffect(settings.appLockEnabled) {
                    if (settings.appLockEnabled) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            setRecentsScreenshotEnabled(false)
                        }
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            setRecentsScreenshotEnabled(true)
                        }
                    }
                }
                // 显示模式是全局偏好：主界面固定在竖屏，这个窗口也得跟着，
                // 否则点开一页突然变成横的
                LaunchedEffect(settings.displaySetting.displayMode) {
                    requestedOrientation = settings.displaySetting.displayMode.activityOrientation
                }
                NavScaffold(
                    component = rootComponent,
                    navigator = windowNavigator,
                    settings = settings,
                    allowSettingRail = allowSettingRail,
                )
            }
        }

        // 第一帧画出来之后才放行进场：提前放行会让变换拿到 0 尺寸的终点，
        // 观感变成「先淡进来，再从按钮长一次」
        val content = findViewById<View>(android.R.id.content)
        content.viewTreeObserver.addOnPreDrawListener(
            object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    content.viewTreeObserver.removeOnPreDrawListener(this)
                    startPostponedEnterTransition()
                    return true
                }
            }
        )

        // 应用锁的主人在 RouteActivity 里，而它此刻停在下面、收不到 onStart。
        // 这些页里有明文数据，不能成为绕锁的旁路：进程真正回到前台时自己让开，
        // 退回主界面，由那边照常弹锁屏。
        //
        // 判据用 ProcessLifecycleOwner 而不是 Activity 的 onStart：后者在应用内
        // 去趟文件选择器回来也会触发，那时根本没人离开过前台，一查就是误锁。
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START && appLockState.shouldLock()) {
                finish()
            }
        }
        lockObserver = observer
        ProcessLifecycleOwner.get().lifecycle.addObserver(observer)
    }

    override fun onDestroy() {
        lockObserver?.let { ProcessLifecycleOwner.get().lifecycle.removeObserver(it) }
        lockObserver = null
        super.onDestroy()
    }

    /**
     * 这个窗口的进出场。
     *
     * <p>默认是容器变换：起点是调用方那颗按钮 / 那一行，终点是这里的
     * {@code android.R.id.content} —— 观感是「这个 View 长成了这一页」。
     *
     * <p>要在子类里换掉的话整段覆写（别只改一半）：共享元素名、两侧回调、
     * 进场与返回两个方向是一套的，漏一个就会出现「进去有动画、回来没有」。
     *
     * <p>必须在 {@code super.onCreate} 之前调用 —— 恢复现场时系统照当时的状态重建转场对象。
     */
    protected open fun configureTransitions() {
        // 共享元素的名字与调用方传过来的一致：系统靠它把两个窗口里的 View 对上。
        // 名字挂在 content 这一层 —— Compose 的内容全挂在它下面，
        // 给 Compose 里的某个节点编 id 没用，那个 id 在 View 树里不存在
        findViewById<View>(android.R.id.content).transitionName = SHARED_ELEMENT_NAME
        // 进场/返回各一套：只设一个的话，进去有动画、回来没有
        window.sharedElementEnterTransition = buildContainerTransform(true)
        window.sharedElementReturnTransition = buildContainerTransform(false)
        setEnterSharedElementCallback(MaterialContainerTransformSharedElementCallback())
        setExitSharedElementCallback(MaterialContainerTransformSharedElementCallback())
        // 窗口底色不手动改透明：回调里的 transparentWindowBackgroundEnabled 会在变换期间
        // 清掉底色、变换结束再恢复。自己设成透明是永久生效的，转场之后还得靠页面自己盖住
    }

    /**
     * 容器变换。
     *
     * <p>用 {@code MaterialContainerTransform} 而不是系统默认的 fade：起点是点的那一行，
     * 终点是整页 —— 观感是「这一行长成了这一页」，而不是「旁边冒出一页」。
     *
     * <p>不铺 scrim：窗口里没有露出下面那一层的时刻（Compose 自己铺满底色），
     * 默认那层 32% 黑只会把整屏压暗一下。
     *
     * <p>容器色也不单独设：终点内容是不透明的整页，遮不住任何缝隙，
     * 而起点多半是文字行、本来就没有底色，硬填一层色反而会先冒出一块方块。
     */
    protected fun buildContainerTransform(entering: Boolean) =
        MaterialContainerTransform(this, entering).apply {
            addTarget(android.R.id.content)
            duration = CONTAINER_TRANSFORM_MS
            scrimColor = Color.TRANSPARENT
        }

    /**
     * 这个窗口的导航器：跨窗口的判断在 [WindowAwareNavigator] 里，
     * 这里只把它跟本窗口的栈、本窗口的关闭动作接上。
     */
    protected val windowNavigator: Navigator by lazy {
        WindowAwareNavigator(
            delegate = AppNavigator(rootComponent),
            self = kind,
            context = this,
            crossWindow = crossWindow,
            depth = { rootComponent.depth },
            // 必须走 finishAfterTransition，不能是 finish：
            // 页面顶栏那颗返回箭头最终读的就是这里，而 finish() 不播返回转场
            // （sharedElementReturnTransition / returnTransition 一个都不会跑），
            // 观感就是「点按钮硬切、按系统返回有容器变换」。
            // 系统返回走 Activity.onBackPressed() → finishAfterTransition()，
            // 两条路要落在同一个方法上才对得上
            closeSelf = { finishAfterTransition() },
        )
    }

    companion object {
        /**
         * 共享元素名。两边必须一字不差：调用方在
         * {@code makeSceneTransitionAnimation(view, SHARED_ELEMENT_NAME)} 里用它，
         * 窗口在 content 的 transitionName 上用它。
         *
         * <p>所有窗口共用同一个名字，因为同一时刻只可能有一对窗口在转场 ——
         * 名字区分窗口只会让调用方多记一张表。
         */
        const val SHARED_ELEMENT_NAME = "l3hub:content"

        /** M3 容器变换的标准时长 */
        protected const val CONTAINER_TRANSFORM_MS = 300L

        /** 一个窗口的启动 Intent，带上它该从哪一页开始。 */
        internal fun intent(context: Context, owner: WindowOwner, screen: Screen): Intent {
            val cls = when (owner) {
                WindowOwner.SETTINGS -> SettingsActivity::class.java
                // HOST 这一类里有三种页，各有各的窗口：侧栏、会话、分享。
                // 不能一律给 ChatActivity —— 侧栏塞进会话窗口的话，
                // 「会话 → 侧栏」就变成同一窗口里的栈，同轴 X 退化成 fade
                WindowOwner.HOST -> when (screen) {
                    is Screen.Sidebar -> SidebarActivity::class.java
                    // 分享页的落地页是会话页，跟着会话窗口走
                    else -> ChatActivity::class.java
                }
                // STAY 不该走到这里：留在当前窗口的页不会开新窗口
                WindowOwner.DESTINATION, WindowOwner.STAY -> DestinationActivity::class.java
            }
            return Intent(context, cls).apply {
                putExtra(EXTRA_ROUTE_SCREEN, JsonInstant.encodeToString<Screen>(screen))
            }
        }

        /** 从 Intent 里读回栈底；读不到给 [fallback]。 */
        internal fun routeFrom(intent: Intent?, fallback: Screen): Screen {
            val raw = intent?.getStringExtra(EXTRA_ROUTE_SCREEN) ?: return fallback
            // 解不开就当没带：路由是我们自己写进去的，解不开说明是旧版本留下的 Intent，
            // 那时候多带一个陌生 extra 也不该让应用开不了
            return runCatching { JsonInstant.decodeFromString<Screen>(raw) }.getOrDefault(fallback)
        }

        /**
         * 启动一个独立窗口，能拿到起点就带容器变换。
         *
         * <p>拿不到宿主 Activity 时退回普通启动 —— 少一段动画，
         * 总比为了动画把页面打不开好。
         */
        internal fun launch(context: Context, owner: WindowOwner, screen: Screen, source: View?) {
            val target = intent(context, owner, screen)
            val activity = context.findActivity()
            if (activity == null || source == null) {
                context.startActivity(target)
                return
            }
            // 名字先写在这颗按钮上：两个窗口里的 View 靠同一个 transitionName 配对，
            // 只靠 makeSceneTransitionAnimation 的入参不保证对方窗口能认出来
            source.transitionName = SHARED_ELEMENT_NAME
            context.startActivity(
                target,
                ActivityOptionsCompat.makeSceneTransitionAnimation(
                    activity,
                    source,
                    SHARED_ELEMENT_NAME,
                ).toBundle(),
            )
        }
    }
}

/** 顺着 ContextWrapper 往上找宿主 Activity。 */
private fun Context.findActivity(): Activity? {
    var context: Context? = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        context = context.baseContext
    }
    return null
}
