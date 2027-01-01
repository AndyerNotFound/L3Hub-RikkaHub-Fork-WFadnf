package me.rerere.rikkahub.data.ai.transformers

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.ContextInjection
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.InjectionPosition
import me.rerere.rikkahub.data.model.PromptInjection
import me.rerere.rikkahub.data.model.Lorebook
import me.rerere.rikkahub.data.model.extractContextForMatching
import me.rerere.rikkahub.data.model.isTriggered
import kotlin.uuid.Uuid

/**
 * 提示词注入转换器
 *
 * 根据 Assistant 关联的 ModeInjection 和 Lorebook 进行提示词注入
 */
object PromptInjectionTransformer : InputMessageTransformer {
    override suspend fun transform(
        ctx: TransformerContext,
        messages: List<UIMessage>,
    ): List<UIMessage> {
        return transformMessages(
            messages = messages,
            assistant = ctx.assistant,
            modeInjections = ctx.settings.modeInjections,
            lorebooks = ctx.settings.lorebooks,
            onInjection = ctx.onInjection,
        )
    }
}

/**
 * 核心注入逻辑（可测试的纯函数）
 */
internal fun transformMessages(
    messages: List<UIMessage>,
    assistant: Assistant,
    modeInjections: List<PromptInjection.ModeInjection>,
    lorebooks: List<Lorebook>,
    onInjection: ((ContextInjection) -> Unit)? = null,
): List<UIMessage> {
    // 只匹配一次：注入、位置判定和回执共享同一批实际命中的条目。
    val injections = collectInjections(
        messages = messages,
        assistant = assistant,
        modeInjections = modeInjections,
        lorebooks = lorebooks,
    )

    if (injections.isEmpty()) {
        return messages
    }

    // 世界书是动态触发的：放在系统提示词里的保持原位，其余统一放到最后一条消息之前。
    // 这样上面的系统提示词和历史消息保持稳定，能尽可能命中提示词缓存。
    val lorebookIds = injections.filterIsInstance<PromptInjection.RegexInjection>()
        .mapTo(mutableSetOf()) { it.id }
    if (onInjection != null) {
        injections.forEach { injection ->
            if (injection.content.isNotBlank()) {
                val kind = when (injection) {
                    is PromptInjection.ModeInjection -> ContextInjection.Kind.MODE
                    is PromptInjection.RegexInjection -> ContextInjection.Kind.LOREBOOK
                }
                onInjection(ContextInjection(kind, injection.name))
            }
        }
    }
    val stablePositions = setOf(
        InjectionPosition.BEFORE_SYSTEM_PROMPT,
        InjectionPosition.AFTER_SYSTEM_PROMPT,
    )
    val tailInjections = injections.filter {
        it.id in lorebookIds && it.position !in stablePositions
    }
    val tailIds = tailInjections.mapTo(mutableSetOf()) { it.id }
    val positioned = injections.filterNot { it.id in tailIds }

    // 按位置和优先级分组。排序必须稳定，保证同样的触发结果生成同样的前缀，方便命中缓存
    val byPosition = positioned
        .sortedWith(
            compareByDescending<PromptInjection> { it.priority }
                .thenBy { it.name }
                .thenBy { it.id.toString() }
        )
        .groupBy { it.position }

    // 应用注入
    val result = applyInjections(
        messages = messages,
        byPosition = byPosition,
        lorebookIds = lorebookIds,
    ).toMutableList()
    if (tailInjections.isEmpty()) return result

    val tailMessages = createMergedInjectionMessages(
        tailInjections.sortedWith(
            compareByDescending<PromptInjection> { it.priority }
                .thenBy { it.name }
                .thenBy { it.id.toString() }
        ),
        lorebookIds,
    )
    // 放在最后一条消息之前：上面的历史保持不动，最新一条用户消息仍然在最后
    var insertIndex = (result.size - 1).coerceAtLeast(0)
    insertIndex = findSafeInsertIndex(result, insertIndex)
    tailMessages.forEach { message ->
        result.add(insertIndex, message)
        insertIndex++
    }
    return result
}

/**
 * 收集需要注入的内容
 */
