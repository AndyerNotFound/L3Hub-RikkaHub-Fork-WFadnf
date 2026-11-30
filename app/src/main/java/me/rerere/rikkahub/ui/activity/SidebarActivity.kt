package me.rerere.rikkahub.ui.activity

import android.content.Context
import android.content.Intent
import com.google.android.material.transition.platform.MaterialContainerTransformSharedElementCallback
import com.google.android.material.transition.platform.MaterialSharedAxis
import kotlinx.serialization.encodeToString
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.utils.JsonInstant

/**
 * 侧边栏的独立窗口。
 *
 * <p>为什么拆：侧边栏与会话是「同一层里相邻的两页」—— 侧栏在左、会话在右。
 * 打开会话是往右走一层，返回侧栏是退回来。这一整套移动跨不过 Activity 边界，
 * 所以侧栏也得有自己的窗口。
 *
 * <p>两个方向都是容器变换，一个是正放、一个是逆放：
 *
 * <ul>
 *   <li><b>会话 → 侧边栏</b>（返回）：容器变换的逆放。会话那一页收回到它长出来的
 *       那一行，收起途中露出来的就是侧栏 —— 它作为最底图层一动不动。
 *       这一条由会话窗口的 {@code sharedElementReturnTransition} 播，
 *       侧栏只提供那一行（共享元素的接收方）。
 *   <li><b>侧边栏 → 会话</b>（点某一行）：容器变换。起点是那一行的矩形、终点是会话页 ——
 *       观感是「这一行长成了这一页」。
 * </ul>
 *
 * <p>两个方向都做容器变换：用户点了一行，注意力就在那一行上 —— 进去是
 * 「这一行长成这一页」，回来是「这一页收回那一行」。侧栏作为最底图层全程不动，
 * 收起途中露出来的就是它，因果与位置都对得上。
 *
 * <p>横屏三栏不经过这里：那个形态下侧栏是聊天页里的一列，不是独立窗口。
 */
class SidebarActivity : NavActivity() {

    override val kind: WindowOwner = WindowOwner.HOST

    override val initialScreen: Screen
        get() = NavActivity.routeFrom(intent, Screen.Sidebar())

    /**
     * 侧栏自己不缩放：它是这一层的最底图，位置与大小从头到尾不变。
     *
     * <p>容器变换由会话窗口那一侧播：进入时长成会话页，返回时收回到那一行。
     * 这里只挂共享元素的接收方回调 —— 返回时系统得在这边找到那一行，
     * 映射不到动画就退化。
     *
     * <p>四个方向仍然都要设：只设 enter / exit 的话，返回侧栏时系统会去找
     * return / reenter，那两个为 null 就是硬切。
     */
    override fun configureTransitions() {
        val duration = CONTAINER_TRANSFORM_MS
        // 侧栏自己不缩放：它是这一层的最底图，位置与大小从头到尾不变。
        // 真正做容器变换的是会话窗口 —— 它收回到长出来的那一行，露出来的就是这里
        window.sharedElementEnterTransition = null
        window.sharedElementReturnTransition = null
        // 两个 callback 仍要挂：返回时侧栏是共享元素的「接收方」，
        // 由它把那一行与上层的 content 对上；不挂的话共享元素映射不到，动画退化成硬切
        setEnterSharedElementCallback(MaterialContainerTransformSharedElementCallback())
        setExitSharedElementCallback(MaterialContainerTransformSharedElementCallback())

        // 被打开：侧栏从左边滑进来（它是从聊天页左边推出来的那一层）
        window.enterTransition = sharedAxis(forward = false, duration = duration)
        // 从上层页面退回来：侧栏**不动**。
        //
        // 它一直待在下面，位置从没变过 —— 让它在返回时再滑一次，观感就成了
        // 「侧栏自己被搬了一下」，而真正发生的是「上面那一页退走了」。
        // 位移交给上面那一页（会话收回到那一行 / 设置的容器变换逆放），
        // 侧栏只负责在原地露出来 —— 它就是那个最底图层。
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
