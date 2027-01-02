package me.rerere.rikkahub.ui.components.message

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEachIndexed
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.mcp.toolDisplayName
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.ui.components.message.tools.ToolUIContext
import me.rerere.rikkahub.ui.components.message.tools.ToolUIRegistry
import me.rerere.rikkahub.ui.modifier.shimmer
import me.rerere.rikkahub.ui.theme.rememberFixedSpec
import me.rerere.rikkahub.utils.extractThinkingTitle
import kotlinx.coroutines.delay
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.DurationUnit
import me.rerere.rikkahub.utils.JsonInstant

internal const val CHART_DISPLAY_TOOL_NAME = "chart_display"

/**
 * 思考步骤类型，用于分组 Reasoning、客户端 Tool、ServerTool 和 Notice
 */
sealed interface ThinkingStep {
    data class ReasoningStep(
        val reasoning: UIMessagePart.Reasoning,
    ) : ThinkingStep

    data class ToolStep(
        val tool: UIMessagePart.Tool,
    ) : ThinkingStep

    data class ServerToolStep(
        val tool: UIMessagePart.ServerTool,
    ) : ThinkingStep

    data class NoticeStep(
        val notice: UIMessagePart.Notice,
    ) : ThinkingStep
}

internal fun summaryPhase(index: Int, step: ThinkingStep?): String = when (step) {
    is ThinkingStep.ReasoningStep ->
        "reasoning:$index:${step.reasoning.createdAt}:${step.reasoning.reasoning.extractThinkingTitle()}"
    is ThinkingStep.ToolStep -> "tool:$index:${step.tool.toolCallId}"
    is ThinkingStep.ServerToolStep -> "server_tool:$index:${step.tool.toolCallId}"
    else -> "finished:$index"
}

private const val SUMMARY_ROLL_MS = 240
private data class SummaryContent(val active: ThinkingStep?, val steps: List<ThinkingStep>)

/**
 * 文本样式下思考链折叠后的一行摘要。
 *
 * 生成中显示正在进行的步骤，带加载动画：思考时显示思考标题和实时计时（没有标题时为"思考了 N 秒"），
 * 运行工具时显示工具标题；
 * 否则汇总思考时长和工具调用次数，例如"思考了 5.2 秒 · 调用了 3 个工具"。
 */
@Composable
fun ThinkingStepsSummary(
    steps: List<ThinkingStep>,
    loading: Boolean,
    modifier: Modifier = Modifier,
    assistant: Assistant? = null,
) {
    val activeStep = steps.lastOrNull()?.takeIf { loading && it.isRunning() }
    // 同一阶段只更新文字。切换时旧状态留给退场行，避免两行同时读到新摘要。
    val frame = key(summaryPhase(steps.lastIndex, activeStep)) {
        rememberUpdatedState(SummaryContent(activeStep, steps))
    }
    val sizeSpec = rememberFixedSpec<IntSize>(SUMMARY_ROLL_MS)
    val slideSpec = rememberFixedSpec<androidx.compose.ui.unit.IntOffset>(SUMMARY_ROLL_MS)
    val fadeSpec = rememberFixedSpec<Float>(SUMMARY_ROLL_MS)
    AnimatedContent(
        targetState = frame,
        contentAlignment = Alignment.CenterStart,
        transitionSpec = {
            (slideInVertically(slideSpec) { it } + fadeIn(fadeSpec))
                .togetherWith(slideOutVertically(slideSpec) { -it } + fadeOut(fadeSpec))
                .using(SizeTransform(clip = true) { _, _ -> sizeSpec })
        },
        modifier = modifier,
        label = "ThinkingSummaryRoll",
    ) { snapshot ->
        val content = snapshot.value
        when (val step = content.active) {
            is ThinkingStep.ReasoningStep -> ActiveReasoningSummary(reasoning = step.reasoning)

            is ThinkingStep.ToolStep -> {
                val tool = step.tool
                SummaryText(
                    text = rememberMcpServer(tool.toolName, assistant)?.toolDisplayName(tool.toolName)
                        ?: ToolUIRegistry.resolve(tool.toolName).title(
                            ToolUIContext(tool = tool, arguments = tool.inputAsJson(), content = null, loading = true)
                        ),
                    loading = true,
                )
            }

            is ThinkingStep.ServerToolStep -> SummaryText(
                text = stringResource(R.string.chat_message_tool_call_generic, step.tool.toolName),
                loading = true,
            )

            else -> SummaryText(text = finishedSummary(content.steps), loading = false)
        }
    }
}

@Composable
private fun SummaryText(text: String, loading: Boolean) {
    Text(
        text = text,
        style = summaryTextStyle(),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.shimmer(isLoading = loading),
    )
}

