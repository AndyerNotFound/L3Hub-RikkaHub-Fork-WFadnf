package me.rerere.rikkahub.ui.components.ui

import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEachIndexed
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.ArrowUp01
import me.rerere.hugeicons.stroke.Search01
import me.rerere.hugeicons.stroke.Sparkles
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.modifier.MotionExpandCollapse
import me.rerere.rikkahub.ui.style.Card
import me.rerere.rikkahub.ui.style.TopAppBar
import me.rerere.rikkahub.ui.theme.LocalFullWidthComponents
import me.rerere.rikkahub.ui.theme.adaptiveShape
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberSpatialSpec

/**
 * 外层 ChainOfThought 是否处于「全部折叠」状态，供步骤内部（如思考块）联动收起。
 */
val LocalChainOfThoughtCollapsed = compositionLocalOf { false }

/**
 * 以时间线/步骤卡片的形式展示一组思考过程。
 *
 * 适用于承载推理步骤、工具调用步骤，或两者混合的链式内容。组件支持：
 * - 在步骤较多时自动折叠，仅展示最后若干步
 * - 点击顶部控制条展开/收起全部步骤
 * - 通过 [collapsedAdaptiveWidth] 控制折叠态是否保持自适应宽度
 *
 * @param modifier 外层卡片的修饰符
 * @param cardColors 卡片配色
 * @param steps 需要渲染的步骤数据列表
 * @param collapsedVisibleCount 折叠时保留可见的尾部步骤数
 * @param collapsedAdaptiveWidth 是否在折叠态下使用内容自适应宽度
 * @param content 每个步骤的具体 UI，由 [ChainOfThoughtScope] 提供步骤构建能力
 */
