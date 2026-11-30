package me.rerere.rikkahub.ui.activity

import android.content.Context
import android.content.Intent
import com.google.android.material.transition.platform.MaterialSharedAxis
import kotlinx.serialization.encodeToString
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.utils.JsonInstant

/**
 * 侧边栏的独立窗口。
 *
 * <p>为什么拆：侧边栏与会话是「同一层里相邻的两页」—— 侧栏在左、会话在右。
 * 打开会话是往右走一层，返回侧栏是往左退回来。这正是 M3 同轴 X（Shared Axis X）的语义，
 * 而它跨不过 Activity 边界，所以侧栏也得有自己的窗口。
 *
 * <p>两个方向用两套动效，别混：
 *
 * <ul>
 *   <li><b>会话 → 侧边栏</b>（返回）：侧栏不动。它一直待在下面，位置没变过；
 *       位移由会话那一页承担（同轴 X 往右退），观感是「上面那一页退走了，
 *       侧栏露出来」。这条窗口链上就没有「侧栏滑入」这个动作。
 *   <li><b>侧边栏 → 会话</b>（点某一行）：容器变换。起点是那一行的矩形、终点是会话页 ——
 *       观感是「这一行长成了这一页」。
 * </ul>
 *
 * <p>为什么这样分：用户点了一行，注意力在那一行上，容器变换把因果关系画清楚；
 * 用户按返回，注意力在「退回去」这件事上，同轴 X 表达的是层级关系。
 * M3 对这两种场景本来就是两套动效，混用会让「点」和「退」看起来一样。
 *
 * <p>横屏三栏不经过这里：那个形态下侧栏是聊天页里的一列，不是独立窗口。
 */
class SidebarActivity : NavActivity() {

    override val kind: WindowOwner = WindowOwner.HOST

    override val initialScreen: Screen
        get() = NavActivity.routeFrom(intent, Screen.Sidebar())

    /**
     * 换掉父类的容器变换，改成同轴 X。
     *
     * <p>侧栏与会话之间没有「同一个 View 长成另一个」的关系，只有层级移动，
     * 所以这里不挂共享元素 —— 名字与两侧回调都不设，全部交给 [MaterialSharedAxis]。
     *
     * <p>四个方向都要设：只设 enter / exit 的话，返回侧栏时系统会去找
     * return / reenter，那两个为 null 就是硬切。
     */
    override fun configureTransitions() {
        val duration = CONTAINER_TRANSFORM_MS
        // 不挂共享元素：这一页与会话之间没有「同一个 View 长成另一个」的关系，
        // 只有层级移动。挂上反而会让返回去走容器变换的逆放
        window.sharedElementEnterTransition = null
        window.sharedElementReturnTransition = null

        // 被打开：侧栏从左边滑进来（它是从聊天页左边推出来的那一层）
        window.enterTransition = sharedAxis(forward = false, duration = duration)
        // 从上层页面退回来：侧栏**不动**。
        //
        // 它一直待在下面，位置从没变过 —— 让它在返回时再滑一次，观感就成了
        // 「侧栏自己被搬了一下」，而真正发生的是「上面那一页退走了」。
        // 位移交给上面那一页（会话往右退 / 设置的容器变换逆放），
        // 侧栏只负责在原地露出来。
        window.reenterTransition = null
        // 退场（点某一行进会话）：这一页的可见内容由会话那边的容器变换负责画，
        // 自己只要淡出，别再滑一次 —— 否则会看到「侧栏往左滑 + 那一行同时在长大」
        window.exitTransition = fadeOut(duration)
        window.returnTransition = fadeOut(duration)
    }

    /** 退场只淡出：容器变换已经把那一行画到会话窗口的 overlay 上了。 */
    private fun fadeOut(duration: Long) =
        com.google.android.material.transition.platform.MaterialFade().apply {
            this.duration = duration
        }

    /**
     * 同轴 X。
     *
     * <p>[MaterialSharedAxis] 的 forward 说的是「往序列的前方走」：
     * forward=true 时目标往左滑出、下一个从右侧进；forward=false 反过来。
     * 侧栏在会话左边，所以进侧栏用 false、出侧栏用 true。
     *
     * <p>距离与曲线由 material 按主题自己取（30dp / motionEasingEmphasized）。
     */
    private fun sharedAxis(forward: Boolean, duration: Long) =
        MaterialSharedAxis(MaterialSharedAxis.X, forward).apply {
            this.duration = duration
            // 两个窗口之间不铺遮罩：它们是同一层里的相邻两页
            excludeTarget(android.R.id.background, true)
            excludeTarget(android.R.id.statusBarBackground, true)
            excludeTarget(android.R.id.navigationBarBackground, true)
        }

    companion object {
        /**
         * 打开侧边栏。
         *
         * @param fromChatId 从哪个会话打开来的，只用于高亮
         */
        fun intent(context: Context, fromChatId: String?): Intent =
            Intent(context, SidebarActivity::class.java).apply {
                putExtra(
                    EXTRA_ROUTE_SCREEN,
                    JsonInstant.encodeToString<Screen>(Screen.Sidebar(fromChatId)),
                )
            }
    }
}
