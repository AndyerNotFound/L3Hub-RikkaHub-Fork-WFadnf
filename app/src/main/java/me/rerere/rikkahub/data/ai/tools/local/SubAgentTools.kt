package me.rerere.rikkahub.data.ai.tools.local

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.core.ToolInboxMode
import me.rerere.ai.core.ToolResultType
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.subagent.MAX_SUB_AGENT_DEPTH
import me.rerere.rikkahub.data.ai.subagent.MAX_SUB_AGENT_TIMEOUT_SECONDS
import me.rerere.rikkahub.data.ai.subagent.PATCH_SUBAGENT_TOOL_NAME
import me.rerere.rikkahub.data.ai.subagent.RETURN_CONTENT_TOOL_NAME
import me.rerere.rikkahub.data.ai.subagent.REVIEW_SUBAGENT_TOOL_NAME
import me.rerere.rikkahub.data.ai.subagent.SEND_SUBAGENT_TOOL_NAME
import me.rerere.rikkahub.data.ai.subagent.STOP_SUBAGENT_TOOL_NAME
import me.rerere.rikkahub.data.ai.subagent.SubAgentDeliveryMode
import me.rerere.rikkahub.data.ai.subagent.parsePatchSubAgentRequest
import me.rerere.rikkahub.data.ai.subagent.parseReviewSubAgentRequest
import me.rerere.rikkahub.data.ai.subagent.parseSendSubAgentRequest
import me.rerere.rikkahub.data.ai.subagent.parseStopSubAgentRequest
import me.rerere.rikkahub.data.ai.subagent.subAgentError
import me.rerere.rikkahub.data.ai.subagent.waitsForSubAgentResult
import me.rerere.rikkahub.service.ChatService
import org.koin.java.KoinJavaComponent.getKoin
import kotlin.uuid.Uuid

/**
 * 子代理四个运行时工具：send_subagent / stop_subagent / patch_subagent / review_subagent。
 *
 * 全部在真实会话运行时上执行，调用方身份通过 [callerConversationId] 限定：
 * 只能操作自己派生出来的子代理树（禁止对自己下刀、禁止操作不相干的普通会话）。
 */

fun buildSubAgentTools(
    callerConversationId: Uuid,
    models: List<Model> = emptyList(),
    chatServiceProvider: () -> ChatService? = { currentChatService() },
): List<Tool> = listOf(
    buildSendSubAgentTool(callerConversationId, models, chatServiceProvider),
    buildStopSubAgentTool(callerConversationId, chatServiceProvider),
    buildPatchSubAgentTool(callerConversationId, chatServiceProvider),
    buildReviewSubAgentTool(callerConversationId, chatServiceProvider),
)

private fun currentChatService(): ChatService? =
    runCatching { getKoin().get<ChatService>() }.getOrNull()

private suspend fun runSubAgentTool(
    chatServiceProvider: () -> ChatService?,
    args: JsonElement,
    block: suspend (ChatService, JsonObject) -> UIMessagePart.Text,
): List<UIMessagePart> = try {
    val service = checkNotNull(chatServiceProvider()) { "Sub-agent runtime is unavailable (ChatService not initialized)." }
    require(args is JsonObject) { "Arguments must be a JSON object." }
    listOf(block(service, args))
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    listOf(subAgentError(e.message ?: e.javaClass.simpleName))
}

private fun stringProp(description: String): kotlinx.serialization.json.JsonObject = buildJsonObject {
    put("type", "string")
    put("description", description)
}

private fun intProp(description: String): kotlinx.serialization.json.JsonObject = buildJsonObject {
    put("type", "integer")
    put("description", description)
}

private fun boolProp(description: String): kotlinx.serialization.json.JsonObject = buildJsonObject {
    put("type", "boolean")
    put("description", description)
}

private fun JsonObjectBuilder.subAgentResultParameters() {
    put("bypass", boolProp(
        "True (default): return the conversation_id immediately and receive the result by notice. " +
            "False: block this call and pause caller inbox delivery until the result, approval, stop, or timeout."
    ))
    put("timeout_seconds", intProp(
        "Only for bypass=false (1..$MAX_SUB_AGENT_TIMEOUT_SECONDS seconds, default 120). " +
            "After timeout the sub-agent keeps running and delivers the result by notice."
    ))
}

