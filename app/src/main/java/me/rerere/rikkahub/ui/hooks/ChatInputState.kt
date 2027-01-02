package me.rerere.rikkahub.ui.hooks

import android.net.Uri
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.ui.text.TextRange
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.ChatDraft
import kotlin.uuid.Uuid

class ChatInputState {
    val textContent = TextFieldState()
    internal var requestGuidanceFocus by mutableStateOf(false)
    // One UTF-16 unit per attachment so cursor movement, backspace and undo are atomic.
    // Keep deleted entries until the session ends: undo may restore their markers.
    internal var markers by mutableStateOf(emptyMap<Char, UIMessagePart>())
        private set
    val messageContent: List<UIMessagePart>
        get() {
            val lookup = markers
            return if (lookup.isEmpty()) emptyList() else textContent.text.mapNotNull { lookup[it] }
        }

    fun plainText(): String = toDraft().text

    var editingMessage by mutableStateOf<Uuid?>(null)

    /** 要引用回复的文字，显示在输入框上方；[getContents] 时作为 Markdown 引用块拼在正文前面 */
    var quote by mutableStateOf<String?>(null)
        private set

    /** 编辑中的消息允许改思考内容时不为 null，见 [setContents] */
    var editingReasoning by mutableStateOf<TextFieldState?>(null)
        private set
    private var editingParts by mutableStateOf<List<UIMessagePart>?>(null)
    private var editingAttachmentUrls: Set<String> = emptySet()

    fun clearInput() {
        requestGuidanceFocus = false
        textContent.setTextAndPlaceCursorAtEnd("")
        markers = emptyMap()
        quote = null
        editingMessage = null
        editingReasoning = null
        editingParts = null
        editingAttachmentUrls = emptySet()
    }

    /** 只清文字，附件留在输入框里：引导只取文字，连着把图一块清掉等于悄悄丢了附件 */
    fun clearText() {
        textContent.setTextAndPlaceCursorAtEnd(textContent.text.toString().filter { it in markers })
    }

    fun isEditing() = editingMessage != null

    fun quoteText(text: String) {
        quote = text.trim().ifEmpty { null }
    }

    fun clearQuote() {
        quote = null
    }

    /** 退出编辑，保留输入的文字和新加的附件；原消息的附件仍归原消息 */
    fun exitEditing() {
        val original = editingParts.orEmpty()
        textContent.setTextAndPlaceCursorAtEnd(textContent.text.toString().filterNot { markers[it] in original })
        markers = markers.filterValues { it !in original }
        editingMessage = null
        editingReasoning = null
        editingParts = null
        editingAttachmentUrls = emptySet()
    }

    fun toDraft(): ChatDraft {
        val parts = mutableListOf<UIMessagePart>()
        val offsets = mutableListOf<Int>()
        val lookup = markers
        val text = if (lookup.isEmpty()) textContent.text.toString() else buildString {
            for (ch in textContent.text) {
                val part = lookup[ch]
                if (part == null) append(ch) else {
                    offsets.add(length)
                    parts.add(part)
                }
            }
        }
        return ChatDraft(
            text = text,
            parts = parts,
            partOffsets = offsets,
            quote = quote,
            editingMessageId = editingMessage,
            editingParts = editingParts.takeIf { editingMessage != null },
            editingReasoning = editingReasoning?.text?.toString(),
        )
    }

    fun restoreDraft(draft: ChatDraft) {
        quote = draft.quote
        markers = emptyMap()
        // Legacy editing drafts also carried tool calls and signed reasoning in parts.
        val tokens = register(draft.parts.filter { it.attachmentUrlOrNull() != null }, draft.text)
        textContent.setTextAndPlaceCursorAtEnd(buildString {
            var last = 0
            tokens.forEachIndexed { index, token ->
                val offset = (draft.partOffsets.getOrNull(index) ?: draft.text.length).coerceIn(last, draft.text.length)
                append(draft.text, last, offset)
                append(token)
                last = offset
            }
            append(draft.text, last, draft.text.length)
        })
        editingMessage = draft.editingMessageId
        editingParts = draft.editingParts
        editingAttachmentUrls = draft.editingParts.orEmpty().mapNotNull { it.attachmentUrlOrNull() }.toSet()
        editingReasoning = draft.editingReasoning?.let { TextFieldState(it) }
    }

    fun setMessageText(text: String) {
        val attachments = textContent.text.toString().filter { it in markers }
        textContent.setTextAndPlaceCursorAtEnd(if (text.any { it in markers }) text else text + attachments)
    }

    // 追加到已有文本之后；已有内容且不以换行结尾时自动补一个换行
    fun appendText(content: String) {
        val current = textContent.text.toString()
        val text = when {
            current.isBlank() -> content
            current.endsWith('\n') -> current + content
            else -> current + "\n" + content
        }
        textContent.setTextAndPlaceCursorAtEnd(text)
    }

    fun setContents(contents: List<UIMessagePart>) {
        quote = null
        val reasoning = contents.editableReasoningOrNull()
        // Keep signed reasoning and tool calls outside the editable buffer.
        val complex = contents.any { it !is UIMessagePart.Text && it.attachmentUrlOrNull() == null }
        val editable = if (complex) {
            val lastText = contents.indexOfLast { it is UIMessagePart.Text }
            contents.filterIndexed { index, part -> index == lastText || part.attachmentUrlOrNull() != null }
        } else contents
        markers = emptyMap()
        val tokens = register(
            editable.filterNot { it is UIMessagePart.Text },
            editable.filterIsInstance<UIMessagePart.Text>().joinToString("") { it.text },
        )
        textContent.setTextAndPlaceCursorAtEnd(buildString {
            var index = 0
            editable.forEach {
                if (it is UIMessagePart.Text) append(it.text) else tokens.getOrNull(index++)?.let { token -> append(token) }
            }
        })
        editingReasoning = reasoning?.let { TextFieldState(it.reasoning) }
        editingParts = contents
        editingAttachmentUrls = contents.mapNotNull { it.attachmentUrlOrNull() }.toSet()
    }

