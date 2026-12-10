package me.rerere.ai.ui

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import me.rerere.ai.core.RESULT_SELECTOR_KEY
import me.rerere.ai.core.Tool
import me.rerere.ai.core.ToolResultType
import me.rerere.ai.core.resultSelectorOrNull
import me.rerere.ai.core.withoutResultSelector
import me.rerere.ai.util.json

private const val TOOL_ERROR_METADATA = "tool_error"

/**
 * 背景任務的托管句柄標記：只有 BackgroundShellManager 真正接管的啟動分支才會打。
 * 投影只認這一種帶外 metadata，不從輸出的 JSON 欄位裡猜句柄。
 */
const val TASK_HANDLE_METADATA = "tool_task_handle"
private const val TASK_HANDLE_KIND = "managed_background_task"

/** 超过这个长度的文本不再当成状态对象解析：那是数据（比如读到的文件内容），不是回执。 */
private const val STATUS_TEXT_LIMIT = 4096

/** 摘要单行上限：失败摘要要能一眼看完，不能变成正文。 */
private const val SUMMARY_LINE_LIMIT = 500

/** 失败摘要里附带的其他字段上限，够模型重试就行。 */
private const val FAILURE_DETAILS_LIMIT = 1200

/** 不进入失败摘要的字段：正文和整段输出。 */
private val BULKY_KEYS = setOf(
    "content", "current_content", "output", "stdout", "stderr", "diff", "log", "result", "data",
    "files", "entries", "items", "elements", "messages", "tree", "matches", "diagnostics", "todos",
)

/**
 * 把工具结果整理成发给模型的样子，聊天里保存的消息一个字都不动。
 *
 * 单工具关闭回传优先于选择器：只回失败摘要、调用参数或必要的托管任务句柄，不回传选中的正文。
 * 其余调用带了 `result_selector` 时，成功结果按工具当前允许的查询模式投影；不允许的选择器只回错误状态，
 * 不退回完整正文。没有选择器的结果仍遵循原有回传分类，失败原因不被选择器过滤。
 */
fun projectToolResultsForModel(
    messages: List<UIMessage>,
    tools: List<Tool>,
    includeDetails: Boolean,
    selectionCache: ToolSelectionCache? = null,
): List<UIMessage> {
    val definitions = tools.associateBy { it.name }
    val selectionBudget = ToolSelectionRequestBudget()
    return messages.map { message ->
        var changed = false
        val parts = message.parts.map { part ->
            if (part !is UIMessagePart.Tool || !part.isExecuted) return@map part
            val definition = definitions[part.toolName]
            val resultPolicy = definition?.returnDetailsForResult
            val overrides = definition?.hasReturnDetailsOverride == true || resultPolicy != null
            // 开关打开、工具也没单独要求改回传、又没带选择器时结果原样发出，
            // 连参数都不必解析：写入类的大参数不该在这一层反复解析
            if (includeDetails && !overrides && RESULT_SELECTOR_KEY !in part.input) return@map part
            val args = part.inputAsJson()
            val toolArgs = args.withoutResultSelector()
            val selector = args.resultSelectorOrNull()
            // 单个工具可以把回传关掉，覆盖提供商的开关；失败结果照旧只回摘要
            val details = if (resultPolicy != null) {
                // Result identity wins over arguments. A broken resolver must not expose another target's body.
                runCatching { resultPolicy(toolArgs, part.output) }.getOrElse { false }
                    ?: includeDetails
            } else if (overrides) {
                runCatching { definition?.returnDetailsForArguments?.invoke(toolArgs) }.getOrNull()
                    ?: includeDetails
            } else {
                includeDetails
            }
            val resultType = definition
                ?.let { tool -> runCatching { tool.resultTypeForArguments(toolArgs) }.getOrNull() }
                ?: knownToolResultType(part.toolName, toolArgs)
            val forceReceipt = overrides && !details
            val projected = if (!forceReceipt && selector != null && !part.executionError && !hasToolError(part.output)) {
                // 显式关闭正文时不筛选；失败不筛选；历史调用也按当前模式重新校验。
                val resolver = definition?.projectSelectedResult
                val sourceSize = definition?.selectedResultInputBytes
                // Charge real input on EVERY round, outside the cache. Cache warmth must never change a prefix.
                val reserved = if (sourceSize == null) selectionBudget.reserveInput(part.output) else {
                    selectionBudget.reserveInputBytes(runCatching { sourceSize(part.output) }.getOrDefault(-1))
                }
                if (!reserved) {
                    resultSelectionFailure("selector_request_input_budget_exceeded")
                } else {
                    val select = {
                        if (resolver == null && part.output.any { it.metadata?.containsKey(TOOL_OUTPUT_ATTACHMENT_METADATA) == true }) {
                            resultSelectionFailure("tool_output_resolver_unavailable")
                        } else {
                            resolver?.invoke(part.output, selector, definition?.resultSelectorModes)
                                ?: applyResultSelector(part.output, selector, definition?.resultSelectorModes)
                        }
                    }
                    val selected = selectionCache?.select(part.output, selector, definition?.resultSelectorModes, resolver, select)
                        ?: select()
                    if (selectionBudget.reserveOutput(selected)) selected
                    else resultSelectionFailure("selector_request_output_budget_exceeded")
                }
            } else {
                projectToolResultForModel(
                    input = part.input,
                    output = part.output,
                    resultType = resultType,
                    includeDetails = details,
                    executionError = part.executionError,
                    // 工具自己把回传关掉时，读取类结果也一起压成回执：
                    // 用户在抽屉里关的是「这个工具的正文别进来」，不是「只关写入类」
                    forceReceipt = forceReceipt,
                    toolName = part.toolName,
                )
            }
            if (projected == part.output) part else part.copy(output = projected).also { changed = true }
        }
        if (changed) message.copy(parts = parts) else message
    }
}

