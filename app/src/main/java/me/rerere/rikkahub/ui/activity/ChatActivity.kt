package me.rerere.rikkahub.ui.activity

import android.content.Context
import android.content.Intent
import com.google.android.material.transition.platform.MaterialSharedAxis
import me.rerere.rikkahub.Screen

/**
 * 会话的独立窗口。
 *
 * <p>为什么要它：从侧边栏点一条会话，希望是「那一行长成了这一页」——
 * 容器变换跨不过 Activity 边界，两端必须是两个真实窗口。侧栏已经是独立窗口了，
 * 会话也得是。
 *
 * <p>两个方向两套动效（与 [SidebarActivity] 成对，别只改一边）：
 *
 * <ul>
 *   <li><b>侧边栏 → 会话</b>（点某一行）：容器变换。起点是那一行的矩形、终点是这里。
 *   <li><b>会话 → 侧边栏</b>（返回）：同轴 X，forward=true。会话往右退走、侧栏从左边回来。
 * </ul>
 *
 * <p>所以这里的进场有两套并存：从侧栏点进来走共享元素（容器变换），
 * 从别处（通知、快捷方式）进来没有起点，退回同轴 X。系统按
 * 「有没有共享元素可用」自己挑 —— 给了 {@code makeSceneTransitionAnimation} 就用
 * {@code sharedElementEnterTransition}，没给就用 {@code enterTransition}。
 */
class ChatActivity : NavActivity() {

    override val kind: WindowOwner = WindowOwner.HOST

    override val initialScreen: Screen
        get() = NavActivity.routeFrom(intent, Screen.Chat(id = ""))

    /**
     * 进场两套，退场一套。
     *
     * <p><b>进场</b>：从侧栏点某一行进来，走共享元素（容器变换，由父类装好）；
     * 从通知 / 快捷方式进来没有起点，那时系统找不到共享元素，会退到
     * {@code enterTransition} —— 补一套同轴 X 兜底，不设就是硬切。
     *
     * <p><b>退场</b>：这里是关键的一处取舍。
     * {@code sharedElementReturnTransition} 显式设成 null —— 返回时**不**把这一页
     * 缩回那一行，而是走同轴 X 往右退，侧栏在下面原地露出来（它的
     * {@code reenterTransition} 是 null）。
     * 用户要的就是这个：点进去是「那一行长成了这一页」，退回来是「往后退了一层」，
     * 两个方向本来就该是两套动效。
     *
     * <p>不设 null 的话，系统会拿进场时登记的那个共享元素名去反向匹配，
     * 于是返回变成容器变换的逆放 —— 与「同轴 X 返回」正好相反。
     */
    override fun configureTransitions() {
        super.configureTransitions()

        val duration = CONTAINER_TRANSFORM_MS
        // 返回不缩回那一行，交给同轴 X
        window.sharedElementReturnTransition = null

        window.enterTransition = sharedAxis(forward = true, duration = duration)
        window.reenterTransition = sharedAxis(forward = true, duration = duration)
        // 退场（返回侧栏 / 被关掉）：这一页往右退
        window.exitTransition = sharedAxis(forward = true, duration = duration)
        window.returnTransition = sharedAxis(forward = true, duration = duration)
    }

    private fun sharedAxis(forward: Boolean, duration: Long) =
        MaterialSharedAxis(MaterialSharedAxis.X, forward).apply {
            this.duration = duration
            excludeTarget(android.R.id.background, true)
            excludeTarget(android.R.id.statusBarBackground, true)
            excludeTarget(android.R.id.navigationBarBackground, true)
        }

    companion object {
        /**
         * 打开一个会话。
         *
         * @param source 触发的那一行（或那颗按钮）。给了就用容器变换当起点，
         *               不给就退回同轴 X
         */
        fun launch(context: Context, screen: Screen, source: android.view.View? = null) {
            NavActivity.launch(context, WindowOwner.HOST, screen, source)
        }

        fun intent(context: Context, screen: Screen): Intent =
            NavActivity.intent(context, WindowOwner.HOST, screen)
    }
}
