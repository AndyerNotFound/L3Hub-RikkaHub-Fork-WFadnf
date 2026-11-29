@file:OptIn(ExperimentalDecomposeApi::class)

package me.rerere.rikkahub.ui.activity

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.Window
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arkivanov.decompose.DecomposeSettings
import com.arkivanov.decompose.ExperimentalDecomposeApi
import com.arkivanov.decompose.retainedComponent
import com.google.android.material.transition.platform.MaterialContainerTransform
import com.google.android.material.transition.platform.MaterialContainerTransformSharedElementCallback
import me.rerere.rikkahub.RouteActivity
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.datastore.AppLockStateStore
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.nav.RootComponent
import me.rerere.rikkahub.ui.context.AppNavigator
import me.rerere.rikkahub.ui.context.NavigateOptionsBuilder
import me.rerere.rikkahub.ui.context.Navigator
import me.rerere.rikkahub.ui.navigation.NavScaffold
import me.rerere.rikkahub.ui.pages.setting.isSettingSectionPage
import me.rerere.rikkahub.ui.theme.RikkahubTheme
import me.rerere.rikkahub.utils.AppLanguage
import org.koin.android.ext.android.inject

/**
 * 设置页的独立窗口。
 *
 * <p>为什么拆出来：从侧边栏点「设置」时，希望是那颗按钮自己长成整页 —— 这是容器变换的
 * 语义，而 Compose 内部的转场跨不过 Activity 边界。拆成独立窗口后，两端各有一个真实窗口，
 * 系统才有东西可变换：起点是侧边栏那颗按钮（调用方用
 * {@code makeSceneTransitionAnimation(view, SHARED_ELEMENT_NAME)} 交出去），
 * 终点是这里的 {@code android.R.id.content}，两边用同一个共享元素名字对上。
 *
 * <p>内部有自己的 [RootComponent]，初始页是 {@link Screen.Setting}。这不是重复造导航：
 * 设置页里有 20 处下钻（主题、模型、提供商、备份……），它们必须有一条栈可走，
 * 否则点一下就退出窗口。外壳与主界面共用 {@link NavScaffold}，
 * 所以横屏两列、返回归属、转场曲线与主界面完全一致。
 *
 * <p>与 [RouteActivity] 的关系：这是它的一个出口。两个窗口共享同一份 [SettingsStore]
 * （Koin 单例），在这里改的设置回去立刻生效；返回即销毁这个窗口，回到侧边栏那一层。
 *
 * <p>进程死亡后的恢复：这个 Activity 不写 stateKeeper。设置页被系统回收后重进
 * 是回到设置首页，而不是死在前一个下钻页 —— 对设置这种「随时可以重新点开」的地方，
 * 这比维护第二份持久化栈更简单，也不会和主界面的栈打架。
 */
class SettingsActivity : ComponentActivity() {

    private val settingsStore by inject<SettingsStore>()

    /** 应用锁的运行状态。设置页里有 API Key，不能成为绕锁的旁路。 */
    private val appLockState by lazy { AppLockStateStore(this) }

    /** 进程回前台时补查应用锁的观察者；在 onDestroy 里摘掉，不留悬挂引用 */
    private var lockObserver: LifecycleEventObserver? = null

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    /**
     * 设置页自己的导航栈。
     *
     * <p>用 [retainedComponent]：转屏不重建、Activity 重建时保住栈。
     * 初始页固定是设置首页，不读偏好 —— 这个窗口的存在本身就说明用户点了「设置」。
     */
    private val rootComponent: RootComponent by lazy {
        retainedComponent { context ->
            RootComponent(
                componentContext = context,
                initialScreen = Screen.Setting,
                // 横屏时中列能不能挂分区页：与主界面同一个判据
                isColumnHost = { it.isSettingSectionPage() },
            )
        }
    }

    /**
     * 设置窗口的导航器。
     *
     * <p>比 [AppNavigator] 多一条：栈里只剩设置首页时，「返回」不是原地不动，而是关掉这个
     * 窗口。设置页顶栏那颗返回箭头读的就是 [Navigator.popBackStack]，不接这一下，
     * 点它什么也不会发生 —— 用户会以为界面卡住了。
     *
     * <p>系统返回键走的是另一条路（预测性返回回调在栈底自己让开，交给窗口默认行为），
     * 两条路最后都落在「回到侧边栏那一层」。
     */
    private inner class SettingsNavigator(private val delegate: AppNavigator) : Navigator {
        override fun navigate(screen: Screen, builder: NavigateOptionsBuilder.() -> Unit) =
            delegate.navigate(screen, builder)

        override fun clearAndNavigate(screen: Screen) = delegate.clearAndNavigate(screen)

        override fun popBackStack() {
            if (rootComponent.depth > 1) {
                delegate.popBackStack()
            } else {
                finish()
            }
        }
    }