/**
 * 宿主桥接把工具结果交回 LLL 时用同一条规则，两侧行为不能有两套。
 *
 * [forceReceipt] 是「这个工具被单独关掉回传」：读取类结果也不再原样回传，压成调用参数回执。
 */
fun projectToolResultForModel(
    input: String,
    output: List<UIMessagePart>,
    resultType: ToolResultType,
    includeDetails: Boolean,
    executionError: Boolean = false,
    forceReceipt: Boolean = false,
    toolName: String? = null,
): List<UIMessagePart> {
    if (includeDetails) return output
    // 读取类结果原样回传：读回来的内容（文件、搜索结果、测试 diagnostics）就是模型要用的东西，
    // 读取失败时那句原因也一样
    if (resultType == ToolResultType.READ && !forceReceipt) return output
    // 写入类失败时只留失败信息与错误行：正文和整段输出都不回传
    if (executionError || hasToolError(output)) return toolFailureSummary(output)
    // 后台上台成功时，模型要的是控制句柄而不是调用参数；普通写入仍然只回执
    taskHandleReceipt(output)?.let { return listOf(UIMessagePart.Text(it)) }
    return listOf(UIMessagePart.Text(writeCallReceipt(input, toolName)))
}

/**
 * 托管句柄的回執：只回 opaque `taskId`、狀態與可選退出碼。
 *
 * 命令文字、PID、日誌路徑與 stdout 都不進來——它們能從本地歷史或受控讀取拿到，不該擠進每一輪請求。
 */
