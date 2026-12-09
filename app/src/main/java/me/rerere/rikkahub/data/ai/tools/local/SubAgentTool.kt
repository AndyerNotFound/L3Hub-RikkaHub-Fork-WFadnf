package me.rerere.rikkahub.data.ai.tools.local

import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.subagent.DEFAULT_SUB_AGENT_WAIT_SECONDS
import me.rerere.rikkahub.data.ai.subagent.SubAgentRunner
import me.rerere.rikkahub.data.ai.subagent.matchesSubAgentName
import me.rerere.rikkahub.data.ai.subagent.subAgentLabel
import me.rerere.rikkahub.data.model.Assistant
import kotlin.uuid.Uuid

const val SUB_AGENT_TOOL_NAME = "dispatch_sub_agent"
const val SUB_AGENT_AWAIT_TOOL_NAME = "await_sub_agent"
const val SUB_AGENT_LIST_TOOL_NAME = "list_agents"

internal fun buildSubAgentTool(
    conversationId: Uuid,
    subAgents: List<Assistant>,
    runner: SubAgentRunner,
): Tool {
    val catalog = subAgents.joinToString(separator = "\n") { assistant ->
        val name = subAgentLabel(assistant)
        val intro = assistant.systemPrompt.lineSequence().firstOrNull()?.trim()?.take(60).orEmpty()
        if (intro.isEmpty()) "- $name" else "- $name: $intro"
    }

    return Tool(
        name = SUB_AGENT_TOOL_NAME,
        description = """
            Dispatch a self-contained task to a sub-agent. Sub-agents run in parallel in their own isolated context, so they do not consume this conversation's context. The sub-agent returns its result, not its intermediate steps.
            By default the call returns immediately. A task starts at once when the app-wide agent pool has a free slot, otherwise it is queued and starts automatically when a slot opens. Queued tasks are in progress and have no result yet.
            When a round completes, its latest undelivered result is delivered to this conversation automatically. Failed rounds do not enter the inbox. If a task completes another round before its prior result is delivered, the new result replaces the old one. Open the conversation ID to inspect its full round history.
            Set wait=true only when you cannot continue without the result. The call waits for the first round and returns its result directly. A waiting sub-agent yields its pool slot to the task it is waiting for.
            Never sleep, poll, or loop to wait for a sub-agent. Use wait=true or await_sub_agent, or end your turn and let the result arrive.
            All agents share one app-wide parallel limit. Maximum nesting depth is configurable from 1 to 8 below the main conversation. Finish the task in the deepest allowed conversation.
            Do not repeat a task after dispatching it, and do not run the same task yourself while a sub-agent is working on it. If you dispatched in background and now need that exact result, call await_sub_agent with its conversation id instead of dispatching again.
            The task description must be self-contained: background, goal, constraints, and the expected output format. The sub-agent cannot see this conversation.
            Available sub-agents:
            $catalog
        """.trimIndent(),
        systemPrompt = { _, _ ->
            """
            ## Sub-agents
            When a task can be finished independently, needs multi-step research or heavy file/terminal work, or is unrelated to the current thread, prefer calling dispatch_sub_agent instead of doing everything step by step yourself.
            Every dispatch runs in parallel: the call returns immediately and the result is delivered back to this conversation automatically when the sub-agent finishes, even if this conversation is still busy (multiple results are merged and delivered once you are idle).
            If you truly cannot continue without a result, dispatch with wait=true instead of sleeping or looping; that call blocks until the sub-agent's first round finishes and returns the result directly. Wait on at most one sub-agent per turn, since these calls run one after another.
            Sub-agents may dispatch their own sub-agents. Nesting stops after three generations (main -> child -> grandchild); at the deepest level finish the work yourself.
            Good candidates: research and comparison, batch file processing, independent code changes, summarizing long documents, and subtasks that can run in parallel. Dispatch several of them in one turn when the work splits cleanly.
            Not worth dispatching: one-line questions, tasks that need details of this conversation, or anything that needs the user's confirmation or approval.
            Do not repeat a task after dispatching it; results arrive automatically, so do not poll and do not assume a result is ready before it arrives. If you already dispatched in background and need that result now, call await_sub_agent with its conversation id instead of dispatching the task again.
            """.trimIndent()
        },
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("assistant", buildJsonObject {
                        put("type", "string")
                        put("description", "Sub-agent name. Must be one of the names in the available sub-agent list.")
                    })
                    put("task", buildJsonObject {
                        put("type", "string")
                        put("description", "The task for the sub-agent. Must be self-contained and independently executable.")
                    })
                    put("wait", buildJsonObject {
                        put("type", "boolean")
                        put("description", "Default false: return at once and let the result be delivered later. Set true to block this call until the sub-agent finishes its first round and return that result directly; use it only when you cannot continue without the result.")
                    })
                    put("timeout_seconds", buildJsonObject {
                        put("type", "integer")
                        put("description", "Only used with wait=true. How long to block before giving up, in seconds. Default 600, clamped to 30..1800.")
                    })
                },
                required = listOf("assistant", "task"),
            )
        },
        // 带 wait=true 时整段都在等子代理跑完，不占发件箱名额
        waitsForExternalResultForArguments = { args ->
            (args as? kotlinx.serialization.json.JsonObject)
                ?.get("wait")
                ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.booleanOrNull }
                ?: false
        },
        execute = { args ->
            val obj = args.jsonObject
            val target = obj["assistant"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val task = obj["task"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val wait = obj["wait"]?.jsonPrimitive?.booleanOrNull ?: false
            val timeoutSeconds = obj["timeout_seconds"]?.jsonPrimitive?.intOrNull
            val result = when {
                target.isEmpty() -> "Missing required parameter: assistant."
                task.isEmpty() -> "Missing required parameter: task."
                // 和 runner 用同一套匹配规则，避免工具层先一步否掉一个其实能派发的目标
                subAgents.none { it.matchesSubAgentName(target) } ->
                    "No sub-agent named \"$target\". Available: ${subAgents.joinToString { subAgentLabel(it) }}"
                else -> runner.dispatch(
                    parentConversationId = conversationId,
                    target = target,
                    task = task,
                    wait = wait,
                    timeoutSeconds = timeoutSeconds ?: DEFAULT_SUB_AGENT_WAIT_SECONDS,
                )
            }
            listOf(UIMessagePart.Text(result))
        },
    )
}

