package me.rerere.rikkahub.ui.components.message

import android.content.res.Configuration
import android.view.View
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionContext
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.flow.distinctUntilChanged
import me.rerere.ai.ui.UIMessagePart
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowUp01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.guidanceText
import me.rerere.rikkahub.data.ai.todoReminderText
import me.rerere.rikkahub.data.ai.tools.local.ASK_USER_TOOL_NAME
import me.rerere.rikkahub.data.datastore.CornerStyle
import me.rerere.rikkahub.data.datastore.MotionBlurSetting
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.ui.components.message.tools.DefaultToolPreview
import me.rerere.rikkahub.ui.components.message.tools.LocalToolDetailHost
import me.rerere.rikkahub.ui.components.message.tools.ToolDetailRequest
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import me.rerere.rikkahub.ui.theme.LocalCornerScale
import me.rerere.rikkahub.ui.theme.LocalCornerStyle
import me.rerere.rikkahub.ui.theme.LocalFullWidthComponents
import me.rerere.rikkahub.ui.theme.LocalMotionBlur
import me.rerere.rikkahub.ui.theme.MotionDurationTable
import me.rerere.rikkahub.ui.theme.adaptiveCornerRadius
import me.rerere.rikkahub.ui.theme.rememberMotionDurationTable
import me.rerere.rikkahub.ui.views.chat.ChainOfThoughtCard
import me.rerere.rikkahub.ui.views.chat.ChainOfThoughtMotion
import me.rerere.rikkahub.ui.views.chat.rememberNativeChatContext
import me.rerere.ui.components.AppModalSheet

/**
 * 原生思维链卡：折叠卡的结构与交互（折叠区收放、步骤展开、时间线连线）是 Java View
 * （[ChainOfThoughtCard]，Material Views），步骤的头部与内容单元仍是 Compose，
 * 以 ComposeView 塞进 Java 卡的槽位。
 *
 * 为什么消息列表里的这颗卡要换成 Java：Compose 版把折叠掉的「较早步骤」放在
 * AnimatedVisibility 里，展开一次就是一批全新组合，早前步骤的展开态与点击跟着组合生灭——
 * 线上表现为「点开再显示 N 步之后，先前藏起来的步骤展不开」。Java 卡的行按步骤 id 复用，
 * 行实例不随折叠区开合重建，这个问题在结构上不存在。
 *
 * 状态去向：
 * - 思考段的三态（折叠 / 预览 / 展开）在 [ReasoningState]，桥接层按 id 直造并持有；
 *   策略效果（流式预览、收尾收起、计时）随头部单元的组合常驻运行。
 * - 自收放步骤（通知 / 引导 / ask_user）的展开态在 Java 行上，桥接层只镜像给指示器。
 * - 工具步骤的头部点击是「打开详情」，详情抽屉 / 右侧看板由桥接层统一渲染。
 */
