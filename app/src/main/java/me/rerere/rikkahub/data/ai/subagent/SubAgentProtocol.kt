package me.rerere.rikkahub.data.ai.subagent

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlin.uuid.Uuid

const val SEND_SUBAGENT_TOOL_NAME = "send_subagent"
const val STOP_SUBAGENT_TOOL_NAME = "stop_subagent"
const val PATCH_SUBAGENT_TOOL_NAME = "patch_subagent"
const val REVIEW_SUBAGENT_TOOL_NAME = "review_subagent"
const val RETURN_CONTENT_TOOL_NAME = "return_content"

/** 子代理本地工具开关挂载的全部工具名，按发送、停止、接着打、回读排列。 */
val SUB_AGENT_TOOL_NAMES: List<String> = listOf(
    SEND_SUBAGENT_TOOL_NAME,
    STOP_SUBAGENT_TOOL_NAME,
    PATCH_SUBAGENT_TOOL_NAME,
    REVIEW_SUBAGENT_TOOL_NAME,
)

/** 主会话深度为 0；子代理最深到深度 3（主(0) → 子(1) → 孙(2) → 曾孙(3)，曾孙不能再派）。 */
const val MAX_SUB_AGENT_DEPTH = 3

/** 同一个父会话名下同时处于运行/排队状态的直接子代理上限，防止一口气拉起过多并发。 */
const val MAX_ACTIVE_SUB_AGENTS_PER_PARENT = 4

const val DEFAULT_SUB_AGENT_TIMEOUT_SECONDS = 120L
const val MAX_SUB_AGENT_TIMEOUT_SECONDS = 600L

const val SUB_AGENT_STATE_RUNNING = "running"
const val SUB_AGENT_STATE_QUEUED = "queued"
const val SUB_AGENT_STATE_COMPLETED = "completed"
const val SUB_AGENT_STATE_STOPPED = "stopped"
const val SUB_AGENT_STATE_INTERRUPTED = "interrupted"
const val SUB_AGENT_STATE_FAILED = "failed"
const val SUB_AGENT_STATE_AWAITING_APPROVAL = "awaiting_approval"

/**
 * `send_subagent` 的三种投递方式：
 * - [INTERRUPT]：掐断当前这一轮生成，把新消息插到队首立刻开跑；
 * - [INTERJECT]：正在跑时以单轮引导在下一个工具间隙插进当前轮（不打断工具），空闲/卡审批时直接开新一轮；
 * - [QUEUE]：排进收件箱队尾，等当前轮跑完按序开新轮，绝不打断当前轮。
 */
enum class SubAgentDeliveryMode(val wire: String) {
    INTERRUPT("interrupt"),
    INTERJECT("interject"),
    QUEUE("queue"),
    ;

    companion object {
        fun parse(raw: String?): SubAgentDeliveryMode {
            val value = raw?.trim()?.lowercase().orEmpty()
            if (value.isEmpty()) return INTERJECT
            return when (value) {
                "interrupt", "abort", "cancel", "break" -> INTERRUPT
                "interject", "steer", "inject", "guide" -> INTERJECT
                "queue", "enqueue", "append", "queued" -> QUEUE
                else -> throw IllegalArgumentException(
                    "Invalid delivery type \"$raw\": expected interrupt, interject, or queue."
                )
            }
        }
    }
}

/** 不覆盖运行中的模型快照；同模型或不选模型的插话仍在下一次工具边界交付。 */
internal fun SubAgentDeliveryMode.forRunningModel(
    active: Boolean,
    running: Uuid?,
    requested: Uuid?,
): SubAgentDeliveryMode = if (this == SubAgentDeliveryMode.INTERJECT && active && requested != null && requested != running) {
    SubAgentDeliveryMode.QUEUE
} else this

data class SendSubAgentRequest(
    val conversationId: String? = null,
    val assistantId: String? = null,
    val modelId: String? = null,
    val title: String? = null,
    val message: String,
    val mode: SubAgentDeliveryMode,
    val wait: Boolean = false,
    val timeoutSeconds: Long = DEFAULT_SUB_AGENT_TIMEOUT_SECONDS,
)

data class StopSubAgentRequest(
    val conversationId: String,
    val killBackground: Boolean = true,
    val clearQueue: Boolean = true,
)

data class PatchSubAgentRequest(
    val conversationId: String,
    val instruction: String? = null,
    val retryLast: Boolean = false,
    val approvePending: Boolean = false,
    val clearQueue: Boolean = false,
    val wait: Boolean = false,
    val timeoutSeconds: Long = DEFAULT_SUB_AGENT_TIMEOUT_SECONDS,
)