private fun waitsForSubAgent(args: JsonElement): Boolean =
    (args as? JsonObject)?.waitsForSubAgentResult() == true

private fun subAgentInboxMode(args: JsonElement): ToolInboxMode =
    if (waitsForSubAgent(args)) ToolInboxMode.BLOCKING else ToolInboxMode.BYPASS

/** Only installed on a delegated turn. The acknowledgement stays in the child transcript. */
internal fun buildReturnContentTool(record: (String) -> Unit) = Tool(
    name = RETURN_CONTENT_TOOL_NAME,
    description = """
        Set the exact text to return to your parent when this turn finishes successfully.
        This does not end the turn or send anything immediately. The last successful call wins.
        Without a call, your final reply is returned. Otherwise only `content` is returned, not your final reply.
    """.trimIndent(),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject { put("content", stringProp("Exact text to return, including whitespace.")) },
            required = listOf("content"),
        )
    },
    execute = { args ->
        val content = (args as? JsonObject)?.get("content") as? JsonPrimitive
        if (content == null || !content.isString) {
            listOf(subAgentError("content must be a string."))
        } else {
            record(content.content)
            listOf(UIMessagePart.Text("Return content set for this turn."))
        }
    },
)

private fun modelChoices(models: List<Model>): String = if (models.isEmpty()) {
    "No selectable models configured."
} else {
    models.joinToString("; ") { model ->
        val name = model.displayName.ifBlank { model.modelId }
        "${JsonPrimitive(name)} = ${model.id}"
    }
}

private fun buildSendSubAgentTool(
    callerConversationId: Uuid,
    models: List<Model>,
    chatServiceProvider: () -> ChatService?,
) = Tool(
    name = SEND_SUBAGENT_TOOL_NAME,
    description = """
        Send a task or message to a sub-agent, or spawn a new one if conversation_id is omitted.
        Delivery `type` controls how the message reaches the sub-agent:
        - "interrupt": cancel its current turn immediately, clear its pending inbox, and start this message right away.
        - "interject" (default): if it is currently running, inject this instruction into its in-flight turn at the next model/tool boundary WITHOUT killing running tools; if it is idle or waiting for approval, start a new turn immediately.
        - "queue": append to its inbox and run after its current turn and earlier queued messages finish (never interrupts).
        For a new sub-agent pass `message` and optionally `assistant_id`, `model` and `title`.
        `model` selects a model at creation or switches an existing sub-agent when this message starts. It persists for later turns.
        A running turn cannot change models: an interject selecting a different model is queued. Use interrupt to switch now.
        Available models (name = UUID): ${modelChoices(models)}
        `bypass` is independent of `type`: true (default) returns the conversation_id now and delivers the result later; false waits for the result or error.
        You can only message sub-agents in your own delegation tree (max depth $MAX_SUB_AGENT_DEPTH).
    """.trimIndent(),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("message", stringProp("The task or instruction to send. Required, non-empty."))
                put(
                    "conversation_id",
                    stringProp("Optional target sub-agent conversation id. Omit to spawn a new sub-agent."),
                )
                put(
                    "type",
                    buildJsonObject {
                        put("type", "string")
                        put("enum", kotlinx.serialization.json.JsonArray(SubAgentDeliveryMode.entries.map { JsonPrimitive(it.wire) }))
                        put(
                            "description",
                            "interrupt = kill current turn and run now; interject (default) = inject into running turn at tool boundary or start if idle; queue = wait behind running turn and queued messages.",
                        )
                    },
                )
                put("assistant_id", stringProp("Only when creating a new sub-agent: UUID or exact name of the assistant persona to use. Defaults to your own persona."))
                put("model", stringProp("Optional model UUID (preferred), unique name or model ID from the allowed models. Omit to use the default for a new child or keep the existing model."))
                put("title", stringProp("Optional short title for a newly spawned sub-agent conversation."))
                subAgentResultParameters()
            },
            required = listOf("message"),
        )
    },
    resultType = ToolResultType.READ,
    inboxModeForArguments = ::subAgentInboxMode,
    waitsForExternalResultForArguments = ::waitsForSubAgent,
    systemPrompt = { _, _ ->
        """
        ## Sub-agent collaboration
        You have sub-agent control tools: `send_subagent`, `stop_subagent`, `patch_subagent`, `review_subagent`.
        - Spawn or message: `send_subagent(message=..., type="interject"|"interrupt"|"queue", bypass=true|false)`. Omit conversation_id to spawn a new sub-agent; pass conversation_id to reach an existing one. Pass `model` to select or switch to a model listed in the tool description.
        - For both `send_subagent` and `patch_subagent`, `bypass=true` (default) returns a conversation_id and delivers the result by notice. Use `bypass=false` to wait for the result or error instead. A timeout leaves the result for later delivery.
        - The result is the final reply unless the child sets an exact result with `return_content`.
        - Use `review_subagent()` to look up IDs, `query` to search text and tool calls/outputs, or `positions` to read exact entries. Do not poll for completion.
        - If a sub-agent goes off track, use `send_subagent(..., type="interrupt")` or `patch_subagent` with a corrective `instruction`. Use `stop_subagent` to halt runaway work and `patch_subagent` later to resume it.
        """.trimIndent()
    },
    execute = { args ->
        runSubAgentTool(chatServiceProvider, args) { service, obj ->
            service.subAgentSend(callerConversationId, parseSendSubAgentRequest(obj))
        }
    },
)

