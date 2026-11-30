package me.rerere.rikkahub.nav;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import me.rerere.rikkahub.Screen;

/**
 * 逻辑栈的纯函数层：入参是当前栈、出参是新栈。
 *
 * <p>不依赖 Decompose、Compose 或任何 Android API，所以「点一下该落到哪一层」的每条规则
 * 都能在 JVM 上直接断言。界面层只负责把结果交给
 * {@code com.arkivanov.decompose.router.stack.StackNavigation}。
 *
 * <p><b>首页是根，不是一层浮层。</b>这是本类唯一的不变式，也是它存在的原因：
 *
 * <ul>
 *   <li>{@link Screen.Home} 只会出现在 index 0，且最多一次；
 *   <li>从首页往里走不会把首页弹掉 —— 否则「首页 → 历史」的返回会直接退出应用；
 *   <li>弹到只剩首页就停住，再返回才是退出边界（见 {@code nextBackStep}）；
 *   <li>整条栈被替换时，首页仍然留在栈底。
 * </ul>
 *
 * <p>早先这里有一条 {@code pushFromHome}：栈顶是首页就先把它弹掉再入栈，理由是
 * 「首页是入口不是一层」。那条规则把首页当成抽屉时代的浮层，于是首页永远进不了历史，
 * 返回也永远回不到它。首页改成真正的目的地之后，这条规则必须消失。
 */
public final class NavStackPolicy {

    private NavStackPolicy() {
    }

    /** 这一页是不是栈根。目前只有首页是。 */
    public static boolean isRoot(@NonNull Screen screen) {
        return screen instanceof Screen.Home;
    }

    /**
     * 两页在栈里算不算同一站。
     *
     * <p>首页只按类型比：它带着 {@code fromChatId}（只用于高亮），而 {@code data class}
     * 的相等性会把那个字段算进去 —— 直接 {@code equals} 的话，
     * {@code popUpTo(Home())} 匹配不到栈底那一份带 id 的首页，
     * 于是「点一条会话」会在栈里越叠越多。
     *
     * <p>其余路由仍按值比：不同的会话、不同的助手详情本来就是不同的页。
     */
    public static boolean sameRoute(@NonNull Screen a, @NonNull Screen b) {
        if (isRoot(a) && isRoot(b)) {
            return true;
        }
        return a.equals(b);
    }

    /** 首页实例。栈根永远是它，不需要调用方各自 new 一份。 */
    @NonNull
    public static Screen home() {
        return new Screen.Home(null);
    }

    /**
     * 入栈。
     *
     * <p>{@code singleTop} 且栈顶已经是同一路由时不动，重复点击不会压出两层。
     *
     * <p>空栈时先补上首页：栈底那一页是退出边界，而首页就是那个边界。
     */
    @NonNull
    public static List<Screen> push(
            @NonNull List<Screen> stack,
            @NonNull Screen screen,
            boolean singleTop) {
        List<Screen> base = stack.isEmpty() ? Collections.singletonList(home()) : stack;
        if (singleTop && sameRoute(base.get(base.size() - 1), screen)) {
            return base;
        }
        List<Screen> next = new ArrayList<>(base.size() + 1);
        next.addAll(base);
        next.add(screen);
        return next;
    }

    /**
     * 回退到 {@code target}，默认保留它本身；{@code inclusive} 为真时连它一起弹掉。
     * 新的栈顶是 {@code screen}（{@code singleTop} 且恰好相同则不重复入栈）。
     *
     * <p>{@code target} 不在栈里时只做入栈、不做裁剪 —— 这是写死的语义，不是兜底。
     */
    @NonNull
    public static List<Screen> popUpTo(
            @NonNull List<Screen> stack,
            @NonNull Screen target,
            boolean inclusive,
            @NonNull Screen screen,
            boolean singleTop) {
        int index = -1;
        for (int i = stack.size() - 1; i >= 0; i--) {
            if (sameRoute(stack.get(i), target)) {
                index = i;
                break;
            }
        }
        List<Screen> kept = stack;
        if (index >= 0) {
            kept = new ArrayList<>(stack.subList(0, inclusive ? index : index + 1));
        }
        return push(kept, screen, singleTop);
    }

    /**
     * 整条栈换成 {@code screen}，但首页仍留在栈底。
     *
     * <p>用于「换会话 / 清空历史」这类操作：它换的是首页之上的那一段，不是首页本身。
     * 直接换成单页的话，从新会话返回会退出应用，而用户心里的上一层明明是首页。
     */
    @NonNull
    public static List<Screen> replaceAll(@NonNull Screen screen) {
        if (isRoot(screen)) {
            return Collections.singletonList(screen);
        }
        List<Screen> next = new ArrayList<>(2);
        next.add(home());
        next.add(screen);
        return next;
    }

    /** 弹一层；只剩栈根时不动，那是退出边界。 */
    @NonNull
    public static List<Screen> pop(@NonNull List<Screen> stack) {
        return stack.size() > 1
                ? new ArrayList<>(stack.subList(0, stack.size() - 1))
                : stack;
    }

    /**
     * 回到首页。
     *
     * <p>不是「再入栈一页首页」——那样首页会出现在历史中间，返回还得再走一遍。
     * 这里是把首页之上的内容整段收掉。
     */
    @NonNull
    public static List<Screen> toHome(@NonNull List<Screen> stack) {
        for (int i = 0; i < stack.size(); i++) {
            if (isRoot(stack.get(i))) {
                return new ArrayList<>(stack.subList(0, i + 1));
            }
        }
        return Collections.singletonList(home());
    }

    /**
     * 打开一条会话。
     *
     * <p>同一时刻只留一页会话：栈顶已经是会话时先把它换掉，再压上新的那一页。
     * 直接 push 的话，横屏左栏连点三条会话会叠成三层，返回要按三次才回到首页；
     * 而用户看到的始终只有一个会话，心里也只有一层。
     *
     * <p>首页不动 —— 它是栈根。
     */
    @NonNull
    public static List<Screen> openConversation(
            @NonNull List<Screen> stack,
            @NonNull Screen chat) {
        List<Screen> base = stack.isEmpty() ? Collections.singletonList(home()) : stack;
        List<Screen> kept = base;
        while (kept.size() > 1 && kept.get(kept.size() - 1) instanceof Screen.Chat) {
            kept = new ArrayList<>(kept.subList(0, kept.size() - 1));
        }
        return push(kept, chat, false);
    }

    /** 栈顶那一页；空栈时给首页（不会真的发生，调用方不必自己判空）。 */
    @NonNull
    public static Screen top(@NonNull List<Screen> stack) {
        return stack.isEmpty() ? home() : stack.get(stack.size() - 1);
    }
}
