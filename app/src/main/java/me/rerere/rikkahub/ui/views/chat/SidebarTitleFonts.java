package me.rerere.rikkahub.ui.views.chat;

import android.graphics.Typeface;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Locale;

/**
 * 把 {@code ChatFontFamily} 的枚举名解析成 {@link Typeface}。
 *
 * <p>为什么单独一个类：Compose 侧有 {@code DisplaySetting.resolveChatFontFamily}
 * 干这件事，但它返回的是 {@code androidx.compose.ui.text.font.FontFamily}，
 * View 体系用不上 —— 两套字体模型没有公共父类型。侧栏是 Java View，
 * 要的是 {@link Typeface}，所以这里重写一份对应关系。
 *
 * <p>四档与界面偏好设置里的「聊天字体」逐项对齐：
 * <ul>
 *   <li>{@code DEFAULT} —— 系统默认，跟随主题</li>
 *   <li>{@code SERIF} —— 衬线体</li>
 *   <li>{@code MONOSPACE} —— 等宽</li>
 *   <li>{@code CUSTOM} —— 自定义字体。View 侧拿不到 Compose 那条字形回退链，
 *       退回默认字：标题这一个字串用不上多语言回退，宁可显示成系统字，
 *       也不要为了标题去重读一遍字体文件</li>
 * </ul>
 *
 * <p>枚举名用字符串传：这个类是纯 View 层的工具，不该 import Kotlin 枚举。
 * 传进来的名字不认识时一律退回默认字，不抛异常。
 */
public final class SidebarTitleFonts {

    private SidebarTitleFonts() {
    }

    /**
     * @param key {@code ChatFontFamily} 的枚举名，大小写不敏感；null 或未知都退回默认
     */
    @NonNull
    public static Typeface typefaceFor(@Nullable String key) {
        if (key == null) return Typeface.DEFAULT;
        switch (key.toUpperCase(Locale.ROOT)) {
            case "SERIF":
                return Typeface.SERIF;
            case "MONOSPACE":
                return Typeface.MONOSPACE;
            case "CUSTOM":
                return Typeface.DEFAULT;
            case "DEFAULT":
            default:
                return Typeface.DEFAULT;
        }
    }

    /** 这个枚举名是不是自定义字体。弹层用它决定选 CUSTOM 时要不要提示先导字体。 */
    public static boolean isCustom(@Nullable String key) {
        return key != null && "CUSTOM".equalsIgnoreCase(key);
    }
}
