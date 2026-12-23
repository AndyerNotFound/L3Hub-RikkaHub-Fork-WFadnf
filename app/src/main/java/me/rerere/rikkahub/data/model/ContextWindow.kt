package me.rerere.rikkahub.data.model

import me.rerere.ai.provider.Model

/** 看板的分母只认正数 Input MAX，不能拿模型的物理窗口代替。 */
val Model.inputTokenLimit: Int?
    get() = maxContextTokens?.takeIf { it > 0 }

/** 与 FAB 一致，向下取整、满格封顶；避免浮点误差让未达门限的输入显示 100%。 */
fun contextUsagePercent(used: Int, limit: Int): Int {
    if (limit <= 0) return 0
    return (used.coerceIn(0, limit) * 100L / limit).toInt()
}

/**
 * 上下文占用相对 MAX 门限的比例, 裁剪到 0~1。
 * 门限未设置或非法时返回 0。
 */
fun contextUsageFraction(used: Int, limit: Int?): Float {
    if (limit == null || limit <= 0) return 0f
    return (used.toFloat() / limit).coerceIn(0f, 1f)
}

/**
 * Input token 数 [tokens] 到达 MAX 门限后不再允许发送消息，不计 Output。
 * 没有设置 MAX([maxTokens] 为 null)时永远不拦截。
 */
fun isContextLimitReached(tokens: Int?, maxTokens: Int?): Boolean {
    if (maxTokens == null || maxTokens <= 0) return false
    val used = tokens ?: return false
    return used >= maxTokens
}

/** 压缩请求的预算可以回退到模型窗口；不要用这个兜底计算 Input 占比。 */
val Model.effectiveContextWindow: Int?
    get() = inputTokenLimit ?: contextLength.takeIf { it > 0 }