private fun buildStopSubAgentTool(
    callerConversationId: Uuid,
    chatServiceProvider: () -> ChatService?,
) = Tool(
    name = STOP_SUBAGENT_TOOL_NAME,
    description = """
        Immediately and forcefully stop a sub-agent you own.
        Cancels its active model request and running tools, pauses its inbox so it will not auto-resume, settles unexecuted tool calls into clean cancelled results (so history stays valid), and by default kills its background shell commands and clears queued messages.
        The sub-agent's partial progress and transcript are preserved on disk and can be resumed later with `patch_subagent` or `send_subagent(type="queue")`.
        Cannot be used on your own conversation or conversations outside your delegation tree.
    """.trimIndent(),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("conversation_id", stringProp("Target sub-agent conversation id to stop."))
                put("kill_background", boolProp("Also terminate background shell tasks started by this sub-agent (default: true)."))
                put("clear_queue", boolProp("Also discard messages still waiting in its queue (default: true). Pass false to keep queued items for later resume."))
            },
            required = listOf("conversation_id"),
        )
    },
    resultType = ToolResultType.WRITE,
    execute = { args ->
        runSubAgentTool(chatServiceProvider, args) { service, obj ->
            UIMessagePart.Text(service.subAgentStop(callerConversationId, parseStopSubAgentRequest(obj)).toString())
        }
    },
)

