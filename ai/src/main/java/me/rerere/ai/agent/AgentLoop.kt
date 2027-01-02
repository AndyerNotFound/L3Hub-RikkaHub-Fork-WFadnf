package me.rerere.ai.agent

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.ToolInboxMode
import me.rerere.ai.core.sum
import me.rerere.ai.provider.PriceRuleContext
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.provider.UsageCost
import me.rerere.ai.provider.estimateCost
import me.rerere.ai.ui.InvalidToolCallIdentityException
import me.rerere.ai.ui.StreamChunkHandler
import me.rerere.ai.ui.ToolCallLocation
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.finishReasoning
import me.rerere.ai.ui.hasToolError
import me.rerere.ai.ui.isTruncatedOutput
import me.rerere.ai.ui.projectToolResultsForModel
import me.rerere.ai.ui.requireUniqueToolCallIds
import me.rerere.ai.ui.toolFailureOutput
import me.rerere.ai.ui.updateToolAt
import me.rerere.ai.util.json
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Instant
import kotlin.time.TimeMark
import kotlin.time.TimeSource

// 完成状态单独保存；无正文时仍给 provider 一个可回放的文本回执。
private const val EMPTY_TOOL_OUTPUT = "(no output)"

private data class PendingTool(val location: ToolCallLocation, val tool: UIMessagePart.Tool) {
    val partIndex: Int get() = location.partIndex
}

private data class CompletedTool(
    val invocation: PendingTool,
    val output: List<UIMessagePart>,
    val finishedAt: Instant,
)

private class StreamChunkHandlingException(override val cause: Throwable) : RuntimeException(cause)

