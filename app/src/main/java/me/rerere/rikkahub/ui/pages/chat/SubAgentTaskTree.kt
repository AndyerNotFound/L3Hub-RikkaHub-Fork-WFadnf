package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.toolExecutionStatusOrNull
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.Tools
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.subagent.SUB_AGENT_STATE_COMPLETED
import me.rerere.rikkahub.data.ai.subagent.SUB_AGENT_STATE_FAILED
import me.rerere.rikkahub.data.ai.subagent.SUB_AGENT_STATE_QUEUED
import me.rerere.rikkahub.data.ai.subagent.SUB_AGENT_STATE_RUNNING
import me.rerere.rikkahub.data.ai.subagent.SUB_AGENT_STATE_AWAITING_APPROVAL
import me.rerere.rikkahub.data.ai.subagent.SUB_AGENT_STATE_INTERRUPTED
import me.rerere.rikkahub.data.ai.subagent.SUB_AGENT_STATE_STOPPED
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.service.TaskDetails
import me.rerere.rikkahub.service.TaskNode
import me.rerere.rikkahub.service.ChatService
import me.rerere.rikkahub.ui.components.message.ConversationTodoCard
import me.rerere.rikkahub.ui.modifier.MotionExpandCollapse
import me.rerere.rikkahub.ui.theme.motionDpAsState
import me.rerere.rikkahub.ui.theme.motionFloatAsState
import me.rerere.rikkahub.ui.theme.rememberSpatialSpec
import me.rerere.rikkahub.ui.theme.motionContentSize
import me.rerere.rikkahub.utils.JsonInstantPretty
import org.koin.compose.koinInject

private val CollapsedAgentsSaver = listSaver<Set<Uuid>, String>(
    save = { ids -> ids.map { it.toString() } },
    restore = { ids -> ids.map { Uuid.parse(it) }.toSet() },
)

@Composable
internal fun SubAgentTaskTree(
    conversationId: Uuid,
    settings: Settings,
    onOpenConversation: (Uuid) -> Unit,
    innerPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val chatService: ChatService = koinInject()
    val assistantNames = remember(settings.assistants) {
        settings.assistants.associate { it.id to it.name }
    }
    val result by remember(conversationId, chatService) {
        chatService.observeTaskTree(conversationId)
            .map { Result.success(it) }
            .catch { emit(Result.failure(it)) }
    }.collectAsStateWithLifecycle(initialValue = null)
    val tree = result?.getOrNull()
    var collapsed by rememberSaveable(conversationId, stateSaver = CollapsedAgentsSaver) { mutableStateOf(emptySet<Uuid>()) }
    val zoom = rememberSaveable(conversationId) { mutableFloatStateOf(1f) }
    var transitions by remember(conversationId) {
        mutableStateOf(emptyMap<Uuid, Animatable<Float, AnimationVector1D>>())
    }
    val spec = rememberSpatialSpec<Float>()
    // 列表持有动画，父行滑出视口也能完成。反向点击沿用当前进度。
    transitions.forEach { (id, progress) ->
        key(id) {
            val closing = id in collapsed
            LaunchedEffect(progress, closing) {
                progress.animateTo(if (closing) 0f else 1f, spec)
                transitions = transitions - id
            }
        }
    }
    val rows = remember(tree, collapsed, transitions) {
        tree?.rows(collapsed - transitions.keys).orEmpty()
    }
    val top = innerPadding.calculateTopPadding()
    val bottom = innerPadding.calculateBottomPadding() + 32.dp
    androidx.compose.foundation.layout.BoxWithConstraints(modifier = modifier) {
        if (rows.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(top = top, bottom = bottom),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(if (result == null) R.string.task_tree_loading else R.string.task_tree_missing),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                )
            }
        } else {
            val depth = remember(rows) { rows.visibleDepth() }
            val requiredExtent = TreeIndent * depth
            // 最深分支移除时平滑回收横向滚动范围，不让已滚到右侧的视口瞬间回弹。
            val animatedExtent by motionDpAsState(requiredExtent, label = "taskTreeExtent")
            val extent = maxOf(requiredExtent, animatedExtent)
            val scale = zoom.floatValue
            LazyColumn(
                modifier = Modifier.fillMaxSize()
                    .then(if (top > 0.dp) Modifier.topFadingEdge(top) else Modifier)
                    .taskTreePinch(zoom) { zoom.floatValue = taskTreeZoom(zoom.floatValue, it) }
                    .horizontalScroll(rememberScrollState())
                    .taskTreeScale(scale)
                    .width(maxWidth / scale.coerceAtMost(1f) + extent),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = top / scale, bottom = bottom / scale),
            ) {
                items(rows, key = { it.key }) { row ->
                    val agent = row.agent
                    val id = agent.id
                    val motions = row.ancestors.mapNotNull(transitions::get)
                    val reveal = if (motions.isEmpty()) Modifier else Modifier.taskTreeReveal {
                        motions.fold(1f) { value, motion -> value * motion.value.coerceIn(0f, 1f) }
                    }
                    Box(reveal.treeBranch(row.continues, extent)) {
                        if (row.tool != null) {
                            ToolDetailRow(row.tool, agent.status)
                        } else {
                            AgentCard(
                                agent = agent,
                                name = assistantNames[agent.assistantId].orEmpty(),
                                isRoot = id == conversationId,
                                expanded = id !in collapsed,
                                onToggle = {
                                    val opening = id in collapsed
                                    if (id !in transitions) {
                                        transitions = transitions + (id to Animatable(if (opening) 0f else 1f))
                                    }
                                    collapsed = if (opening) collapsed - id else collapsed + id
                                },
                                onOpen = { onOpenConversation(id) },
                            )
                        }
                    }
                }
            }
        }
    }
}