@Composable
internal fun NativeChainOfThought(
    steps: List<ThinkingStep>,
    collapsedVisibleCount: Int,
    modifier: Modifier = Modifier,
    // 气泡视觉参数，与 Compose 版 ChainOfThought 的 Card 对齐
    visual: ThinkingBubbleVisual,
    // 这条消息是否还在生成（思考段 running/failed 的推算依据）
    loading: Boolean = false,
    // 流式时最后一段 part：思考段是不是正在写的那段，靠与它的引用相等判断
    lastPart: UIMessagePart? = null,
    assistant: Assistant? = null,
    onToolApproval: ((toolCallId: String, approved: Boolean, reason: String) -> Unit)? = null,
    onOpenAskUserSheet: ((toolCallId: String) -> Unit)? = null,
) {
    val colorScheme = MaterialTheme.colorScheme
    val fullWidth = LocalFullWidthComponents.current
    val cornerStyle = LocalCornerStyle.current
    val radius = adaptiveCornerRadius(visual.radius) * LocalCornerScale.current
    val animationsEnabled = LocalAnimationsEnabled.current
    val durations = rememberMotionDurationTable()
    val blurSetting = LocalMotionBlur.current
    val density = LocalDensity.current
    val nativeContext = rememberNativeChatContext()
    val hostView = LocalView.current
    val parentComposition = rememberCompositionContext()

    val settings = LocalSettings.current
    val showToolCallOutput = settings.displaySetting.showToolCallOutput
    val toolDetailHost = LocalToolDetailHost.current
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    // 组合内读到的实时值，行创建 / 点击时经 State 转交（行的组合比桥接层长寿）
    val loadingState = rememberUpdatedState(loading)
    val lastPartState = rememberUpdatedState(lastPart)
    val assistantState = rememberUpdatedState(assistant)
    val approvalState = rememberUpdatedState(onToolApproval)
    val askUserSheetState = rememberUpdatedState(onOpenAskUserSheet)
    val landscapeState = rememberUpdatedState(landscape)
    val detailHostState = rememberUpdatedState(toolDetailHost)

    // 每个步骤 id 一份运行时：当前步骤、自收放镜像、思考段状态
    val runtimes = remember { mutableMapOf<String, StepRuntime>() }
    val metaRef = remember { mutableStateOf<List<StepMeta>>(emptyList()) }
    val cardRef = remember { mutableStateOf<ChainOfThoughtCard?>(null) }
    // 详情抽屉（竖屏）；横屏的右侧看板经 LocalToolDetailHost 请求
    var detailTarget by remember { mutableStateOf<ToolDetailTarget?>(null) }

    // 步骤元数据：id 与各槽位特征。流式输出每帧重算，纯数据，代价可忽略
    val metas = remember(steps) {
        steps.mapIndexed { index, step -> buildStepMeta(step, index) }
    }
    val ids = remember(metas) { metas.map { it.id } }
    SideEffect {
        metaRef.value = metas
    }

    // 思考段的钉住态推送：状态在行组合里变（策略效果 / 用户点击），
    // 桥接层用 snapshotFlow 认领，再推给卡片；自身不必为它重组
    val reasoningEntries = metas.mapNotNull { meta ->
        runtimes[meta.id]?.reasoningState?.let { state -> meta.id to state }
    }
    if (reasoningEntries.isNotEmpty()) {
        LaunchedEffect(reasoningEntries.map { it.first }) {
            snapshotFlow {
                reasoningEntries.map { (id, state) -> id to state.expandState }
            }.distinctUntilChanged().collect { snapshot ->
                snapshot.forEach { (id, expandState) ->
                    cardRef.value?.setStepContentPinned(
                        id,
                        expandState != ReasoningCardState.Collapsed,
                        true,
                    )
                }
            }
        }
    }

    fun runtimeFor(meta: StepMeta, step: ThinkingStep): StepRuntime {
        return runtimes.getOrPut(meta.id) {
            StepRuntime().also { runtime ->
                runtime.toggleExpanded.value = meta.initialExpanded
                if (meta.kind == StepKind.REASONING) {
                    val reasoningStep = step as ThinkingStep.ReasoningStep
                    val running = loading && reasoningStep.reasoning === lastPart
                    runtime.reasoningState = createReasoningState(reasoningStep.reasoning, running)
                }
            }
        }
    }

    val binder = remember {
        object : ChainOfThoughtCard.StepBinder {
            override fun createHeader(id: String, index: Int): View {
                val runtime = runtimes.getValue(id)
                return newStepComposeView(hostView, parentComposition) {
                    NativeStepHeader(
                        runtime = runtime,
                        loadingState = loadingState,
                        lastPartState = lastPartState,
                        assistantState = assistantState,
                        approvalState = approvalState,
                        expanded = runtime.toggleExpanded,
                    )
                }
            }

            override fun createContent(id: String, index: Int): View {
                val runtime = runtimes.getValue(id)
                return newStepComposeView(hostView, parentComposition) {
                    NativeStepContent(
                        runtime = runtime,
                        loadingState = loadingState,
                        assistantState = assistantState,
                        askUserSheetState = askUserSheetState,
                    )
                }
            }

            override fun isExpandable(id: String, index: Int): Boolean {
                return metaRef.value.firstOrNull { it.id == id }?.expandable ?: false
            }

            override fun initiallyExpanded(id: String, index: Int): Boolean {
                return runtimes[id]?.toggleExpanded?.value ?: false
            }

            override fun isTapOnly(id: String, index: Int): Boolean {
                return metaRef.value.firstOrNull { it.id == id }?.tapOnly ?: false
            }

            override fun isHeaderClickable(id: String, index: Int): Boolean {
                return metaRef.value.firstOrNull { it.id == id }?.headerClickable ?: false
            }
        }
    }

    val listener = remember {
        object : ChainOfThoughtCard.OnStepListener {
            override fun onStepToggle(id: String, expanded: Boolean) {
                runtimes[id]?.toggleExpanded?.value = expanded
            }

            override fun onStepTap(id: String) {
                val meta = metaRef.value.firstOrNull { it.id == id } ?: return
                val runtime = runtimes[id] ?: return
                when (meta.kind) {
                    StepKind.REASONING -> {
                        // 思考段是三态：点一下在 展开↔收起（运行中↔预览）之间翻，
                        // 内容可见性立刻推给卡片，不等下一轮重组
                        val state = runtime.reasoningState ?: return
                        val step = runtime.step.value as? ThinkingStep.ReasoningStep ?: return
                        val messageLoading = loadingState.value
                        val running = messageLoading && step.reasoning === lastPartState.value
                        state.onExpandedChange(!state.expandState.expanded, running)
                        cardRef.value?.setStepContentPinned(
                            id,
                            state.expandState != ReasoningCardState.Collapsed,
                            true,
                        )
                    }

                    StepKind.TOOL_DETAIL -> {
                        val step = runtime.step.value as? ThinkingStep.ToolStep ?: return
                        val presentation = buildToolStepPresentation(
                            tool = step.tool,
                            loading = messageToolLoading(loadingState.value, step.tool),
                            assistant = assistantState.value,
                        )
                        val host = detailHostState.value
                        if (landscapeState.value && host != null) {
                            // 横屏：详情进聊天页右侧看板
                            host.request = ToolDetailRequest(
                                context = presentation.context,
                                renderer = presentation.renderer,
                                outputUnparsable = presentation.outputUnparsable,
                            )
                        } else {
                            detailTarget = ToolDetailTarget(step.tool, presentation)
                        }
                    }

                    else -> Unit
                }
            }
        }
    }

    key(nativeContext) {
        AndroidView(
            modifier = modifier.then(
                if (fullWidth) Modifier.fillMaxWidth() else Modifier
            ),
            factory = { _ ->
                ChainOfThoughtCard(nativeContext).apply {
                    setStepBinder(binder)
                    setOnStepListener(listener)
                    setToggleIconBinder { slot ->
                        // HugeIcons 的 pathData 是编译期字节码，Java 侧取不到，
                        // 箭头由 Compose 画；展开态的翻转由 Java 转动图标位
                        slot.addView(
                            newStepComposeView(hostView, parentComposition) {
                                Icon(
                                    imageVector = HugeIcons.ArrowUp01,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(1.dp),
                                )
                            }
                        )
                    }
                    cardRef.value = this
                }
            },
            update = { card ->
                // 卡片外观：底色 / 圆角 / 描边 / 连线 / 水波纹，全部跟运行期调色板
                val container = if (visual.customized) {
                    visual.baseColor
                } else {
                    visual.cardContainerColor
                }
                // Java 方法不接受命名参数（见 bd855bc57），这里全部按位次传
                card.setAppearance(
                    container.toArgb(),
                    with(density) { radius.toPx() },
                    cornerStyle == CornerStyle.CUT,
                    (visual.resolvedStyle?.border ?: Color.Transparent).toArgb(),
                    with(density) { (visual.border?.width ?: 0.dp).toPx() },
                )
                card.setColors(
                    colorScheme.outlineVariant.toArgb(),
                    colorScheme.onSurface.copy(alpha = 0.12f).toArgb(),
                    colorScheme.primary.copy(alpha = 0.12f).toArgb(),
                    colorScheme.primary.toArgb(),
                )
                // 收放动画参数：折叠区与内容两档模糊基准（6dp / 5dp）与 Compose 版一致
                card.setMotionParams(
                    motionParams(durations, animationsEnabled, blurSetting, 6.dp, density),
                    motionParams(durations, animationsEnabled, blurSetting, 5.dp, density),
                )

                // 运行时先行：行的头部组合要读得到当前步骤
                metas.forEachIndexed { index, meta ->
                    val step = steps[index]
                    val runtime = runtimeFor(meta, step)
                    runtime.step.value = step
                }
                card.submit(ids, collapsedVisibleCount, false)

                // 策略推送：工具输出开关跟设置走；思考段预览兜底（其余靠 snapshotFlow）
                metas.forEach { meta ->
                    when (meta.kind) {
                        StepKind.TOOL_DETAIL -> card.setStepContentPinned(
                            meta.id, showToolCallOutput, false
                        )

                        StepKind.REASONING -> {
                            val state = runtimes[meta.id]?.reasoningState
                            if (state != null) {
                                card.setStepContentPinned(
                                    meta.id,
                                    state.expandState != ReasoningCardState.Collapsed,
                                    false,
                                )
                            }
                        }

                        else -> Unit
                    }
                }
            },
            onRelease = { card ->
                if (cardRef.value === card) {
                    cardRef.value = null
                }
                card.release()
                runtimes.clear()
                detailTarget = null
            },
        )
    }

    detailTarget?.let { target ->
        AppModalSheet(
            visible = true,
            onDismissRequest = { detailTarget = null },
            // 详情抽屉用调用的工具作标题：与折叠卡上的展示名一致
            title = target.presentation.renderer.title(target.presentation.context),
            content = {
                if (target.presentation.outputUnparsable) {
                    DefaultToolPreview(context = target.presentation.context)
                } else {
                    target.presentation.renderer.Preview(
                        context = target.presentation.context,
                        onDismissRequest = { detailTarget = null },
                    )
                }
            },
        )
    }
}