data class ReviewSubAgentRequest(
    val conversationId: String? = null,
    val query: String? = null,
    val positions: List<Int> = emptyList(),
    val context: Int = 1,
    val limit: Int = 10,
    val role: String? = null,
)

/**
 * 子代理一次操作后对外报告的真实状态。
 *
 * 持久列里写着 running/queued 不代表现在真有协程在跑：进程被杀后列值会残留。
 * 这里把「运行时有没有 job」「有没有卡在审批」「队列是否暂停」合在一起算出真实状态。
 */
fun effectiveSubAgentStatus(
    storedState: String,
    hasActiveJob: Boolean,
    isAwaitingApproval: Boolean,
    hasQueuedMessages: Boolean,
    inboxPaused: Boolean,
    hasMessages: Boolean,
): String = when {
    hasActiveJob -> SUB_AGENT_STATE_RUNNING
    isAwaitingApproval -> SUB_AGENT_STATE_AWAITING_APPROVAL
    hasQueuedMessages && !inboxPaused -> SUB_AGENT_STATE_QUEUED
    storedState == SUB_AGENT_STATE_STOPPED || inboxPaused -> SUB_AGENT_STATE_STOPPED
    storedState in setOf(SUB_AGENT_STATE_RUNNING, SUB_AGENT_STATE_QUEUED) -> SUB_AGENT_STATE_INTERRUPTED
    storedState.isNotBlank() -> storedState
    hasMessages -> SUB_AGENT_STATE_COMPLETED
    else -> SUB_AGENT_STATE_INTERRUPTED
}

/**
 * 一轮生成刚结束时的新状态：不能拿本轮开跑前写下的 `running` 去推「中断」，
 * 必须按这一轮的结局（完成/异常/取消原因/审批/剩余队列）直接给出新状态。
 */
fun settledSubAgentStatusAfterTurn(
    cause: Throwable?,
    explicitlyStopped: Boolean,
    isAwaitingApproval: Boolean,
    hasQueuedMessages: Boolean,
    inboxPaused: Boolean,
): String = when {
    explicitlyStopped -> SUB_AGENT_STATE_STOPPED
    cause != null && cause !is kotlin.coroutines.cancellation.CancellationException -> SUB_AGENT_STATE_FAILED
    isAwaitingApproval -> SUB_AGENT_STATE_AWAITING_APPROVAL
    hasQueuedMessages && !inboxPaused -> SUB_AGENT_STATE_QUEUED
    cause is kotlin.coroutines.cancellation.CancellationException && inboxPaused -> SUB_AGENT_STATE_STOPPED
    cause is kotlin.coroutines.cancellation.CancellationException -> SUB_AGENT_STATE_INTERRUPTED
    else -> SUB_AGENT_STATE_COMPLETED
}

/** 调度器、工具结果分类和实际交接共用同一判断。新参数优先，旧 wait 只在未传 bypass 时读取。 */
internal fun JsonObject.waitsForSubAgentResult(): Boolean = when (this["bypass"]) {
    null, JsonNull -> boolOrDefault(false, "wait")
    else -> !boolOrDefault(true, "bypass")
}

private fun JsonObject.deliveryType(): SubAgentDeliveryMode {
    val type = this["type"]
    if (type == null || type is JsonNull) return SubAgentDeliveryMode.parse(stringOrNull("mode"))
    require(type is JsonPrimitive && type.isString) { "type must be interrupt, interject, or queue." }
    return SubAgentDeliveryMode.parse(type.content)
}

fun parseSendSubAgentRequest(args: JsonObject): SendSubAgentRequest {
    val message = args.firstString("message", "content", "task", "instruction")?.trim()
        ?: throw IllegalArgumentException("message is required and must not be blank")
    require(message.isNotBlank()) { "message is required and must not be blank" }
    // model_id 是旧工具定义的字段；新字段优先，不把格式错误的选模请求当成省略。
    val model = args["model"]?.takeUnless { it is JsonNull }?.let {
        require(it is JsonPrimitive && it.isString && it.content.isNotBlank()) {
            "model must be a non-empty string"
        }
        it.content.trim()
    } ?: args.firstString("model_id")?.trim()
    return SendSubAgentRequest(
        conversationId = args.firstString("conversation_id", "id")?.takeIf { it.isNotBlank() },
        assistantId = args.firstString("assistant_id", "assistant")?.takeIf { it.isNotBlank() },
        modelId = model,
        title = args.stringOrNull("title")?.trim()?.takeIf { it.isNotBlank() },
        message = message,
        mode = args.deliveryType(),
        wait = args.waitsForSubAgentResult(),
        timeoutSeconds = args.timeoutSeconds(),
    )
}