internal fun collectInjections(
    messages: List<UIMessage>,
    assistant: Assistant,
    modeInjections: List<PromptInjection.ModeInjection>,
    lorebooks: List<Lorebook>,
): List<PromptInjection> {
    val injections = mutableListOf<PromptInjection>()

    // 1. 获取关联的 ModeInjection
    modeInjections
        .filter { it.enabled && assistant.modeInjectionIds.contains(it.id) }
        .forEach { injections.add(it) }

    // 2. 获取关联的 Lorebook 中被触发的 RegexInjection
    injections.addAll(collectLorebookInjections(messages, assistant, lorebooks))

    return injections
}

/**
 * 当前上下文触发的世界书条目。单独抽出来是为了在提示里标出注入数量。
 */
internal fun collectLorebookInjections(
    messages: List<UIMessage>,
    assistant: Assistant,
    lorebooks: List<Lorebook>,
): List<PromptInjection.RegexInjection> {
    val enabledLorebooks = lorebooks.filter {
        it.enabled && assistant.lorebookIds.contains(it.id)
    }
    if (enabledLorebooks.isEmpty()) return emptyList()

    // 提取上下文用于匹配（只取非 SYSTEM 消息）
    val nonSystemMessages = messages.filter { it.role != MessageRole.SYSTEM }
    return enabledLorebooks.flatMap { lorebook ->
        lorebook.entries.filter { entry ->
            val context = extractContextForMatching(nonSystemMessages, entry.scanDepth)
            entry.isTriggered(context)
        }
    }
}

/**
 * 应用注入到消息列表
 */
internal fun applyInjections(
    messages: List<UIMessage>,
    byPosition: Map<InjectionPosition, List<PromptInjection>>,
    lorebookIds: Set<Uuid> = emptySet(),
): List<UIMessage> {
    val result = messages.toMutableList()

    // 找到系统消息的索引（通常是第一条）
    val systemIndex = result.indexOfFirst { it.role == MessageRole.SYSTEM }

    // 处理 BEFORE_SYSTEM_PROMPT 和 AFTER_SYSTEM_PROMPT
    if (systemIndex >= 0) {
        val beforeContent = byPosition[InjectionPosition.BEFORE_SYSTEM_PROMPT]
            ?.let { injectionContent(it, lorebookIds) } ?: ""
        val afterContent = byPosition[InjectionPosition.AFTER_SYSTEM_PROMPT]
            ?.let { injectionContent(it, lorebookIds) } ?: ""

        if (beforeContent.isNotEmpty() || afterContent.isNotEmpty()) {
            val systemMessage = result[systemIndex]
            val originalText = systemMessage.parts
                .filterIsInstance<UIMessagePart.Text>()
                .joinToString("") { it.text }

            val newText = buildString {
                if (beforeContent.isNotEmpty()) {
                    append(beforeContent)
                    appendLine()
                }
                append(originalText)
                if (afterContent.isNotEmpty()) {
                    appendLine()
                    append(afterContent)
                }
            }

            result[systemIndex] = systemMessage.copy(
                parts = listOf(UIMessagePart.Text(newText)),
                isSynthetic = true,
            )
        }
    } else {
        // 没有系统消息时，创建一个新的系统消息
        val beforeContent = byPosition[InjectionPosition.BEFORE_SYSTEM_PROMPT]
            ?.let { injectionContent(it, lorebookIds) } ?: ""
        val afterContent = byPosition[InjectionPosition.AFTER_SYSTEM_PROMPT]
            ?.let { injectionContent(it, lorebookIds) } ?: ""

        val combinedContent = buildString {
            if (beforeContent.isNotEmpty()) {
                append(beforeContent)
            }
            if (afterContent.isNotEmpty()) {
                if (isNotEmpty()) appendLine()
                append(afterContent)
            }
        }

        if (combinedContent.isNotEmpty()) {
            result.add(0, UIMessage.system(combinedContent).copy(isSynthetic = true))
        }
    }

    // 处理 TOP_OF_CHAT：在第一条用户消息之前插入
    val topInjections = byPosition[InjectionPosition.TOP_OF_CHAT]
    if (!topInjections.isNullOrEmpty()) {
        // 重新计算索引（因为可能插入了系统消息）
        var insertIndex = result.indexOfFirst { it.role == MessageRole.USER }
            .takeIf { it >= 0 } ?: result.size
        insertIndex = findSafeInsertIndex(result, insertIndex)
        createMergedInjectionMessages(topInjections, lorebookIds).forEach { message ->
            result.add(insertIndex, message)
            insertIndex++
        }
    }

    // 处理 BOTTOM_OF_CHAT：在最后一条消息之前插入
    val bottomInjections = byPosition[InjectionPosition.BOTTOM_OF_CHAT]
    if (!bottomInjections.isNullOrEmpty()) {
        var insertIndex = (result.size - 1).coerceAtLeast(0)
        insertIndex = findSafeInsertIndex(result, insertIndex)
        createMergedInjectionMessages(bottomInjections, lorebookIds).forEach { message ->
            result.add(insertIndex, message)
            insertIndex++
        }
    }

    // 处理 AT_DEPTH：在指定深度位置插入（从最新消息往前数）
    // 按 injectDepth 分组，相同深度的合并，按深度从大到小处理（避免索引变化问题）
    val atDepthInjections = byPosition[InjectionPosition.AT_DEPTH]
    if (!atDepthInjections.isNullOrEmpty()) {
        val byDepth = atDepthInjections.groupBy { it.injectDepth }
        byDepth.keys.sortedDescending().forEach { depth ->
            val injections = byDepth[depth] ?: return@forEach
            // 计算插入位置：result.size - depth，但要确保在有效范围内
            // depth=1 表示在最后一条消息之前，depth=2 表示在倒数第二条之前...
            var insertIndex = (result.size - depth.coerceAtLeast(1)).coerceIn(0, result.size)
            insertIndex = findSafeInsertIndex(result, insertIndex)
            createMergedInjectionMessages(injections, lorebookIds).forEach { message ->
                result.add(insertIndex, message)
                insertIndex++
            }
        }
    }

    return result
}

