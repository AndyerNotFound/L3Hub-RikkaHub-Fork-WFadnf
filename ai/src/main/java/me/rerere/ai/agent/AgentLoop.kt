package me.rerere.ai.agent

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.resultSelectorOrNull
import me.rerere.ai.core.sum
import me.rerere.ai.core.withoutResultSelector
import me.rerere.ai.provider.PriceRuleContext
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.provider.UsageCost
import me.rerere.ai.provider.estimateCost
import me.rerere.ai.ui.StreamChunkHandler
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.finishReasoning
import me.rerere.ai.ui.hasToolError
import me.rerere.ai.ui.isTruncatedOutput
import me.rerere.ai.ui.projectToolResultsForModel
import me.rerere.ai.ui.toolFailureOutput
import me.rerere.ai.util.json
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.TimeMark
import kotlin.time.TimeSource

// 输出为空的工具会被当成没执行过，之后每一步都会再执行一次，所以换成占位文本
private const val EMPTY_TOOL_OUTPUT = "(no output)"

private class StreamChunkHandlingException(override val cause: Throwable) : RuntimeException(cause)

/** 一步模型请求的输出：消息和它的 finishReason（截断检测用） */
private data class StepResult(val message: UIMessage, val finishReason: String?)

internal class AgentLoop(
    private val request: AgentRequest,
    private val hooks: AgentHooks,
    private val events: FlowCollector<AgentEvent>,
) {
    private val history: List<UIMessage>

    // 本轮的助手消息；新的一轮在第一次请求模型时才创建
    private var message: UIMessage?

    // 工具调用轮次：一批工具算一轮，限流按它数；同一次运行内递增
    private var currentRound = 0
    // 每个工具上次真正执行的轮次；限流用，被拒绝的调用不刷新它。
    // 同一批里的工具是并行执行的，用并发安全的表免得写坏 HashMap
    private val lastRunRound = java.util.concurrent.ConcurrentHashMap<String, Int>()

    init {
        val last = request.messages.lastOrNull()
        if (last?.role == MessageRole.ASSISTANT) {
            history = request.messages.dropLast(1)
            message = last
        } else {
            history = request.messages
            message = null
        }
    }

    suspend fun run() {
        var steps = 0
        while (true) {
            val current = message
            var toolsExecuted = false
            if (current != null && current.getTools().any { !it.isExecuted }) {
                val pending = requestApprovals(current)
                if (pending.isNotEmpty()) return finish(AgentFinishReason.AwaitingApproval(pending))
                executeTools()
                toolsExecuted = true
            } else if (current != null && steps > 0) {
                return finish(AgentFinishReason.Completed)
            }
            if (steps == request.maxSteps) return finish(AgentFinishReason.StepLimitReached)
            // 只在刚执行完工具时问：接着一条已经执行完的消息继续时不问，否则暂停之后再运行又会立刻暂停
            if (toolsExecuted && hooks.shouldPause(checkNotNull(message))) return finish(AgentFinishReason.Paused)
            // 输出被截断时保留半截回复并结束本轮：调用方压缩历史后重试，模型从摘要继续写完
            if (!generateStep()) return finish(AgentFinishReason.Truncated)
            steps++
        }
    }

    // 新的工具调用按定义判断是否需要审批，需要的标为 Pending；返回仍在等待审批的调用
    private suspend fun requestApprovals(current: UIMessage): Set<String> {
        val updated = current.copy(
            parts = current.parts.map { part ->
                if (part is UIMessagePart.Tool && !part.isExecuted &&
                    part.approvalState == ToolApprovalState.Auto &&
                    requiresApproval(part)
                ) {
                    part.copy(approvalState = ToolApprovalState.Pending)
                } else {
                    part
                }
            }
        )
        if (updated != current) update(updated)
        return updated.getTools().filter { it.isPending }.mapTo(LinkedHashSet()) { it.toolCallId }
    }

    // 审批回调可能是工具作者写的任意代码，抛异常时按需要审批处理，不能让它中断整轮生成
    // 审批看的是工具自己的参数：框架的 result_selector 描述的是结果视图，先去掉
    private fun requiresApproval(part: UIMessagePart.Tool): Boolean = runCatching {
        findTool(part.toolName)?.needsApproval?.invoke(part.inputAsJson().withoutResultSelector()) == true
    }.getOrDefault(true)

    private suspend fun generateStep(): Boolean {
        appendPendingParts()
        val current = message
        val step = hooks.prepareStep(if (current == null) history else history + current)
        val modelMessages = projectToolResultsForModel(
            messages = step.messages,
            tools = request.tools + request.executorOnlyTools,
            includeDetails = request.providerSetting.guard.toolCallDetailsEnabled,
        )
        val params = step.params.copy(tools = request.tools)
        val base = current?.let { it.copy(modelId = it.modelId ?: params.model.id) }
            ?: UIMessage(
                role = MessageRole.ASSISTANT,
                parts = emptyList(),
                modelId = params.model.id,
            )
        val stepAtMillis = System.currentTimeMillis()
        // 全 APP 的「同时运行的代理数」只卡请求模型这一段：工具执行和等待结果不占名额，
        // 否则父代理等子代理时会互相等死
        val limiter = request.stepLimiter
        val output = if (limiter == null) {
            if (request.stream) {
                stream(modelMessages, params, base, stepAtMillis)
            } else {
                generate(modelMessages, params, base, stepAtMillis)
            }
        } else {
            limiter.withPermit {
                if (request.stream) {
                    stream(modelMessages, params, base, stepAtMillis)
                } else {
                    generate(modelMessages, params, base, stepAtMillis)
                }
            }
        }
        // 上下文挤占导致输出被截断（没写满配置的输出上限）：去掉未执行的工具调用——参数可能写到一半，
        // 发给模型会被拒绝——保留已生成的正文，结束本轮。调用方把半截回复压进摘要后重新请求，
        // 模型从摘要继续写完；压缩重试没有意义时（写满输出上限）按正常回复处理
        if (output.finishReason.isTruncatedOutput() && !output.message.wroteToLimit(params)) {
            val salvage = output.message.copy(
                parts = output.message.parts.filterNot { part -> part is UIMessagePart.Tool && !part.isExecuted }
            )
            update(hooks.finishStep(salvage, newPartsFrom = base.parts.size).copy(finishedAt = now()))
            return false
        }
        update(hooks.finishStep(output.message, newPartsFrom = base.parts.size).copy(finishedAt = now()))
        return true
    }

    // 续写普通回复时最后一个 part 不是执行完的工具或通知，这时追加会把续写变成新的一轮
    private suspend fun appendPendingParts() {
        val current = message
        if (current != null && !current.parts.lastOrNull().isModelsTurn()) return
        val parts = hooks.pendingParts(current)
        if (parts.isEmpty()) return
        val base = current ?: UIMessage(role = MessageRole.ASSISTANT, parts = emptyList())
        update(base.copy(parts = base.parts + parts))
    }

    private suspend fun stream(
        messages: List<UIMessage>,
        params: TextGenerationParams,
        base: UIMessage,
        atMillis: Long,
    ): StepResult {
        // 多轮工具调用共用同一条助手消息，消息上已有的 usage 和耗时来自之前的步骤。
        // 本步从清空的统计开始（merge 只适合同一次请求内的快照），再与之前的步骤累加。
        val stepStart = base.copy(usage = null, generationTimeMs = null)
        return try {
            withRetry(request.retry, onRetry = { events.emit(AgentEvent.Retrying(it)) }) {
                // 每次重试都从本步开始时的消息重新合并，不会把重试的响应接在已经展示的半截回复后面；
                // 各次尝试共用同一个消息 id，调用方直接覆盖即可。
                val handler = StreamChunkHandler(params.model)
                var attempt = stepStart
                var firstChunk: TimeMark? = null
                // 回归 RikkaHub 原版节奏：逐 chunk 落帧，正文随每个 chunk 平滑增长，
                // 气泡高度逐 token 变化，不出现一批文本突然跳出来的卡顿与硬过渡
                request.provider.streamText(request.providerSetting, messages, params).collect { chunk ->
                    try {
                        val mark = firstChunk ?: TimeSource.Monotonic.markNow().also { firstChunk = it }
                        attempt = handler.handle(listOf(attempt), chunk).single()
                        preview(
                            attempt.withStepStats(
                                stepBase = base,
                                stepTime = mark.elapsedNow(),
                                params = params,
                                atMillis = atMillis,
                                includeCost = false,
                            ),
                            newPartsFrom = base.parts.size,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        // 合并失败或下游处理失败都不是网络故障，不能重放模型请求
                        throw StreamChunkHandlingException(e)
                    }
                }
                StepResult(
                    attempt.withStepStats(
                        stepBase = base,
                        stepTime = firstChunk?.elapsedNow() ?: Duration.ZERO,
                        params = params,
                        atMillis = atMillis,
                        includeCost = true,
                    ),
                    handler.finishReason,
                )
            }
        } catch (e: StreamChunkHandlingException) {
            throw e.cause
        }
    }

    private suspend fun generate(
        messages: List<UIMessage>,
        params: TextGenerationParams,
        base: UIMessage,
        atMillis: Long,
    ): StepResult {
        // 非流式拿不到首 token 时间，只能统计最后一次尝试的整个请求耗时
        var requestMark = TimeSource.Monotonic.markNow()
        val result = withRetry(request.retry, onRetry = { events.emit(AgentEvent.Retrying(it)) }) {
            requestMark = TimeSource.Monotonic.markNow()
            request.provider.generateText(request.providerSetting, messages, params)
        }
        val requestTime = requestMark.elapsedNow()
        // 和流式一样只追加 part，不并进之前步骤的文本或推理里，否则 newPartsFrom 之后就不全是这一步的内容了。
        // 一次请求只有一份 usage；没有返回时保持为空，累加时沿用之前步骤的统计
        val generated = base.copy(
            parts = base.parts + result.message.parts,
            annotations = result.message.annotations.ifEmpty { base.annotations },
            modelId = params.model.id,
            usage = result.usage,
        ).finishReasoning().withStepStats(
            stepBase = base,
            stepTime = requestTime,
            params = params,
            atMillis = atMillis,
            includeCost = true,
        )
        preview(generated, newPartsFrom = base.parts.size)
        return StepResult(generated, result.finishReason)
    }

    // 一批工具按调用顺序进发件箱，超过并行上限的排队；写操作由发件箱独占，不会和别的调用交错。
    // 等待型工具（等子代理、后台命令）不占名额，否则上限调到 1 时会把自己等死。
    private suspend fun executeTools() {
        val tools = checkNotNull(message).getTools().filter { !it.isExecuted }
        if (tools.isEmpty()) return
        // 一批工具算一轮：限流按这个粒度数，模型等下一轮才有机会再调
        currentRound++
        // 没接发件箱（记忆整理、库的单独使用）时按原来的规则：只读并发、写串行
        val outbox = request.toolOutbox ?: return executeToolsSequentially(tools)
        val tickets = tools.map { tool ->
            val runs = tool.approvalState == ToolApprovalState.Auto ||
                tool.approvalState == ToolApprovalState.Approved
            val definition = findTool(tool.toolName)
            val args = runCatching { json.parseToJsonElement(tool.input.ifBlank { "{}" }) }.getOrNull()
            val waits = args != null && definition?.waitsForExternalResultForArguments?.invoke(args) == true
            when {
                !runs -> null
                // 等待外部结果的调用不占名额，否则名额会被「等」这件事本身占死；
                // 它本身不写任何东西，所以也不需要和写操作互斥
                waits -> outbox.submit(readOnly = true, lane = request.lane, counts = false)
                else -> outbox.submit(
                    readOnly = definition?.isReadOnly == true,
                    lane = request.lane,
                )
            }
        }
        // 只给真正运行的工具计时；开始时先写一次，界面才能在执行中实时显示耗时
        val runs = tools.map { tool ->
            tool.approvalState == ToolApprovalState.Auto || tool.approvalState == ToolApprovalState.Approved
        }
        val started = Clock.System.now()
        tools.forEachIndexed { index, tool ->
            if (runs[index]) {
                updateTool(tool.toolCallId) { it.copy(startedAt = started, finishedAt = null) }
            }
        }
        // 结果统一回到这里再写回消息：并行执行时不能各自改同一条消息
        val results = coroutineScope {
            tools.mapIndexed { index, tool ->
                async { tool.toolCallId to executeWithTicket(tool, tickets[index]) }
            }.awaitAll()
        }
        val finished = Clock.System.now()
        results.forEach { (toolCallId, output) ->
            updateTool(toolCallId) {
                it.copy(
                    output = output,
                    executionError = it.executionError ||
                        it.approvalState is ToolApprovalState.Denied ||
                        hasToolError(output),
                    finishedAt = if (it.startedAt != null) finished else it.finishedAt,
                )
            }
        }
    }

    private suspend fun executeWithTicket(
        tool: UIMessagePart.Tool,
        ticket: ToolTicket?,
    ): List<UIMessagePart> {
        if (ticket == null) return execute(tool)
        try {
            ticket.awaitStart()
            return execute(tool)
        } finally {
            ticket.finish()
        }
    }

    // 没有发件箱时的旧规则：连续的只读调用并发跑，写操作仍按顺序
    private suspend fun executeToolsSequentially(tools: List<UIMessagePart.Tool>) {
        var index = 0
        while (index < tools.size) {
            if (canRunInParallel(tools[index])) {
                var end = index + 1
                while (end < tools.size && canRunInParallel(tools[end])) end++
                executeParallel(tools.subList(index, end))
                index = end
            } else {
                executeOne(tools[index])
                index++
            }
        }
    }

    private suspend fun executeOne(tool: UIMessagePart.Tool) {
        val runs = tool.approvalState == ToolApprovalState.Auto || tool.approvalState == ToolApprovalState.Approved
        if (runs) updateTool(tool.toolCallId) { it.copy(startedAt = Clock.System.now(), finishedAt = null) }
        val output = execute(tool)
        updateTool(tool.toolCallId) {
            it.copy(
                output = output,
                executionError = it.executionError || it.approvalState is ToolApprovalState.Denied || hasToolError(output),
                finishedAt = if (runs) Clock.System.now() else it.finishedAt,
            )
        }
    }

    private suspend fun executeParallel(group: List<UIMessagePart.Tool>) {
        val started = Clock.System.now()
        group.forEach { tool ->
            updateTool(tool.toolCallId) { it.copy(startedAt = started, finishedAt = null) }
        }
        val results = coroutineScope {
            group.map { tool ->
                async { tool.toolCallId to execute(tool) }
            }.awaitAll()
        }
        val finished = Clock.System.now()
        results.forEach { (toolCallId, output) ->
            updateTool(toolCallId) {
                it.copy(output = output, executionError = it.executionError || hasToolError(output), finishedAt = finished)
            }
        }
    }

    private fun canRunInParallel(tool: UIMessagePart.Tool): Boolean {
        val runs = tool.approvalState == ToolApprovalState.Auto || tool.approvalState == ToolApprovalState.Approved
        if (!runs) return false
        val definition = findTool(tool.toolName) ?: return false
        return definition.isReadOnly
    }

    private suspend fun updateTool(toolCallId: String, transform: (UIMessagePart.Tool) -> UIMessagePart.Tool) {
        val current = checkNotNull(message)
        update(
            current.copy(
                parts = current.parts.map { part ->
                    if (part is UIMessagePart.Tool && part.toolCallId == toolCallId) transform(part) else part
                }
            )
        )
    }

    private suspend fun execute(tool: UIMessagePart.Tool): List<UIMessagePart> =
        when (val state = tool.approvalState) {
            is ToolApprovalState.Denied -> toolFailureOutput(
                "Tool execution denied by user. Reason: ${state.reason.ifBlank { "No reason provided" }}"
            )

            is ToolApprovalState.Answered -> listOf(UIMessagePart.Text(state.answer))
            ToolApprovalState.Auto, ToolApprovalState.Approved -> runTool(tool)
            ToolApprovalState.Pending -> error("Tool ${tool.toolCallId} is still waiting for approval")
        }

    private suspend fun runTool(tool: UIMessagePart.Tool): List<UIMessagePart> {
        return try {
            val definition = findTool(tool.toolName) ?: error("Tool ${tool.toolName} not found")
            val args = runCatching { json.parseToJsonElement(tool.input.ifBlank { "{}" }) }
                .getOrElse { error("Invalid tool arguments JSON for ${tool.toolName}: ${it.message}") }
            // 工具只执行一次，看到的参数里没有框架的 result_selector；完整参数留在 tool.input 里供回放
            val toolArguments = args.withoutResultSelector()
            // 限流：间隔没到就不执行，把一句提示当结果交回去，模型自己等下一轮
            val waitRounds = runCatching { definition.minRoundsForArguments(toolArguments) }.getOrDefault(1)
            val throttled = if (waitRounds > 1) throttleMessage(tool.toolName, waitRounds) else null
            if (throttled != null) {
                listOf(UIMessagePart.Text(throttled))
            } else {
                val execute = if (args.resultSelectorOrNull() != null) {
                    definition.executeWithResultSelector ?: definition.execute
                } else {
                    definition.execute
                }
                execute(toolArguments).ifEmpty { listOf(UIMessagePart.Text(EMPTY_TOOL_OUTPUT)) }
                    .also { lastRunRound[tool.toolName] = currentRound }
            }
        } catch (e: CancellationException) {
            // 取消必须向上传播，否则停止生成会被误报为工具执行错误
            throw e
        } catch (e: Exception) {
            toolFailureOutput(e)
        }
    }

    /**
     * 距上次执行还不够 [minRounds] 轮时返回给模型的提示；够用则返回 null。
     *
     * 只数同一个工具：不同工具之间互不影响，模型可以照常用别的工具往前推。
     */
    private fun throttleMessage(toolName: String, minRounds: Int): String? {
        val last = lastRunRound[toolName] ?: return null
        val waited = currentRound - last
        if (waited >= minRounds) return null
        val remaining = minRounds - waited
        return "Please wait $remaining more round(s) before using this tool ($toolName)."
    }

    private fun findTool(name: String) =
        request.tools.find { it.name == name } ?: request.executorOnlyTools.find { it.name == name }

    private suspend fun update(updated: UIMessage) {
        message = updated
        events.emit(AgentEvent.MessageUpdated(updated))
    }

    // 生成中途的内容只发给调用方，这一步结束前循环内部一直基于原始内容合并
    private suspend fun preview(generating: UIMessage, newPartsFrom: Int) {
        events.emit(AgentEvent.MessageUpdated(hooks.previewStep(generating, newPartsFrom)))
    }

    private suspend fun finish(reason: AgentFinishReason) {
        events.emit(AgentEvent.Finished(checkNotNull(message), reason))
    }
}

private fun UIMessagePart?.isModelsTurn() =
    (this is UIMessagePart.Tool && isExecuted) || this is UIMessagePart.Notice

// 把本步的 usage、费用和生成耗时累加到之前步骤的统计上；接收者只带本步的 usage。
// 流式预览不结算费用，避免每个 chunk 都按规则算一遍；这一步结束时才用最终 usage 入账。
private fun UIMessage.withStepStats(
    stepBase: UIMessage,
    stepTime: Duration,
    params: TextGenerationParams,
    atMillis: Long,
    includeCost: Boolean,
): UIMessage {
    val stepUsage = usage
    val stepCost = if (includeCost && stepUsage != null) {
        params.model.pricing.estimateCost(
            usage = stepUsage,
            unitTokens = params.priceUnitTokens,
            calls = 1,
            context = PriceRuleContext(
                atMillis = atMillis,
                promptTokens = stepUsage.promptTokens.toLong(),
                completionTokens = stepUsage.completionTokens.toLong(),
                cachedTokens = stepUsage.cachedTokens.toLong(),
            ),
        )
    } else {
        null
    }
    return copy(
        usage = stepBase.usage.sum(usage),
        generationTimeMs = (stepBase.generationTimeMs ?: 0L) + stepTime.inWholeMilliseconds,
        // 上下文占用只看最后一次请求，usage 是多步累计值；本步没返回 usage 时沿用之前步骤的
        lastUsage = usage ?: stepBase.lastUsage,
        cost = if (stepCost != null) (stepBase.cost ?: UsageCost()) + stepCost else cost,
        lastCost = stepCost ?: lastCost,
        costTracked = true,
        stepCount = (stepBase.stepCount ?: 0) + 1,
    )
}

private fun now() = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())

/** 输出是否写满配置的输出上限：写满说明是输出上限截断（压缩重试还会截断），不值得恢复 */
private fun UIMessage.wroteToLimit(params: TextGenerationParams): Boolean {
    val maxTokens = params.maxTokens ?: return false
    val completion = lastRequestUsage()?.completionTokens ?: return false
    return completion.toLong() * 10 >= maxTokens.toLong() * 9
}
