package me.rerere.rikkahub.ui.views.chat;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import me.rerere.rikkahub.R;

/**
 * 侧边栏整页的顶栏：一颗左对齐的 Label button，标题自己就是入口。
 *
 * <p>这里没有返回按钮。整页侧边栏靠系统返回手势与返回键退出（{@code SidebarPage}
 * 里的 {@code BackHandler}），顶栏不必再摆一颗 —— 那个位置留给标题，左对齐之后
 * 和下面快捷入口那几行的文字左缘对齐，读起来是一整列。
 *
 * <p>为什么是按钮而不是 TextView：它要可点、要有涟漪、要被读屏念成「按钮」。
 * {@code TextButton} 那个 style 就是「只有文字、没有容器底色」的按钮形态，
 * 字号拉到 22sp 让它读起来是标题，语义上仍然是按钮。
 *
 * <p>字体跟着标题一起改：{@link #setFontFamily} 收的是 {@code ChatFontFamily} 的
 * 枚举名与自定义字体路径，Java 侧不 import 那个 Kotlin 枚举 —— 顶栏只需要知道
 * 「用哪一款字」，解析成 {@link Typeface} 由 {@link SidebarTitleFonts} 负责。
 * 路径由桥接层从设置里解析好再传：View 层不去读设置，也不碰 filesDir。
 */
public final class NativeSidebarTitleBar extends LinearLayout {

    /** 点标题时回调。 */
    public interface Listener {
        void onTitleClick();
    }

    private final MaterialButton titleButton;

    @Nullable private Listener listener;
    @Nullable private NativeChatTheme theme;
    /** 当前字体的枚举名。null 表示还没设过，走系统默认。 */
    @Nullable private String fontKey;
    /** 自定义字体的绝对路径，按回退顺序。字体不是 CUSTOM 时用不上。 */
    private final List<String> fontFiles = new ArrayList<>();

    public NativeSidebarTitleBar(@NonNull Context context) {
        this(context, null);
    }

    public NativeSidebarTitleBar(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
        // 四边各留 4dp：按钮左边到屏幕边缘就是这 4dp，上、右、下取同一个值，
        // 标题块才不是「贴着状态栏、又顶着下面列表」的样子。
        // 文字自己的左缘仍是 4dp + 按钮内距 12dp = 16dp，与下面快捷入口那几行对齐
        // （侧栏本体 8dp + entryLp 的 8dp）。按钮在布局里拉满整行，
        // 右边那 4dp 才是真的边距，点击区域也顺手大了一圈
        setPadding(dp(4), dp(4), dp(4), dp(4));
        LayoutInflater.from(context)
                .inflate(R.layout.l3_native_sidebar_title_bar, this, true);
        titleButton = findViewById(R.id.l3_native_sidebar_title);
        titleButton.setOnClickListener(v -> {
            if (listener != null) listener.onTitleClick();
        });
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    public void setListener(@Nullable Listener listener) {
        this.listener = listener;
    }

    public void setTitle(@NonNull String title) {
        titleButton.setText(title);
    }

    /**
     * 运行期调色板。侧栏是 Java View，颜色不走 Compose，得显式喂进来。
     */
    public void setTheme(@Nullable NativeChatTheme value) {
        if (theme == value) return;
        theme = value;
        applyColors();
    }

    /**
     * 标题字体。
     *
     * @param key    {@code ChatFontFamily} 的枚举名（DEFAULT / SERIF / MONOSPACE / CUSTOM）
     * @param custom 自定义字体的绝对路径，按回退顺序。{@code key} 不是 CUSTOM 时忽略。
     *               由桥接层从设置里解析好再传 —— View 层不去读设置，也不碰 filesDir
     */
    public void setFontFamily(@Nullable String key, @NonNull List<String> custom) {
        if (Objects.equals(fontKey, key) && fontFiles.equals(custom)) return;
        fontKey = key;
        fontFiles.clear();
        fontFiles.addAll(custom);
        applyFont();
    }

    private void applyColors() {
        NativeChatTheme current = theme;
        if (current == null) return;
        // TextButton 没有容器底色，只需要文字色与涟漪色
        titleButton.setTextColor(current.onSurface);
        titleButton.setRippleColor(ColorStateList.valueOf(
                (current.onSurface & 0x00FFFFFF) | 0x1F000000));
        titleButton.setIconTint(ColorStateList.valueOf(current.onSurfaceVariant));
    }

    private void applyFont() {
        Typeface typeface = SidebarTitleFonts.typefaceFor(fontKey, fontFiles);
        // 传 NORMAL 而不是 BOLD：这里只换字形，字重交给 textAppearance
        titleButton.setTypeface(typeface, Typeface.NORMAL);
    }
}
