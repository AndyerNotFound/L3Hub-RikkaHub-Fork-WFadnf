package me.rerere.rikkahub.ui.views.chat;

import android.graphics.Typeface;
import android.os.Build;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.io.File;
import java.io.IOException;
import java.util.List;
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
 *   <li>{@code CUSTOM} —— 自定义字体，见 {@link #custom(List)}</li>
 * </ul>
 *
 * <p>枚举名用字符串传：这个类是纯 View 层的工具，不该 import Kotlin 枚举。
 * 传进来的名字不认识时一律退回默认字，不抛异常。
 */
public final class SidebarTitleFonts {

    private static final String TAG = "SidebarTitleFonts";

    private SidebarTitleFonts() {
    }

    /**
     * @param key    {@code ChatFontFamily} 的枚举名，大小写不敏感；null 或未知都退回默认
     * @param custom 自定义字体的绝对路径，按回退顺序。{@code key} 不是 CUSTOM 时忽略
     */
    @NonNull
    public static Typeface typefaceFor(@Nullable String key, @NonNull List<String> custom) {
        if (key == null) return Typeface.DEFAULT;
        switch (key.toUpperCase(Locale.ROOT)) {
            case "SERIF":
                return Typeface.SERIF;
            case "MONOSPACE":
                return Typeface.MONOSPACE;
            case "CUSTOM":
                return custom(custom);
            case "DEFAULT":
            default:
                return Typeface.DEFAULT;
        }
    }

    /**
     * 自定义字体。
     *
     * <p>多款字体按顺序组成字形回退链：靠前那款没有的字形自动顺延到下一款
     * （英文款 → 中文款 → 俄文款这种混用）。与 Compose 侧
     * {@code DisplaySetting.loadCustomFontFamilyChain} 是同一套语义 ——
     * 界面偏好设置里那条链改了顺序，标题跟着变。
     *
     * <p>回退链要用 {@code Typeface.CustomFallbackBuilder} 与 {@code android.graphics.fonts.Font}，
     * 两个都是 API 29 才有的类。低版本上不能只是「不用」——直接引用会抛
     * {@code NoClassDefFoundError}，所以整条 29+ 的路径放在 {@link Chain} 里，
     * 由版本判断隔着调；低版本走 {@link Typeface#createFromFile(File)} 取第一款。
     *
     * @param paths 字体文件绝对路径，按回退顺序。空列表或全都加载失败时退回系统默认
     */
    @NonNull
    private static Typeface custom(@NonNull List<String> paths) {
        if (paths.isEmpty()) return Typeface.DEFAULT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return Chain.build(paths);
        }
        return firstLoadable(paths);
    }

    /**
     * 低版本（26–28）的退路：逐款试，用第一个能读的。
     *
     * <p>没有回退链，缺字形的字符会落到系统字体 —— 标题这一个字串通常够用，
     * 而正文（Compose 侧）在那些版本上仍能走完整条链。
     */
    @NonNull
    private static Typeface firstLoadable(@NonNull List<String> paths) {
        for (String path : paths) {
            if (path == null || path.isEmpty()) continue;
            File file = new File(path);
            if (!file.isFile()) continue;
            try {
                return Typeface.createFromFile(file);
            } catch (RuntimeException error) {
                // 无效字体文件抛 RuntimeException：跳过它，试下一款
                Log.w(TAG, "Skipping unreadable font: " + path, error);
            }
        }
        return Typeface.DEFAULT;
    }

    /**
     * API 29+ 的字形回退链。
     *
     * <p>单独一个嵌套类，是为了让 29 才有的 {@code android.graphics.fonts.*} 与
     * {@code CustomFallbackBuilder} 不出现在外层类的方法体里 —— ART 在低版本上
     * 解析外层类时不会顺着进到这个类，也就不会因为找不到那些符号而炸。
     * androidx 的 {@code TypefaceCompatApi29Impl} 是同一个套路。
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    private static final class Chain {

        private Chain() {
        }

        /**
         * 逐款 {@code Font.Builder} 构建：一个坏文件只丢弃自己，不拖垮整条链
         * —— 用户可能手改过设置里的路径，也可能文件被清理掉了。
         */
        @NonNull
        static Typeface build(@NonNull List<String> paths) {
            android.graphics.fonts.FontFamily first = null;
            Typeface.CustomFallbackBuilder builder = null;

            for (String path : paths) {
                android.graphics.fonts.FontFamily family = familyOf(path);
                if (family == null) continue;
                if (builder == null) {
                    builder = new Typeface.CustomFallbackBuilder(family);
                    first = family;
                } else {
                    builder.addCustomFallback(family);
                }
            }
            if (builder == null) return Typeface.DEFAULT;

            try {
                // 自定义字体缺的字形再顺延到系统无衬线体，别留成豆腐块
                builder.setSystemFallback("sans-serif");
                return builder.build();
            } catch (RuntimeException error) {
                // Builder 在个别机型 / 字体集合上会抛（例如 ttc 里挑不出主字体）：
                // 退回第一款，标题至少还是用户选的那款字
                Log.w(TAG, "Custom fallback chain failed, using the first font", error);
                try {
                    return new Typeface.CustomFallbackBuilder(first).build();
                } catch (RuntimeException ignored) {
                    return Typeface.DEFAULT;
                }
            }
        }

        /** 一个字体文件包成 {@code FontFamily}。读不出来时 null。 */
        @Nullable
        private static android.graphics.fonts.FontFamily familyOf(@NonNull String path) {
            File file = new File(path);
            if (!file.isFile()) return null;
            try {
                return new android.graphics.fonts.FontFamily.Builder(
                        new android.graphics.fonts.Font.Builder(file).build()).build();
            } catch (IOException | RuntimeException error) {
                Log.w(TAG, "Skipping unreadable font: " + path, error);
                return null;
            }
        }
    }
}