private val TreeIndent = 14.dp

@Composable
private fun Modifier.treeBranch(path: List<Boolean>, extent: Dp): Modifier {
    val color = MaterialTheme.colorScheme.outlineVariant
    val step = TreeIndent
    return fillMaxWidth().drawBehind {
        fun x(level: Float): Float {
            val offset = level * step.toPx()
            return if (layoutDirection == LayoutDirection.Rtl) size.width - offset else offset
        }
        val stroke = 1.5.dp.toPx()
        val joint = 34.dp.toPx().coerceAtMost(size.height / 2)
        path.forEachIndexed { level, continues ->
            val left = x(level + 0.5f)
            if (continues) drawLine(color, Offset(left, 0f), Offset(left, size.height), stroke)
            if (level == path.lastIndex) {
                if (!continues) drawLine(color, Offset(left, 0f), Offset(left, joint), stroke)
                drawLine(color, Offset(left, joint), Offset(x(level + 1f), joint), stroke)
            }
        }
    }.padding(start = step * path.size, end = extent - step * path.size, top = 8.dp)
}

@Composable
private fun Modifier.expansionArrow(expanded: Boolean): Modifier {
    val angle = motionFloatAsState(if (expanded) 180f else 0f, label = "taskTreeArrow")
    return graphicsLayer { rotationZ = angle.value }
}

@Composable
private fun AgentCard(
    agent: TaskNode,
    name: String,
    isRoot: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
) {
    val active = agent.status == SUB_AGENT_STATE_RUNNING || agent.status == SUB_AGENT_STATE_QUEUED
    val label = stringResource(if (isRoot) R.string.task_tree_title else R.string.sub_agent_badge)
    ConversationMapCard(isCurrent = active, onClick = onToggle) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (name.isBlank()) label else "$label · $name",
                style = MaterialTheme.typography.titleSmallEmphasized,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            StateBadge(agent.status)
            Icon(
                imageVector = HugeIcons.ArrowDown01,
                contentDescription = stringResource(
                    if (expanded) R.string.task_tree_collapse else R.string.task_tree_expand
                ),
                modifier = Modifier.size(16.dp).expansionArrow(expanded),
            )
        }
        if (agent.title.isNotBlank()) {
            Text(
                text = agent.title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = when (agent.details) {
                    TaskDetails.Loading -> stringResource(R.string.task_tree_tools_loading, agent.children.size)
                    TaskDetails.Unavailable -> stringResource(R.string.task_tree_tools_unavailable, agent.children.size)
                    TaskDetails.Ready -> stringResource(R.string.task_tree_summary, agent.children.size, agent.tools.size)
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (!isRoot) {
                TextButton(onClick = onOpen) { Text(stringResource(R.string.task_tree_open)) }
            }
        }
        val showTask = agent.task.isNotBlank() && agent.task != agent.title
        if (showTask || agent.todos.isNotEmpty()) {
            MotionExpandCollapse(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (showTask) CodeBlock(text = agent.task, maxLines = 4)
                    if (agent.todos.isNotEmpty()) {
                        ConversationTodoCard(todos = agent.todos, initiallyExpanded = true, running = active)
                    }
                }
            }
        }
    }
}

internal fun taskToolStatus(tool: UIMessagePart.Tool, ownerStatus: String): String = when {
    tool.isPending -> SUB_AGENT_STATE_AWAITING_APPROVAL
    tool.executionError || tool.approvalState is ToolApprovalState.Denied ||
        tool.output.any { it.toolExecutionStatusOrNull()?.isFailure == true } -> SUB_AGENT_STATE_FAILED
    tool.isExecuted -> SUB_AGENT_STATE_COMPLETED
    ownerStatus == SUB_AGENT_STATE_COMPLETED -> SUB_AGENT_STATE_INTERRUPTED
    else -> ownerStatus
}

