package me.rerere.rikkahub.nav

import me.rerere.rikkahub.Screen

/**
 * 逻辑栈的纯函数层：入参是当前栈、出参是新栈。
 *
 * 不依赖 Decompose、Compose 或任何 Android API，所以「点一下该落到哪一层」的每条规则
 * 都能在 JVM 上直接断言。界面层只负责把结果交给
 * `com.arkivanov.decompose.router.stack.StackNavigation`。
 *
 * **首页是根，不是一层浮层。** 这是本类唯一的不变式，也是它存在的原因：
 *
 * - [Screen.Home] 只会出现在 index 0，且最多一次；
 * - 从首页往里走不会把首页弹掉 —— 否则「首页 → 历史」的返回会直接退出应用；
 * - 弹到只剩首页就停住，再返回才是退出边界（见 [NavPolicy]）；
 * - 整条栈被替换时，首页仍然留在栈底。
 *
 * 早先这里有一条 `pushFromHome`：栈顶是首页就先把它弹掉再入栈，理由是
 * 「首页是入口不是一层」。那条规则把首页当成抽屉时代的浮层，于是首页永远进不了历史，
 * 返回也永远回不到它。首页改成真正的目的地之后，这条规则必须消失。
 */
object NavStackPolicy {

    /** 这一页是不是栈根。目前只有首页是。 */
    fun isRoot(screen: Screen): Boolean = screen is Screen.Home

    /**
     * 两页在栈里算不算同一站。
     *
     * 首页只按类型比：它带着 `fromChatId`（只用于高亮），而 `data class`
     * 的相等性会把那个字段算进去 —— 直接 `==` 的话，
     * `popUpTo(Home())` 匹配不到栈底那一份带 id 的首页，
     * 于是「点一条会话」会在栈里越叠越多。
     *
     * 其余路由仍按值比：不同的会话、不同的助手详情本来就是不同的页。
     */
    fun sameRoute(a: Screen, b: Screen): Boolean =
        if (isRoot(a) && isRoot(b)) true else a == b

    /** 首页实例。栈根永远是它，不需要调用方各自构造一份。 */
    fun home(): Screen = Screen.Home(null)

    /**
     * 入栈。
     *
     * [singleTop] 且栈顶已经是同一路由时不动，重复点击不会压出两层。
     *
     * 空栈时先补上首页：栈底那一页是退出边界，而首页就是那个边界。
     */
    fun push(stack: List<Screen>, screen: Screen, singleTop: Boolean): List<Screen> {
        val base = if (stack.isEmpty()) listOf(home()) else stack
        if (singleTop && sameRoute(base.last(), screen)) return base
        return base + screen
    }

    /**
     * 回退到 [target]，默认保留它本身；[inclusive] 为真时连它一起弹掉。
     * 新的栈顶是 [screen]（[singleTop] 且恰好相同则不重复入栈）。
     *
     * [target] 不在栈里时只做入栈、不做裁剪 —— 这是写死的语义，不是兜底。
     */
    fun popUpTo(
        stack: List<Screen>,
        target: Screen,
        inclusive: Boolean,
        screen: Screen,
        singleTop: Boolean,
    ): List<Screen> {
        val index = stack.indexOfLast { sameRoute(it, target) }
        val kept = if (index >= 0) {
            stack.subList(0, if (inclusive) index else index + 1).toList()
        } else {
            stack
        }
        return push(kept, screen, singleTop)
    }

    /**
     * 整条栈换成 [screen]，但首页仍留在栈底。
     *
     * 用于「换会话 / 清空历史」这类操作：它换的是首页之上的那一段，不是首页本身。
     * 直接换成单页的话，从新会话返回会退出应用，而用户心里的上一层明明是首页。
     */
    fun replaceAll(screen: Screen): List<Screen> =
        if (isRoot(screen)) listOf(screen) else listOf(home(), screen)

    /** 弹一层；只剩栈根时不动，那是退出边界。 */
    fun pop(stack: List<Screen>): List<Screen> =
        if (stack.size > 1) stack.subList(0, stack.size - 1).toList() else stack

    /**
     * 回到首页。
     *
     * 不是「再入栈一页首页」—— 那样首页会出现在历史中间，返回还得再走一遍。
     * 这里是把首页之上的内容整段收掉。
     */
    fun toHome(stack: List<Screen>): List<Screen> {
        val index = stack.indexOfFirst { isRoot(it) }
        return if (index >= 0) stack.subList(0, index + 1).toList() else listOf(home())
    }

    /**
     * 打开一条会话。
     *
     * 同一时刻只留一页会话：栈顶已经是会话时先把它换掉，再压上新的那一页。
     * 直接 push 的话，横屏左栏连点三条会话会叠成三层，返回要按三次才回到首页；
     * 而用户看到的始终只有一个会话，心里也只有一层。
     *
     * 首页不动 —— 它是栈根。
     */
    fun openConversation(stack: List<Screen>, chat: Screen): List<Screen> {
        val base = if (stack.isEmpty()) listOf(home()) else stack
        var kept = base
        while (kept.size > 1 && kept.last() is Screen.Chat) {
            kept = kept.subList(0, kept.size - 1)
        }
        return push(kept, chat, singleTop = false)
    }

    /** 栈顶那一页；空栈时给首页（不会真的发生，调用方不必自己判空）。 */
    fun top(stack: List<Screen>): Screen = stack.lastOrNull() ?: home()
}