// Only handler-origin identity errors use this tag; downstream collector failures must never cause another emit.
private class InvalidStreamToolCall(val identityError: InvalidToolCallIdentityException) : RuntimeException(identityError)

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
            current?.let { requireUniqueToolCallIds(it.parts) }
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

    // 新的工具调用按定义判断是否需要审批，先交给 hooks 审核，没有放行的标为 Pending；返回仍在等待审批的调用
    private suspend fun requestApprovals(current: UIMessage): Set<String> {
        val undecided = current.getTools().filter { tool ->
            !tool.isExecuted && tool.approvalState == ToolApprovalState.Auto &&
                requiresApproval(tool)
        }
        if (undecided.isNotEmpty()) {
            val reviewable = undecided.filter { findTool(it.toolName)?.requiresUserInput == false }
            val reviews = if (reviewable.isEmpty()) {
                emptyMap()
            } else {
                events.emit(AgentEvent.ReviewingApprovals)
                hooks.reviewApprovals(current, reviewable)
            }
            update(
                current.copy(
                    parts = current.parts.map { part ->
                        if (part !is UIMessagePart.Tool || part !in undecided) return@map part
                        val review = reviews[part.toolCallId]?.takeIf { part in reviewable }
                        part.copy(
                            approvalState = if (review?.approved == true) {
                                ToolApprovalState.AutoApproved(review.reason)
                            } else {
                                ToolApprovalState.Pending(review?.reason.orEmpty())
                            }
                        )
                    }
                )
            )
        }
        return checkNotNull(message).getTools().filter { it.isPending }.mapTo(LinkedHashSet()) { it.toolCallId }
    }

    // 审批回调可能是工具作者写的任意代码，抛异常时按需要审批处理，不能让它中断整轮生成
    private fun requiresApproval(part: UIMessagePart.Tool): Boolean = runCatching {
        findTool(part.toolName)?.needsApproval?.invoke(part.inputAsJson()) == true
    }.getOrDefault(true)

    private suspend fun generateStep(): Boolean {
        appendPendingParts()
        val current = message
        val step = hooks.prepareStep(if (current == null) history else history + current)
        val modelMessages = projectToolResultsForModel(
            messages = step.messages,
            tools = request.tools + request.executorOnlyTools,
            includeDetails = true,
        )
        val params = step.params.copy(tools = request.tools)
        val base = current?.let { it.copy(modelId = it.modelId ?: params.model.id) }
            ?: UIMessage(
                role = MessageRole.ASSISTANT,
                parts = emptyList(),
                modelId = params.model.id,
            )
        val stepAtMillis = System.currentTimeMillis()
        val output = if (request.stream) {
            stream(modelMessages, params, base, stepAtMillis)
        } else {
            generate(modelMessages, params, base, stepAtMillis)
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
        val stepStart = base.copy(usage = null, generationTimeMs = null, firstTokenTimeMs = null)
        return try {
            withRetry(request.retry, onRetry = { events.emit(AgentEvent.Retrying(it)) }) {
                // 每次重试都从本步开始时的消息重新合并，不会把重试的响应接在已经展示的半截回复后面；
                // 各次尝试共用同一个消息 id，调用方直接覆盖即可。
                val handler = StreamChunkHandler(params.model)
                var attempt = stepStart
                var firstChunk: TimeMark? = null
                // 首 token 延迟按每次尝试重新计时；重试的等待不算进这次请求的 TTFT
                val requestMark = TimeSource.Monotonic.markNow()
                var firstTokenTime: Duration? = null
                // 回归 RikkaHub 原版节奏：逐 chunk 落帧，正文随每个 chunk 平滑增长，
                // 气泡高度逐 token 变化，不出现一批文本突然跳出来的卡顿与硬过渡
                request.provider.streamText(request.providerSetting, messages, params).collect { chunk ->
                    try {
                        val mark = firstChunk ?: TimeSource.Monotonic.markNow().also {
                            firstChunk = it
                            firstTokenTime = requestMark.elapsedNow()
                        }
                        attempt = try {
                            handler.handle(listOf(attempt), chunk).single()
                        } catch (e: InvalidToolCallIdentityException) {
                            throw InvalidStreamToolCall(e)
                        }
                        preview(
                            attempt.withStepStats(
                                stepBase = base,
                                stepTime = mark.elapsedNow(),
                                params = params,
                                atMillis = atMillis,
                                includeCost = false,
                                firstTokenTime = firstTokenTime,
                            ),
                            newPartsFrom = base.parts.size,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: InvalidStreamToolCall) {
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
                        firstTokenTime = firstTokenTime,
                    ),
                    handler.finishReason,
                )
            }
        } catch (e: InvalidStreamToolCall) {
            request.toolResultCheckpoint?.rejectToolCallAttempt(base)
            update(base)
            throw e.identityError
        } catch (e: InvalidToolCallIdentityException) {
            // Decoder failures may follow valid-looking previews. Discard this failed response's calls,
            // including when flowOn drops the rollback frame during cancellation.
            request.toolResultCheckpoint?.rejectToolCallAttempt(base)
            update(base)
            throw e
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
    // 等待型工具不占名额，否则上限调到 1 时会把自己等死。
    private suspend fun executeTools() {
        val current = checkNotNull(message)
        val tools = current.parts.mapIndexedNotNull { index, part ->
            (part as? UIMessagePart.Tool)?.takeUnless { it.isExecuted }?.let {
                PendingTool(ToolCallLocation(current.id, index), it)
            }
        }
        if (tools.isEmpty()) return
        // 一批工具算一轮：限流按这个粒度数，模型等下一轮才有机会再调
        currentRound++
        // 没接发件箱（记忆整理、库的单独使用）时按原来的规则：只读并发、写串行
        val outbox = request.toolOutbox
        val blockInbox = request.blockToolInbox
        if (outbox == null && blockInbox == null) return executeToolsSequentially(tools)
        var inboxLease: AutoCloseable? = null
        // 从第一个 submit 起就受 finally 保护，包括参数回调和启动计时事件抛错的窗口。
        val tickets = mutableMapOf<Int, ToolTicket>()
        val failures = mutableMapOf<Int, List<UIMessagePart>>()
        try {
            tools.forEach { invocation ->
                currentCoroutineContext().ensureActive()
                val tool = invocation.tool
                if (!tool.runs) return@forEach
                val definition = findTool(tool.toolName)
                val args = runCatching { json.parseToJsonElement(tool.input.ifBlank { "{}" }) }.getOrNull()
                val waits = try {
                    // 在启动任何协程之前占用，避免混合批次中先完成的旁路结果抢在手动读取前被取走。
                    if (blockInbox != null && args != null && definition != null &&
                        definition.inboxModeForArguments(args) == ToolInboxMode.BLOCKING && inboxLease == null
                    ) {
                        inboxLease = blockInbox()
                    }
                    outbox != null && args != null && definition?.waitsForExternalResultForArguments?.invoke(args) == true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // 分类失败不擅自执行，也不能中断同批其他工具或遗留已注册票据。
                    failures[invocation.partIndex] = toolFailureOutput(e)
                    return@forEach
                }
                currentCoroutineContext().ensureActive()
                if (outbox == null) return@forEach
                tickets[invocation.partIndex] = outbox.submit(
                    readOnly = definition?.isReadOnly == true,
                    counts = !waits,
                )
            }
            if (outbox == null) {
                for (invocation in tools) {
                    val failure = failures[invocation.partIndex] ?: continue
                    commitToolResult(CompletedTool(invocation, failure, Clock.System.now()))
                    events.emit(AgentEvent.MessageUpdated(checkNotNull(message)))
                }
                return executeToolsSequentially(tools.filterNot { it.partIndex in failures })
            }
            val started = Clock.System.now()
            tools.forEach { invocation ->
                if (invocation.partIndex in tickets) {
                    updateTool(invocation) { it.copy(startedAt = started, finishedAt = null) }
                }
            }
            collectToolResults(tools, tickets, failures)
        } finally {
            // 也覆盖尚未启动的协程；finish/cancel 幂等，允许这里重复归还已完成票据。
            try {
                withContext(NonCancellable) { tickets.values.forEach { it.cancel() } }
            } finally {
                inboxLease?.close()
            }
        }
    }

    /** 并发协程只交结果，唯一收集器按完成顺序更新消息；队列最多一条结果/调用。 */
    private suspend fun collectToolResults(
        tools: List<PendingTool>,
        tickets: Map<Int, ToolTicket> = emptyMap(),
        failures: Map<Int, List<UIMessagePart>> = emptyMap(),
    ) {
        // receive 的 prompt cancellation 可能丢弃刚取出的元素，因此 Channel 只负责通知顺序，
        // 未提交结果另存；子协程结束后仍能由唯一收集器完整收回。
        val pending = java.util.concurrent.ConcurrentHashMap<Int, CompletedTool>()
        val completed = Channel<Int>(Channel.UNLIMITED)
        try {
            coroutineScope {
                tools.forEach { invocation ->
                    launch(invocation.location) {
                        val ticket = tickets[invocation.partIndex]
                        try {
                            ticket?.awaitStart()
                            val output = failures[invocation.partIndex] ?: execute(invocation.tool)
                            // 不挂起：工具已返回就先收妥回执，再释放票据，避免取消落在二者之间。
                            pending[invocation.partIndex] = CompletedTool(invocation, output, Clock.System.now())
                            completed.trySend(invocation.partIndex).getOrThrow()
                        } catch (e: CancellationException) {
                            // launch 的单独取消不会自动取消父 scope；显式传播，否则收集器会永远等结果。
                            this@coroutineScope.cancel(e)
                            throw e
                        } finally {
                            withContext(NonCancellable) { ticket?.finish() }
                        }
                    }
                }
                repeat(tools.size) {
                    commitToolResult(checkNotNull(pending.remove(completed.receive())))
                    events.emit(AgentEvent.MessageUpdated(checkNotNull(message)))
                }
            }
        } finally {
            // coroutineScope 已等待子协程结束；取消时仍能收回它们已交付的结果。
            // 此处不 emit，避免违反 Flow 的上下文和异常透明性；宿主从检查点恢复。
            pending.values.forEach(::commitToolResult)
            pending.clear()
            completed.close()
        }
    }

    // 没有发件箱时的旧规则：连续的只读调用并发跑，写操作仍按顺序
    private suspend fun executeToolsSequentially(tools: List<PendingTool>) {
        var index = 0
        while (index < tools.size) {
            if (canRunInParallel(tools[index].tool)) {
                var end = index + 1
                while (end < tools.size && canRunInParallel(tools[end].tool)) end++
                executeParallel(tools.subList(index, end))
                index = end
            } else {
                executeOne(tools[index])
                index++
            }
        }
    }

    private suspend fun executeOne(invocation: PendingTool) {
        if (invocation.tool.runs) {
            updateTool(invocation) { it.copy(startedAt = Clock.System.now(), finishedAt = null) }
        }
        val output = withContext(invocation.location) { execute(invocation.tool) }
        commitToolResult(CompletedTool(invocation, output, Clock.System.now()))
        events.emit(AgentEvent.MessageUpdated(checkNotNull(message)))
    }

    private suspend fun executeParallel(group: List<PendingTool>) {
        val started = Clock.System.now()
        group.forEach { invocation ->
            updateTool(invocation) { it.copy(startedAt = started, finishedAt = null) }
        }
        collectToolResults(group)
    }

    private val UIMessagePart.Tool.runs: Boolean
        get() = approvalState == ToolApprovalState.Auto || approvalState == ToolApprovalState.Approved ||
            approvalState is ToolApprovalState.AutoApproved

    private fun canRunInParallel(tool: UIMessagePart.Tool): Boolean {
        val runs = tool.approvalState == ToolApprovalState.Auto || tool.approvalState == ToolApprovalState.Approved ||
            tool.approvalState is ToolApprovalState.AutoApproved
        if (!runs) return false
        val definition = findTool(tool.toolName) ?: return false
        return definition.isReadOnly
    }

    private fun replaceTool(invocation: PendingTool, transform: (UIMessagePart.Tool) -> UIMessagePart.Tool): UIMessage {
        val current = checkNotNull(message)
        return checkNotNull(current.updateToolAt(invocation.location) { part ->
            check(part.toolCallId == invocation.tool.toolCallId &&
                part.toolName == invocation.tool.toolName && part.input == invocation.tool.input) {
                "Tool invocation at local location has changed"
            }
            transform(part)
        }) { "Tool invocation local location is stale" }
    }

    private suspend fun updateTool(invocation: PendingTool, transform: (UIMessagePart.Tool) -> UIMessagePart.Tool) {
        update(replaceTool(invocation, transform))
    }

    private fun commitToolResult(result: CompletedTool) {
        val updated = replaceTool(result.invocation) {
            it.copy(
                output = result.output,
                executionCompleted = true,
                executionError = it.executionError || it.approvalState is ToolApprovalState.Denied ||
                    hasToolError(result.output),
                finishedAt = if (it.startedAt != null) result.finishedAt else it.finishedAt,
            )
        }
        message = updated
        request.toolResultCheckpoint?.record(updated)
    }

    private suspend fun execute(tool: UIMessagePart.Tool): List<UIMessagePart> =
        when (val state = tool.approvalState) {
            is ToolApprovalState.Denied -> toolFailureOutput(
                "Tool execution denied by user. Reason: ${state.reason.ifBlank { "No reason provided" }}"
            )

            is ToolApprovalState.Answered -> listOf(UIMessagePart.Text(state.answer))
            ToolApprovalState.Auto, ToolApprovalState.Approved, is ToolApprovalState.AutoApproved -> runTool(tool)
            is ToolApprovalState.Pending -> error("Tool ${tool.toolCallId} is still waiting for approval")
        }

    private suspend fun runTool(tool: UIMessagePart.Tool): List<UIMessagePart> {
        return try {
            val definition = findTool(tool.toolName) ?: error("Tool ${tool.toolName} not found")
            val args = runCatching { json.parseToJsonElement(tool.input.ifBlank { "{}" }) }
                .getOrElse { error("Invalid tool arguments JSON for ${tool.toolName}: ${it.message}") }
            // 限流：间隔没到就不执行，把一句提示当结果交回去，模型自己等下一轮
            // 回调失败由下方统一隔离；不能吞掉取消后仍然进入有副作用的执行入口。
            val waitRounds = definition.minRoundsForArguments(args)
            val throttled = if (waitRounds > 1) throttleMessage(tool.toolName, waitRounds) else null
            if (throttled != null) {
                listOf(UIMessagePart.Text(throttled))
            } else {
                definition.execute(args).ifEmpty { listOf(UIMessagePart.Text(EMPTY_TOOL_OUTPUT)) }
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
        requireUniqueToolCallIds(updated.parts)
        message = updated
        events.emit(AgentEvent.MessageUpdated(updated))
    }

    // 生成中途的内容只发给调用方，这一步结束前循环内部一直基于原始内容合并
    private suspend fun preview(generating: UIMessage, newPartsFrom: Int) {
        val preview = hooks.previewStep(generating, newPartsFrom)
        requireUniqueToolCallIds(preview.parts)
        events.emit(AgentEvent.MessageUpdated(preview))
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
    firstTokenTime: Duration? = null,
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
    val stepMillis = stepTime.inWholeMilliseconds
    val stepCompletion = stepUsage?.completionTokens?.takeIf { it > 0 }
    val hasRateSample = stepCompletion != null && stepMillis > 0
    val stepTps = if (hasRateSample) stepCompletion!! * 1000.0 / stepMillis else null
    val stepTpot = if (hasRateSample) stepMillis.toDouble() / stepCompletion!! else null
    val rateCount = stepBase.stepRateCount ?: 0
    val ttftSteps = stepBase.firstTokenSteps ?: 0
    return copy(
        usage = stepBase.usage.sum(usage),
        generationTimeMs = (stepBase.generationTimeMs ?: 0L) + stepMillis,
        firstTokenTimeMs = firstTokenTime?.let { (stepBase.firstTokenTimeMs ?: 0L) + it.inWholeMilliseconds }
            ?: stepBase.firstTokenTimeMs,
        firstTokenSteps = if (firstTokenTime != null) ttftSteps + 1 else stepBase.firstTokenSteps,
        stepTpsSum = if (stepTps != null) {
            (stepBase.stepTpsSum ?: 0.0) + stepTps
        } else {
            stepBase.stepTpsSum
        },
        stepTpotSum = if (stepTpot != null) {
            (stepBase.stepTpotSum ?: 0.0) + stepTpot
        } else {
            stepBase.stepTpotSum
        },
        stepRateCount = if (stepTps != null) rateCount + 1 else stepBase.stepRateCount,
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
