package me.rerere.rikkahub.ui.theme

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import me.rerere.rikkahub.data.datastore.ChatFontFamily
import me.rerere.rikkahub.data.datastore.DisplaySetting
import me.rerere.rikkahub.data.files.FileFolders
import me.rerere.rikkahub.data.files.FileUtils
import java.io.File
import java.util.UUID

/**
 * 让用户挑自定义字体文件时用的 MIME 白名单。
 *
 * 交给 `ActivityResultContracts.OpenDocument()`，所以列得宽一点：有些文件管理器
 * 给 ttf / otf 报的是 `application/octet-stream` 甚至通配的任意类型。真正的校验在
 * [importCustomChatFont] 里 —— `Typeface.createFromFile` 读不出来的直接拒。
 */
internal val CustomFontMimeTypes = arrayOf(
    "font/*",
    "application/x-font-ttf",
    "application/x-font-otf",
    "application/vnd.ms-opentype",
    "application/octet-stream",
    "*/*",
)

private val CustomFontExtensions = setOf("ttf", "otf", "ttc")

/** 导入结果：落到 filesDir 之下的相对路径，以及给人看的文件名。 */
internal data class ImportedChatFont(
    val relativePath: String,
    val displayName: String,
)

/**
 * 把选中的字体文件复制进 `filesDir/fonts`，校验能加载后返回相对路径。
 *
 * 设置页的「聊天字体」与侧边栏标题弹层用的是同一份：同一件事有两份实现，
 * 迟早分叉成「一边能导入、另一边只弹一句提示」。
 *
 * 落盘先写临时文件再改名，中途失败不会留下半款字体；校验用的是
 * [Typeface.createFromFile]，与后面真正加载时同一条路径。
 */
internal fun importCustomChatFont(context: Context, uri: Uri): ImportedChatFont {
    val displayName = FileUtils.getFileNameFromUri(context, uri)
        ?.takeIf { it.isNotBlank() }
        ?: "custom_font"
    val extension = displayName.substringAfterLast('.', "")
        .lowercase()
        .takeIf { it in CustomFontExtensions }
        ?: "ttf"
    val fontDir = File(context.filesDir, FileFolders.FONTS).apply { mkdirs() }
    val targetFile = File(fontDir, "chat_font.${UUID.randomUUID()}.$extension")
    val tempFile = File(fontDir, "chat_font_import.tmp")

    try {
        tempFile.delete()
        context.contentResolver.openInputStream(uri)?.use { input ->
            tempFile.outputStream().use { output ->
                input.copyTo(output)
            }
        } ?: error("Unable to open selected font")

        runCatching {
            Typeface.createFromFile(tempFile)
        }.onFailure { error ->
            throw IllegalArgumentException(error.message ?: "Invalid font file", error)
        }

        // 多字体回退链：文件名带 UUID 天然唯一，直接落盘，不清理已有字体
        check(tempFile.renameTo(targetFile)) { "Unable to save selected font" }
    } catch (error: Throwable) {
        tempFile.delete()
        throw error
    }

    val relativePath = FileUtils.getRelativePathInFilesDir(context.filesDir, targetFile)
        ?: "${FileFolders.FONTS}/${targetFile.name}"
    return ImportedChatFont(relativePath = relativePath, displayName = displayName)
}

/**
 * 把刚导入的字体追加到回退链尾部，并把聊天字体切到「自定义」。
 *
 * 旧配置只有单字体（`chatCustomFontPaths` 为空）时，先把它迁移成列表首位；
 * `names` 与 `paths` 按索引对齐，缺失的补空串（界面那边有兜底显示）。
 * 单字段同步成新首位，避免导入后留下悬挂引用。
 */
internal fun DisplaySetting.withImportedChatFont(font: ImportedChatFont): DisplaySetting {
    val basePaths = if (chatCustomFontPaths.isNotEmpty()) {
        chatCustomFontPaths
    } else {
        listOf(chatCustomFontPath).filter { it.isNotBlank() }
    }
    val baseNames = basePaths.mapIndexed { index, _ ->
        chatCustomFontNames.getOrNull(index) ?: ""
    }
    val newPaths = basePaths + font.relativePath
    val newNames = baseNames + font.displayName
    return copy(
        chatFontFamily = ChatFontFamily.CUSTOM,
        chatCustomFontPaths = newPaths,
        chatCustomFontNames = newNames,
        chatCustomFontPath = newPaths.first(),
        chatCustomFontName = newNames.first(),
    )
}