// ---------------------------------------------------------------------------
// 步骤元数据与运行时
// ---------------------------------------------------------------------------

private enum class StepKind {
    /** 思考段：三态由桥接层管，头部点击只上报。 */
    REASONING,

    /** 注册工具：头部点击打开详情，内联摘要跟「显示工具输出」设置走。 */
    TOOL_DETAIL,

    /** 引导 / 任务清单 / ask_user / 通知：普通自收放步骤。 */
    PLAIN,
}

private data class StepMeta(
    val id: String,
    val index: Int,
    val kind: StepKind,
    val expandable: Boolean,
    val initialExpanded: Boolean,
    val tapOnly: Boolean,
    val headerClickable: Boolean,
)

private fun buildStepMeta(step: ThinkingStep, index: Int): StepMeta {
    return when (step) {
        is ThinkingStep.ReasoningStep -> StepMeta(
            id = "reasoning:${step.reasoning.createdAt}",
            index = index,
            kind = StepKind.REASONING,
            expandable = true,
            initialExpanded = false,
            tapOnly = true,
            headerClickable = true,
        )

        is ThinkingStep.ToolStep -> {
            val tool = step.tool
            when {
                // 引导与任务清单是应用注入的合成调用，画成提示卡
                tool.guidanceText() != null -> StepMeta(
                    id = "guidance:${tool.toolCallId.ifBlank { "#$index" }}",
                    index = index,
                    kind = StepKind.PLAIN,
                    expandable = true,
                    initialExpanded = false,
                    tapOnly = false,
                    headerClickable = true,
                )

                tool.todoReminderText() != null -> StepMeta(
                    id = "todo:${tool.toolCallId.ifBlank { "#$index" }}",
                    index = index,
                    kind = StepKind.PLAIN,
                    expandable = true,
                    initialExpanded = false,
                    tapOnly = false,
                    headerClickable = true,
                )

                // ask_user 是交互式问答，不走注册式渲染
                tool.toolName == ASK_USER_TOOL_NAME -> StepMeta(
                    id = "ask:${tool.toolCallId.ifBlank { "#$index" }}",
                    index = index,
                    kind = StepKind.PLAIN,
                    expandable = true,
                    initialExpanded = true,
                    tapOnly = false,
                    headerClickable = true,
                )

                else -> StepMeta(
                    id = "tool:${tool.toolCallId.ifBlank { "#$index" }}",
                    index = index,
                    kind = StepKind.TOOL_DETAIL,
                    expandable = buildToolStepPresentation(
                        tool = tool,
                        loading = false,
                        assistant = null,
                    ).hasExtraContent,
                    initialExpanded = false,
                    tapOnly = true,
                    headerClickable = true,
                )
            }
        }

        is ThinkingStep.ServerToolStep -> StepMeta(
            id = "stool:${step.tool.toolCallId.ifBlank { "#$index" }}",
            index = index,
            kind = StepKind.PLAIN,
            expandable = false,
            initialExpanded = false,
            tapOnly = false,
            headerClickable = false,
        )

        is ThinkingStep.NoticeStep -> StepMeta(
            id = "notice:#$index",
            index = index,
            kind = StepKind.PLAIN,
            expandable = true,
            initialExpanded = false,
            tapOnly = false,
            headerClickable = true,
        )
    }
}

