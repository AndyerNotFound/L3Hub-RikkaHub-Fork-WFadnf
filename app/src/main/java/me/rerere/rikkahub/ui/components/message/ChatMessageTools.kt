package me.rerere.rikkahub.ui.components.message

import android.content.res.Configuration

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import me.rerere.ai.ui.ServerToolStatus
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessagePart
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.BubbleChatQuestion
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Notification01
import me.rerere.hugeicons.stroke.Tick01
import me.rerere.hugeicons.stroke.Tools
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.guidanceText
import me.rerere.rikkahub.data.ai.todoReminderText
import me.rerere.rikkahub.data.ai.tools.local.ASK_USER_TOOL_NAME
import me.rerere.rikkahub.data.ai.tools.toolCallTimeout
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.ui.components.message.tools.ToolUIContext
import me.rerere.rikkahub.ui.components.message.tools.ToolUIRegistry
import me.rerere.rikkahub.ui.components.message.tools.ToolUIRenderer
import me.rerere.rikkahub.ui.components.richtext.ZoomableAsyncImage
import me.rerere.rikkahub.ui.components.ui.ChainOfThoughtHeaderUnit
import me.rerere.rikkahub.ui.components.ui.ChainOfThoughtProgress
import me.rerere.rikkahub.ui.components.ui.ChainOfThoughtScope
import me.rerere.rikkahub.ui.components.ui.ChainOfThoughtStep
import me.rerere.rikkahub.ui.components.ui.shadow.FilledTonalButton
import me.rerere.rikkahub.ui.components.ui.shadow.FilledTonalIconButton
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.modifier.shimmer
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberSlideSpec
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.rikkahub.utils.JsonInstant
import me.rerere.ui.components.AnimatedAlertDialog
import me.rerere.ui.components.DotLoading
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.DurationUnit

/**
 * 服务端工具步骤（Compose 思维链版）。
 *
 * 聊天列表已换原生卡（见 [ServerToolStepHeaderUnit]），导出预览
 * （ConversationExport）仍走 Compose 思维链，连线与折叠由那边负责。
 */
