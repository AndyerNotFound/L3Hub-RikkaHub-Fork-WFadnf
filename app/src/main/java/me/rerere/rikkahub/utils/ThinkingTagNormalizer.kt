package me.rerere.rikkahub.utils

import me.rerere.ai.ui.UIMessagePart
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

/**
 * 模型把思考写在正文里的 `<thinking>` / `<thought>` 标记。
 *
 * 有些供应商既不给 reasoning part，也不走 `<think>` 那一套（[me.rerere.rikkahub.data.ai.transformers.ThinkTagTransformer]），
 * 而是把 `thinking` 整段塞进正文：标记有时带反斜杠或空格，有时只写了开头没写结尾。
 */
private val INLINE_THINKING_OPEN = Regex("""<\s*(thinking|thought)\s*>""", RegexOption.IGNORE_CASE)

/** 收尾标记，`</thinking>` / `</thought>`，允许 `</ thinking >` 这种写法 */
private val INLINE_THINKING_CLOSE = Regex("""<\s*/\s*(thinking|thought)\s*>""", RegexOption.IGNORE_CASE)

/** 正文开头孤零零的一条收尾标记：开头那半截被上游吃掉了，这里只把它剥掉 */
private val LEADING_THINKING_CLOSE = Regex("""^\s*<\s*/\s*(thinking|thought)\s*>\s*""", RegexOption.IGNORE_CASE)

/**
 * 便宜的预筛：整条消息里没有能认出来的标记时不做任何解析。
 *
 * 必须用正则判，不能只查「think」这几个字母：正文里正常出现的英文单词也会命中，
 * 那样整条消息会被当成带标记处理一遍，正文首尾的空白就被 trim 掉了。
 */
private fun String.hasInlineThinkingTag(): Boolean =
    INLINE_THINKING_OPEN.containsMatchIn(this) || LEADING_THINKING_CLOSE.containsMatchIn(this)

/**
 * 把漏进正文的 `<thinking>` 内容收回思维链，只在显示层做。
 *
 * 规则：
 * - 标记之前的正文照旧留在正文里；
 * - 标记之后到 `</thinking>` 之间（含标记写坏、只有开头没有结尾的情况）整段当成思考；
 * - 没写收尾标记时，这段思考一直延续到正文结束或这条消息里下一个非文本块为止；
 * - 只写了 `</thinking>` 而开头标记丢了，只剥掉那条收尾标记。
 *
 * 标记本身写坏的情况按「全部当成 `<thinking>` 之后的内容」处理：`< thinking >`、
 * `<thought>`、大小写混写都能认，认不出来的部分宁可留在正文里，也不猜。
 *
 * [startedAt] 必须是这条消息自己的、不会随流式增长而变的时间：界面按 createdAt 给思考步骤做 key，
 * 每次重组都换一个时间戳会把窗口和滚动状态全重置。[finishedAt] 传 null 表示这条消息还在生成，
 * 抽出来的这段思考跟着一起显示「正在写」。
 *
 * 返回的列表可能变长（一段正文被拆成「正文 + 思考 + 正文」），调用方要按返回值取下标。
 * 不改原始数据：写回会话数据是另一件事。
 */
fun List<UIMessagePart>.restoreInlineThinkingTags(
    startedAt: Instant = Clock.System.now(),
    finishedAt: Instant? = startedAt,
): List<UIMessagePart> {
    if (none { it is UIMessagePart.Text && it.text.hasInlineThinkingTag() }) return this

    val result = ArrayList<UIMessagePart>(size + 4)
    // 已经进入思考、还没收到收尾标记的内容；跨文本块延续，遇到非文本块时落定
    val pending = StringBuilder()
    var pendingOpen = false
    // 同一段正文里可能拆出好几块思考，界面按 createdAt 给它们做 key，
    // 时间戳一样会撞 key（也会和原本就在的思考撞），这里逐块错开 1ms
    var emitted = 1

    fun emitReasoning(text: String) {
        val body = text.trim()
        if (body.isEmpty()) return
        result.add(
            UIMessagePart.Reasoning(
                reasoning = body,
                createdAt = startedAt + emitted.milliseconds,
                finishedAt = finishedAt?.plus(emitted.milliseconds),
            )
        )
        emitted++
    }

    fun emitText(text: String) {
        val body = text.trim()
        if (body.isEmpty()) return
        result.add(UIMessagePart.Text(body))
    }

    fun flushPending() {
        if (!pendingOpen) return
        emitReasoning(pending.toString())
        pending.setLength(0)
        pendingOpen = false
    }

    for (part in this) {
        if (part !is UIMessagePart.Text) {
            // 思考被工具调用、图片这类块打断：先把已经写下的思考落成一段
            flushPending()
            result.add(part)
            continue
        }

        // 这段文本里没有标记、也没有延续中的思考：原样放回去，连空白都不动
        if (!pendingOpen && !part.text.hasInlineThinkingTag()) {
            result.add(part)
            continue
        }

        var rest = part.text
        if (pendingOpen) {
            val close = INLINE_THINKING_CLOSE.find(rest)
            if (close == null) {
                pending.append(rest)
                continue
            }
            pending.append(rest, 0, close.range.first)
            flushPending()
            rest = rest.substring(close.range.last + 1)
        } else {
            rest = rest.replace(LEADING_THINKING_CLOSE, "")
        }

        while (true) {
            val open = INLINE_THINKING_OPEN.find(rest) ?: break
            emitText(rest.substring(0, open.range.first))
            val afterOpen = rest.substring(open.range.last + 1)
            val close = INLINE_THINKING_CLOSE.find(afterOpen)
            if (close == null) {
                // 只写了开头：剩下的全是思考，且可能延续到后面的文本块
                pending.setLength(0)
                pending.append(afterOpen)
                pendingOpen = true
                rest = ""
                break
            }
            emitReasoning(afterOpen.substring(0, close.range.first))
            rest = afterOpen.substring(close.range.last + 1)
        }
        emitText(rest)
    }
    flushPending()
    return result
}