private class StepRuntime {
    /** 当前步骤（桥接层每轮重组写入；行的组合读它保持内容新鲜）。 */
    val step = mutableStateOf<ThinkingStep?>(null)

    /** 自收放步骤的展开态镜像：Java 卡翻开后写回来，指示器读它。 */
    val toggleExpanded = mutableStateOf(false)

    /** 思考段三态；桥接层直造并持有，行的组合只读。 */
    var reasoningState: ReasoningState? = null
}

/** 工具详情的目标：竖屏抽屉用。 */
private data class ToolDetailTarget(
    val tool: UIMessagePart.Tool,
    val presentation: ToolStepPresentation,
)

/** 消息生成中且工具还没执行完，工具卡才算在跑。 */
private fun messageToolLoading(messageLoading: Boolean, tool: UIMessagePart.Tool): Boolean =
    messageLoading && !tool.isExecuted

// ---------------------------------------------------------------------------
// 槽位内容分发
// ---------------------------------------------------------------------------

@Composable
private fun NativeStepHeader(
    runtime: StepRuntime,
    loadingState: State<Boolean>,
    lastPartState: State<UIMessagePart?>,
    assistantState: State<Assistant?>,
    approvalState: State<((toolCallId: String, approved: Boolean, reason: String) -> Unit)?>,
    expanded: State<Boolean>,
) {
    when (val step = runtime.step.value ?: return) {
        is ThinkingStep.ReasoningStep -> {
            val state = runtime.reasoningState ?: return
            val messageLoading = loadingState.value
            val running = messageLoading && step.reasoning === lastPartState.value
            // 生成都结束了思考还没收尾，说明这一步断在半路
            val failed = step.reasoning.finishedAt == null && !messageLoading && !running
            ReasoningStepHeaderUnit(
                state = state,
                reasoning = step.reasoning,
                running = running,
                failed = failed,
            )
        }

        is ThinkingStep.ToolStep -> {
            val tool = step.tool
            val guidance = tool.guidanceText()
            val todo = tool.todoReminderText()
            when {
                guidance != null -> SimpleStepHeaderUnit(
                    icon = { NoticeStepIcon() },
                    title = stringResource(R.string.guidance_tool_label),
                    expanded = expanded,
                )

                todo != null -> SimpleStepHeaderUnit(
                    icon = { TodoReminderStepIcon() },
                    title = stringResource(R.string.todo_reminder_tool_label),
                    expanded = expanded,
                )

                tool.toolName == ASK_USER_TOOL_NAME -> AskUserStepHeaderUnit(
                    tool = tool,
                    loading = messageToolLoading(loadingState.value, tool),
                    expanded = expanded,
                )

                else -> ToolStepHeaderUnit(
                    tool = tool,
                    toolLoading = messageToolLoading(loadingState.value, tool),
                    assistant = assistantState.value,
                    onToolApproval = approvalState.value,
                )
            }
        }

        is ThinkingStep.ServerToolStep -> ServerToolStepHeaderUnit(tool = step.tool)

        is ThinkingStep.NoticeStep -> SimpleStepHeaderUnit(
            icon = { NoticeStepIcon() },
            title = step.notice.title,
            expanded = expanded,
        )
    }
}

