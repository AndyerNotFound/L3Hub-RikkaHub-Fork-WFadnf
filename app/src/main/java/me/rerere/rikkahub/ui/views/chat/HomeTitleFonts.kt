package me.rerere.rikkahub.ui.views.chat

import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import java.io.File
import java.io.IOException
import java.util.Locale

/**
 * 把 `ChatFontFamily` 的枚举名解析成 [Typeface]。
 *
 * 为什么单独一个类：Compose 侧有 `DisplaySetting.resolveChatFontFamily` 干这件事，
 * 但它返回的是 `androidx.compose.ui.text.font.FontFamily`，View 体系用不上 ——
 * 两套字体模型没有公共父类型。侧栏是 View，要的是 [Typeface]，
 * 所以这里重写一份对应关系。
 *
 * 四档与界面偏好设置里的「聊天字体」逐项对齐：
 * - `DEFAULT` —— 系统默认，跟随主题
 * - `SERIF` —— 衬线体
 * - `MONOSPACE` —— 等宽
 * - `CUSTOM` —— 自定义字体，见 [custom]
 *
 * 枚举名用字符串传：这个类是纯 View 层的工具，不该 import 业务枚举。
 * 传进来的名字不认识时一律退回默认字，不抛异常。
 */
object HomeTitleFonts {

    private const val TAG = "HomeTitleFonts"

    /**
     * @param key         `ChatFontFamily` 的枚举名，大小写不敏感；null 或未知都退回默认
     * @param customPaths 自定义字体的绝对路径，按回退顺序。`key` 不是 CUSTOM 时忽略
     */
    @JvmStatic
    fun typefaceFor(key: String?, customPaths: List<String>): Typeface {
        if (key == null) return Typeface.DEFAULT
        return when (key.uppercase(Locale.ROOT)) {
            "SERIF" -> Typeface.SERIF
            "MONOSPACE" -> Typeface.MONOSPACE
            "CUSTOM" -> custom(customPaths)
            else -> Typeface.DEFAULT
        }
    }

    /**
     * 自定义字体。
     *
     * 多款字体按顺序组成字形回退链：靠前那款没有的字形自动顺延到下一款
     * （英文款 → 中文款 → 俄文款这种混用）。与 Compose 侧
     * `DisplaySetting.loadCustomFontFamilyChain` 是同一套语义 ——
     * 界面偏好设置里那条链改了顺序，标题跟着变。
     *
     * 回退链要用 `Typeface.CustomFallbackBuilder` 与 `android.graphics.fonts.Font`，
     * 两个都是 API 29 才有的类。低版本上不能只是「不用」——直接引用会抛
     * `NoClassDefFoundError`，所以整条 29+ 的路径放在 [Chain] 里，
     * 由版本判断隔着调；低版本走 [Typeface.createFromFile] 取第一款。
     *
     * @param paths 字体文件绝对路径，按回退顺序。空列表或全都加载失败时退回系统默认
     */
    private fun custom(paths: List<String>): Typeface {
        if (paths.isEmpty()) return Typeface.DEFAULT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return Chain.build(paths)
        return firstLoadable(paths)
    }

    /**
     * 低版本（26–28）的退路：逐款试，用第一个能读的。
     *
     * 没有回退链，缺字形的字符会落到系统字体 —— 标题这一个字串通常够用，
     * 而正文（Compose 侧）在那些版本上仍能走完整条链。
     */
    private fun firstLoadable(paths: List<String>): Typeface {
        for (path in paths) {
            if (path.isEmpty()) continue
            val file = File(path)
            if (!file.isFile) continue
            try {
                return Typeface.createFromFile(file)
            } catch (error: RuntimeException) {
                // 无效字体文件抛 RuntimeException：跳过它，试下一款
                Log.w(TAG, "Skipping unreadable font: $path", error)
            }
        }
        return Typeface.DEFAULT
    }

    /**
     * API 29+ 的字形回退链。
     *
     * 单独一个嵌套 object，是为了让 29 才有的 `android.graphics.fonts.*` 与
     * `CustomFallbackBuilder` 不出现在外层类的方法体里 —— ART 在低版本上
     * 解析外层类时不会顺着进到这个类，也就不会因为找不到那些符号而炸。
     * androidx 的 `TypefaceCompatApi29Impl` 是同一个套路。
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    private object Chain {

        /**
         * 逐款 `Font.Builder` 构建：一个坏文件只丢弃自己，不拖垮整条链
         * —— 用户可能手改过设置里的路径，也可能文件被清理掉了。
         */
        fun build(paths: List<String>): Typeface {
            var first: FontFamily? = null
            var builder: Typeface.CustomFallbackBuilder? = null

            for (path in paths) {
                val family = familyOf(path) ?: continue
                val current = builder
                if (current == null) {
                    builder = Typeface.CustomFallbackBuilder(family)
                    first = family
                } else {
                    current.addCustomFallback(family)
                }
            }
            val ready = builder ?: return Typeface.DEFAULT

            return try {
                // 自定义字体缺的字形再顺延到系统无衬线体，别留成豆腐块
                ready.setSystemFallback("sans-serif")
                ready.build()
            } catch (error: RuntimeException) {
                // Builder 在个别机型 / 字体集合上会抛（例如 ttc 里挑不出主字体）：
                // 退回第一款，标题至少还是用户选的那款字
                Log.w(TAG, "Custom fallback chain failed, using the first font", error)
                val fallback = first ?: return Typeface.DEFAULT
                try {
                    Typeface.CustomFallbackBuilder(fallback).build()
                } catch (ignored: RuntimeException) {
                    Typeface.DEFAULT
                }
            }
        }

        /** 一个字体文件包成 [FontFamily]。读不出来时 null。 */
        private fun familyOf(path: String): FontFamily? {
            val file = File(path)
            if (!file.isFile) return null
            return try {
                FontFamily.Builder(Font.Builder(file).build()).build()
            } catch (error: IOException) {
                Log.w(TAG, "Skipping unreadable font: $path", error)
                null
            } catch (error: RuntimeException) {
                Log.w(TAG, "Skipping unreadable font: $path", error)
                null
            }
        }
    }
}
