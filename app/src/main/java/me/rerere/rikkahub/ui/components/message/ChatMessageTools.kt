package me.rerere.rikkahub.ui.components.message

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import me.rerere.ai.ui.ContextInjection
import me.rerere.ai.ui.ServerToolStatus
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessagePart
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.BubbleChatQuestion
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.McpServer
import me.rerere.hugeicons.stroke.Notification01
import me.rerere.hugeicons.stroke.SecurityCheck
import me.rerere.hugeicons.stroke.Tick01
import me.rerere.hugeicons.stroke.Tools
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.guidanceText
import me.rerere.rikkahub.data.ai.todoReminderText
import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
import me.rerere.rikkahub.data.ai.mcp.findByMcpToolName
import me.rerere.rikkahub.data.ai.mcp.toolDisplayName
import me.rerere.rikkahub.data.ai.tools.local.ASK_USER_TOOL_NAME
import me.rerere.rikkahub.data.ai.tools.toolCallTimeout
import me.rerere.rikkahub.data.model.Assistant
import com.moriafly.salt.ui.sheet.SheetDisplayMode
import me.rerere.rikkahub.ui.components.ai.InjectionHintText
import me.rerere.rikkahub.ui.components.ai.McpServerIcon
import me.rerere.rikkahub.ui.components.message.tools.DefaultToolPreview
import me.rerere.rikkahub.ui.components.message.tools.ToolUIContext
import me.rerere.rikkahub.ui.components.message.tools.ToolUIRegistry
import me.rerere.rikkahub.ui.components.richtext.ZoomableAsyncImage
import me.rerere.rikkahub.ui.components.ui.ChainOfThought
import me.rerere.rikkahub.ui.components.ui.ChainOfThoughtProgress
import me.rerere.rikkahub.ui.components.ui.ChainOfThoughtScope
import me.rerere.rikkahub.ui.components.ui.LocalChainOfThoughtCollapsed
import kotlinx.serialization.json.JsonNull
import me.rerere.common.http.jsonObjectOrNull
import me.rerere.hugeicons.stroke.AlertCircle
import me.rerere.rikkahub.data.datastore.ChainOfThoughtStyle
import me.rerere.rikkahub.ui.components.ui.StepContentBlock
import me.rerere.rikkahub.ui.components.ui.shadow.FilledTonalButton
import me.rerere.rikkahub.ui.components.ui.shadow.FilledTonalIconButton
import me.rerere.rikkahub.ui.components.ui.stepIconTint
import me.rerere.rikkahub.ui.components.ui.stepLabelColor
import me.rerere.rikkahub.ui.components.ui.stepLabelMaxLines
import me.rerere.rikkahub.ui.components.ui.stepLabelTextStyle
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.modifier.shimmer
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberSlideSpec
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.rikkahub.utils.JsonInstant
import me.rerere.ui.components.AnimatedAlertDialog
import me.rerere.ui.components.DotLoading
import me.rerere.ui.components.SaltModalSheet
import me.rerere.ui.components.rememberDialogDismiss
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.DurationUnit
import kotlin.uuid.Uuid
import kotlin.time.Duration.Companion.milliseconds

