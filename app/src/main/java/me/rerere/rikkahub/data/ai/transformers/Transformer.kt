package me.rerere.rikkahub.data.ai.transformers

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.ContextInjection
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.TodoItem

class TransformerContext(
    val context: Context,
    val model: Model,
    val assistant: Assistant,
    val settings: Settings,
    val processingStatus: MutableStateFlow<String?> = MutableStateFlow(null),
    val workspaceCwds: Map<String, String> = emptyMap(),
    val workspaceFolderBindings: Map<String, Set<String>> = emptyMap(),
    val todos: List<TodoItem> = emptyList(),
    /** 新识别（含缓存命中）的图片文字；由调用方固化回会话，默认不落库（压缩、预览这类只读请求） */
    val onOcrResults: suspend (List<OcrResult>) -> Unit = {},
    /** 输入阶段的硬错误（比如视频识别失败）：直接弹给用户，不能只在请求里塞一段文字 */
    val onInputError: (Throwable, String?) -> Unit = { _, _ -> },
    val workspaceToolNames: Map<String, Set<String>> = emptyMap(),
    val syncAgentMdGitIgnore: Boolean = false,
    /** 只由真实对话的单次请求提供，预览、压缩和输出转换不记录。 */
    val onInjection: ((ContextInjection) -> Unit)? = null,
    /** 这次请求带了读取附件的工具，长附件可以只附开头一段 */
    val canReadDocuments: Boolean = false,
)

interface MessageTransformer {
    /**
     * 消息转换器，用于对消息进行转换
     *
     * 对于输入消息，消息会转换被提供给API模块
     *
     * 对于输出消息，会对消息输出chunk进行转换
     */
    suspend fun transform(
        ctx: TransformerContext,
        messages: List<UIMessage>,
    ): List<UIMessage> {
        return messages
    }
}

interface InputMessageTransformer : MessageTransformer

interface OutputMessageTransformer : MessageTransformer {
    /**
     * 一个视觉的转换，例如转换think tag为reasoning parts
     * 但是不实际转换消息，因为流式输出需要处理消息delta chunk
     * 不能还没结束生成就transform，因此提供一个visualTransform
     */
    suspend fun visualTransform(
        ctx: TransformerContext,
        messages: List<UIMessage>,
    ): List<UIMessage> {
        return messages
    }

    /**
     * 消息生成完成后调用
     */
    suspend fun onGenerationFinish(
        ctx: TransformerContext,
        messages: List<UIMessage>,
    ): List<UIMessage> {
        return messages
    }
}

suspend fun List<UIMessage>.transforms(
    transformers: List<MessageTransformer>,
    context: Context,
    model: Model,
    assistant: Assistant,
    settings: Settings,
    processingStatus: MutableStateFlow<String?> = MutableStateFlow(null),
    workspaceCwds: Map<String, String> = emptyMap(),
    workspaceFolderBindings: Map<String, Set<String>> = emptyMap(),
    todos: List<TodoItem> = emptyList(),
    onOcrResults: suspend (List<OcrResult>) -> Unit = {},
    onInputError: (Throwable, String?) -> Unit = { _, _ -> },
    workspaceToolNames: Map<String, Set<String>> = emptyMap(),
    syncAgentMdGitIgnore: Boolean = false,
    onInjection: ((ContextInjection) -> Unit)? = null,
    canReadDocuments: Boolean = false,
): List<UIMessage> {
    val ctx = TransformerContext(
        context = context,
        model = model,
        assistant = assistant,
        settings = settings,
        processingStatus = processingStatus,
        workspaceCwds = workspaceCwds,
        workspaceFolderBindings = workspaceFolderBindings,
        todos = todos,
        onOcrResults = onOcrResults,
        onInputError = onInputError,
        workspaceToolNames = workspaceToolNames,
        syncAgentMdGitIgnore = syncAgentMdGitIgnore,
        onInjection = onInjection,
        canReadDocuments = canReadDocuments,
    )
    return transformers.fold(this) { acc, transformer ->
        transformer.transform(ctx, acc)
    }
}

suspend fun List<UIMessage>.visualTransforms(
    transformers: List<MessageTransformer>,
    context: Context,
    model: Model,
    assistant: Assistant,
    settings: Settings,
): List<UIMessage> {
    val ctx = TransformerContext(context, model, assistant, settings)
    return transformers.fold(this) { acc, transformer ->
        if (transformer is OutputMessageTransformer) {
            transformer.visualTransform(ctx, acc)
        } else {
            acc
        }
    }
}

suspend fun List<UIMessage>.onGenerationFinish(
    transformers: List<MessageTransformer>,
    context: Context,
    model: Model,
    assistant: Assistant,
    settings: Settings,
): List<UIMessage> {
    val ctx = TransformerContext(context, model, assistant, settings)
    return transformers.fold(this) { acc, transformer ->
        if (transformer is OutputMessageTransformer) {
            transformer.onGenerationFinish(ctx, acc)
        } else {
            acc
        }
    }
}