fun parseStopSubAgentRequest(args: JsonObject): StopSubAgentRequest {
    val id = args.firstString("conversation_id", "id")?.trim()
        ?: throw IllegalArgumentException("conversation_id is required")
    return StopSubAgentRequest(
        conversationId = id,
        killBackground = args.boolOrDefault(true, "kill_background"),
        clearQueue = args.boolOrDefault(true, "clear_queue"),
    )
}

fun parsePatchSubAgentRequest(args: JsonObject): PatchSubAgentRequest {
    val id = args.firstString("conversation_id", "id")?.trim()
        ?: throw IllegalArgumentException("conversation_id is required")
    val instruction = args.firstString("instruction", "message", "patch")?.trim()?.takeIf { it.isNotEmpty() }
    val retryLast = args.boolOrDefault(false, "retry_last")
    return PatchSubAgentRequest(
        conversationId = id,
        instruction = instruction,
        retryLast = retryLast,
        approvePending = args.boolOrDefault(false, "approve_pending"),
        clearQueue = args.boolOrDefault(false, "clear_queue"),
        wait = args.waitsForSubAgentResult(),
        timeoutSeconds = args.timeoutSeconds(),
    )
}

fun parseReviewSubAgentRequest(args: JsonObject): ReviewSubAgentRequest {
    val rawPositions = args["positions"]?.let { element ->
        val array = element as? kotlinx.serialization.json.JsonArray
            ?: throw IllegalArgumentException("positions must be an array of integers")
        array.mapIndexed { index, item ->
            val value = item.jsonPrimitive.intOrNull
                ?: throw IllegalArgumentException("positions[$index] must be an integer")
            require(value >= 0) { "positions[$index] must be >= 0" }
            value
        }.distinct()
    }.orEmpty()
    val context = (args["context"]?.jsonPrimitive?.intOrNull ?: 1).coerceIn(0, 10)
    val limit = (args["limit"]?.jsonPrimitive?.intOrNull ?: 10).coerceIn(1, 50)
    val role = args.stringOrNull("role")?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { raw ->
        when (raw) {
            "user" -> "USER"
            "assistant" -> "ASSISTANT"
            else -> throw IllegalArgumentException("role must be user or assistant")
        }
    }
    return ReviewSubAgentRequest(
        conversationId = args.firstString("conversation_id", "id")?.takeIf { it.isNotBlank() },
        query = args.stringOrNull("query")?.trim()?.takeIf { it.isNotEmpty() },
        positions = rawPositions.take(50),
        context = context,
        limit = limit,
        role = role,
    )
}

fun JsonObject.stringOrNull(name: String): String? =
    (this[name] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull

fun JsonObject.firstString(vararg names: String): String? =
    names.firstNotNullOfOrNull { key -> stringOrNull(key)?.takeIf { it.isNotBlank() } }

fun JsonObject.boolOrDefault(default: Boolean, vararg names: String): Boolean {
    for (name in names) {
        val primitive = this[name] as? kotlinx.serialization.json.JsonPrimitive ?: continue
        primitive.booleanOrNull?.let { return it }
        when (primitive.contentOrNull?.trim()?.lowercase()) {
            "true", "1", "yes" -> return true
            "false", "0", "no" -> return false
        }
    }
    return default
}

private fun JsonObject.timeoutSeconds(): Long {
    val raw: JsonElement = this["timeout_seconds"] ?: this["timeout"] ?: return DEFAULT_SUB_AGENT_TIMEOUT_SECONDS
    val seconds = raw.jsonPrimitive.intOrNull ?: raw.jsonPrimitive.contentOrNull?.toDoubleOrNull()?.toInt()
        ?: throw IllegalArgumentException("timeout_seconds must be an integer number of seconds")
    return seconds.toLong().coerceIn(1L, MAX_SUB_AGENT_TIMEOUT_SECONDS)
}

fun parseUuidOrThrow(raw: String, field: String): kotlin.uuid.Uuid =
    runCatching { kotlin.uuid.Uuid.parse(raw.trim()) }.getOrElse {
        throw IllegalArgumentException("$field is not a valid UUID: $raw")
    }
