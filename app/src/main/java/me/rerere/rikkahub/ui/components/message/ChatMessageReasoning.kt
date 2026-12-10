package me.rerere.rikkahub.ui.components.message

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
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
import kotlinx.coroutines.isActive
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
import me.rerere.rikkahub.ui.components.ui.stepIconTint
import me.rerere.rikkahub.ui.components.ui.stepLabelColor
import me.rerere.rikkahub.ui.components.ui.stepLabelTextStyle
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.modifier.motionBlurOnToggle
import me.rerere.rikkahub.ui.modifier.rememberMotionBlurSteps
import me.rerere.rikkahub.ui.modifier.shimmer
import me.rerere.rikkahub.ui.theme.fixedMotionSpec
import me.rerere.rikkahub.ui.theme.motionAnimationsEnabled
import me.rerere.rikkahub.ui.theme.rememberFixedSpec
import me.rerere.rikkahub.utils.extractLatestThinkingTitle
import me.rerere.rikkahub.utils.extractThinkingSummary
import me.rerere.rikkahub.utils.extractThinkingTitle
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.ZERO
import kotlin.time.DurationUnit

enum class ReasoningCardState(val expanded: Boolean) {
    Collapsed(false),
    Preview(true),
    Expanded(true),
}

@Stable
private class ReasoningState(
    val scrollState: ScrollState,
    initialDuration: Duration,
) {
    var expandState by mutableStateOf(ReasoningCardState.Collapsed)
    var duration by mutableStateOf(initialDuration)

    fun onExpandedChange(nextExpanded: Boolean, loading: Boolean) {
        expandState = if (loading) {
            if (nextExpanded) ReasoningCardState.Expanded else ReasoningCardState.Preview
        } else {
            if (nextExpanded) ReasoningCardState.Expanded else ReasoningCardState.Collapsed
        }
    }
}

/**
 * [running] 是这段思考此刻确实还在写，由这一轮真实的生成状态推出来，不是从数据字段猜的。
 * 计时只跟它走：进程被杀留下的段没有真实任务在跑，就不会自己在界面上一直涨。
 */
@Composable
private fun rememberReasoningState(
    reasoning: UIMessagePart.Reasoning,
    running: Boolean,
    previewWhileLoading: Boolean,
): ReasoningState {
    val settings = LocalSettings.current
    val loading = reasoning.finishedAt == null
    val scrollState = rememberScrollState()

    val state = remember(reasoning.createdAt) {
        ReasoningState(
            scrollState = scrollState,
            // 断在半路的段猜不出写了多久：收尾时刻不知道，拿现在减开始会把停机时长也算进来
            initialDuration = reasoning.finishedAt?.let { it - reasoning.createdAt }
                ?: if (running) Clock.System.now() - reasoning.createdAt else ZERO
        )
    }

    LaunchedEffect(reasoning.reasoning, loading) {
        if (loading) {
            // 文本样式没有卡片衬底，生成中不自动展开预览；卡片样式保留 100dp 预览窗口
            if (!state.expandState.expanded && settings.displaySetting.showThinkingContent && previewWhileLoading)
                state.expandState = ReasoningCardState.Preview
            // 每来一个 token 就 animateScrollTo 一次，等于在整段思考输出期间
            // 反复重启一条滚动动画，主线程上一直有动画在排队。预览卡只是跟着
            // 最新一行走，直接贴底，不参与动画。
            scrollState.scrollTo(scrollState.maxValue)
        } else {
            if (state.expandState.expanded) {
                state.expandState = if (settings.displaySetting.autoCloseThinking)
                    ReasoningCardState.Collapsed
                else
                    ReasoningCardState.Expanded
            }
        }
    }

    // 只有确实在写的那一段才计时，周期与工具卡的耗时一致
    LaunchedEffect(loading, running) {
        if (loading && running) {
            while (isActive) {
                state.duration = (reasoning.finishedAt ?: Clock.System.now()) - reasoning.createdAt
                delay(100)
            }
        }
    }

    return state
}