    private val navigator: Navigator by lazy { SettingsNavigator(AppNavigator(rootComponent)) }

    override fun onCreate(savedInstanceState: Bundle?) {
        // 共享元素转场是窗口级的特性开关：主题里没写 windowActivityTransitions 时它是关的，
        // 关着的话下面那两套 transform 一个都不会跑，只剩一次硬跳。显式要一次，重复请求无害。
        // 必须在任何 setContentView / decorView 取用之前
        window.requestFeature(Window.FEATURE_ACTIVITY_TRANSITIONS)
        enableEdgeToEdge()

        // 下面这一整段必须在 super.onCreate 之前：恢复现场时系统会照着当时的回调与
        // 共享元素名把转场对象建出来，晚一步挂上去，进程被回收后重进就只剩硬跳
        val content = findViewById<View>(android.R.id.content)
        // 共享元素的名字与侧边栏那边传过来的一致：系统靠它把两个窗口里的 View 对上。
        // 名字挂在 content 这一层 —— Compose 的内容全挂在它下面，
        // 给 Compose 里的某个节点编 id 没用，那个 id 在 View 树里不存在
        content.transitionName = SHARED_ELEMENT_NAME
        // 进场/返回各一套：只设一个的话，进去有动画、回来没有
        window.sharedElementEnterTransition = buildContainerTransform(true)
        window.sharedElementReturnTransition = buildContainerTransform(false)
        setEnterSharedElementCallback(MaterialContainerTransformSharedElementCallback())
        setExitSharedElementCallback(MaterialContainerTransformSharedElementCallback())
        // 窗口底色不手动改透明：回调里的 transparentWindowBackgroundEnabled 会在变换期间
        // 清掉底色、变换结束再恢复。自己设成透明是永久生效的，转场之后还得靠页面自己盖住

        super.onCreate(savedInstanceState)

        // 与主界面同一条规矩：同一页可以重复入栈（换分区时原地重进等）。
        // Decompose 默认会为重复配置抛异常，这里是进程级的开关，写两次无害
        DecomposeSettings.update { it.copy(duplicateConfigurationsEnabled = true) }

        // 内容要等变换开始才画：先把进场推后，等第一帧真正画出来再放行
        postponeEnterTransition()

        setContent {
            RikkahubTheme {
                val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle()
                // 开了应用锁就禁止截屏与最近任务缩略图：这一页里有明文 API Key。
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
                // 否则点开设置突然变成横的
                LaunchedEffect(settings.displaySetting.displayMode) {
                    requestedOrientation = settings.displaySetting.displayMode.activityOrientation
                }
                NavScaffold(
                    component = rootComponent,
                    navigator = navigator,
                    settings = settings,
                    // 左栏那条设置分区条在这个窗口里没有意义：这一整页就是设置，
                    // 再挂一条左栏等于把同一份选项摆两遍
                    allowSettingRail = false,
                )
            }
        }

        // 第一帧画出来之后才放行进场：提前放行会让变换拿到 0 尺寸的终点，
        // 观感变成「先淡进来，再从按钮长一次」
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
        // 这一页里有明文 API Key，不能成为绕锁的旁路：进程真正回到前台时自己让开，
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
     * 容器变换。
     *
     * <p>用 {@code MaterialContainerTransform} 而不是系统默认的 fade：起点是侧边栏那颗
     * 设置按钮，终点是整页设置 —— 观感是「这颗按钮长大了」，而不是「旁边冒出一页」。
     *
     * <p>不铺 scrim：窗口里没有露出下面那一层的时刻（Compose 自己铺满底色），
     * 默认那层 32% 黑只会把整屏压暗一下。
     *
     * <p>容器色也不单独设：终点内容是不透明的整页，遮不住任何缝隙，
     * 而起点那颗按钮是文字按钮、本来就没有底色，硬填一层色反而会先冒出一块方块。
     */
    private fun buildContainerTransform(entering: Boolean) =
        MaterialContainerTransform(this, entering).apply {
            addTarget(android.R.id.content)
            duration = CONTAINER_TRANSFORM_MS
            scrimColor = Color.TRANSPARENT
        }

    companion object {
        /** 侧边栏那边 {@code makeSceneTransitionAnimation} 用的名字，两边必须一字不差 */
        const val SHARED_ELEMENT_NAME = "l3hub:settings"

        /** M3 容器变换的标准时长 */
        private const val CONTAINER_TRANSFORM_MS = 300L

        /**
         * 打开设置。
         *
         * <p>只带「打开哪一页」这一个信息，不带起点矩形：起点由系统在
         * {@code makeSceneTransitionAnimation(view, name)} 那一刻自己量，
         * 手动再塞一份反而可能和真实布局错开。
         */
        fun intent(context: Context): Intent =
            Intent(context, SettingsActivity::class.java)
    }
}
