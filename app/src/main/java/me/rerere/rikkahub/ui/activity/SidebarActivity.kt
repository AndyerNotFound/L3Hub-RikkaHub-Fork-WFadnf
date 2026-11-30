package me.rerere.rikkahub.ui.activity

import android.content.Context
import android.content.Intent
import android.view.View
import com.google.android.material.transition.platform.MaterialContainerTransformSharedElementCallback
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
        // 返回这条挂在**本窗口**上，不是会话窗口。
        //
        // 系统把「共享元素送回调用方」这件事交给调用方自己播：返回时
        // MaterialContainerTransformSharedElementCallback#onMapSharedElements 里
        // 拿到的 sharedElement 是这一侧的 rowView，于是 setUpReturnTransform 读的是
        // **侧栏**的 sharedElementReturnTransition。会话窗口那份没人读。
        // 这里要是 null，返回就退化成普通窗口动画 —— 也就是「没有容器变换」。
        window.sharedElementReturnTransition = buildContainerTransform(false)
        // 两个 callback 仍要挂：返回时侧栏是共享元素的「接收方」，
        // 由它把那一行与上层的 content 对上；不挂的话共享元素映射不到，动画退化成硬切
        setEnterSharedElementCallback(ReturnReceiverCallback())
        setExitSharedElementCallback(MaterialContainerTransformSharedElementCallback())

        // 被打开 / 被重新显示：只淡，不位移。
        //
        // 这里原来是同轴 X —— 「从聊天页左边推出来一层」的感觉。但侧栏现在是
        // 最底图层：它只要一有位移，观感就成了「侧栏自己被搬了一下」，
        // 而真正在动的是上面那一页。所以两个方向都收成纯 alpha。
        window.enterTransition = fade(duration)
        // 从上层页面退回来：侧栏**不动**。
        //
        // 它一直待在下面，位置从没变过 —— 让它在返回时再滑一次，观感就成了
        // 「侧栏自己被搬了一下」，而真正发生的是「上面那一页退走了」。
        // 位移交给上面那一页（会话收回到那一行 / 设置的容器变换逆放），
        // 侧栏只负责在原地露出来 —— 它就是那个最底图层。
        window.reenterTransition = null
        // 退场（点某一行进会话）：这一页的可见内容由会话那边的容器变换负责画，
        // 自己只要淡出，别再动一次 —— 否则会看到「侧栏在动 + 那一行同时在长大」
        window.exitTransition = fade(duration)
        window.returnTransition = fade(duration)
    }

    /**
     * 纯 alpha，不带缩放也不带位移。
     *
     * <p>用系统的 [android.transition.Fade] 而不是 [com.google.android.material.transition.platform.MaterialFade]：
     * 后者进场自带 0.8 → 1 的缩放，铺在整屏大小的侧栏上，一样是「被移动」。
     *
     * <p>退场用同一个也没问题：容器变换已经把那一行画到会话窗口的 overlay 上了，
     * 这边剩下的内容本来该淡走。
     */
    private fun fade(duration: Long) =
        android.transition.Fade().apply {
            this.duration = duration
            // 两个窗口之间不铺遮罩：它们是同一层里的相邻两页
            excludeTarget(android.R.id.background, true)
            excludeTarget(android.R.id.statusBarBackground, true)
            excludeTarget(android.R.id.navigationBarBackground, true)
        }

    /**
     * 接收方的回调：返回动画收尾时，把那一行借出去的 transitionName 还回来。
     *
     * <p>名字是 {@code NavActivity.launch} 里 {@code makeSceneTransitionAnimation}
     * 顺手写在被点的那一行上的，用完之后一直留着。留着的话，下一次点另一行时，
     * 侧栏里就有两个 View 同名 —— 系统靠名字配对，挑到旧的那个就会收错行。
     *
     * <p>只在**接收方**这一侧清。退出方（侧栏点某一行进会话）不能清：
     * 清掉之后返回时系统在侧栏里就找不到那一行了，容器变换直接退化成硬切。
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
