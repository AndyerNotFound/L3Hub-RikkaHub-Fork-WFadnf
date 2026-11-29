package me.rerere.rikkahub.ui.theme

import android.content.Context
import android.graphics.Typeface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import me.rerere.rikkahub.data.datastore.ChatFontFamily
import me.rerere.rikkahub.data.datastore.DisplaySetting
import me.rerere.workspace.HostPaths
import java.io.File

val LocalChatFontFamily = staticCompositionLocalOf<FontFamily?> { null }

@Composable
fun ChatFontProvider(
    displaySetting: DisplaySetting,
    content: @Composable () -> Unit,
) {
    val chatFontFamily = rememberChatFontFamily(displaySetting)
    CompositionLocalProvider(LocalChatFontFamily provides chatFontFamily) {
        content()
    }
}

@Composable
fun rememberChatFontFamily(displaySetting: DisplaySetting): FontFamily {
    val context = LocalContext.current
    return remember(
        displaySetting.chatFontFamily,
        displaySetting.chatCustomFontPath,
        displaySetting.chatCustomFontPaths,
    ) {
        displaySetting.resolveChatFontFamily(context)
    }
}

fun DisplaySetting.resolveChatFontFamily(context: Context): FontFamily = when (chatFontFamily) {
    ChatFontFamily.DEFAULT -> FontFamily.Default
    ChatFontFamily.SERIF -> FontFamily.Serif
    ChatFontFamily.MONOSPACE -> FontFamily.Monospace
    ChatFontFamily.CUSTOM -> loadCustomFontFamilyChain(context) ?: FontFamily.Default
}

/**
 * 加载自定义字体回退链：优先用 [chatCustomFontPaths]（多字体，有序）；
 * 旧配置只有 [chatCustomFontPath] 时退化为单字体。返回的 FontFamily 按顺序
 * 组成字形回退链——缺失的字形自动顺延到下一款，实现中/英/俄等多脚本混用。
 */
private fun DisplaySetting.loadCustomFontFamilyChain(context: Context): FontFamily? {
    val files = resolveCustomFontFiles(context)
    if (files.isEmpty()) return null
    // 逐款校验可加载（createFromFile 对无效文件抛异常）：一款坏字体只丢弃自己，不拖垮整条链
    val fonts = files.mapNotNull { file ->
        runCatching {
            Typeface.createFromFile(file)
            Font(file)
        }.getOrNull()
    }
    if (fonts.isEmpty()) return null
    // 用 vararg 构造（List<Font> 重载在不同 Compose 版本可用性不一，vararg 更稳）
    return FontFamily(*fonts.toTypedArray())
}

/**
 * 自定义字体的绝对路径，按回退顺序。
 *
 * <p>抽出来给两处共用：Compose 侧要 [FontFamily]，View 侧（侧栏标题）要
 * `android.graphics.Typeface` —— 两套字体模型没有公共父类型，但「哪些文件算有效」
 * 必须只有一份判断，否则一处改了另一处不知道，界面上就会出现「正文换了字体、标题没换」。
 *
 * <p>路径来自设置里的相对路径，经 [resolveFilesDirFile] 落到 filesDir 之下
 * （带越界与软链检查），并过滤掉已经不存在的文件。
 */
fun DisplaySetting.resolveCustomFontFiles(context: Context): List<File> {
    val paths = if (chatCustomFontPaths.isNotEmpty()) {
        chatCustomFontPaths
    } else {
        listOf(chatCustomFontPath).filter { it.isNotBlank() }
    }
    return paths.mapNotNull { resolveFilesDirFile(context, it)?.takeIf(File::isFile) }
}

private fun resolveFilesDirFile(context: Context, relativePath: String): File? {
    if (relativePath.isBlank()) return null
    return HostPaths.resolve(context.filesDir, relativePath)
}