@Composable
fun ChainOfThoughtScope.ChatMessageServerToolStep(tool: UIMessagePart.ServerTool) {
    val loading = !tool.isFinished
    val failed = tool.status == ServerToolStatus.FAILED
    // 图标在「运行中 / 已结束」间切换：旧的向下滑走、新的从下方滑入，fade+scale 一起收，
    // 进出共用同一组曲线（ImageToolbox 的 FancyTransitionEasing），同参同档
    val iconSlideSpec = rememberSlideSpec<IntOffset>()
    val iconScaleSpec = rememberSlideSpec<Float>()
    val iconFadeSpec = rememberEffectsSpec<Float>()
    ChainOfThoughtStep(
        icon = {
            AnimatedContent(
                targetState = loading,
                transitionSpec = {
                    (slideInVertically(iconSlideSpec) { it / 2 } +
                        fadeIn(iconFadeSpec) +
                        scaleIn(iconScaleSpec, initialScale = 0.6f)) togetherWith
                        (slideOutVertically(iconSlideSpec) { it / 2 } +
                            fadeOut(iconFadeSpec) +
                            scaleOut(iconScaleSpec, targetScale = 0.6f))
                },
                label = "toolStatusIcon",
            ) { isRunning ->
                if (isRunning) {
                    DotLoading(size = 10.dp)
                } else {
                    Icon(
                        imageVector = HugeIcons.Tools,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = LocalContentColor.current.copy(alpha = 0.7f),
                    )
                }
            }
        },
        label = {
            Text(
                text = stringResource(R.string.chat_message_tool_call_generic, tool.toolName),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.shimmer(isLoading = loading),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        // 服务端工具拿不到耗时和超时预算，只画状态：进行中滚动、成功填满、失败转错误色归零
        progress = ChainOfThoughtProgress(
            running = loading,
            failed = failed,
        ),
    )
}

/**
 * 服务端工具步骤的头部槽单元（原生思维链卡用）。
 *
 * 服务端工具拿不到耗时和超时预算，只画状态：进行中滚动、成功填满、失败转错误色归零。
 */
@Composable
internal fun ServerToolStepHeaderUnit(tool: UIMessagePart.ServerTool) {
    val loading = !tool.isFinished
    val failed = tool.status == ServerToolStatus.FAILED
    // 图标在「运行中 / 已结束」间切换：旧的向下滑走、新的从下方滑入，fade+scale 一起收，
    // 进出共用同一组曲线（ImageToolbox 的 FancyTransitionEasing），同参同档
    val iconSlideSpec = rememberSlideSpec<IntOffset>()
    val iconScaleSpec = rememberSlideSpec<Float>()
    val iconFadeSpec = rememberEffectsSpec<Float>()

    ChainOfThoughtHeaderUnit(
        icon = {
            AnimatedContent(
                targetState = loading,
                transitionSpec = {
                    (slideInVertically(iconSlideSpec) { it / 2 } +
                        fadeIn(iconFadeSpec) +
                        scaleIn(iconScaleSpec, initialScale = 0.6f)) togetherWith
                        (slideOutVertically(iconSlideSpec) { it / 2 } +
                            fadeOut(iconFadeSpec) +
                            scaleOut(iconScaleSpec, targetScale = 0.6f))
                },
                label = "toolStatusIcon",
            ) { isRunning ->
                if (isRunning) {
                    DotLoading(size = 10.dp)
                } else {
                    Icon(
                        imageVector = HugeIcons.Tools,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = LocalContentColor.current.copy(alpha = 0.7f),
                    )
                }
            }
        },
        label = {
            Text(
                text = stringResource(R.string.chat_message_tool_call_generic, tool.toolName),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.shimmer(isLoading = loading),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        progress = ChainOfThoughtProgress(
            running = loading,
            failed = failed,
        ),
    )
}

/** 通知 / 引导 / 任务清单这类纯文本步骤共用的头部槽单元。 */
@Composable
internal fun SimpleStepHeaderUnit(
    icon: @Composable () -> Unit,
    title: String,
    expanded: State<Boolean>,
) {
    ChainOfThoughtHeaderUnit(
        icon = icon,
        label = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.secondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        expanded = expanded,
    )
}

/** 通知 / 引导 / 任务清单这类纯文本步骤的内容槽单元。 */
@Composable
internal fun SimpleStepContentUnit(text: String, monospace: Boolean = false) {
    Text(
        text = text,
        style = if (monospace) {
            MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
        } else {
            MaterialTheme.typography.bodySmall
        },
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** 通知类步骤的默认图标（发给模型的运行时通知）。 */
@Composable
internal fun NoticeStepIcon() {
    Icon(
        imageVector = HugeIcons.Notification01,
        contentDescription = null,
        modifier = Modifier.size(16.dp),
        tint = LocalContentColor.current.copy(alpha = 0.7f),
    )
}

/** 任务清单提醒步骤的图标。 */
@Composable
internal fun TodoReminderStepIcon() {
    Icon(
        imageVector = HugeIcons.Tick01,
        contentDescription = null,
        modifier = Modifier.size(16.dp),
        tint = LocalContentColor.current.copy(alpha = 0.7f),
    )
}

/**
 * ask_user 步骤的头部槽单元：问答标题，待回答时是交互入口。
 */
@Composable
internal fun AskUserStepHeaderUnit(
    tool: UIMessagePart.Tool,
    loading: Boolean,
    expanded: State<Boolean>,
) {
    val questions = remember(tool) { tool.parseAskUserQuestions() }
    val firstQuestion = questions.firstOrNull()?.question ?: "..."

    // 图标在「待回答 / 已结束」间切换：旧的向下滑走、新的从下方滑入，fade+scale 一起收，
    // 进出共用同一组曲线（ImageToolbox 的 FancyTransitionEasing），同参同档
    val iconSlideSpec = rememberSlideSpec<IntOffset>()
    val iconScaleSpec = rememberSlideSpec<Float>()
    val iconFadeSpec = rememberEffectsSpec<Float>()

    ChainOfThoughtHeaderUnit(
        icon = {
            AnimatedContent(
                targetState = loading,
                transitionSpec = {
                    (slideInVertically(iconSlideSpec) { it / 2 } +
                        fadeIn(iconFadeSpec) +
                        scaleIn(iconScaleSpec, initialScale = 0.6f)) togetherWith
                        (slideOutVertically(iconSlideSpec) { it / 2 } +
                            fadeOut(iconFadeSpec) +
                            scaleOut(iconScaleSpec, targetScale = 0.6f))
                },
                label = "toolStatusIcon",
            ) { isRunning ->
                if (isRunning) {
                    DotLoading(size = 10.dp)
                } else {
                    Icon(
                        imageVector = HugeIcons.BubbleChatQuestion,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = LocalContentColor.current.copy(alpha = 0.7f)
                    )
                }
            }
        },
        label = {
            Text(
                text = if (questions.size <= 1) firstQuestion else stringResource(
                    R.string.chat_message_tool_ask_questions,
                    questions.size
                ),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.shimmer(isLoading = loading),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        expanded = expanded,
    )
}

/**
 * ask_user 步骤的内容槽单元：只读摘要，作答在抽屉（AskUserSheet）里完成。
 */
@Composable
internal fun AskUserStepContentUnit(
    tool: UIMessagePart.Tool,
    loading: Boolean,
    onOpenAskUserSheet: ((toolCallId: String) -> Unit)?,
) {
    val isPending = tool.isPending
    val isAnswered = tool.approvalState is ToolApprovalState.Answered
    val questions = remember(tool) { tool.parseAskUserQuestions() }
    val answeredState = tool.approvalState as? ToolApprovalState.Answered

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        questions.forEach { q ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                q.header?.let { header ->
                    Text(
                        text = header,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
                Text(
                    text = q.question,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (q.options.isNotEmpty()) {
                    Text(
                        text = q.options.joinToString(" / ") { it.label },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (isAnswered && answeredState != null) {
                    val answerText = formatAskUserAnswer(answeredState.answer, q.id)
                    if (answerText != null) {
                        Text(
                            text = answerText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.ask_user_question_skipped),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // 待回答时打开抽屉
        if (isPending && onOpenAskUserSheet != null) {
            FilledTonalButton(
                onClick = { onOpenAskUserSheet(tool.toolCallId) },
                modifier = Modifier.align(Alignment.End),
            ) {
                Icon(
                    imageVector = HugeIcons.BubbleChatQuestion,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = stringResource(R.string.ask_user_question_answer),
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
        }
    }
}

/**
 * 工具步骤的展示数据：头部、内容与原生卡的绑定器共用的那份推导。
 *
 * 输出不是 JSON（例如超长被截断后只剩文本预览）时，定制渲染器读不到任何字段，
 * 详情改用默认渲染展示原文。
 */
internal class ToolStepPresentation(
    val renderer: ToolUIRenderer,
    val context: ToolUIContext,
    val outputUnparsable: Boolean,
    val isPending: Boolean,
    val isDenied: Boolean,
    val images: List<UIMessagePart.Image>,
    val failed: Boolean,
    val hasExtraContent: Boolean,
)

/** 从工具调用推导展示数据；组合内外都能用（绑定器判断可展开性时也是它）。 */
internal fun buildToolStepPresentation(
    tool: UIMessagePart.Tool,
    loading: Boolean,
    assistant: Assistant?,
): ToolStepPresentation {
    val renderer = ToolUIRegistry.resolve(tool.toolName)
    val outputJson = if (tool.isExecuted) {
        runCatching {
            JsonInstant.parseToJsonElement(
                tool.output.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
            )
        }.getOrNull()
    } else {
        null
    }
    val context = ToolUIContext(
        tool = tool,
        arguments = tool.inputAsJson(),
        content = if (tool.isExecuted) outputJson ?: JsonObject(emptyMap()) else null,
        loading = loading,
        assistant = assistant,
    )
    val isDenied = tool.approvalState is ToolApprovalState.Denied
    val images = tool.output.filterIsInstance<UIMessagePart.Image>()
    // 失败只有两种样子：被拒绝，或者结果就是一条 {"error": ...}（被停止的工具也落在这条）
    val failed = isDenied || (outputJson as? JsonObject)?.containsKey("error") == true
    // 摘要由注册的渲染器决定; 图片输出与拒绝原因为所有工具通用
    val hasExtraContent = renderer.hasSummary(context) || isDenied || images.isNotEmpty()
    return ToolStepPresentation(
        renderer = renderer,
        context = context,
        outputUnparsable = tool.isExecuted && outputJson == null,
        isPending = tool.isPending,
        isDenied = isDenied,
        images = images,
        failed = failed,
        hasExtraContent = hasExtraContent,
    )
}

/**
 * 工具步骤的头部槽单元。
 *
 * 头部点击语义是「打开详情」，但点击本身由原生卡路由、详情由桥接层统一渲染
 * （横屏进右侧看板，竖屏弹 BottomSheet）——指示器是右箭头。待审批时额外露出
 * 批准 / 拒绝两颗按钮，拒绝的理由对话框归这个单元。
 */
@Composable
internal fun ToolStepHeaderUnit(
    tool: UIMessagePart.Tool,
    toolLoading: Boolean,
    assistant: Assistant?,
    onToolApproval: ((toolCallId: String, approved: Boolean, reason: String) -> Unit)?,
) {
    val presentation = remember(tool, toolLoading, assistant) {
        buildToolStepPresentation(tool, toolLoading, assistant)
    }
    var showDenyDialog by remember { mutableStateOf(false) }
    val duration = rememberToolDuration(tool, toolLoading)
    // 这次调用真正的超时预算：进度条按「耗时 / 超时时长」填充；没有时限的工具为 null
    val timeout = remember(tool.toolName, presentation.context.arguments) {
        toolCallTimeout(tool.toolName, presentation.context.arguments)
    }

    // 图标在「运行中 / 已结束」间切换：旧的向下滑走、新的从下方滑入，fade+scale 一起收，
    // 进出共用同一组曲线（ImageToolbox 的 FancyTransitionEasing），同参同档
    val iconSlideSpec = rememberSlideSpec<IntOffset>()
    val iconScaleSpec = rememberSlideSpec<Float>()
    val iconFadeSpec = rememberEffectsSpec<Float>()

    ChainOfThoughtHeaderUnit(
        icon = {
            AnimatedContent(
                targetState = toolLoading,
                transitionSpec = {
                    (slideInVertically(iconSlideSpec) { it / 2 } +
                        fadeIn(iconFadeSpec) +
                        scaleIn(iconScaleSpec, initialScale = 0.6f)) togetherWith
                        (slideOutVertically(iconSlideSpec) { it / 2 } +
                            fadeOut(iconFadeSpec) +
                            scaleOut(iconScaleSpec, targetScale = 0.6f))
                },
                label = "toolStatusIcon",
            ) { isRunning ->
                if (isRunning) {
                    DotLoading(
                        size = 10.dp
                    )
                } else {
                    Icon(
                        imageVector = presentation.renderer.icon(presentation.context),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = LocalContentColor.current.copy(alpha = 0.7f)
                    )
                }
            }
        },
        label = {
            Text(
                text = presentation.renderer.title(presentation.context),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.shimmer(isLoading = toolLoading),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        extra = if (presentation.isPending && onToolApproval != null) {
            {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalIconButton(
                        onClick = { showDenyDialog = true },
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = HugeIcons.Cancel01,
                            contentDescription = stringResource(R.string.chat_message_tool_deny),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    FilledTonalIconButton(
                        onClick = { onToolApproval(tool.toolCallId, true, "") },
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = HugeIcons.Tick01,
                            contentDescription = stringResource(R.string.chat_message_tool_approve),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        } else {
            null
        },
        onIcon = true,
        // 每张工具卡都留一条进度：跑完就是 100%，失败转错误色，没有计时的工具只画状态
        progress = ChainOfThoughtProgress(
            running = toolLoading,
            failed = presentation.failed,
            // 失败时停在失败那一刻的比例；正常完成由卡片画成 100%
            fraction = duration?.let { spent -> timeout?.let { (spent / it).toFloat() } },
            label = duration?.let { spent ->
                {
                    @Composable {
                        Text(
                            text = spent.toString(DurationUnit.SECONDS, 1),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (presentation.failed) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.secondary
                            },
                            textAlign = TextAlign.End,
                            modifier = Modifier
                                .widthIn(min = 40.dp)
                                .shimmer(isLoading = toolLoading),
                        )
                    }
                }
            },
        ),
    )

    if (showDenyDialog && onToolApproval != null) {
        ToolDenyReasonDialog(
            onDismiss = { showDenyDialog = false },
            onConfirm = { reason ->
                showDenyDialog = false
                onToolApproval(tool.toolCallId, false, reason)
            }
        )
    }
}

/**
 * 工具步骤的内容槽单元：内联摘要（渲染器摘要 + 图片输出 + 拒绝原因）。
 */
@Composable
internal fun ToolStepContentUnit(presentation: ToolStepPresentation) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        presentation.renderer.Summary(presentation.context)
        if (presentation.images.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.wrapContentWidth(),
            ) {
                items(presentation.images) { image ->
                    ZoomableAsyncImage(
                        model = image.url,
                        contentDescription = null,
                        modifier = Modifier
                            .height(64.dp)
                            .wrapContentWidth(),
                    )
                }
            }
        }
        if (presentation.isDenied) {
            val reason = (presentation.context.tool.approvalState as ToolApprovalState.Denied).reason
            Text(
                text = stringResource(R.string.chat_message_tool_denied) +
                    if (reason.isNotBlank()) ": $reason" else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/**
 * 工具执行耗时；执行中随时间刷新，没有计时（拒绝、问答、旧消息）时为 null
 */
@Composable
private fun rememberToolDuration(tool: UIMessagePart.Tool, loading: Boolean): Duration? {
    val startedAt = tool.startedAt
    val finishedAt = tool.finishedAt
    val running = loading && startedAt != null && finishedAt == null
    val now by produceState(Clock.System.now(), running) {
        while (running) {
            value = Clock.System.now()
            delay(100)
        }
    }
    return when {
        startedAt == null -> null
        finishedAt != null -> finishedAt - startedAt
        running -> now - startedAt
        else -> null
    }
}

@Composable
private fun ToolDenyReasonDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var reason by remember { mutableStateOf("") }

    AnimatedAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(R.string.chat_message_tool_deny_dialog_title))
        },
        text = {
            OutlinedTextField(
                value = reason,
                onValueChange = { reason = it },
                label = { Text(stringResource(R.string.chat_message_tool_deny_dialog_hint)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = false,
                minLines = 2,
                maxLines = 4
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(reason) }) {
                Text(stringResource(R.string.chat_message_tool_deny))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        }
    )
}