@Composable
fun <T> ChainOfThought(
    modifier: Modifier = Modifier,
    cardColors: CardColors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ),
    border: BorderStroke? = null,
    steps: List<T>,
    collapsedVisibleCount: Int = 2,
    collapsedAdaptiveWidth: Boolean = false,
    shape: Shape = adaptiveShape(20.dp),
    content: @Composable ChainOfThoughtScope.(T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val canCollapse = steps.size > collapsedVisibleCount
    val shouldFillCollapseControlWidth = expanded || !collapsedAdaptiveWidth

    Card(
        // 全宽组件模式下整张卡片撑满父宽，和气泡、其它卡片对齐
        modifier = modifier.then(if (LocalFullWidthComponents.current) Modifier.fillMaxWidth() else Modifier),
        colors = cardColors,
        shape = shape,
        border = border,
    ) {
        // 这一层不要再套 animateContentSize：卡片高度由各步骤自己的收放负责，
        // 外面再跟一层会让两层弹簧互相追，展开时高度在目标附近来回摆
        Column(
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            // 折叠时藏起来的是最前面那几步；收起的尾部步骤始终保留。
            val allVisible = expanded || !canCollapse
            val hiddenSteps = if (canCollapse) steps.dropLast(collapsedVisibleCount) else emptyList()
            val visibleSteps = if (canCollapse) steps.takeLast(collapsedVisibleCount) else steps

            // 显示展开/折叠按钮（统一在顶部）
            if (canCollapse) {
                Row(
                    modifier = Modifier
                        .then(
                            if (shouldFillCollapseControlWidth) {
                                Modifier.fillMaxWidth()
                            } else {
                                Modifier
                            }
                        )
                        .clip(MaterialTheme.shapes.small)
                        .clickable { expanded = !expanded }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 左侧：图标区域（24.dp，和步骤图标对齐）
                    Box(
                        modifier = Modifier.width(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (expanded) HugeIcons.ArrowUp01 else HugeIcons.ArrowDown01,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }

                    // 右侧：文字区域（8.dp 间距后开始，和步骤 label 对齐）
                    Text(
                        modifier = Modifier.padding(start = 8.dp),
                        text = if (expanded) {
                            stringResource(R.string.chain_of_thought_collapse)
                        } else {
                            stringResource(
                                R.string.chain_of_thought_show_more_steps,
                                steps.size - collapsedVisibleCount
                            )
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            val lineColor = MaterialTheme.colorScheme.outlineVariant
            // 每个步骤只绘制自己的连线分段并在节点处留空，
            // 避免使用离屏合成 + BlendMode.Clear（离屏层过大时部分设备会退化，节点区域被清成黑块）。
            CompositionLocalProvider(
                LocalChainOfThoughtCollapsed provides (canCollapse && !expanded)
            ) {
            Column {
                // 折叠掉的步骤整段收放，点「展开/收起」时高度、透明度与模糊一起过渡，
                // 不会像直接换列表那样一瞬间跳变。
                if (hiddenSteps.isNotEmpty()) {
                    MotionExpandCollapse(visible = allVisible) {
                        Column {
                            hiddenSteps.fastForEachIndexed { index, step ->
                                val scope = remember(index, lineColor) {
                                    ChainOfThoughtScopeImpl(
                                        isFirst = index == 0,
                                        isLast = false,
                                        lineColor = lineColor,
                                    )
                                }
                                scope.content(step)
                            }
                        }
                    }
                }
                visibleSteps.fastForEachIndexed { index, step ->
                    val isFirst = index == 0 && !allVisible
                    val isLast = index == visibleSteps.lastIndex
                    val scope = remember(isFirst, isLast, lineColor) {
                        ChainOfThoughtScopeImpl(
                            isFirst = isFirst,
                            isLast = isLast,
                            lineColor = lineColor,
                        )
                    }
                    scope.content(step)
                }
            }
            }
        }
    }
}

/**
 * 步骤第二行的状态：左侧进度条，右侧耗时或其它短文案。
 *
 * 耗时不再和标题挤在同一行，数字变化时卡片标题不会跟着跳动。
 *
 * @param running 是否仍在进行；进行中进度条画成流动的波浪，结束后落成静态条
 * @param fraction 进行中已经用完的额度（0~1，通常按耗时 / 超时时长算）；为 `null` 时画不定进度动画
 * @param label 右侧文案，通常为耗时；为 `null` 时进度条占满整行
 * @param failed 这一步是否失败；失败时进度条转错误色，有进度的停在当时的位置，没有进度的归零
 */
class ChainOfThoughtProgress(
    val running: Boolean,
    val fraction: Float? = null,
    val label: (@Composable () -> Unit)? = null,
    val failed: Boolean = false,
)

/**
 * 步骤状态行里的进度条：有明确时限时按 [fraction] 画确定进度，没有时限就在运行中画不定进度。
 *
 * 正常完成一律显示填满的 100%；失败时整条转成错误色——有进度的固定停在失败那一刻的比例，
 * 没有进度的归零，两者都不再滚动。
 */
@Composable
internal fun ChainOfThoughtProgressBar(
    running: Boolean,
    fraction: Float?,
    modifier: Modifier = Modifier,
    failed: Boolean = false,
) {
    val color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
    val trackColor = color.copy(alpha = 0.15f)
    val progressValue = fraction?.coerceIn(0f, 1f)
    when {
        failed -> WaveProgressBar(
            fraction = progressValue ?: 0f,
            running = false,
            modifier = modifier,
            color = color,
            trackColor = trackColor,
        )

        else -> WaveProgressBar(
            fraction = if (running) progressValue else 1f,
            running = running,
            modifier = modifier,
            color = color,
            trackColor = trackColor,
        )
    }
}

/**
 * [ChainOfThought] 内部使用的步骤渲染作用域。
 *
 * 通过该作用域可以声明单个步骤的图标、标题、附加信息以及可展开内容，
 * 并复用统一的时间线布局与交互行为。
 */
interface ChainOfThoughtScope {

    /**
     * 声明一个非受控步骤，由组件内部管理展开/折叠状态。
     *
     * @param icon 步骤图标
     * @param label 步骤标题区域
     * @param extra 标题右侧的附加信息
     * @param progress 第二行的状态（左进度条 + 右耗时）；为 `null` 时只显示标题行
     * @param onClick 自定义点击行为；设置后优先于展开/折叠逻辑
     * @param collapsedAdaptiveWidth 是否在折叠且内容隐藏时使用自适应宽度
     * @param content 步骤展开后显示的内容；为 `null` 时步骤不可展开
     */
    @Composable
    fun ChainOfThoughtStep(
        icon: (@Composable () -> Unit)? = null,
        label: (@Composable () -> Unit),
        extra: (@Composable () -> Unit)? = null,
        progress: ChainOfThoughtProgress? = null,
        onClick: (() -> Unit)? = null,
        collapsedAdaptiveWidth: Boolean = false,
        content: (@Composable () -> Unit)? = null,
    )

    /**
     * 声明一个受控步骤，由外部传入展开状态。
     *
     * 适合需要与外部状态联动的场景，例如“推理中预览 / 完成后收起”。
     *
     * @param expanded 当前是否处于展开状态
     * @param onExpandedChange 展开状态变化回调
     * @param icon 步骤图标
     * @param label 步骤标题区域
     * @param extra 标题右侧的附加信息
     * @param progress 第二行的状态（左进度条 + 右耗时）；为 `null` 时只显示标题行
     * @param onClick 自定义点击行为；设置后优先于展开/折叠逻辑
     * @param collapsedAdaptiveWidth 是否在折叠且内容隐藏时使用自适应宽度
     * @param contentVisible 是否展示内容区域，可与 [expanded] 解耦
     * @param content 步骤内容；为 `null` 时步骤不可展开
     */
    @Composable
    fun ControlledChainOfThoughtStep(
        expanded: Boolean,
        onExpandedChange: (Boolean) -> Unit,
        icon: (@Composable () -> Unit)? = null,
        label: (@Composable () -> Unit),
        extra: (@Composable () -> Unit)? = null,
        progress: ChainOfThoughtProgress? = null,
        onClick: (() -> Unit)? = null,
        collapsedAdaptiveWidth: Boolean = false,
        contentVisible: Boolean = expanded,
        content: (@Composable () -> Unit)? = null,
    )
}

private class ChainOfThoughtScopeImpl(
    private val isFirst: Boolean,
    private val isLast: Boolean,
    private val lineColor: Color,
) : ChainOfThoughtScope {
    @Composable
    override fun ChainOfThoughtStep(
        icon: @Composable (() -> Unit)?,
        label: @Composable (() -> Unit),
        extra: @Composable (() -> Unit)?,
        progress: ChainOfThoughtProgress?,
        onClick: (() -> Unit)?,
        collapsedAdaptiveWidth: Boolean,
        content: @Composable (() -> Unit)?
    ) {
        var expanded by remember { mutableStateOf(false) }
        ChainOfThoughtStepContent(
            icon = icon,
            label = label,
            extra = extra,
            progress = progress,
            onClick = onClick,
            collapsedAdaptiveWidth = collapsedAdaptiveWidth,
            expanded = expanded,
            onExpandedChange = { expanded = it },
            contentVisible = expanded,
            content = content,
        )
    }

    @Composable
    override fun ControlledChainOfThoughtStep(
        expanded: Boolean,
        onExpandedChange: (Boolean) -> Unit,
        icon: @Composable (() -> Unit)?,
        label: @Composable (() -> Unit),
        extra: @Composable (() -> Unit)?,
        progress: ChainOfThoughtProgress?,
        onClick: (() -> Unit)?,
        collapsedAdaptiveWidth: Boolean,
        contentVisible: Boolean,
        content: @Composable (() -> Unit)?
    ) {
        ChainOfThoughtStepContent(
            icon = icon,
            label = label,
            extra = extra,
            progress = progress,
            onClick = onClick,
            collapsedAdaptiveWidth = collapsedAdaptiveWidth,
            expanded = expanded,
            onExpandedChange = onExpandedChange,
            contentVisible = contentVisible,
            content = content,
        )
    }

    @Composable
    private fun ChainOfThoughtStepContent(
        icon: @Composable (() -> Unit)?,
        label: @Composable (() -> Unit),
        extra: @Composable (() -> Unit)?,
        progress: ChainOfThoughtProgress?,
        onClick: (() -> Unit)?,
        collapsedAdaptiveWidth: Boolean,
        expanded: Boolean,
        onExpandedChange: (Boolean) -> Unit,
        contentVisible: Boolean,
        content: @Composable (() -> Unit)?
    ) {
        val hasContent = content != null
        val shouldFillMaxWidth = !collapsedAdaptiveWidth || contentVisible

        Column(
            modifier = Modifier.then(
                if (shouldFillMaxWidth) {
                    Modifier.fillMaxWidth()
                } else {
                    Modifier
                }
            ),
        ) {
            // Label 行：Icon + Label + Extra + 指示器
            Row(
                modifier = Modifier
                    .drawBehind {
                        // 节点上下的连线分段，节点（20.dp）区域留空
                        val x = 12.dp.toPx()
                        val centerY = size.height / 2
                        val gap = 10.dp.toPx()
                        val strokeWidth = 1.dp.toPx()
                        if (!isFirst) {
                            drawLine(
                                color = lineColor,
                                start = Offset(x, 0f),
                                end = Offset(x, centerY - gap),
                                strokeWidth = strokeWidth,
                            )
                        }
                        if (!isLast) {
                            drawLine(
                                color = lineColor,
                                start = Offset(x, centerY + gap),
                                end = Offset(x, size.height),
                                strokeWidth = strokeWidth,
                            )
                        }
                    }
                    .then(
                        if (shouldFillMaxWidth) {
                            Modifier.fillMaxWidth()
                        } else {
                            Modifier
                        }
                    )
                    .then(
                        if (onClick != null) {
                            Modifier
                                .clip(MaterialTheme.shapes.small)
                                .clickable { onClick() }
                        } else if (hasContent) {
                            Modifier
                                .clip(MaterialTheme.shapes.small)
                                .clickable { onExpandedChange(!expanded) }
                        } else {
                            Modifier
                        }
                    )
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.width(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier.size(20.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (icon != null) {
                            Box(
                                modifier = Modifier.size(14.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                icon()
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.onSurfaceVariant)
                            )
                        }
                    }
                }

                // Label
                Box(
                    modifier = Modifier.then(
                        if (shouldFillMaxWidth) {
                            Modifier.weight(1f)
                        } else {
                            Modifier
                        }
                    )
                ) {
                    label()
                }

                // Extra
                if (extra != null) {
                    extra()
                }

                // 指示器：onClick 显示向右箭头，content 显示展开/折叠箭头
                if (onClick != null) {
                    Icon(
                        imageVector = HugeIcons.ArrowRight01,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (hasContent) {
                    Icon(
                        imageVector = if (expanded) HugeIcons.ArrowUp01 else HugeIcons.ArrowDown01,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 状态行：进度条在左、耗时在右。耗时单独占一行，数字变长也不会挤动标题
            if (progress != null) {
                Row(
                    modifier = Modifier
                        .then(
                            if (shouldFillMaxWidth) {
                                Modifier.fillMaxWidth()
                            } else {
                                Modifier
                            }
                        )
                        .drawBehind {
                            if (!isLast) {
                                val x = 12.dp.toPx()
                                drawLine(
                                    color = lineColor,
                                    start = Offset(x, 0f),
                                    end = Offset(x, size.height),
                                    strokeWidth = 1.dp.toPx(),
                                )
                            }
                        }
                        .padding(start = 32.dp, end = 2.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChainOfThoughtProgressBar(
                        running = progress.running,
                        fraction = progress.fraction,
                        failed = progress.failed,
                        modifier = Modifier.weight(1f),
                    )
                    progress.label?.invoke()
                }
            }

            // 展开内容（缩进对齐 label）
            val expandableContent = content
            if (expandableContent != null) {
                // 位移、淡出与模糊取同一条曲线：原先模糊是固定时长的 tween、位移是主题弹簧，
                // 收尾那一段位移已经收住、模糊还在推，尾巴上就露出一下硬过渡。
                // 进出共用同一组参数，收放两头手感一致。
                val collapseSpec = rememberSpatialSpec<IntSize>()
                val collapseBlurSpec = rememberSpatialSpec<Float>()
                val collapseFadeSpec = rememberEffectsSpec<Float>()
                MotionExpandCollapse(
                    visible = contentVisible,
                    enter = expandVertically(collapseSpec) + fadeIn(collapseFadeSpec),
                    exit = shrinkVertically(collapseSpec) + fadeOut(collapseFadeSpec),
                    maxBlurRadius = 5.dp,
                    enterBlurSpec = collapseBlurSpec,
                    exitBlurSpec = collapseBlurSpec,
                ) {
                    Box(
                        modifier = Modifier
                            .then(
                                if (shouldFillMaxWidth) {
                                    Modifier.fillMaxWidth()
                                } else {
                                    Modifier
                                }
                            )
                            .drawBehind {
                                if (!isLast) {
                                    val x = 12.dp.toPx()
                                    drawLine(
                                        color = lineColor,
                                        start = Offset(x, 0f),
                                        end = Offset(x, size.height),
                                        strokeWidth = 1.dp.toPx(),
                                    )
                                }
                            }
                            // 高度只由外面这一层收放带着走：收放动画的目标是子内容当前测量到的尺寸，
                            // 流式输出每长一行目标就换一次，这里再叠一条 animateContentSize 就是
                            // 两条弹簧互相追同一个高度，卡片会在目标附近来回摆
                            .padding(start = 32.dp, top = 4.dp, bottom = 8.dp)
                    ) {
                        expandableContent()
                    }
                }
            }
        }
    }
}

/**
 * 步骤头部单元（供原生思维链卡的头部槽用）。
 *
 * 与 [ChainOfThoughtStepContent] 的头两行同构：图标列、标题、附加信息、
 * 指示器，加可选的进度行。差异只有两条——不画时间线连线、不带点击，
 * 因为这两件事归 Java 卡：连线画在行 View 背后，点击路由在步骤行上。
 * 竖向 8dp 的内边距同样由槽位负责，这里只管内容本身。
 *
 * @param icon 节点图标；null 画默认圆点
 * @param label 标题区域
 * @param extra 标题右侧的附加信息（如待审批按钮）
 * @param expanded 展开态；非 null 且 [onIcon] 为 false 时画上/下箭头指示器
 * @param onIcon 指示器换成「打开详情」的右箭头（工具卡点击进详情，不是收放）
 * @param progress 第二行状态行；null 只显示标题行
 */
@Composable
internal fun ChainOfThoughtHeaderUnit(
    icon: (@Composable () -> Unit)?,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    extra: (@Composable () -> Unit)? = null,
    expanded: State<Boolean>? = null,
    onIcon: Boolean = false,
    progress: ChainOfThoughtProgress? = null,
) {
    Column(modifier = modifier) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.width(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier.size(20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (icon != null) {
                        Box(
                            modifier = Modifier.size(14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            icon()
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.onSurfaceVariant)
                        )
                    }
                }
            }

            Box(modifier = Modifier.weight(1f)) {
                label()
            }

            if (extra != null) {
                extra()
            }

            when {
                onIcon -> Icon(
                    imageVector = HugeIcons.ArrowRight01,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                expanded != null -> Icon(
                    imageVector = if (expanded.value) HugeIcons.ArrowUp01 else HugeIcons.ArrowDown01,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (progress != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 32.dp, end = 2.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChainOfThoughtProgressBar(
                    running = progress.running,
                    fraction = progress.fraction,
                    failed = progress.failed,
                    modifier = Modifier.weight(1f),
                )
                progress.label?.invoke()
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun ChainOfThoughtPreview() {
    // 定义步骤数据类
    data class StepData(
        val label: String,
        val icon: ImageVector?,
        val status: String?,
        val hasContent: Boolean = false,
        val hasOnClick: Boolean = false,
        val controlled: Boolean = false,
    )

    MaterialTheme {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text("Chain of thought")
                    }
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier.padding(innerPadding),
            ) {
                // 受控状态示例
                var controlledExpanded by remember { mutableStateOf(false) }

                ChainOfThought(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    steps = listOf(
                        StepData("Searching the web", HugeIcons.Search01, "3 results", hasContent = true),
                        StepData("Reading documents", HugeIcons.Sparkles, "Completed", hasOnClick = true),
                        StepData(
                            "Analyzing results (controlled)",
                            HugeIcons.Sparkles,
                            "In progress",
                            hasContent = true,
                            controlled = true
                        ),
                        StepData("Step without icon", null, null),
                        StepData("Final step", HugeIcons.Sparkles, "Done"),
                    ),
                    collapsedVisibleCount = 2,
                ) { step ->
                    val iconComposable: (@Composable () -> Unit)? = step.icon?.let {
                        {
                            Icon(
                                imageVector = it,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    val labelComposable: @Composable () -> Unit = {
                        Text(step.label, style = MaterialTheme.typography.bodyMedium)
                    }
                    val extraComposable: (@Composable () -> Unit)? = step.status?.let {
                        {
                            Text(
                                it,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    val onClickHandler: (() -> Unit)? = if (step.hasOnClick) {
                        { /* Open bottom sheet */ }
                    } else null
                    val contentComposable: (@Composable () -> Unit)? = if (step.hasContent) {
                        {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (step.label.contains("Search")) {
                                    listOf(
                                        "example.com - Example Domain",
                                        "docs.example.com - Documentation",
                                        "blog.example.com - Blog Post"
                                    ).forEach { result ->
                                        Text(
                                            text = "• $result",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                } else {
                                    Text(
                                        text = "This is expandable content showing detailed analysis. " +
                                            "It can contain multiple lines of text, code snippets, " +
                                            "or any other composable content.",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    } else null

                    if (step.controlled) {
                        // 受控版本
                        ControlledChainOfThoughtStep(
                            expanded = controlledExpanded,
                            onExpandedChange = { controlledExpanded = it },
                            icon = iconComposable,
                            label = labelComposable,
                            extra = extraComposable,
                            onClick = onClickHandler,
                            content = contentComposable,
                        )
                    } else {
                        // 非受控版本
                        ChainOfThoughtStep(
                            icon = iconComposable,
                            label = labelComposable,
                            extra = extraComposable,
                            onClick = onClickHandler,
                            content = contentComposable,
                        )
                    }
                }
            }
        }
    }
}