internal fun buildSubAgentAwaitTool(
    conversationId: Uuid,
    runner: SubAgentRunner,
): Tool = Tool(
    name = SUB_AGENT_AWAIT_TOOL_NAME,
    // 这个调用整段都在等子代理，不占发件箱名额：否则上限为 1 时子代理永远排不进来
    waitsForExternalResult = true,
    description = """
        Wait for a sub-agent you dispatched earlier to finish its next round and return that result directly.
        Use it only when you already dispatched a task in background and cannot continue without its result. Do not sleep, poll, or dispatch the task again.
        Pass the conversation id returned by dispatch_sub_agent. A queued task is still in progress and this waits until its next round completes or the timeout expires. Completed tasks return their latest undelivered result. Failed tasks return a failure status and never add a result to the inbox.
    """.trimIndent(),
    systemPrompt = { _, _ ->
        """
        ## Awaiting a sub-agent
        Results are delivered automatically, so normally you should just end your turn. If you dispatched in background and truly need that exact result before you can continue, call await_sub_agent once with its conversation id instead of sleeping or looping.
        Never dispatch the same task again just because you did not wait for the first one.
        """.trimIndent()
    },
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("conversation_id", buildJsonObject {
                    put("type", "string")
                    put("description", "The sub-agent conversation id returned by dispatch_sub_agent.")
                })
                put("timeout_seconds", buildJsonObject {
                    put("type", "integer")
                    put("description", "How long to block before giving up, in seconds. Default 600, clamped to 30..1800.")
                })
            },
            required = listOf("conversation_id"),
        )
    },
    execute = { args ->
        val obj = args.jsonObject
        val raw = obj["conversation_id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val timeoutSeconds = obj["timeout_seconds"]?.jsonPrimitive?.intOrNull
            ?: DEFAULT_SUB_AGENT_WAIT_SECONDS
        val result = when {
            raw.isEmpty() -> "Missing required parameter: conversation_id."
            else -> {
                val childId = runCatching { Uuid.parse(raw) }.getOrNull()
                if (childId == null) {
                    "Invalid conversation_id \"$raw\": expected the UUID returned by dispatch_sub_agent."
                } else {
                    runner.awaitResult(
                        parentConversationId = conversationId,
                        childConversationId = childId,
                        timeoutSeconds = timeoutSeconds,
                    )
                }
            }
        }
        listOf(UIMessagePart.Text(result))
    },
)

internal fun buildSubAgentListTool(
    conversationId: Uuid,
    runner: SubAgentRunner,
): Tool = Tool(
    name = SUB_AGENT_LIST_TOOL_NAME,
    description = """
        List this conversation's sub-agent branch and the app-wide agent capacity, with each task UID, name, state, and title.
        Running tasks occupy the shared limit. Queued and waiting tasks are in progress and have no result yet. Completed means the latest round finished; failed means it ended without a result. A completed or failed sub-agent may be continued.
        While you remain active, you will be notified when a direct child finishes; there is no need to keep checking its status. Use this tool to orient yourself before dispatching more.
    """.trimIndent(),
    systemPrompt = { _, _ ->
        """
        ## Listing sub-agents
        Before dispatching several sub-agents, call list_agents once to see how many are already running and how close you are to the parallelism limit.
        """.trimIndent()
    },
    parameters = { null },
    execute = { _ ->
        listOf(UIMessagePart.Text(runner.listTree(conversationId)))
    },
)