@Composable
private fun NativeStepContent(
    runtime: StepRuntime,
    loadingState: State<Boolean>,
    assistantState: State<Assistant?>,
    askUserSheetState: State<((toolCallId: String) -> Unit)?>,
) {
    when (val step = runtime.step.value ?: return) {
        is ThinkingStep.ReasoningStep -> {
            val state = runtime.reasoningState ?: return
            ReasoningStepContentUnit(
                state = state,
                reasoning = step.reasoning,
                assistant = assistantState.value,
            )
        }

        is ThinkingStep.ToolStep -> {
            val tool = step.tool
            val guidance = tool.guidanceText()
            val todo = tool.todoReminderText()
            when {
                guidance != null -> SimpleStepContentUnit(text = guidance)
                todo != null -> SimpleStepContentUnit(text = todo)

                tool.toolName == ASK_USER_TOOL_NAME -> AskUserStepContentUnit(
                    tool = tool,
                    loading = messageToolLoading(loadingState.value, tool),
                    onOpenAskUserSheet = askUserSheetState.value,
                )

                else -> ToolStepContentUnit(
                    presentation = buildToolStepPresentation(
                        tool = tool,
                        loading = messageToolLoading(loadingState.value, tool),
                        assistant = assistantState.value,
                    )
                )
            }
        }

        is ThinkingStep.ServerToolStep -> Unit

        is ThinkingStep.NoticeStep -> SimpleStepContentUnit(
            text = step.notice.text,
            monospace = true,
        )
    }
}

