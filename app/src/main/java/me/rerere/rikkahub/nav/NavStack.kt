package me.rerere.rikkahub.nav

import me.rerere.rikkahub.Screen

/**
 * 栈操作的 Kotlin 门面。
 *
 * 规则本体在 [NavStackPolicy]：那里不依赖 Decompose / Compose / Android API，
 * 每条「点一下该落到哪一层」都能在 JVM 上直接断言。这里只把默认参数补上，
 * 让调用点保持 Kotlin 的写法。
 *
 * 返回值一律不是空栈，且栈底永远是 [Screen.Home] —— 首页是退出边界，不允许被弹掉。
 */
object NavStack {

    /** 首页实例。栈根永远是它，调用方不必各自构造。 */
    fun home(): Screen = NavStackPolicy.home()

    /** 入栈；[singleTop] 且栈顶已经是同一路由时不动，重复点击不会压出两层。 */
    fun push(stack: List<Screen>, screen: Screen, singleTop: Boolean = false): List<Screen> =
        NavStackPolicy.push(stack, screen, singleTop)

    /**
     * 回退到 [target]，默认保留 [target] 本身；[inclusive] 为真时连它一起弹掉。
     * 新的栈顶是 [screen]（[singleTop] 且恰好相同则不重复入栈）。
     * [target] 不在栈里时只做入栈、不做裁剪——这是写死的语义，不是兜底。
     */
    fun popUpTo(
        stack: List<Screen>,
        target: Screen,
        inclusive: Boolean,
        screen: Screen,
        singleTop: Boolean = false,
    ): List<Screen> = NavStackPolicy.popUpTo(stack, target, inclusive, screen, singleTop)

    /**
     * 整条栈换成 [screen]，首页仍留在栈底（换会话、清空历史）。
     *
     * 只换首页之上那一段：换成单页的话，从新会话返回会退出应用，
     * 而用户心里的上一层明明是首页。
     */
    fun replaceAll(screen: Screen): List<Screen> = NavStackPolicy.replaceAll(screen)

    /** 回到首页：把首页之上的内容整段收掉，不是再入栈一页首页。 */
    fun toHome(stack: List<Screen>): List<Screen> = NavStackPolicy.toHome(stack)

    /** 打开一条会话：同一时刻只留一页会话，首页不动。 */
    fun openConversation(stack: List<Screen>, chat: Screen): List<Screen> =
        NavStackPolicy.openConversation(stack, chat)

    /** 弹一层；只剩栈根时不动。 */
    fun pop(stack: List<Screen>): List<Screen> = NavStackPolicy.pop(stack)
}
