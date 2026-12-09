package me.rerere.rikkahub.data.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import me.rerere.ai.core.ResultQueryMode
import me.rerere.rikkahub.utils.JsonInstant

/**
 * 单个工具的运行期设置：回传、调用频率、结果查询方式。
 *
 * 三个字段各自独立，缺省值就是「什么都不改」：
 * - [returnDetails] 为 null 时跟随提供商的「回传工具调用详情」；false 时只回传失败信息与调用参数；
 * - [minRounds] 为 1 时不限流，N 表示同一个工具每 N 轮才允许调一次；
 * - [resultModes] 为 null 表示没碰过、工具定义保持完整；空集合表示「全不选」，不注入结果选择器；
 *   非空时收窄工具定义里的 `mode` 枚举。
 *
 * 工作区工具按「工具 × 工作区」各存一份，其余工具（本地、MCP、子代理）按工具名存一份。
 */
@Serializable
data class ToolRuntimeSetting(
    val returnDetails: Boolean? = null,
    val minRounds: Int = MIN_ROUNDS,
    val resultModes: Set<ResultQueryMode>? = null,
) {
    /** 什么都没设：序列化时可以整条丢掉，读回来也不会改变行为。 */
    val isDefault: Boolean
        get() = returnDetails == null && minRounds == MIN_ROUNDS && resultModes == null

    /** 写库前收回合法范围，滑杆以外的地方改到也不会留下越界值。 */
    fun normalized(): ToolRuntimeSetting = copy(minRounds = minRounds.coerceIn(MIN_ROUNDS, MAX_ROUNDS))

    companion object {
        /** 1 表示不限流：每次调用都放行。 */
        const val MIN_ROUNDS = 1
        const val MAX_ROUNDS = 12

        val DEFAULT = ToolRuntimeSetting()

        /** 滑杆与提示文案共用这一份区间，界面和校验不会各写一套。 */
        val ROUND_RANGE = MIN_ROUNDS..MAX_ROUNDS
    }
}

/**
 * 把工作区里存的 JSON 读成设置表。
 *
 * 单条读不出来只丢那一条：工作区列表和工具注册都不该被一段坏 JSON 拖垮。
 * 旧数据里没有这一列（或者写着 `{}`）时返回空表，所有工具都按默认行为走。
 */
internal fun decodeToolRuntimeSettings(raw: String): Map<String, ToolRuntimeSetting> {
    val fields = runCatching { JsonInstant.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        ?: return emptyMap()
    return fields.mapNotNull { (name, value) ->
        val element = value as? JsonObject ?: return@mapNotNull null
        runCatching { decodeToolRuntimeSetting(element) }.getOrNull()
            ?.takeUnless { it.isDefault }
            ?.let { name to it }
    }.toMap()
}

/** 逐字段宽松读取：认不出的查询方式直接忽略，其余字段照常生效。 */
internal fun decodeToolRuntimeSetting(element: JsonObject): ToolRuntimeSetting {
    val returnDetails = (element["returnDetails"] as? JsonPrimitive)
        ?.takeIf { !it.isString }
        ?.booleanOrNull
    val minRounds = (element["minRounds"] as? JsonPrimitive)
        ?.takeIf { !it.isString }
        ?.intOrNull
        ?: ToolRuntimeSetting.MIN_ROUNDS
    val modes = (element["resultModes"] as? JsonArray)
        ?.mapNotNull { value -> ResultQueryMode.fromName((value as? JsonPrimitive)?.content) }
        ?.toSet()
    return ToolRuntimeSetting(
        returnDetails = returnDetails,
        minRounds = minRounds,
        resultModes = modes,
    ).normalized()
}

/** 写库：默认值不落盘，表里只留真正改过的工具。 */
internal fun encodeToolRuntimeSettings(settings: Map<String, ToolRuntimeSetting>): String {
    val trimmed = settings.filterValues { !it.isDefault }.mapValues { (_, value) -> value.normalized() }
    return JsonInstant.encodeToString(trimmed)
}

/**
 * 多个工作区共用一个工具定义时合并各自的设置。
 *
 * 回传只要有一个工作区要求关掉就关掉——它是「别把正文塞进上下文」的保守开关；
 * 查询方式取并集（没碰过的那些工作区不参与），全都取并集后仍是空表示明确全不选；
 * 限流取最严格的那一档。
 */
internal fun Iterable<ToolRuntimeSetting>.mergedForSharedTool(): ToolRuntimeSetting {
    val all = toList()
    if (all.isEmpty()) return ToolRuntimeSetting.DEFAULT
    val modes = all.mapNotNull { it.resultModes }
    return ToolRuntimeSetting(
        returnDetails = when {
            all.any { it.returnDetails == false } -> false
            all.all { it.returnDetails == true } -> true
            else -> null
        },
        minRounds = all.maxOf { it.minRounds },
        resultModes = if (modes.isEmpty()) null else modes.flatten().toSet(),
    ).normalized()
}

/** 读取单个工具设置时的便捷入口，没配过就是默认值。 */
internal fun Map<String, ToolRuntimeSetting>.runtimeSetting(name: String): ToolRuntimeSetting =
    this[name] ?: ToolRuntimeSetting.DEFAULT