// ---------------------------------------------------------------------------
// 小工具
// ---------------------------------------------------------------------------

/**
 * 行槽位里的 ComposeView：继承宿主的组合上下文（主题、CompositionLocal 全带过来），
 * 再把 View 树的 owner 钉上，挂进 Java 卡也能正常组合。
 */
private fun newStepComposeView(
    hostView: View,
    parentComposition: CompositionContext,
    content: @Composable () -> Unit,
): ComposeView = ComposeView(hostView.context).apply {
    setParentCompositionContext(parentComposition)
    setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool)
    hostView.findViewTreeLifecycleOwner()?.let(::setViewTreeLifecycleOwner)
    hostView.findViewTreeSavedStateRegistryOwner()?.let(::setViewTreeSavedStateRegistryOwner)
    hostView.findViewTreeViewModelStoreOwner()?.let(::setViewTreeViewModelStoreOwner)
    setContent(content)
}

/** View 侧收放动画参数：时长跟档位，模糊按相对强度换算成像素基准。 */
private fun motionParams(
    durations: MotionDurationTable,
    animationsEnabled: Boolean,
    blurSetting: MotionBlurSetting,
    relativeStrength: Dp,
    density: Density,
): ChainOfThoughtMotion.Params {
    // 与 rememberMotionBlurSteps 同一换算：半径 = 相对强度 × 设置基准 / 6（6dp 记作 1.0），上限 32dp
    val radius = if (blurSetting.enabled) {
        ((relativeStrength.value * blurSetting.radius) / 6f).coerceIn(0f, 32f)
    } else {
        0f
    }
    return ChainOfThoughtMotion.Params(
        durations.spatialMillis,
        animationsEnabled,
        blurSetting.enabled,
        radius * density.density,
    )
}
