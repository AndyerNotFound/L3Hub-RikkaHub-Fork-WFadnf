package me.rerere.rikkahub.ui.views.chat

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.LinearLayout
import com.google.android.material.button.MaterialButton
import me.rerere.rikkahub.R

/**
 * 侧边栏整页的顶栏：一颗左对齐的 Label button，标题自己就是入口。
 *
 * 这里没有返回按钮。整页侧边栏靠系统返回手势与返回键退出（`HomePage` 里的
 * `BackHandler`），顶栏不必再摆一颗 —— 那个位置留给标题，左对齐之后
 * 和下面快捷入口那几行的文字左缘对齐，读起来是一整列。
 *
 * 为什么是按钮而不是 TextView：它要可点、要有涟漪、要被读屏念成「按钮」。
 * `TextButton` 那个 style 就是「只有文字、没有容器底色」的按钮形态，
 * 字号拉到 22sp 让它读起来是标题，语义上仍然是按钮。
 *
 * 字体跟着标题一起改：[setFontFamily] 收的是 `ChatFontFamily` 的枚举名与自定义字体路径，
 * 这里不 import 那个枚举 —— 顶栏只需要知道「用哪一款字」，解析成 [Typeface]
 * 由 [HomeTitleFonts] 负责。路径由桥接层从设置里解析好再传：View 层不去读设置，
 * 也不碰 filesDir。
 */
class NativeHomeTitleBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {

    /** 点标题时回调。 */
    fun interface Listener {
        fun onTitleClick()
    }

    private val titleButton: MaterialButton
    private var listener: Listener? = null
    private var theme: NativeChatTheme? = null

    /** 当前字体的枚举名。null 表示还没设过，走系统默认。 */
    private var fontKey: String? = null

    /** 自定义字体的绝对路径，按回退顺序。字体不是 CUSTOM 时用不上。 */
    private val fontFiles = ArrayList<String>()

    init {
        orientation = VERTICAL
        // 四边各留 4dp：按钮左边到屏幕边缘就是这 4dp，上、右、下取同一个值，
        // 标题块才不是「贴着状态栏、又顶着下面列表」的样子。
        // 文字自己的左缘仍是 4dp + 按钮内距 12dp = 16dp，与下面快捷入口那几行对齐
        // （侧栏本体 8dp + entryLp 的 8dp）。按钮在布局里拉满整行，
        // 右边那 4dp 才是真的边距，点击区域也顺手大了一圈
        val pad = dp(4)
        setPadding(pad, pad, pad, pad)
        LayoutInflater.from(context).inflate(R.layout.l3_native_home_title_bar, this, true)
        titleButton = findViewById(R.id.l3_native_home_title)
        titleButton.setOnClickListener { listener?.onTitleClick() }
    }

    private fun dp(value: Int): Int =
        Math.round(value * resources.displayMetrics.density)

    fun setListener(value: Listener?) {
        listener = value
    }

    fun setTitle(title: String) {
        titleButton.text = title
    }

    /** 运行期调色板。侧栏是 View，颜色不走 Compose，得显式喂进来。 */
    fun setTheme(value: NativeChatTheme?) {
        if (theme === value) return
        theme = value
        applyColors()
    }

    /**
     * 标题字体。
     *
     * @param key         `ChatFontFamily` 的枚举名（DEFAULT / SERIF / MONOSPACE / CUSTOM）
     * @param customPaths 自定义字体的绝对路径，按回退顺序。`key` 不是 CUSTOM 时忽略。
     *                    由桥接层从设置里解析好再传 —— View 层不去读设置，也不碰 filesDir
     */
    fun setFontFamily(key: String?, customPaths: List<String>) {
        if (fontKey == key && fontFiles == customPaths) return
        fontKey = key
        fontFiles.clear()
        fontFiles.addAll(customPaths)
        applyFont()
    }

    private fun applyColors() {
        val current = theme ?: return
        // TextButton 没有容器底色，只需要文字色与涟漪色
        titleButton.setTextColor(current.onSurface)
        titleButton.rippleColor = ColorStateList.valueOf(
            (current.onSurface and 0x00FFFFFF) or 0x1F000000,
        )
        titleButton.iconTint = ColorStateList.valueOf(current.onSurfaceVariant)
    }

    private fun applyFont() {
        // 传 NORMAL 而不是 BOLD：这里只换字形，字重交给 textAppearance
        titleButton.setTypeface(HomeTitleFonts.typefaceFor(fontKey, fontFiles), Typeface.NORMAL)
    }
}