private fun buildPatchSubAgentTool(
    callerConversationId: Uuid,
    chatServiceProvider: () -> ChatService?,
) = Tool(
    name = PATCH_SUBAGENT_TOOL_NAME,
    description = """
        Patch a halted, interrupted, stuck, failed or crashed sub-agent and send it back into action ("resume and keep fighting").
        Use after stop_subagent, after an interruption/crash (state = "stopped" or "interrupted"), or when it stalled waiting for tool approval.
        What it does automatically: stops leftover jobs, finishes dangling/unexecuted tool calls with valid results (prevents malformed-history API errors), closes unfinished reasoning blocks, removes empty assistant messages, and resumes its queue.
        `bypass=true` (default) returns the conversation_id now and delivers the result by notice. Use `bypass=false` to wait for the resumed turn and return its result or error.
        Ways to resume:
        - Provide `instruction`: stop current leftovers and continue with this new instruction (best after stop_subagent or when redirecting).
        - `retry_last=true`: truncate the failed/aborted last attempt and re-run the sub-agent's last user instruction cleanly (do not also pass `instruction` unless you want to override).
        - Neither `instruction` nor `retry_last`: resume whatever is pending (executes approved tools if any, otherwise continues the task).
        Approval handling: by default, pending approval requests are cancelled so the sub-agent never deadlocks waiting for a human tap; pass `approve_pending=true` to explicitly approve and run its pending tool calls instead.
    """.trimIndent(),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("conversation_id", stringProp("Target sub-agent conversation id to patch and resume."))
                put("instruction", stringProp("Optional new instruction or fix to give the sub-agent as it resumes."))
                put("retry_last", boolProp("If true, cut away the broken last attempt after the last user message and re-run that last user message. Defaults to false."))
                put("approve_pending", boolProp("If true, approve pending tool calls instead of cancelling them when unblocking. Default false (pending calls are cancelled to avoid hanging)."))
                put("clear_queue", boolProp("If true, also discard other messages waiting in its inbox before patching. Default false."))
                subAgentResultParameters()
            },
            required = listOf("conversation_id"),
        )
    },
    resultType = ToolResultType.WRITE,
    // 同步 patch 的答案只有工具回执这一份；供应商省略写入详情时不能连它一起省掉。
    resultTypeForArguments = { if (waitsForSubAgent(it)) ToolResultType.READ else ToolResultType.WRITE },
    inboxModeForArguments = ::subAgentInboxMode,
    waitsForExternalResultForArguments = ::waitsForSubAgent,
    execute = { args ->
        runSubAgentTool(chatServiceProvider, args) { service, obj ->
            service.subAgentPatch(callerConversationId, parsePatchSubAgentRequest(obj))
        }
    },
)

private fun buildReviewSubAgentTool(
    callerConversationId: Uuid,
    chatServiceProvider: () -> ChatService?,
) = Tool(
    name = REVIEW_SUBAGENT_TOOL_NAME,
    description = """
        Read a snapshot of a sub-agent transcript. Review never consumes a pending result or changes its read status.
        Search mode: pass `conversation_id` and `query` (space-separated keywords, AND-matched, case-insensitive). Searches message text, tool names, tool inputs, tool outputs and reasoning; returns matching snippets with keywords in [brackets], `position` numbers, and surrounding `context` messages.
        Position mode: pass `conversation_id` and `positions=[pos1, pos2]` (numbers returned by search) to read the full content at those positions plus context.
        Recent mode: pass `conversation_id` with neither `query` nor `positions` to read the last `limit` entries (optionally filtered by `role`).
        Overview mode: call with NO arguments to list your active/historical child sub-agents (their conversation_ids, states, tasks, previews) and the allowed sub-agent models.
    """.trimIndent(),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("conversation_id", stringProp("Sub-agent conversation id to inspect. Omit to list all your child sub-agents."))
                put("query", stringProp("Search keywords to find in the sub-agent's messages and tool calls/outputs. Use focused keywords."))
                put(
                    "positions",
                    buildJsonObject {
                        put("type", "array")
                        put("items", buildJsonObject { put("type", "integer") })
                        put("description", "Specific entry position numbers to read in full (obtained from search results).")
                    },
                )
                put("context", intProp("Number of neighbouring entries before and after each hit/position to include as context (0..10, default 1)."))
                put("limit", intProp("Maximum number of search hits or recent entries to return (1..50, default 10)."))
                put(
                    "role",
                    buildJsonObject {
                        put("type", "string")
                        put("enum", kotlinx.serialization.json.JsonArray(listOf("user", "assistant").map { kotlinx.serialization.json.JsonPrimitive(it) }))
                        put("description", "Optional filter to only user instructions or only assistant outputs/tool calls.")
                    },
                )
            },
        )
    },
    resultType = ToolResultType.READ,
    isReadOnly = true,
    execute = { args ->
        runSubAgentTool(chatServiceProvider, args) { service, obj ->
            UIMessagePart.Text(service.subAgentReview(callerConversationId, parseReviewSubAgentRequest(obj)).toString())
        }
    },
)
