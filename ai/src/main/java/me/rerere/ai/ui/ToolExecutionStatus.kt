package me.rerere.ai.ui

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/** 由执行层写入，不从 stdout 或外部 JSON 的同名字段推断。 */
const val TOOL_EXECUTION_STATUS_METADATA = "tool_execution_status"

private const val STATUS_DETAIL_LIMIT = 500

data class ToolExecutionStatus(
    val failed: Boolean = false,
    val exitCode: Int? = null,
    val timedOut: Boolean = false,
    val message: String? = null,
    val stderr: String? = null,
) {
    val isFailure: Boolean get() = failed || timedOut || (exitCode != null && exitCode != 0)

    internal fun toJson(): JsonObject = buildJsonObject {
        put("ok", !isFailure)
        exitCode?.let { put("exitCode", it) }
        put("timedOut", timedOut)
        message?.take(STATUS_DETAIL_LIMIT)?.let { put("message", it) }
        stderr?.lineSequence()?.map(String::trim)?.firstOrNull { it.isNotEmpty() }
            ?.take(STATUS_DETAIL_LIMIT)?.let { put("stderr", it) }
    }
}

/** 安全读取：历史或第三方 metadata 的字段类型不正确时也不能中断整轮。 */
fun UIMessagePart.toolExecutionStatusOrNull(): ToolExecutionStatus? {
    val status = metadata?.get(TOOL_EXECUTION_STATUS_METADATA) as? JsonObject ?: return null
    val ok = (status["ok"] as? JsonPrimitive)?.booleanOrNull ?: return null
    return ToolExecutionStatus(
        failed = !ok,
        exitCode = (status["exitCode"] as? JsonPrimitive)?.intOrNull,
        timedOut = (status["timedOut"] as? JsonPrimitive)?.booleanOrNull == true,
        message = (status["message"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?.take(STATUS_DETAIL_LIMIT),
        stderr = (status["stderr"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?.take(STATUS_DETAIL_LIMIT),
    )
}

/** 正文截断前就固化状态；复制 metadata 时同时保留已有错误标记和托管任务句柄。 */
fun UIMessagePart.Text.withToolExecutionStatus(status: ToolExecutionStatus): UIMessagePart.Text = copy(
    metadata = buildJsonObject {
        metadata?.forEach { (key, value) -> put(key, value) }
        put(TOOL_EXECUTION_STATUS_METADATA, status.toJson())
    },
)
