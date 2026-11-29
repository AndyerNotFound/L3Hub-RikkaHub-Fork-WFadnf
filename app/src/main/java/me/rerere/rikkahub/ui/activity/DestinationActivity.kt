package me.rerere.rikkahub.ui.activity

import android.content.Context
import me.rerere.rikkahub.Screen

/**
 * 侧边栏里那些「点一行、进一页」的入口，共用这一个窗口。
 *
 * <p>为什么不是一页一个 Activity：这八页（历史、收藏、助手、图生、统计、翻译、搜索、
 * 媒体创作）要的是完全一样的一套东西 —— 一个容器变换、一条自己的栈、一份应用锁判定。
 * 拆成八个类只会让清单越来越长，而它们之间唯一的不同是「栈底是哪一页」。
 * 所以栈底由调用方通过 extra 传进来，窗口本身只有一个。
 *
 * <p>为什么不干脆留在主窗口里：容器变换跨不过 Activity 边界。要在侧边栏点那一行时看到
 * 「这一行长成这一页」，两端必须是两个真实窗口。
 *
 * <p>路由整条序列化过去，而不是拆成 `type` + 若干字段：目的地一多，字段表就要跟着改两处，
 * 迟早对不上；而 [Screen] 本来就是可序列化的（导航栈靠它恢复），现成的。
 */
class DestinationActivity : NavActivity() {

    override val kind: WindowOwner = WindowOwner.DESTINATION

    override val initialScreen: Screen
        get() = NavActivity.routeFrom(intent, Screen.History)

    companion object {
        /**
         * 从侧边栏那一行打开一页。
         *
         * @param source 触发的那一行。它的矩形会带过去当容器变换的起点；
         *               为 null 时（备份卡、助手选择器这类没有独立按钮的入口）
         *               退化成整窗进场
         */
        fun launch(context: Context, screen: Screen, source: android.view.View? = null) {
            NavActivity.launch(context, WindowOwner.DESTINATION, screen, source)
        }
    }
}