private fun taskHandleReceipt(output: List<UIMessagePart>): String? {
    val handle = output.asSequence()
        .filterIsInstance<UIMessagePart.Text>()
        .mapNotNull { part -> part.metadata?.get(TASK_HANDLE_METADATA) as? JsonObject }
        .firstOrNull { it.text("kind") == TASK_HANDLE_KIND }
        ?: return null
    val taskId = handle.text("task_id") ?: return null
    return buildJsonObject {
        put("kind", "task_handle")
        put("ok", true)
        put("taskId", taskId)
        put("status", handle.text("status") ?: "running")
        (handle["exit_code"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull?.let { put("exitCode", it) }
    }.toString()
}

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.content

/**
 * 判断结果是不是失败。
 *
 * 优先使用执行层独立状态与 MCP 显式标记，不受正文长度影响；旧工具仍兼容短状态对象（`error`、
 * `ok:false`、`success:false`、非零 `exitCode`、`timedOut`）。没有独立状态的长文本按数据看待，
 * 不扫描正文猜状态。[UIMessagePart.Tool.executionError] 由投影入口另外合并。
 */
fun hasToolError(output: List<UIMessagePart>): Boolean = output.any { part ->
    if (isMarkedToolError(part)) return@any true
    val status = part.toolExecutionStatusOrNull()
    if (status != null) return@any status.isFailure
    if (part !is UIMessagePart.Text) return@any false
    part.statusObject()?.isFailureStatus() == true
}

/** 工具或适配器显式打过的失败标记，不依赖文本内容去猜。 */
private fun isMarkedToolError(part: UIMessagePart): Boolean =
    (part.metadata?.get(TOOL_ERROR_METADATA) as? JsonPrimitive)?.booleanOrNull == true

private fun UIMessagePart.Text.statusObject(): JsonObject? {
    if (text.length > STATUS_TEXT_LIMIT) return null
    return runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
}

private fun JsonObject.isFailureStatus(): Boolean {
    if (isExplicitFailure()) return true
    if ((this["timedOut"] as? JsonPrimitive)?.booleanOrNull == true) return true
    val exit = (this["exitCode"] as? JsonPrimitive)?.intOrNull
    return exit != null && exit != 0
}

/** 工具自己声明的失败：有错误字段或显式的 ok/success=false。 */
private fun JsonObject.isExplicitFailure(): Boolean {
    if ("error" in this) return true
    if ((this["ok"] as? JsonPrimitive)?.booleanOrNull == false) return true
    return (this["success"] as? JsonPrimitive)?.booleanOrNull == false
}

/** 抛异常时保留异常类型、消息和第一条来源行，栈里剩下的部分对模型没有意义。 */
fun toolFailureOutput(error: Throwable): List<UIMessagePart> {
    val detail = error.message?.takeIf(String::isNotBlank)
    val message = if (detail == null) {
        error.javaClass.simpleName.ifBlank { "Tool execution failed" }
    } else {
        "${error.javaClass.simpleName}: $detail"
    }
    val source = error.stackTrace.firstOrNull()?.let { "at ${it.className}.${it.methodName}(${it.fileName}:${it.lineNumber})" }
    return toolFailureOutput(if (source == null) message else "$message\n$source")
}

fun toolFailureOutput(message: String): List<UIMessagePart> = listOf(
    UIMessagePart.Text(buildJsonObject { put("error", message) }.toString()).withToolErrorMarker()
)

/**
 * 失败摘要：错误信息 + 第一条错误位置行 + 其余关键字段。
 *
 * 其余字段要留着：版本冲突带 `current_version`，命令失败带 `exitCode`，模型靠它们决定重试方式。正文
 * （`content`、`stdout`、`diff` 之类）一律不进摘要——那正是关闭开关要藏起来的部分。摘要本身是纯文本，
 * 再投影一次不会变样。
 */
fun toolFailureSummary(output: List<UIMessagePart>): List<UIMessagePart> {
    val texts = output.filterIsInstance<UIMessagePart.Text>()
    val executionStatuses = output.mapNotNull { it.toolExecutionStatusOrNull() }.filter { it.isFailure }
    // 有执行层状态时不再重复解析同一块正文，也不能让成功数据的 message 抢走真正的失败原因。
    val statuses = executionStatuses.map { it.toJson() } + texts
        .filter { it.toolExecutionStatusOrNull() == null }
        .mapNotNull { it.statusObject()?.takeIf { status -> status.isFailureStatus() } }
    // 错误文本里的 \n 可能是真的换行，也可能是被 JSON 再转义过的一层；两种都要能切开，
    // 否则「错误信息 + 第一条错误行」会挤成一行
    val body = (statuses.firstNotNullOfOrNull { it.failureMessage() }
        ?: texts.firstOrNull(::isMarkedToolError)?.text ?: texts.firstOrNull()?.text.orEmpty())
        .replace("\\n", "\n")
        .replace("\\r", "")
    val lines = body.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
    val first = (lines.firstOrNull() ?: "Tool execution failed").clip()
    val location = lines.drop(1).firstOrNull(::isToolErrorLocation)?.clip()
        ?: statuses.firstNotNullOfOrNull { stderrLine(it) }?.clip()
    val details = failureDetails(statuses)
    val summary = buildString {
        append(first)
        if (location != null) append('\n').append(location)
        if (details != null) append('\n').append(details)
    }
    // 打标记：摘要再投影一次不会变样，也不会被当成「成功的写入」压成参数
    val marked = UIMessagePart.Text(summary).withToolErrorMarker()
    return listOf(executionStatuses.firstOrNull()?.let { marked.withToolExecutionStatus(it) } ?: marked)
}

private fun JsonObject.failureMessage(): String? {
    val error = (this["error"] as? JsonPrimitive)?.takeIf { it.isString }?.content
    val hint = (this["message"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it != error }
    if (error != null && hint != null) return "$error: $hint"
    if (error != null) return error
    if (hint != null) return hint
    if ((this["timedOut"] as? JsonPrimitive)?.booleanOrNull == true) return "Command timed out"
    val exit = (this["exitCode"] as? JsonPrimitive)?.intOrNull
    if (exit != null && exit != 0) return "Command exited with code $exit"
    if ((this["ok"] as? JsonPrimitive)?.booleanOrNull == false) return "Tool reported failure"
    if ((this["success"] as? JsonPrimitive)?.booleanOrNull == false) return "Tool reported failure"
    return null
}

/** 命令失败时 stderr 的第一行通常就是真正的错误行。 */
private fun stderrLine(status: JsonObject): String? =
    (status["stderr"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        ?.lineSequence()?.map(String::trim)?.firstOrNull { it.isNotEmpty() }

/** 状态对象里除正文以外的字段，压成一行 JSON；太长就不带。 */
private fun failureDetails(statuses: List<JsonObject>): String? {
    val parts = statuses.mapNotNull { status ->
        val rest = JsonObject(status.filterKeys { it != "error" && it != "message" && it !in BULKY_KEYS })
        if (rest.isEmpty()) null else rest.toString()
    }
    if (parts.isEmpty()) return null
    val joined = parts.joinToString(" ")
    return if (joined.length > FAILURE_DETAILS_LIMIT) null else "details: $joined"
}

private fun String.clip(): String = if (length <= SUMMARY_LINE_LIMIT) this else take(SUMMARY_LINE_LIMIT) + "…"

private fun isToolErrorLocation(line: String): Boolean =
    line.startsWith("at ") || line.startsWith("Caused by:") ||
        Regex("(?:^|\\s)(?:[A-Za-z0-9_./-]+\\.(?:kt|java|rs|py|js|ts):\\d+|line \\d+)(?:\\b|$)")
            .containsMatchIn(line)

/** 给错误文本打标记，投影时才能把成功结果和失败结果分开。 */
fun UIMessagePart.Text.withToolErrorMarker(): UIMessagePart.Text = copy(
    metadata = buildJsonObject {
        metadata?.forEach { (key, value) -> put(key, value) }
        put(TOOL_ERROR_METADATA, true)
    },
)

/**
 * 给「后台启动成功」的结果打上托管句柄标记。
 *
 * 只有拿得到 BackgroundShellManager 且工作区支持后台执行的分支才该调用它；detached 分支回的是
 * PID 和日誌路徑，那些不是可控句柄，仍然走普通寫入回執。
 */
fun UIMessagePart.Text.withManagedTaskHandle(
    taskId: String,
    status: String,
    exitCode: Int? = null,
): UIMessagePart.Text = copy(
    metadata = buildJsonObject {
        metadata?.forEach { (key, value) -> put(key, value) }
        put(TASK_HANDLE_METADATA, buildJsonObject {
            put("kind", TASK_HANDLE_KIND)
            put("task_id", taskId)
            put("status", status)
            if (exitCode != null) put("exit_code", exitCode)
        })
    },
)
