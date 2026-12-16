package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.clickable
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import me.rerere.ai.ui.UIMessagePart
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.Tools
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.subagent.SUB_AGENT_STATE_COMPLETED
import me.rerere.rikkahub.data.ai.subagent.SUB_AGENT_STATE_FAILED
import me.rerere.rikkahub.data.ai.subagent.SUB_AGENT_STATE_QUEUED
import me.rerere.rikkahub.data.ai.subagent.SUB_AGENT_STATE_RUNNING
import me.rerere.rikkahub.data.ai.subagent.SUB_AGENT_STATE_WAITING
import me.rerere.rikkahub.data.ai.subagent.isSubAgentInProgress
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.service.ChatService
import me.rerere.rikkahub.ui.components.message.ConversationTodoCard
import me.rerere.rikkahub.ui.hooks.VisibleLaunchedEffect
import me.rerere.rikkahub.ui.modifier.MotionExpandCollapse
import me.rerere.rikkahub.ui.theme.motionDpAsState
import me.rerere.rikkahub.ui.theme.motionFloatAsState
import me.rerere.rikkahub.ui.theme.rememberSpatialSpec
import me.rerere.rikkahub.ui.theme.motionContentSize
import me.rerere.rikkahub.utils.JsonInstantPretty
import org.koin.compose.koinInject

private const val MAX_SUB_AGENT_DEPTH = 8

private val CollapsedAgentsSaver = listSaver<Set<Uuid>, String>(
    save = { ids -> ids.map { it.toString() } },
    restore = { ids -> ids.map { Uuid.parse(it) }.toSet() },
)

/** 聊天内容区和横屏右栏共用，标题由宿主提供。 */
@Composable
internal fun SubAgentTaskTree(
    conversationId: Uuid,
    onOpenConversation: (Uuid) -> Unit,
    modifier: Modifier = Modifier,
    innerPadding: PaddingValues? = null,
    visible: Boolean = true,
) {
    val repository: ConversationRepository = koinInject()
    var previewId by remember(conversationId) { mutableStateOf<Uuid?>(null) }
    val chatService: ChatService = koinInject()
    val settingsStore: SettingsStore = koinInject()
    val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle()
    val assistantNames = remember(settings.assistants) {
        settings.assistants.associate { it.id to it.name }
    }
    var tree by remember(conversationId) { mutableStateOf<TaskNode?>(null) }
    val jobs = remember(conversationId) { chatService.getGenerationJobStateFlow(conversationId) }
    val generating by jobs.collectAsStateWithLifecycle(initialValue = null)
    VisibleLaunchedEffect(conversationId, settings.subAgentMaxDepth, generating, enabled = visible) {
        var attempts = 0
        while (true) {
            val loaded = runCatching {
                loadTree(
                    repository = repository,
                    chatService = chatService,
                    id = conversationId,
                    maxDepth = settings.subAgentMaxDepth.coerceIn(1, MAX_SUB_AGENT_DEPTH),
                    previous = tree,
                )
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
            attempts = if (loaded == null) attempts + 1 else 0
            if (loaded != null) tree = loaded
            // 读失败先重试两次，别让一次异常把空态钉死
            if (loaded == null && attempts >= 3) break
            // 没有 running 的子代理、主会话也没在生成：树不会再变，别再每秒重读
            if (loaded != null && !loaded.hasRunning() && generating == null) break
            delay(1000)
        }
    }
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
    val top = innerPadding?.calculateTopPadding() ?: 0.dp
    val bottom = innerPadding?.let { it.calculateBottomPadding() + 32.dp } ?: 8.dp
    androidx.compose.foundation.layout.BoxWithConstraints(modifier = modifier) {
        if (rows.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(top = top, bottom = bottom),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.task_tree_empty),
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
                    val conversation = agent.conversation
                    val id = conversation.id
                    val motions = row.ancestors.mapNotNull(transitions::get)
                    val reveal = if (motions.isEmpty()) Modifier else Modifier.taskTreeReveal {
                        motions.fold(1f) { value, motion -> value * motion.value.coerceIn(0f, 1f) }
                    }
                    Box(reveal.treeBranch(row.continues, extent)) {
                        if (row.tool != null) {
                            ToolDetailRow(row.tool)
                        } else {
                            AgentCard(
                                agent = agent,
                                name = assistantNames[conversation.assistantId].orEmpty(),
                                depth = row.continues.size,
                                expanded = id !in collapsed,
                                generating = id == conversationId && generating != null,
                                onToggle = {
                                    val opening = id in collapsed
                                    if (id !in transitions) {
                                        transitions = transitions + (id to Animatable(if (opening) 0f else 1f))
                                    }
                                    collapsed = if (opening) collapsed - id else collapsed + id
                                },
                                onOpen = { previewId = id },
                            )
                        }
                    }
                }
            }
        }
    }
    previewId?.let { id ->
        SubAgentConversationWindow(
            conversationId = id,
            onDismiss = { previewId = null },
            onOpenFull = {
                previewId = null
                onOpenConversation(id)
            },
        )
    }
}