@Composable
private fun ToolDetailRow(tool: UIMessagePart.Tool, ownerStatus: String) {
    var open by rememberSaveable(tool.toolCallId) { mutableStateOf(false) }
    val status = taskToolStatus(tool, ownerStatus)

    ConversationMapCard(isCurrent = status == SUB_AGENT_STATE_RUNNING, onClick = { open = !open }) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = HugeIcons.Tools,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.secondary,
                )
                Text(
                    text = tool.toolName,
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                StateBadge(status)
                Icon(
                    imageVector = HugeIcons.ArrowDown01,
                    contentDescription = stringResource(if (open) R.string.task_tree_collapse else R.string.task_tree_expand),
                    modifier = Modifier.size(12.dp).expansionArrow(open),
                    tint = MaterialTheme.colorScheme.outline,
                )
            }
            MotionExpandCollapse(visible = open) {
                val input = remember(tool.input) { formatToolInput(tool.input) }
                val output = remember(tool.output) { formatToolOutput(tool.output) }
                Column(
                    modifier = Modifier.padding(start = 4.dp, top = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (input.isNotBlank()) {
                        CodeBlock(text = input, maxLines = 12)
                    }
                    if (output.isNotBlank()) {
                        CodeBlock(text = output, maxLines = 16, emphasized = true)
                    }
                    if (input.isBlank() && output.isBlank()) {
                        Text(
                            text = stringResource(R.string.task_tree_no_details),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CodeBlock(text: String, maxLines: Int, emphasized: Boolean = false) {
    var expanded by remember(text) { mutableStateOf(false) }
    var overflowing by remember(text) { mutableStateOf(false) }
    Surface(
        onClick = { if (overflowing) expanded = !expanded },
        color = if (emphasized) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        },
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .padding(8.dp)
                .motionContentSize(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = text,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                // 超出行数时点一下看全文，再点收起
                maxLines = if (expanded) Int.MAX_VALUE else maxLines,
                overflow = if (expanded) TextOverflow.Clip else TextOverflow.Ellipsis,
                onTextLayout = { layout -> if (!expanded) overflowing = layout.hasVisualOverflow },
                modifier = Modifier.fillMaxWidth(),
            )
            if (overflowing) {
                Text(
                    text = stringResource(
                        if (expanded) R.string.task_tree_collapse else R.string.task_tree_expand
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun StateBadge(state: String) {
    val (label, color) = when (state) {
        SUB_AGENT_STATE_RUNNING -> stringResource(R.string.task_tree_state_running) to MaterialTheme.colorScheme.primary
        SUB_AGENT_STATE_QUEUED -> stringResource(R.string.task_tree_state_queued) to MaterialTheme.colorScheme.secondary
        SUB_AGENT_STATE_AWAITING_APPROVAL -> stringResource(R.string.task_tree_state_awaiting_approval) to MaterialTheme.colorScheme.tertiary
        SUB_AGENT_STATE_INTERRUPTED -> stringResource(R.string.task_tree_state_interrupted) to MaterialTheme.colorScheme.error
        SUB_AGENT_STATE_STOPPED -> stringResource(R.string.task_tree_state_stopped) to MaterialTheme.colorScheme.onSurfaceVariant
        SUB_AGENT_STATE_COMPLETED -> stringResource(R.string.task_tree_state_completed) to MaterialTheme.colorScheme.tertiary
        SUB_AGENT_STATE_FAILED -> stringResource(R.string.task_tree_state_failed) to MaterialTheme.colorScheme.error
        else -> return
    }
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = color,
    )
}

private fun formatToolInput(raw: String): String {
    if (raw.isBlank()) return ""
    val element = runCatching { Json.parseToJsonElement(raw) }.getOrNull() ?: return raw
    return runCatching {
        JsonInstantPretty.encodeToString(JsonElement.serializer(), element)
    }.getOrDefault(raw)
}

private fun formatToolOutput(parts: List<UIMessagePart>): String {
    val text = parts.filterIsInstance<UIMessagePart.Text>()
        .joinToString("\n") { it.text }
        .trim()
    if (text.isEmpty()) return ""
    val obj = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return text
    val exitCode = (obj["exitCode"] as? JsonPrimitive)?.contentOrNull
    val stdout = (obj["stdout"] as? JsonPrimitive)?.contentOrNull
    if (stdout != null) {
        return buildString {
            if (exitCode != null) appendLine("exit $exitCode")
            appendLine(stdout.trim())
            (obj["stderr"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.let { append(it) }
        }.trim()
    }
    return formatToolInput(text)
}
