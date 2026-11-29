package me.rerere.rikkahub.ui.activity

import android.content.Context
import android.content.Intent
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.pages.setting.isSettingSectionPage

/**
 * 设置页的独立窗口。
 *
 * <p>从侧边栏点「设置」时启动，为的是让「那颗按钮长成整页」的容器变换成立 ——
 * Compose 内部的转场跨不过 Activity 边界，只有两个真实窗口系统才有东西可变换。
 *
 * <p>窗口本身的那套（共享元素进出场、应用锁、显示方向、首帧放行）在 [NavActivity] 里，
 * 这里只说它跟别的窗口不一样的两点：
 *
 * <p>一、栈底是 {@link Screen.Setting}，而设置里有 20 处下钻（主题、模型、提供商、备份……），
 * 它们要有一条栈可走，否则点一下就退出窗口。
 *
 * <p>二、横屏时设置首页能当中列的分区首屏（判据在 `SettingRail.kt`），
 * 与主界面用的是同一个 —— 这样从设置窗口进「模型」分区，两列的铺法与主界面一致。
 */
class SettingsActivity : NavActivity() {

    override val kind: WindowOwner = WindowOwner.SETTINGS

    override val initialScreen: Screen
        get() = NavActivity.routeFrom(intent, Screen.Setting)

    override val isColumnHost: (Screen) -> Boolean = { it.isSettingSectionPage() }

    /**
     * 不跨窗口。
     *
     * <p>左栏本身就是「换分区」的开关：从设置里点「助手」要留在同一个窗口里换中列。
     * 开一个新窗口的话，左栏还在背后指着原来的分区，两层界面互相矛盾。
     */
    override val crossWindow: Boolean = false

    /** 这一整页就是设置，不再挂第二条分区条：同一份选项摆两遍 */
    override val allowSettingRail: Boolean = false

    companion object {
        /**
         * 打开设置。
         *
         * <p>只带「打开哪一页」这一个信息，不带起点矩形：起点由系统在
         * {@code makeSceneTransitionAnimation(view, name)} 那一刻自己量，
         * 手动再塞一份反而可能和真实布局错开。
         */
        fun intent(context: Context): Intent =
            Intent(context, SettingsActivity::class.java)

        /**
         * 从别处打开设置，能拿到起点就带容器变换。
         *
         * @param source 触发的那颗按钮 / 那一行；为 null 时退化成整窗进场
         */
        fun launch(context: Context, source: android.view.View? = null) {
            NavActivity.launch(context, WindowOwner.SETTINGS, Screen.Setting, source)
        }
    }
}
