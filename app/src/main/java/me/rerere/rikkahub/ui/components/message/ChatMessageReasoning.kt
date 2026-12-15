package me.rerere.rikkahub.ui.components.message

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.UIMessagePart
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Idea01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.ChainOfThoughtStyle
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.AssistantAffectScope
import me.rerere.rikkahub.data.model.replaceRegexes
import me.rerere.rikkahub.ui.components.richtext.MarkdownBlock
import me.rerere.rikkahub.ui.components.richtext.SelectableContent
import me.rerere.rikkahub.ui.components.ui.ChainOfThoughtProgress
import me.rerere.rikkahub.ui.components.ui.ChainOfThoughtScope
import me.rerere.rikkahub.ui.components.ui.LocalChainOfThoughtCollapsed
import me.rerere.rikkahub.ui.components.ui.stepIconTint
import me.rerere.rikkahub.ui.components.ui.stepLabelColor
import me.rerere.rikkahub.ui.components.ui.stepLabelTextStyle
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.modifier.shimmer
import me.rerere.rikkahub.ui.theme.fixedMotionSpec
import me.rerere.rikkahub.ui.theme.motionAnimationsEnabled
import me.rerere.rikkahub.ui.theme.rememberContentTransition
import me.rerere.rikkahub.ui.theme.rememberFixedSpec
import me.rerere.rikkahub.utils.extractLatestThinkingTitle
import me.rerere.rikkahub.utils.extractThinkingSummary
import me.rerere.rikkahub.utils.extractThinkingTitle
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.ZERO
import kotlin.time.DurationUnit

/**
 * 一段思考的展示时长。
 *
 * [running] 是这段思考此刻确实还在写，由这一轮真实的生成状态推出来，不是从数据字段猜的：
 * 进程被杀留下的段没有真实任务在跑，就不会自己在界面上一直涨。
 * 收尾时刻不知道时也返回 0——拿现在减开始会把停机时长一起算进去。
 */
@Composable
private fun rememberReasoningDuration(reasoning: UIMessagePart.Reasoning, running: Boolean): Duration {
    val startedAt = reasoning.createdAt
    val finishedAt = reasoning.finishedAt
    val now by produceState(Clock.System.now(), running) {
        while (running) {
            value = Clock.System.now()
            delay(100)
        }
    }
    return when {
        finishedAt != null -> finishedAt - startedAt
        running -> now - startedAt
        else -> ZERO
    }
}

/**
 * 一段思考的步骤卡。
 *
 * 展开只有一层：内容露不露由外层思考链的展开状态决定（[LocalChainOfThoughtCollapsed]），
 * 这一行自己不再有第二层收放——卡片样式与文本样式都一样，收起就是整组收起。
 *
 * 文本样式生成中的 256dp 可滚窗口由外层 [me.rerere.rikkahub.ui.components.ui.ChainOfThought] 负责，
 * 窗口罩住的是整组步骤，不是单独这一段。
 */
@Composable
fun ChainOfThoughtScope.ChatMessageReasoningStep(
    reasoning: UIMessagePart.Reasoning,
    model: Model?,
    assistant: Assistant?,
    collapsedAdaptiveWidth: Boolean = false,
    // 这条消息是否还在生成：生成都结束了思考还没收尾，说明这一步失败了
    generating: Boolean = false,
    // 这段思考是否还在写：思考停下后模型会接着出正文或调工具，卡片这时就该收成 100%
    streaming: Boolean = generating,
) {
    val loading = reasoning.finishedAt == null
    // 没写完、已经不在生成、也不是正在写的那一段：只能是断在半路
    val failed = loading && !generating && !streaming
    // 只有正在写的那段才画波浪，后面出的正文或工具说明思考已经结束
    val running = loading && streaming
    val settings = LocalSettings.current
    val chainCollapsed = LocalChainOfThoughtCollapsed.current
    val duration = rememberReasoningDuration(reasoning, running)
    val summaryEnabled = settings.displaySetting.showThinkingSummary
    // 只解析一段窗口：流式输出时思考内容每帧都在变长，全文扫一遍太贵。
    // 正在写就取最新写完的短句、标题跟着往下滚；否则回到开头那句当摘要——
    // 断在半路的段也按结束后的样子显示，不再滚动
    val thinkingTitle = remember(reasoning.reasoning, summaryEnabled, running) {
        when {
            !summaryEnabled -> null
            running -> reasoning.reasoning.extractLatestThinkingTitle()
            else -> reasoning.reasoning.extractThinkingSummary()
        }
    }
    // 首句标题关掉后回到原版行为：流式过程中用整行加粗的标题
    val boldTitle = remember(reasoning.reasoning, summaryEnabled) {
        if (summaryEnabled) null else reasoning.reasoning.extractThinkingTitle()
    }
    val showBoldTitle = running && boldTitle != null
    val chatFontFamily = LocalTextStyle.current.fontFamily
    val labelStyle = stepLabelTextStyle.copy(fontFamily = chatFontFamily)
    val labelColor = stepLabelColor()
    val titleState = when {
        thinkingTitle != null -> ReasoningTitleState(ReasoningTitleKind.Summary, thinkingTitle)
        showBoldTitle -> ReasoningTitleState(ReasoningTitleKind.Bold, boldTitle.orEmpty())
        else -> ReasoningTitleState(ReasoningTitleKind.Placeholder)
    }
    val titleTransition = rememberContentTransition()

    ControlledChainOfThoughtStep(
        // 内容露不露只跟整组的展开走，所以这一行恒为展开、且自己不可收放
        expanded = !chainCollapsed,
        onExpandedChange = {},
        expandable = false,
        icon = {
            Icon(
                imageVector = HugeIcons.Idea01,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = stepIconTint(cardTint = MaterialTheme.colorScheme.secondary),
            )
        },
        label = {
            AnimatedContent(
                targetState = titleState,
                contentKey = { it.kind },
                transitionSpec = {
                    titleTransition.using(SizeTransform(clip = false))
                },
                label = "reasoningTitle",
            ) { current ->
                when (current.kind) {
                    ReasoningTitleKind.Summary -> ReasoningTitleRow(
                        title = current.title.orEmpty(),
                        loading = running,
                        style = labelStyle,
                        color = labelColor,
                        showPrefix = style == ChainOfThoughtStyle.CARD,
                    )

                    ReasoningTitleKind.Bold -> ReasoningTitle(
                        title = current.title.orEmpty(),
                        loading = true,
                        style = labelStyle,
                        color = labelColor,
                    )

                    ReasoningTitleKind.Placeholder -> Text(
                        text = stringResource(R.string.deep_thinking),
                        style = labelStyle,
                        color = labelColor,
                        modifier = Modifier.shimmer(isLoading = running),
                    )
                }
            }
        },
        progress = ChainOfThoughtProgress(
            running = running,
            failed = failed,
            label = {
                Text(
                    text = duration.toString(DurationUnit.SECONDS, 1),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = chatFontFamily),
                    color = if (failed) {
                        MaterialTheme.colorScheme.error
                    } else {
                        labelColor
                    },
                    textAlign = TextAlign.End,
                    modifier = Modifier
                        .widthIn(min = 40.dp)
                        .shimmer(isLoading = running),
                )
            },
        ),
        collapsedAdaptiveWidth = collapsedAdaptiveWidth,
        contentVisible = !chainCollapsed,
        content = {
            ReasoningContent(
                reasoning = reasoning,
                assistant = assistant,
                loading = loading,
            )
        },
    )
}

