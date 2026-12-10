package me.rerere.rikkahub.data.ai.tools

import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.hasToolError
import me.rerere.ai.ui.toolFailureSummary
import me.rerere.ai.ui.withToolErrorMarker

/** 只替换正文：每个文本块的 metadata、非文本结果及其相对位置都保留。 */
internal fun withTruncatedToolText(output: List<UIMessagePart>, preview: String): List<UIMessagePart> {
    val failed = hasToolError(output)
    val text = if (failed) {
        val summary = toolFailureSummary(output).filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
        "$summary\n\n$preview"
    } else {
        preview
    }
    var previewWritten = false
    return output.mapNotNull { part ->
        if (part !is UIMessagePart.Text) return@mapNotNull part
        if (!previewWritten) {
            previewWritten = true
            val replacement = part.copy(text = text)
            if (failed) replacement.withToolErrorMarker() else replacement
        } else {
            // 不把多份 metadata 折成一份：同名键也不能覆盖掉另一块的失败状态或句柄。
            // 保留短回执，不能给要求非空 text block 的 provider 发送空字符串。
            part.takeIf { !it.metadata.isNullOrEmpty() }?.copy(text = "(additional tool output omitted)")
        }
    }
}
