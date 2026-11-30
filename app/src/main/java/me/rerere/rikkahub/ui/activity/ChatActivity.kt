package me.rerere.rikkahub.ui.activity

import android.content.Context
import android.content.Intent
import com.google.android.material.transition.platform.MaterialSharedAxis
import me.rerere.rikkahub.Screen

/**
 * 会话的独立窗口。
 *
 * <p>为什么要它：从首页点一条会话，希望是「那一行长成了这一页」——
 * 容器变换跨不过 Activity 边界，两端必须是两个真实窗口。
 *
 * <p>首页自己不再有这个窗口：它是主窗口逻辑栈的根（见 `NavStackPolicy`），
 * 从它点进来的会话是本窗口的一页，返回落回首页。
 *
 * <p>两个方向两套动效（与主窗口里的首页转场成对，别只改一边）：
 *
 * <ul>
 *   <li><b>首页 → 会话</b>（点某一行）：容器变换。起点是那一行的矩形、终点是这里。
 *   <li><b>会话 → 首页</b>（返回）：同轴 X，forward=true。会话往右退走、首页从左边回来。
 * </ul>
 *
 * <p>所以这里的进场有两套并存：从首页点进来走共享元素（容器变换），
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
     * <p><b>退场</b>：和进场对称，也走容器变换 —— 这一页收回到它长出来的那一行。
     * 侧栏窗口一动不动地待在下面，收起途中露出来的就是它，也就是那个「最底图层」。
     * 所以返回这一下不需要再叠一条整体位移：{@code returnTransition} 设成 null，
     * 否则会看到「一边往右滑、一边往回缩」两个动作同时跑。
     *
     * <p>容器变换这条 {@code sharedElementReturnTransition} 属于本窗口（退出方）：
     * 返回时由系统在会话这一页上播，起点是 content、终点是侧栏里那一行。
     */
    override fun configureTransitions() {
        super.configureTransitions()

        val duration = CONTAINER_TRANSFORM_MS
        // 返回：收回到长出来的那一行（父类设的就是这个，这里写明白）
        window.sharedElementReturnTransition = buildContainerTransform(false)

        // 没有共享元素时（从通知 / 快捷方式进来）退回同轴 X
        window.enterTransition = sharedAxis(forward = true, duration = duration)
        window.reenterTransition = sharedAxis(forward = true, duration = duration)
        // 打开别的页（会话 → 设置）时这一页往右退
        window.exitTransition = sharedAxis(forward = true, duration = duration)
        // 返回交给共享元素的容器变换，别再滑一次
        window.returnTransition = null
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