    fun getContents(): List<UIMessagePart> {
        val draft = toDraft()
        val quoteBlock = quote?.takeUnless { isEmpty() }?.toMarkdownQuote()
        val parts = buildList<UIMessagePart> {
            var last = 0
            draft.parts.forEachIndexed { index, part ->
                val offset = draft.partOffsets[index]
                if (offset > last) add(UIMessagePart.Text(draft.text.substring(last, offset)))
                add(part)
                last = offset
            }
            val tail = draft.text.substring(last)
            if (tail.isNotEmpty() && (isNotEmpty() || tail.isNotBlank())) add(UIMessagePart.Text(tail))
            if (quoteBlock != null) {
                val first = firstOrNull()
                if (first is UIMessagePart.Text) {
                    this[0] = first.copy(text = "$quoteBlock\n\n${first.text}")
                } else {
                    add(0, UIMessagePart.Text(quoteBlock))
                }
            }
        }
        val original = editingParts ?: return parts
        if (original.all { it is UIMessagePart.Text || it.attachmentUrlOrNull() != null }) return parts
        val lastText = original.indexOfLast { it is UIMessagePart.Text }
        return buildList {
            if (lastText < 0) addAll(parts)
            original.forEachIndexed { index, part ->
                when {
                    index == lastText -> addAll(parts)
                    part.attachmentUrlOrNull() != null -> Unit
                    part is UIMessagePart.Reasoning && editingReasoning != null -> {
                        val thought = editingReasoning!!.text.toString()
                        if (thought.isNotBlank()) add(part.copy(reasoning = thought))
                    }
                    else -> add(part)
                }
            }
        }
    }

    fun isEmpty(): Boolean = textContent.text.isBlank()

    private fun register(parts: List<UIMessagePart>, text: CharSequence): String {
        if (parts.isEmpty()) return ""
        val used = text.filter { it in '\uE000'..'\uF8FF' }.toSet()
        val lookup = markers
        val free = ('\uE000'..'\uF8FF').asSequence().filterNot { it in lookup || it in used }.iterator()
        val additions = linkedMapOf<Char, UIMessagePart>()
        for (part in parts) {
            if (!free.hasNext()) break
            additions[free.next()] = part
        }
        markers = lookup + additions
        return additions.keys.joinToString("")
    }

    fun insertAttachments(parts: List<UIMessagePart>) {
        if (parts.isEmpty()) return
        val tokens = register(parts, textContent.text)
        if (tokens.isEmpty()) return
        textContent.edit {
            val start = selection.min
            replace(start, selection.max, tokens)
            selection = TextRange(start + tokens.length)
        }
    }

    fun removeAttachment(part: UIMessagePart) {
        textContent.setTextAndPlaceCursorAtEnd(textContent.text.toString().filterNot { markers[it] == part })
        markers = markers.filterValues { it != part }
    }

    fun replaceAttachment(old: UIMessagePart, new: UIMessagePart) {
        markers = markers.mapValues { if (it.value == old) new else it.value }
    }

    fun addImages(uris: List<Uri>) = insertAttachments(uris.map { UIMessagePart.Image(it.toString()) })
    fun addVideos(uris: List<Uri>) = insertAttachments(uris.map { UIMessagePart.Video(it.toString()) })
    fun addAudios(uris: List<Uri>) = insertAttachments(uris.map { UIMessagePart.Audio(it.toString()) })
    fun addFiles(uris: List<UIMessagePart.Document>) = insertAttachments(uris)

    /**
     * 仅删除当前输入组件临时新增的本地文件。
     * 编辑历史消息时，原有附件不在这里删除，由会话层统一做差异清理。
     */
    fun shouldDeleteFileOnRemove(part: UIMessagePart): Boolean {
        val url = part.attachmentUrlOrNull() ?: return false
        if (!url.startsWith("file:")) return false
        return !isEditing() || url !in editingAttachmentUrls
    }

    /**
     * 只有一段思考加正文的消息才允许改思考内容。
     * 带 metadata 的思考（Claude/Gemini 签名、OpenAI 加密内容等）回传时要和原文对得上，改了会失效或被拒，不允许编辑。
     */
    private fun List<UIMessagePart>.editableReasoningOrNull(): UIMessagePart.Reasoning? {
        if (!all { it is UIMessagePart.Text || it is UIMessagePart.Reasoning }) return null
        val reasoning = filterIsInstance<UIMessagePart.Reasoning>().singleOrNull() ?: return null
        return reasoning.takeIf { it.metadata.isNullOrEmpty() }
    }

    private fun String.toMarkdownQuote(): String =
        lines().joinToString("\n") { if (it.isBlank()) ">" else "> $it" }

    private fun UIMessagePart.attachmentUrlOrNull(): String? {
        return when (this) {
            is UIMessagePart.Image -> this.url
            is UIMessagePart.Video -> this.url
            is UIMessagePart.Audio -> this.url
            is UIMessagePart.Document -> this.url
            else -> null
        }
    }
}