@Composable
private fun ReasoningContent(
    reasoning: UIMessagePart.Reasoning,
    assistant: Assistant?,
    loading: Boolean,
) {
    val fontSizeRatio = LocalSettings.current.displaySetting.fontSizeRatio
    val bodySmall = MaterialTheme.typography.bodySmall
    val reasoningTextStyle = bodySmall.copy(
        fontSize = bodySmall.fontSize * fontSizeRatio,
        lineHeight = bodySmall.lineHeight * fontSizeRatio,
        fontFamily = LocalTextStyle.current.fontFamily,
    )
    val renderedReasoning = remember(reasoning.reasoning, assistant?.regexes) {
        reasoning.reasoning.replaceRegexes(
            assistant = assistant,
            scope = AssistantAffectScope.ASSISTANT,
            visual = true,
        )
    }
    // Markdown 由 BetterText 渲染，要用它自己的选择容器；生成中也可以选择
    SelectableContent {
        MarkdownBlock(
            content = renderedReasoning,
            style = reasoningTextStyle,
            streaming = loading,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 标题滚动切换用多长 */
private const val TITLE_ROLL_MILLIS = 420

private enum class ReasoningTitleKind { Summary, Bold, Placeholder }

private data class ReasoningTitleState(
    val kind: ReasoningTitleKind,
    val title: String? = null,
)

/**
 * 思考卡标题行：卡片样式的「深度思考 · 」这个前缀固定，后面接一段会滚动的短句；
 * 文本样式没有卡片衬底，前缀省掉，只留那句会滚动的摘要。
 */
@Composable
private fun ReasoningTitleRow(
    title: String,
    loading: Boolean,
    style: TextStyle,
    color: Color,
    showPrefix: Boolean,
) {
    val chatFontFamily = LocalTextStyle.current.fontFamily
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (showPrefix) {
            Text(
                text = stringResource(R.string.deep_thinking) + " · ",
                style = style.copy(fontFamily = chatFontFamily),
                color = color,
                maxLines = 1,
                modifier = Modifier.shimmer(isLoading = loading),
            )
        }
        ReasoningTitle(
            title = title,
            loading = loading,
            style = style.copy(fontFamily = chatFontFamily),
            color = color,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

/**
 * 会滚动的标题：换一句时旧句向上滚出、新句从下方滚进来，
 * 像一行字被快速卷过去。
 *
 * 两条文字分开动画：旧句独立于新句的高度，换句过程中宽度变化交给
 * [animateContentSize] 慢慢收放，不会把旧句当场裁掉。
 */
@Composable
private fun ReasoningTitle(
    title: String,
    loading: Boolean,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val travel = with(LocalDensity.current) { 10.dp.toPx() }

    // 正在显示的标题和正在退场的标题分开存；中途又来了新句子就直接换，不排队
    var shown by remember { mutableStateOf(title) }
    var leaving by remember { mutableStateOf<String?>(null) }
    val roll = remember { Animatable(1f) }
    val animationsEnabled = motionAnimationsEnabled()

    LaunchedEffect(title, animationsEnabled) {
        if (title == shown) return@LaunchedEffect
        roll.snapTo(0f)
        leaving = shown
        shown = title
        roll.animateTo(1f, fixedMotionSpec(animationsEnabled, TITLE_ROLL_MILLIS))
        leaving = null
    }

    Box(
        modifier = modifier
            .clipToBounds()
            .animateContentSize(rememberFixedSpec<IntSize>(TITLE_ROLL_MILLIS)),
    ) {
        Text(
            text = shown,
            style = style,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .shimmer(isLoading = loading)
                .graphicsLayer {
                    val progress = roll.value
                    alpha = progress
                    translationY = travel * (1f - progress)
                },
        )
        leaving?.let { old ->
            Box(
                modifier = Modifier.matchParentSize(),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = old,
                    style = style,
                    color = color,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.graphicsLayer {
                        val progress = roll.value
                        alpha = 1f - progress
                        translationY = -travel * progress
                    },
                )
            }
        }
    }
}