@Composable
private fun ReasoningContent(
    reasoning: UIMessagePart.Reasoning,
    assistant: Assistant?,
    expandState: ReasoningCardState,
    scrollState: ScrollState,
    fadeHeight: Float,
    loading: Boolean,
) {
    // 收起时不能把预览窗口当场换回全文：一翻成 Collapsed，高度上限与滚动就没了，
    // 子内容会在收起的头一帧先长回整段思考的高度，外面再从那个高度往下收，
    // 看起来就是一帧硬切。这里让预览几何一直留到下一次真正展开为止，
    // 收起就是从这 100dp 的窗口本身收回卡片头，模糊才能跟着位移一起走。
    var previewLayout by remember { mutableStateOf(expandState == ReasoningCardState.Preview) }
    LaunchedEffect(expandState) {
        if (expandState != ReasoningCardState.Collapsed) {
            previewLayout = expandState == ReasoningCardState.Preview
        }
    }
    val isPreview = previewLayout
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
    Column(
        modifier = Modifier
            .fillMaxWidth()
            // 预览高度与全文高度之间切换也走一次模糊，和折叠按钮的手感一致；
            // 收起本身由外层 MotionExpandCollapse 带模糊，这里不再叠第二层，
            // 只认「预览 ↔ 全文」这一个几何切换
            .motionBlurOnToggle(expandState == ReasoningCardState.Expanded)
            .let { contentModifier ->
                if (isPreview) {
                    contentModifier
                        .graphicsLayer { alpha = 0.99f }
                        .drawWithCache {
                            val brush = Brush.verticalGradient(
                                startY = 0f,
                                endY = size.height,
                                colorStops = arrayOf(
                                    0.0f to Color.Transparent,
                                    (fadeHeight / size.height) to Color.Black,
                                    (1 - fadeHeight / size.height) to Color.Black,
                                    1.0f to Color.Transparent
                                )
                            )
                            onDrawWithContent {
                                drawContent()
                                drawRect(
                                    brush = brush,
                                    size = Size(size.width, size.height),
                                    blendMode = BlendMode.DstIn,
                                )
                            }
                        }
                        .heightIn(max = 100.dp)
                        .verticalScroll(scrollState)
                } else {
                    contentModifier
                }
            }
    ) {
        val reasoningContent = @Composable {
            MarkdownBlock(
                content = renderedReasoning,
                style = reasoningTextStyle,
                streaming = loading,
                modifier = Modifier.fillMaxSize(),
            )
        }
        // Markdown 由 BetterText 渲染，要用它自己的选择容器；生成中也可以选择
        SelectableContent {
            reasoningContent()
        }
    }
}

@Composable
fun ChainOfThoughtScope.ChatMessageReasoningStep(
    reasoning: UIMessagePart.Reasoning,
    model: Model?,
    assistant: Assistant?,
    fadeHeight: Float = 64f,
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
    // 文本样式没有卡片衬底，生成中不自动展开预览；卡片样式保留 100dp 预览窗口
    val previewWhileLoading = style == ChainOfThoughtStyle.CARD
    val state = rememberReasoningState(reasoning, running, previewWhileLoading)
    val settings = LocalSettings.current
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

    ControlledChainOfThoughtStep(
        expanded = state.expandState == ReasoningCardState.Expanded,
        // 正在写且是卡片样式时收起留 100dp 预览，已经断掉的段要和跑完的一样能整段收起
        onExpandedChange = { state.onExpandedChange(it, running && previewWhileLoading) },
        icon = {
            Icon(
                imageVector = HugeIcons.Idea01,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = stepIconTint(cardTint = MaterialTheme.colorScheme.secondary),
            )
        },
        label = {
            when {
                thinkingTitle != null -> ReasoningTitleRow(
                    title = thinkingTitle,
                    loading = running,
                    style = labelStyle,
                    color = labelColor,
                    showPrefix = style == ChainOfThoughtStyle.CARD,
                )

                showBoldTitle -> ReasoningTitle(
                    title = boldTitle!!,
                    loading = true,
                    style = labelStyle,
                    color = labelColor,
                )

                else -> Text(
                    text = stringResource(R.string.deep_thinking),
                    style = labelStyle,
                    color = labelColor,
                    modifier = Modifier.shimmer(isLoading = running),
                )
            }
        },
        progress = ChainOfThoughtProgress(
            running = running,
            failed = failed,
            label = {
                Text(
                    text = state.duration.toString(DurationUnit.SECONDS, 1),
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
        contentVisible = state.expandState != ReasoningCardState.Collapsed,
        content = {
            ReasoningContent(
                reasoning = reasoning,
                assistant = assistant,
                expandState = state.expandState,
                scrollState = state.scrollState,
                fadeHeight = fadeHeight,
                loading = loading,
            )
        },
    )
}

/** 标题滚动切换用多长 */
private const val TITLE_ROLL_MILLIS = 420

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
 * 会滚动的标题：换一句时旧句向上滚出、新句从下方滚进来，两头各带一点模糊，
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
    val blur = rememberMotionBlurSteps(maxRadius = 3.dp, steps = 8)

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
                    renderEffect = blur.at(1f - progress)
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
                        renderEffect = blur.at(progress)
                    },
                )
            }
        }
    }
}
