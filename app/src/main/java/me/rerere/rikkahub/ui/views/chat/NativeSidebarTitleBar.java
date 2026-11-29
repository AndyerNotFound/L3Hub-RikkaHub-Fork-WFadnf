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
 * 枚举名，Java 侧不 import 那个 Kotlin 枚举 —— 顶栏只需要知道「用哪一款字」，
 * 解析成 {@link Typeface} 由 {@link SidebarTitleFonts} 负责。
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

    public NativeSidebarTitleBar(@NonNull Context context) {
        this(context, null);
    }

    public NativeSidebarTitleBar(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
        // 左边距 4dp + 按钮自己 12dp padding = 16dp，
        // 与下面快捷入口那几行的文字左缘对齐（侧栏本体 8dp + entryLp 的 8dp）
        setPadding(dp(4), 0, dp(4), 0);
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
     * @param key {@code ChatFontFamily} 的枚举名（DEFAULT / SERIF / MONOSPACE / CUSTOM）
     */
    public void setFontFamily(@Nullable String key) {
        if (fontKey != null && fontKey.equals(key)) return;
        fontKey = key;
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
        Typeface typeface = SidebarTitleFonts.typefaceFor(fontKey);
        // 传 NORMAL 而不是 BOLD：这里只换字形，字重交给 textAppearance
        titleButton.setTypeface(typeface, Typeface.NORMAL);
    }
}