/**
 * 将同一 role 的注入合并成消息列表
 * 按 role 分组后合并内容，返回合并后的消息列表
 */
private fun injectionContent(
    injections: List<PromptInjection>,
    lorebookIds: Set<Uuid>,
): String {
    val lorebookCount = injections.count { it.id in lorebookIds }
    val body = injections.joinToString("\n") { it.content }
    return if (lorebookCount > 0) {
        "【已注入世界书 $lorebookCount 条】\n$body"
    } else {
        body
    }
}

private fun createMergedInjectionMessages(
    injections: List<PromptInjection>,
    lorebookIds: Set<Uuid> = emptySet(),
): List<UIMessage> {
    return injections
        .groupBy { it.role }
        .map { (role, grouped) ->
            val mergedContent = injectionContent(grouped, lorebookIds)
            when (role) {
                MessageRole.ASSISTANT -> UIMessage.assistant(mergedContent)
                else -> UIMessage.user(mergedContent)
            }.copy(
                isSynthetic = true,
            )
        }
}

/**
 * 查找安全的插入位置，避免注入到 USER → ASSISTANT(含Tool) 之间
 *
 * 某些提供商（如 deepseek）要求 USER 之后紧跟带工具的 ASSISTANT，
 * 在两者之间插入消息会导致报错或破坏推理连续性。
 */
internal fun findSafeInsertIndex(messages: List<UIMessage>, targetIndex: Int): Int {
    var index = targetIndex.coerceIn(0, messages.size)

    // 向前查找，直到找到一个安全的位置
    while (index > 0) {
        val prevMessage = messages.getOrNull(index - 1)
        val currentMessage = messages.getOrNull(index)

        // 不能插入到 USER → ASSISTANT(含Tool) 之间
        val isPrevUser = prevMessage?.role == MessageRole.USER
        val isCurrentAssistantWithTools = currentMessage?.role == MessageRole.ASSISTANT
            && currentMessage.getTools().isNotEmpty()

        if (isPrevUser && isCurrentAssistantWithTools) {
            index--
        } else {
            break
        }
    }

    return index
}