private suspend fun loadTree(
    repository: ConversationRepository,
    chatService: ChatService,
    id: Uuid,
    maxDepth: Int,
    depth: Int = 0,
    previous: TaskNode? = null,
    summary: Conversation? = null,
): TaskNode? = withContext(Dispatchers.IO) {
    val cached = previous?.takeIf {
        summary != null && !summary.subAgentState.isSubAgentInProgress() && it.conversation == summary
    }
    val detail = if (cached == null) {
        try {
            chatService.getConversation(id)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // 单个会话的消息损坏时仍展示其摘要和其他分支。
            null
        }
    } else null
    val conversation = summary ?: detail?.copy(messageNodes = emptyList())
        ?: repository.getConversationSummary(id) ?: return@withContext null
    val tools = cached?.tools ?: detail?.currentMessages.orEmpty().flatMap { message ->
        message.parts.filterIsInstance<UIMessagePart.Tool>()
    }
    val children = if (depth >= maxDepth) {
        emptyList()
    } else {
        val previousChildren = previous?.children.orEmpty().associateBy { it.conversation.id }
        repository.getChildConversationSummaries(id).mapNotNull { child ->
            loadTree(repository, chatService, child.id, maxDepth, depth + 1, previousChildren[child.id], child)
        }
    }
    TaskNode(conversation, children, tools)
}

/** 树里还有没有在跑的任务，决定要不要继续轮询 */
private fun TaskNode.hasRunning(): Boolean =
    conversation.subAgentState.isSubAgentInProgress() || children.any { it.hasRunning() }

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
    depth: Int,
    expanded: Boolean,
    generating: Boolean,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
) {
    val conversation = agent.conversation
    val state = if (generating) SUB_AGENT_STATE_RUNNING else conversation.subAgentState
    ConversationMapCard(isCurrent = state.isSubAgentInProgress(), onClick = onToggle) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = name.ifBlank { "?" },
                style = MaterialTheme.typography.titleSmallEmphasized,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            StateBadge(state)
            Icon(
                imageVector = HugeIcons.ArrowDown01,
                contentDescription = stringResource(
                    if (expanded) R.string.task_tree_collapse else R.string.task_tree_expand
                ),
                modifier = Modifier.size(16.dp).expansionArrow(expanded),
            )
        }
        if (conversation.title.isNotBlank()) {
            Text(
                text = conversation.title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column {
            SectionTitle(
                stringResource(R.string.task_tree_generation, depth + 1) + " · " +
                    stringResource(R.string.task_tree_tools) + " · " + agent.tools.size
            )
            MotionExpandCollapse(visible = expanded) {
                Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    conversation.subAgentTask?.takeIf { it.isNotBlank() }?.let { task ->
                        SectionTitle(stringResource(R.string.task_tree_task))
                        CodeBlock(text = task, maxLines = 4)
                    }
                    if (conversation.todos.isNotEmpty()) {
                        ConversationTodoCard(todos = conversation.todos, initiallyExpanded = true)
                    }
                    if (conversation.parentConversationId != null) {
                        Text(
                            text = stringResource(R.string.task_tree_open),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable(onClick = onOpen).padding(vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ToolDetailRow(tool: UIMessagePart.Tool) {
    var open by rememberSaveable(tool.toolCallId) { mutableStateOf(false) }
    val running = !tool.isExecuted

    ConversationMapCard(isCurrent = running, onClick = { open = !open }) {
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
                Text(
                    text = stringResource(
                        if (running) R.string.task_tree_state_running else R.string.task_tree_state_completed
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (running) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                )
                Icon(
                    imageVector = HugeIcons.ArrowDown01,
                    contentDescription = null,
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
                            text = stringResource(R.string.task_tree_no_tools),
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
private fun StateBadge(state: String?) {
    val (label, color) = when (state) {
        SUB_AGENT_STATE_RUNNING -> stringResource(R.string.task_tree_state_running) to MaterialTheme.colorScheme.primary
        SUB_AGENT_STATE_QUEUED -> stringResource(R.string.task_tree_state_queued) to MaterialTheme.colorScheme.secondary
        SUB_AGENT_STATE_WAITING -> stringResource(R.string.task_tree_state_waiting) to MaterialTheme.colorScheme.tertiary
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
            append(stdout.trim())
        }.trim()
    }
    return formatToolInput(text)
}