@Composable
fun ChainOfThoughtScope.ChatMessageServerToolStep(tool: UIMessagePart.ServerTool) {
    val loading = !tool.isFinished
    val failed = tool.status == ServerToolStatus.FAILED
    // 图标在「运行中 / 已结束」间切换：旧的向下滑走、新的从下方滑入，fade+scale 一起收，
    // 进出共用同一组参数，同参同档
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
                        imageVector = if (failed && style == ChainOfThoughtStyle.TEXT) {
                            HugeIcons.AlertCircle
                        } else {
                            HugeIcons.Tools
                        },
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = stepIconTint(failed = failed),
                    )
                }
            }
        },
        label = {
            Text(
                text = stringResource(R.string.chat_message_tool_call_generic, tool.toolName),
                style = stepLabelTextStyle,
                color = stepLabelColor(failed = failed),
                modifier = Modifier.shimmer(isLoading = loading),
                maxLines = stepLabelMaxLines,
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

/** 发给模型的运行时通知，例如后台命令结束；展开后显示发给模型的原文 */
@Composable
fun ChainOfThoughtScope.ChatMessageNoticeStep(notice: UIMessagePart.Notice) {
    ChainOfThoughtStep(
        icon = {
            Icon(
                imageVector = HugeIcons.Notification01,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = stepIconTint(),
            )
        },
        label = {
            Text(
                text = notice.title,
                style = stepLabelTextStyle,
                color = stepLabelColor(),
                maxLines = stepLabelMaxLines,
                overflow = TextOverflow.Ellipsis,
            )
        },
        content = {
            StepContentBlock {
                Text(
                    text = notice.text,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    )
}

private const val CONTEXT_RECEIPT_TOOL = "context_injection"

/** 仅在界面生成这一条合成调用，永远不放进消息 parts、执行器或模型历史。 */
@Composable
internal fun ContextInjectionReceipt(
    messageId: Uuid,
    sources: List<ContextInjection>,
    modifier: Modifier = Modifier,
) {
    if (sources.isEmpty()) return
    val labels = linkedSetOf<String>()
    val lines = mutableListOf<String>()
    // 文件名优先出现在折叠标题里，完整来源留在展开区。只读取历史快照，不回查当前设置。
    for (source in sources.sortedBy { it.kind != ContextInjection.Kind.AGENT_MD }) {
        val label = when (source.kind) {
            ContextInjection.Kind.AGENT_MD -> source.path?.substringAfterLast('/')
                ?: stringResource(R.string.workspace_agent_md_global)
            ContextInjection.Kind.WORKSPACE -> stringResource(R.string.chat_context_workspace)
            ContextInjection.Kind.MEMORY -> stringResource(R.string.assistant_page_memory)
            ContextInjection.Kind.MODE -> stringResource(R.string.prompt_page_mode_injection_tab)
            ContextInjection.Kind.LOREBOOK -> stringResource(R.string.prompt_page_lorebook_tab)
            ContextInjection.Kind.TIME -> stringResource(R.string.assistant_page_time_reminder)
            ContextInjection.Kind.TODO -> stringResource(R.string.todo_reminder_tool_label)
            ContextInjection.Kind.GUIDANCE -> stringResource(R.string.guidance_tool_label)
        }
        labels.add(label)
        val name = source.name.takeIf { it.isNotBlank() }
        lines.add(listOfNotNull(source.path ?: label, name).joinToString(" · "))
    }
    val title = stringResource(R.string.chat_context_injected, labels.joinToString(" · "))
    val text = lines.joinToString("\n")
    val steps = remember(messageId, text) {
        listOf(
            UIMessagePart.Tool(
                toolCallId = "context_$messageId",
                toolName = CONTEXT_RECEIPT_TOOL,
                input = "{}",
                output = listOf(UIMessagePart.Text(text)),
            )
        )
    }
    ChainOfThought(
        modifier = modifier,
        steps = steps,
        style = LocalSettings.current.displaySetting.chainOfThoughtStyle,
    ) { tool ->
        ChatMessageToolStep(tool = tool, receiptLabel = title)
    }
}

/** 引导与本地回执共用合成调用的图标和标题。单独显示的回执不随思考链一起折叠。 */
@Composable
private fun ChainOfThoughtScope.InjectionToolStep(text: String, receiptLabel: String? = null) {
    var expanded by remember { mutableStateOf(false) }
    val standalone = receiptLabel != null
    val card = style == ChainOfThoughtStyle.CARD
    val showContent = if (card && !standalone) !LocalChainOfThoughtCollapsed.current else expanded
    ControlledChainOfThoughtStep(
        expanded = showContent,
        onExpandedChange = { expanded = it },
        expandable = !card,
        onClick = if (card && standalone) ({ expanded = !expanded }) else null,
        icon = {
            Icon(
                imageVector = HugeIcons.Notification01,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = LocalContentColor.current.copy(alpha = 0.7f),
            )
        },
        label = {
            Text(
                text = receiptLabel ?: stringResource(R.string.guidance_tool_label),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.secondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        content = {
            if (standalone) {
                InjectionHintText(text)
            } else {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    )
}

/** 应用注入的任务清单：每次清单变动后在工具间隙补一份 */
@Composable
fun ChainOfThoughtScope.TodoReminderToolStep(text: String) {
    ChainOfThoughtStep(
        icon = {
            Icon(
                imageVector = HugeIcons.Tick01,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = LocalContentColor.current.copy(alpha = 0.7f),
            )
        },
        label = {
            Text(
                text = stringResource(R.string.todo_reminder_tool_label),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.secondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        content = {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
    )
}

@Composable
fun ChainOfThoughtScope.ChatMessageToolStep(
    tool: UIMessagePart.Tool,
    loading: Boolean = false,
    assistant: Assistant? = null,
    onToolApproval: ((toolCallId: String, approved: Boolean, reason: String) -> Unit)? = null,
    onToolAnswer: ((toolCallId: String, answer: String) -> Unit)? = null,
    onOpenAskUserSheet: ((toolCallId: String) -> Unit)? = null,
    receiptLabel: String? = null,
) {
    // 只有本地展示入口传入标题，来自模型的同名工具不能伪装成回执。
    if (receiptLabel != null && tool.toolName == CONTEXT_RECEIPT_TOOL) {
        val text = (tool.output.singleOrNull() as? UIMessagePart.Text)?.text.orEmpty()
        InjectionToolStep(text = text, receiptLabel = receiptLabel)
        return
    }
    // 引导和任务清单是应用注入的合成工具调用：模型没有真的调用过它们，
    // 走下面的通用渲染会显示成一个不存在的工具，这里单独画成提示卡片
    tool.guidanceText()?.let { text ->
        InjectionToolStep(text = text)
        return
    }
    tool.todoReminderText()?.let { text ->
        TodoReminderToolStep(text = text)
        return
    }

    // ask_user 是交互式问答流程, 不走注册式渲染框架
    if (tool.toolName == ASK_USER_TOOL_NAME) {
        AskUserToolStep(tool = tool, loading = loading, onOpenAskUserSheet = onOpenAskUserSheet)
        return
    }

    val renderer = remember(tool.toolName) { ToolUIRegistry.resolve(tool.toolName) }
    val outputJson = remember(tool) {
        if (tool.isExecuted) {
            runCatching {
                JsonInstant.parseToJsonElement(
                    tool.output.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
                )
            }.getOrNull()
        } else {
            null
        }
    }
    // 输出不是 JSON (例如超长被截断后只剩文本预览) 时, 定制渲染器读不到任何字段, 详情改用默认渲染展示原文
    val outputUnparsable = tool.isExecuted && outputJson == null
    val context = remember(tool, loading, assistant) {
        ToolUIContext(
            tool = tool,
            arguments = tool.inputAsJson(),
            content = if (tool.isExecuted) outputJson ?: JsonObject(emptyMap()) else null,
            loading = loading,
            assistant = assistant,
        )
    }

    val displaySetting = LocalSettings.current.displaySetting
    val mcpServer = rememberMcpServer(tool.toolName, assistant)

    var showResult by remember { mutableStateOf(false) }
    var showDenyDialog by remember { mutableStateOf(false) }
    // 卡片样式跟随「显示工具输出」设置；文本样式没有卡片衬底，摘要一行就够，默认收起
    var expanded by remember(tool.toolCallId, displaySetting.showToolCallOutput, style) {
        mutableStateOf(
            style == ChainOfThoughtStyle.CARD && displaySetting.showToolCallOutput
        )
    }
    // 卡片样式只有一层：内容露不露跟着整张卡片的展开走，卡片收着时不单独把摘要撑出来
    val chainCollapsed = LocalChainOfThoughtCollapsed.current
    val isPending = tool.isPending
    val isDenied = tool.approvalState is ToolApprovalState.Denied
    val isAutoApproved = tool.approvalState is ToolApprovalState.AutoApproved
    // 自动审核没有放行的理由，帮助用户判断要不要批准
    val pendingReason = (tool.approvalState as? ToolApprovalState.Pending)?.reason?.takeIf { isPending }.orEmpty()
    // 执行出错（含被拒绝）时输出是带 error 字段的 JSON，见 AgentLoop 的 errorOutput
    val failed = isDenied || outputJson?.jsonObjectOrNull?.get("error").let { it != null && it !is JsonNull }
    val images = tool.output.filterIsInstance<UIMessagePart.Image>()
    val duration = rememberToolDuration(tool, loading)
    // 这次调用真正的超时预算：进度条按「耗时 / 超时时长」填充；没有时限的工具为 null
    val timeout = remember(tool.toolName, context.arguments) {
        toolCallTimeout(tool.toolName, context.arguments)
    }
    // 摘要由注册的渲染器决定; 图片输出与拒绝原因为所有工具通用
    val hasExtraContent = renderer.hasSummary(context) || isDenied || pendingReason.isNotEmpty() || images.isNotEmpty()
    // 行点击固定用来打开详情，没有地方切换展开，文本样式下普通摘要就一直收起；
    // 但等待审批（要看清批准的是什么）、被拒绝（拒绝原因）、有图片输出时必须直接显示
    val alwaysShowContent = isPending || isDenied || images.isNotEmpty()

    // 图标在「运行中 / 已结束」间切换：旧的向下滑走、新的从下方滑入，fade+scale 一起收，
    // 进出共用同一组参数，同参同档
    val iconSlideSpec = rememberSlideSpec<IntOffset>()
    val iconScaleSpec = rememberSlideSpec<Float>()
    val iconFadeSpec = rememberEffectsSpec<Float>()

    ControlledChainOfThoughtStep(
        expanded = expanded && !chainCollapsed,
        onExpandedChange = { expanded = it },
        contentVisible = alwaysShowContent || (expanded && !chainCollapsed),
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
                    DotLoading(
                        size = 10.dp
                    )
                } else {
                    val showAlert = failed && style == ChainOfThoughtStyle.TEXT
                    val stepIcon = @Composable {
                        Icon(
                            imageVector = when {
                                showAlert -> HugeIcons.AlertCircle
                                mcpServer != null -> HugeIcons.McpServer
                                else -> renderer.icon(context)
                            },
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = stepIconTint(failed = failed),
                        )
                    }
                    if (mcpServer != null && !showAlert) {
                        McpServerIcon(
                            server = mcpServer,
                            modifier = Modifier
                                .size(16.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            fallback = stepIcon,
                        )
                    } else {
                        stepIcon()
                    }
                }
            }
        },
        label = {
            Text(
                text = mcpServer?.toolDisplayName(tool.toolName) ?: renderer.title(context),
                style = stepLabelTextStyle,
                color = stepLabelColor(failed = failed),
                modifier = Modifier.shimmer(isLoading = loading),
                maxLines = stepLabelMaxLines,
                overflow = TextOverflow.Ellipsis,
            )
        },
        extra = if (isPending && onToolApproval != null) {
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
        } else if (isAutoApproved || (duration != null && duration >= 100.milliseconds)) {
            {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (isAutoApproved) {
                        Icon(
                            imageVector = HugeIcons.SecurityCheck,
                            contentDescription = stringResource(R.string.chat_message_tool_auto_approved),
                            modifier = Modifier.size(14.dp),
                            tint = stepIconTint(),
                        )
                    }
                    if (duration != null && duration >= 100.milliseconds) {
                        Text(
                            text = duration.toString(DurationUnit.SECONDS, 1),
                            style = MaterialTheme.typography.labelSmall,
                            color = stepLabelColor(),
                            modifier = Modifier.shimmer(isLoading = loading),
                        )
                    }
                }
            }
        } else {
            null
        },
        // 每张工具卡都留一条进度：跑完就是 100%，失败转错误色，没有计时的工具只画状态
        progress = ChainOfThoughtProgress(
            running = loading,
            failed = failed,
            // 失败时停在失败那一刻的比例；正常完成由卡片画成 100%
            fraction = duration?.let { spent -> timeout?.let { (spent / it).toFloat() } },
            label = duration?.let { spent ->
                @Composable {
                    Text(
                        text = spent.toString(DurationUnit.SECONDS, 1),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (failed) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.secondary
                        },
                        textAlign = TextAlign.End,
                        modifier = Modifier
                            .widthIn(min = 40.dp)
                            .shimmer(isLoading = loading),
                    )
                }
            },
        ),
        onClick = { showResult = true },
        content = if (hasExtraContent) {
            {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    renderer.Summary(context)
                    if (images.isNotEmpty()) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.wrapContentWidth(),
                        ) {
                            items(images) { image ->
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
                    if (pendingReason.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.chat_message_tool_review_reason, pendingReason),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (isDenied) {
                        val reason = (tool.approvalState as ToolApprovalState.Denied).reason
                        Text(
                            text = stringResource(R.string.chat_message_tool_denied) +
                                if (reason.isNotBlank()) ": $reason" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        } else {
            null
        },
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

    SaltModalSheet(
        visible = showResult,
        onDismissRequest = { showResult = false },
        displayMode = SheetDisplayMode.Bottom,
        // 详情抽屉用调用的工具作标题：与折叠卡上的展示名一致
        title = mcpServer?.toolDisplayName(tool.toolName) ?: renderer.title(context),
        content = {
            (tool.approvalState as? ToolApprovalState.AutoApproved)?.let { AutoApprovalBanner(reason = it.reason) }
            if (outputUnparsable) {
                DefaultToolPreview(context = context)
            } else {
                renderer.Preview(
                    context = context,
                    onDismissRequest = { showResult = false },
                )
            }
        },
    )
}

/** 工具详情顶部的提示：这个调用没有经过用户，由自动审核放行 */
@Composable
private fun AutoApprovalBanner(reason: String) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = HugeIcons.SecurityCheck,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.chat_message_tool_auto_approved),
                    style = MaterialTheme.typography.labelLarge,
                )
                if (reason.isNotBlank()) {
                    Text(text = reason, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
internal fun rememberMcpServer(toolName: String, assistant: Assistant?): McpServerConfig? {
    val servers = LocalSettings.current.mcpServers
    val preferredIds = assistant?.mcpServers.orEmpty()
    return remember(servers, toolName, preferredIds) { servers.findByMcpToolName(toolName, preferredIds) }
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
private fun ChainOfThoughtScope.AskUserToolStep(
    tool: UIMessagePart.Tool,
    loading: Boolean,
    onOpenAskUserSheet: ((toolCallId: String) -> Unit)?,
) {
    val isPending = tool.isPending
    val isAnswered = tool.approvalState is ToolApprovalState.Answered
    val questions = remember(tool) { tool.parseAskUserQuestions() }
    val answeredState = tool.approvalState as? ToolApprovalState.Answered

    val firstQuestion = questions.firstOrNull()?.question ?: "..."

    // 等待回答时必须展开，否则看不到问题和输入框
    var expanded by remember { mutableStateOf(style == ChainOfThoughtStyle.CARD || isPending) }
    // 卡片样式只有一层：卡片收着的时候不单独把问答摘要撑出来
    val chainCollapsed = LocalChainOfThoughtCollapsed.current

    // 图标在「待回答 / 已结束」间切换：旧的向下滑走、新的从下方滑入，fade+scale 一起收，
    // 进出共用同一组参数，同参同档
    val iconSlideSpec = rememberSlideSpec<IntOffset>()
    val iconScaleSpec = rememberSlideSpec<Float>()
    val iconFadeSpec = rememberEffectsSpec<Float>()

    ControlledChainOfThoughtStep(
        expanded = expanded && (!chainCollapsed || isPending),
        onExpandedChange = { expanded = it },
        contentVisible = isPending || (expanded && !chainCollapsed),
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
                        tint = stepIconTint(),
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
                style = stepLabelTextStyle,
                color = stepLabelColor(),
                modifier = Modifier.shimmer(isLoading = loading),
                maxLines = stepLabelMaxLines,
                overflow = TextOverflow.Ellipsis,
            )
        },
        content = {
            // 只读摘要：作答在抽屉（AskUserSheet）里完成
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
        },
    )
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
            val dismissThen = rememberDialogDismiss()
            TextButton(onClick = { dismissThen { onConfirm(reason) } }) {
                Text(stringResource(R.string.chat_message_tool_deny))
            }
        },
        dismissButton = {
            val dismissThen = rememberDialogDismiss()
            TextButton(onClick = { dismissThen { onDismiss() } }) {
                Text(stringResource(android.R.string.cancel))
            }
        }
    )
}