/** 正在思考：有思考标题时显示"标题 3.2s"，否则显示"思考了 3.2 秒"，计时实时刷新 */
@Composable
private fun ActiveReasoningSummary(
    reasoning: UIMessagePart.Reasoning,
    modifier: Modifier = Modifier,
) {
    val duration by produceState(Clock.System.now() - reasoning.createdAt, reasoning.createdAt) {
        while (true) {
            value = Clock.System.now() - reasoning.createdAt
            delay(100)
        }
    }
    val title = reasoning.reasoning.extractThinkingTitle()
    val textStyle = summaryTextStyle()
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = modifier.shimmer(isLoading = true),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title ?: stringResource(
                R.string.deep_thinking_seconds,
                duration.toDouble(DurationUnit.SECONDS).toFloat()
            ),
            style = textStyle,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        // 标题可能很长，计时单独放一个 Text，不会被省略号截掉
        if (title != null) {
            Text(
                text = duration.toString(DurationUnit.SECONDS, 1),
                style = textStyle,
                color = color,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun summaryTextStyle(): TextStyle =
    MaterialTheme.typography.bodyMedium.copy(fontFamily = LocalTextStyle.current.fontFamily)

@Composable
private fun finishedSummary(steps: List<ThinkingStep>): String {
    val thinkingDuration = steps.fold(Duration.ZERO) { acc, step ->
        val reasoning = (step as? ThinkingStep.ReasoningStep)?.reasoning ?: return@fold acc
        val finishedAt = reasoning.finishedAt ?: return@fold acc
        acc + (finishedAt - reasoning.createdAt)
    }
    val hasReasoning = steps.any { it is ThinkingStep.ReasoningStep }
    val toolCount = steps.count { it is ThinkingStep.ToolStep || it is ThinkingStep.ServerToolStep }

    val parts = buildList {
        if (hasReasoning) {
            add(
                stringResource(
                    R.string.deep_thinking_seconds,
                    thinkingDuration.toDouble(DurationUnit.SECONDS).toFloat()
                )
            )
        }
        // 文案写成"Tools used: N"这种与单复数无关的形式，不用 plurals
        if (toolCount > 0) {
            add(stringResource(R.string.chain_of_thought_summary_tools, toolCount))
        }
    }
    return parts.joinToString(" · ").ifEmpty {
        stringResource(R.string.chain_of_thought_summary_steps, steps.size)
    }
}

/** 步骤是否还在进行中；等待审批的工具不算，它会单独显示出来 */
private fun ThinkingStep.isRunning(): Boolean = when (this) {
    is ThinkingStep.ReasoningStep -> reasoning.finishedAt == null
    is ThinkingStep.ToolStep -> !tool.isExecuted && !tool.isPending
    is ThinkingStep.ServerToolStep -> !tool.isFinished
    is ThinkingStep.NoticeStep -> false
}

/**
 * 消息部分块类型，用于保持渲染顺序
 */
sealed interface MessagePartBlock {
    data class ThinkingBlock(val steps: List<ThinkingStep>) : MessagePartBlock
    data class ContentBlock(val part: UIMessagePart, val index: Int) : MessagePartBlock

    /** 成功执行的 chart_display 工具调用, 在正文中以图表卡片展示 */
    data class ChartBlock(val tool: UIMessagePart.Tool, val index: Int) : MessagePartBlock
}

/**
 * 将 parts 分组成 ThinkingBlock 和 ContentBlock
 * 连续的 Reasoning、客户端 Tool、ServerTool 和 Notice 会被分组到一个 ThinkingBlock 中
 * 成功执行的 chart_display 原地替换为 ChartBlock (会切断所在的 ThinkingBlock);
 * 生成中或失败的调用仍作为普通 ToolStep 展示
 */
fun List<UIMessagePart>.groupMessageParts(): List<MessagePartBlock> {
    val result = mutableListOf<MessagePartBlock>()
    var currentThinkingSteps = mutableListOf<ThinkingStep>()

    fun flushThinkingSteps() {
        if (currentThinkingSteps.isNotEmpty()) {
            result.add(MessagePartBlock.ThinkingBlock(currentThinkingSteps.toList()))
            currentThinkingSteps = mutableListOf()
        }
    }

    this.fastForEachIndexed { index, part ->
        when (part) {
            is UIMessagePart.Reasoning -> {
                currentThinkingSteps.add(ThinkingStep.ReasoningStep(part))
            }

            is UIMessagePart.Tool -> {
                if (part.isSuccessfulChartDisplay()) {
                    flushThinkingSteps()
                    result.add(MessagePartBlock.ChartBlock(part, index))
                } else {
                    currentThinkingSteps.add(ThinkingStep.ToolStep(part))
                }
            }

            is UIMessagePart.ServerTool -> {
                currentThinkingSteps.add(ThinkingStep.ServerToolStep(part))
            }

            is UIMessagePart.Notice -> {
                currentThinkingSteps.add(ThinkingStep.NoticeStep(part))
            }

            // 只承载 thoughtSignature 等元数据的空文本不显示，也不打断思考块。
            // 判空用 isBlank：流式时先建出来的 Text 里可能已经有一个换行，
            // 那种块同样不该把一条思考链切成两张卡片
            is UIMessagePart.Text if part.text.isBlank() -> Unit

            else -> {
                flushThinkingSteps()
                result.add(MessagePartBlock.ContentBlock(part, index))
            }
        }
    }
    flushThinkingSteps()
    return result
}

private fun UIMessagePart.Tool.isSuccessfulChartDisplay(): Boolean {
    if (toolName != CHART_DISPLAY_TOOL_NAME || !isExecuted) return false
    val outputText = output.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
    val result = runCatching { JsonInstant.parseToJsonElement(outputText) }.getOrNull() as? JsonObject
    return (result?.get("success") as? JsonPrimitive)?.booleanOrNull == true
}

/**
 * 相邻的思考块合成一块。
 *
 * 两段思考之间夹着一条空白文本（流式时先建出来、字还没到的 Text）时，分组会把它们切成两块，
 * 渲染出来就是两张卡片，中间还多出一段消息间距。合并之后整条思考链始终是一张卡片。
 */
fun List<MessagePartBlock>.mergeAdjacentThinkingBlocks(): List<MessagePartBlock> {
    if (size < 2) return this
    val merged = ArrayList<MessagePartBlock>(size)
    for (block in this) {
        val last = merged.lastOrNull()
        if (block is MessagePartBlock.ThinkingBlock && last is MessagePartBlock.ThinkingBlock) {
            merged[merged.lastIndex] = MessagePartBlock.ThinkingBlock(last.steps + block.steps)
        } else {
            merged.add(block)
        }
    }
    return merged
}
