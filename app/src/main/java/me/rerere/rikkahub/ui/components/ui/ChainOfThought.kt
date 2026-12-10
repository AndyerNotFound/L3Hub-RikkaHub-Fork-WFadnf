package me.rerere.rikkahub.ui.components.ui

import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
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
import me.rerere.rikkahub.data.datastore.ChainOfThoughtStyle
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
 * 整组内容的展开档位。
 *
 * [Window] 只出现在文本样式的生成中：整组落在一扇 256dp 的可滚窗口里，
 * 既不占满整屏，也不是只剩一行摘要。点一次往下走一档，循环往复。
 */
private enum class ChainExpandState { Collapsed, Window, Expanded }

/**
 * 以时间线/步骤卡片的形式展示一组思考过程。
 *
 * 适用于承载推理步骤、工具调用步骤，或两者混合的链式内容。组件支持：
 * - 在步骤较多时自动折叠，仅展示最后若干步
 * - 点击顶部控制条展开/收起全部步骤
 * - 通过 [collapsedAdaptiveWidth] 控制折叠态是否保持自适应宽度
 * - 通过 [style] 切换卡片样式和文本样式
 *
 * @param modifier 外层容器的修饰符
 * @param cardColors 卡片配色，仅 [ChainOfThoughtStyle.CARD] 使用
 * @param border 卡片描边，仅 [ChainOfThoughtStyle.CARD] 使用
 * @param steps 需要渲染的步骤数据列表
 * @param collapsedVisibleCount 折叠时保留可见的尾部步骤数
 * @param collapsedAdaptiveWidth 是否在折叠态下使用内容自适应宽度（文本样式始终自适应）
 * @param style 展示样式
 * @param collapsedSummary 仅文本样式使用：提供后顶部改为一行可点击的摘要，折叠时整组只剩这一行
 *   （外加 [collapsedVisibleCount] 指定的尾部步骤，可传 0），点开后列出全部步骤
 * @param windowWhileLoading 生成中把整组内容放进一扇可滚窗口（上下渐变遮罩），
 *   高度取 [windowHeight]：文本样式 256dp、卡片样式沿用原版的 100dp 预览。
 *   窗口只在生成中封顶：生成结束时窗口长到内容本身的高度、遮罩淡掉，之后只剩「全部展开 / 全部收起」
 * @param windowHeight 窗口封顶高度
 * @param autoExpandWhileLoading 生成中自动展开一次整组：窗口要露出来才有东西可看。
 *   展开后用户自己收起仍然有效，直到下一次生成开始
 * @param collapseWhenLoadingEnds 生成结束时把整组收回一行摘要（「自动收起思考」）。
 *   只在真的从生成中翻到结束时生效，历史消息进来不会被收一次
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
    style: ChainOfThoughtStyle = ChainOfThoughtStyle.CARD,
    collapsedSummary: (@Composable () -> Unit)? = null,
    windowWhileLoading: Boolean = false,
    windowHeight: Dp = ScrollFadeWindowHeight,
    autoExpandWhileLoading: Boolean = false,
    collapseWhenLoadingEnds: Boolean = false,
    content: @Composable ChainOfThoughtScope.(T) -> Unit
) {
    var expandState by remember { mutableStateOf(ChainExpandState.Collapsed) }
    // 生成中才有那扇窗口；生成结束后只剩「全部展开 / 全部收起」两态
    val windowAvailable = windowWhileLoading
    // 生成中先露一次窗口：用户随后自己收起不会被反复顶回去；
    // 生成结束时窗口没了，停在窗口的那一档要么收掉、要么放开成全文
    var wasLoading by remember { mutableStateOf(autoExpandWhileLoading) }
    LaunchedEffect(autoExpandWhileLoading, collapseWhenLoadingEnds, windowAvailable) {
        if (autoExpandWhileLoading) {
            expandState = ChainExpandState.Window
        } else if (wasLoading && expandState == ChainExpandState.Window) {
            expandState = if (collapseWhenLoadingEnds) {
                ChainExpandState.Collapsed
            } else {
                ChainExpandState.Expanded
            }
        } else if (!windowAvailable && expandState == ChainExpandState.Window) {
            // 窗口没了（样式切走或生成结束）就落到最近的一档，别留在一个画不出来的状态里
            expandState = ChainExpandState.Expanded
        }
        wasLoading = autoExpandWhileLoading
    }
    // 生成中的窗口也要有开关：只有一步时本来没得折叠，但窗口封着 100dp / 256dp，
    // 不给一条「展开」就再也看不全了
    val canCollapse = steps.size > collapsedVisibleCount || windowWhileLoading
    val allVisible = expandState != ChainExpandState.Collapsed || (!canCollapse && !windowWhileLoading)
    // 折叠时藏起来的是最前面那几步；收起的尾部步骤始终保留。
    val hiddenSteps = if (canCollapse) steps.dropLast(collapsedVisibleCount) else emptyList()
    val visibleSteps = if (canCollapse) steps.takeLast(collapsedVisibleCount) else steps
    val shouldFillCollapseControlWidth = allVisible || !collapsedAdaptiveWidth
    val summary = collapsedSummary.takeIf { style == ChainOfThoughtStyle.TEXT }

    // 点一次往下走一档：收起 → 窗口 → 全文 → 收起。
    // 卡片样式的窗口只是生成中的自动预览，点它直接就展开成全文（原版控制条的手感）
    val tapOpensWindow = style == ChainOfThoughtStyle.TEXT && windowWhileLoading
    val advance: () -> Unit = {
        expandState = when (expandState) {
            ChainExpandState.Collapsed ->
                if (tapOpensWindow) ChainExpandState.Window else ChainExpandState.Expanded

            ChainExpandState.Window -> ChainExpandState.Expanded
            ChainExpandState.Expanded -> ChainExpandState.Collapsed
        }
    }

    val header: @Composable () -> Unit = {
        // 展开/收起控件永远在窗口外面：它是开关，不该跟着内容一起滚
        if (summary != null) {
            ChainOfThoughtSummaryHeader(
                // 窗口那一档也算「露出来了」，箭头跟着转下来
                expanded = expandState != ChainExpandState.Collapsed,
                // 所有步骤都已经露在外面（如第一步就在等待审批）时，没有可展开的内容
                onClick = if (canCollapse) advance else null,
                summary = summary,
            )
        } else if (canCollapse) {
            ChainOfThoughtCollapseControl(
                expanded = allVisible,
                hiddenCount = (steps.size - collapsedVisibleCount).coerceAtLeast(0),
                fillMaxWidth = style == ChainOfThoughtStyle.TEXT || shouldFillCollapseControlWidth,
                iconColumnWidth = style.iconColumnWidth,
                onClick = advance,
            )
        }
    }

    val stepsColumn: @Composable () -> Unit = {
        val lineColor = MaterialTheme.colorScheme.outlineVariant
        // 每个步骤只绘制自己的连线分段并在节点处留空，
        // 避免使用离屏合成 + BlendMode.Clear（离屏层过大时部分设备会退化，节点区域被清成黑块）。
        CompositionLocalProvider(
            LocalChainOfThoughtCollapsed provides (canCollapse && expandState == ChainExpandState.Collapsed)
        ) {
            Column {
                // 折叠掉的步骤整段收放，点「展开/收起」时高度、透明度与模糊一起过渡，
                // 不会像直接换列表那样一瞬间跳变。
                if (hiddenSteps.isNotEmpty()) {
                    MotionExpandCollapse(visible = allVisible) {
                        Column {
                            hiddenSteps.fastForEachIndexed { index, step ->
                                val scope = remember(index, lineColor, style) {
                                    ChainOfThoughtScopeImpl(
                                        isFirst = index == 0,
                                        isLast = false,
                                        lineColor = lineColor,
                                        style = style,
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
                    val scope = remember(isFirst, isLast, lineColor, style) {
                        ChainOfThoughtScopeImpl(
                            isFirst = isFirst,
                            isLast = isLast,
                            lineColor = lineColor,
                            style = style,
                        )
                    }
                    scope.content(step)
                }
            }
        }
    }

    when (style) {
        ChainOfThoughtStyle.CARD -> Card(
            // 全宽组件模式下整张卡片撑满父宽，和气泡、其它卡片对齐
            modifier = modifier.then(if (LocalFullWidthComponents.current) Modifier.fillMaxWidth() else Modifier),
            colors = cardColors,
            shape = adaptiveShape(20.dp),
            border = border,
        ) {
            // 这一层不要再套 animateContentSize：卡片高度由窗口与各步骤的收放负责，
            // 外面再跟一层会让两层弹簧互相追，展开时高度在目标附近来回摆
            Column(
                modifier = Modifier
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                header()
                // 生成中整组也封顶成一扇窗口（原版卡片是 100dp），点一次展开就是全文；
                // 步骤自己不再有第二层收放
                ScrollFadeWindow(
                    open = allVisible || visibleSteps.isNotEmpty(),
                    windowed = expandState == ChainExpandState.Window,
                    height = windowHeight,
                ) {
                    stepsColumn()
                }
            }
        }

        // 文本样式没有容器，步骤直接平铺在消息流里。
        // 整组始终在一扇可滚窗口里：生成中封顶 256dp（上下渐变遮罩），点一次放开成全文；
        // 生成结束时窗口长到全文高度、遮罩淡掉，之后只剩「全部展开 / 全部收起」两态
        ChainOfThoughtStyle.TEXT -> Column(modifier = modifier) {
            header()
            ScrollFadeWindow(
                // 折叠时尾部还露着步骤（比如等待审批的工具）就不能把窗口收到零高，
                // 否则那些按钮会跟着一起消失
                open = allVisible || visibleSteps.isNotEmpty(),
                windowed = expandState == ChainExpandState.Window,
                height = windowHeight,
            ) {
                stepsColumn()
            }
        }
    }
}

// 图标列宽度，折叠控制条、步骤图标和展开内容的缩进都按它对齐
private val ChainOfThoughtStyle.iconColumnWidth
    get() = when (this) {
        ChainOfThoughtStyle.CARD -> 24.dp
        ChainOfThoughtStyle.TEXT -> 20.dp
    }

/**
 * 文本样式的摘要行：摘要文字 + 紧跟的箭头，整行点击展开/收起整组步骤。
 * [onClick] 为 null 时没有可展开的步骤，不显示箭头也不响应点击。
 */
@Composable
private fun ChainOfThoughtSummaryHeader(
    expanded: Boolean,
    onClick: (() -> Unit)?,
    summary: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 4.dp)
            .padding(end = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.weight(1f, fill = false)) {
            summary()
        }
        if (onClick != null) {
            RotatingChevron(expanded = expanded)
        }
    }
}

/** 文本样式的箭头：收起时朝右，展开时旋转到朝下 */
@Composable
private fun RotatingChevron(expanded: Boolean) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
    )
    Icon(
        imageVector = HugeIcons.ArrowRight01,
        contentDescription = null,
        modifier = Modifier
            .size(14.dp)
            .rotate(rotation),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** 卡片样式的展开/折叠控制条：左侧图标与步骤图标对齐，右侧文字与步骤 label 对齐 */
@Composable
private fun ChainOfThoughtCollapseControl(
    expanded: Boolean,
    hiddenCount: Int,
    fillMaxWidth: Boolean,
    iconColumnWidth: Dp,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .then(if (fillMaxWidth) Modifier.fillMaxWidth() else Modifier)
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.width(iconColumnWidth),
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
            text = when {
                expanded -> stringResource(R.string.chain_of_thought_collapse)
                // 只有一步、没有藏起来的步骤：这时收着的是那扇窗口，文案说「展开」才对
                hiddenCount > 0 -> stringResource(R.string.chain_of_thought_show_more_steps, hiddenCount)
                else -> stringResource(R.string.chat_message_expand_content)
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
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
private fun ChainOfThoughtProgressBar(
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
    /** 当前展示样式，步骤组件据此选择文字样式和颜色，见 [stepLabelTextStyle] 等辅助函数 */
    val style: ChainOfThoughtStyle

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
     * 适合需要与外部状态联动的场景，例如「推理中预览 / 完成后收起」。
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
     * @param expandable 这一行自己还能不能收放；为 false 时（如内容已交给整组控制）不画箭头、不响应点击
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
        expandable: Boolean = true,
        content: (@Composable () -> Unit)? = null,
    )
}

/** 步骤标题的文字样式：卡片样式为加粗的 titleSmall，文本样式为常规字重的 bodyMedium */
val ChainOfThoughtScope.stepLabelTextStyle: TextStyle
    @Composable get() = when (style) {
        ChainOfThoughtStyle.CARD -> MaterialTheme.typography.titleSmall
        ChainOfThoughtStyle.TEXT -> MaterialTheme.typography.bodyMedium
    }

/** 步骤标题的最大行数，文本样式只显示一行 */
val ChainOfThoughtScope.stepLabelMaxLines: Int
    get() = when (style) {
        ChainOfThoughtStyle.CARD -> 2
        ChainOfThoughtStyle.TEXT -> 1
    }

/**
 * 步骤标题及附加信息的颜色。
 *
 * @param failed 步骤是否失败；只有文本样式会显示为红色
 */
@Composable
fun ChainOfThoughtScope.stepLabelColor(failed: Boolean = false): Color = when (style) {
    ChainOfThoughtStyle.CARD -> MaterialTheme.colorScheme.secondary
    ChainOfThoughtStyle.TEXT -> if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
}

/**
 * 步骤图标的着色。
 *
 * @param cardTint 卡片样式下使用的颜色
 * @param failed 步骤是否失败；只有文本样式会显示为红色
 */
@Composable
fun ChainOfThoughtScope.stepIconTint(
    cardTint: Color = LocalContentColor.current.copy(alpha = 0.7f),
    failed: Boolean = false,
): Color = when (style) {
    ChainOfThoughtStyle.CARD -> cardTint
    ChainOfThoughtStyle.TEXT -> if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
}

/**
 * 步骤展开内容的底块：文本样式没有卡片衬底，纯文本内容放进浅色圆角块里和正文区分开；
 * 卡片样式直接展示内容。自带底块的内容（代码、diff 等）不需要再包一层。
 */
@Composable
fun ChainOfThoughtScope.StepContentBlock(content: @Composable () -> Unit) {
    when (style) {
        ChainOfThoughtStyle.CARD -> content()
        ChainOfThoughtStyle.TEXT -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            content()
        }
    }
}

private class ChainOfThoughtScopeImpl(
    private val isFirst: Boolean,
    private val isLast: Boolean,
    private val lineColor: Color,
    override val style: ChainOfThoughtStyle,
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
        // 卡片样式只有一层展开：内容露不露跟着整组的展开状态走，步骤自己不收放。
        // 文本样式没有卡片衬底，通知这类块仍然可以单独点开（生成中的窗口里也一样）
        val chainExpanded = !LocalChainOfThoughtCollapsed.current
        var expanded by remember { mutableStateOf(false) }
        val singleLevel = style == ChainOfThoughtStyle.CARD
        ChainOfThoughtStepContent(
            icon = icon,
            label = label,
            extra = extra,
            progress = progress,
            onClick = onClick,
            collapsedAdaptiveWidth = collapsedAdaptiveWidth,
            expanded = if (singleLevel) chainExpanded else expanded,
            onExpandedChange = { expanded = it },
            contentVisible = if (singleLevel) chainExpanded else expanded,
            expandable = !singleLevel,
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
        expandable: Boolean,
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
            expandable = expandable,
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
        expandable: Boolean = true,
        content: @Composable (() -> Unit)?
    ) {
        when (style) {
            // 卡片样式只有一层：整张卡片收放，步骤自己不再单独收起
            ChainOfThoughtStyle.CARD -> CardStepContent(
                icon = icon,
                label = label,
                extra = extra,
                progress = progress,
                onClick = onClick,
                collapsedAdaptiveWidth = collapsedAdaptiveWidth,
                contentVisible = contentVisible,
                content = content,
            )

            ChainOfThoughtStyle.TEXT -> TextStepContent(
                icon = icon,
                label = label,
                extra = extra,
                progress = progress,
                onClick = onClick,
                expanded = expanded,
                onExpandedChange = onExpandedChange,
                contentVisible = contentVisible,
                expandable = expandable,
                content = content,
            )
        }
    }

    /**
     * 文本样式：图标 + 文字 + 紧跟在文字后面的箭头，步骤之间不画连线，
     * 展开内容左侧带一条竖线。耗时这类短文案直接跟在标题后面，不占第二行。
     */
    @Composable
    private fun TextStepContent(
        icon: @Composable (() -> Unit)?,
        label: @Composable (() -> Unit),
        extra: @Composable (() -> Unit)?,
        progress: ChainOfThoughtProgress?,
        onClick: (() -> Unit)?,
        expanded: Boolean,
        onExpandedChange: (Boolean) -> Unit,
        contentVisible: Boolean,
        expandable: Boolean = true,
        content: @Composable (() -> Unit)?
    ) {
        val hasContent = content != null
        val showContent = contentVisible && hasContent
        val iconColumnWidth = style.iconColumnWidth

        Column {
            // 整行可点击；文字不撑满（weight fill = false），箭头仍紧跟在文字后面
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (onClick != null) {
                            Modifier
                                .clip(MaterialTheme.shapes.small)
                                .clickable { onClick() }
                        } else if (hasContent && expandable) {
                            Modifier
                                .clip(MaterialTheme.shapes.small)
                                .clickable { onExpandedChange(!expanded) }
                        } else {
                            Modifier
                        }
                    )
                    .padding(vertical = 4.dp)
                    .padding(end = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.size(iconColumnWidth),
                    contentAlignment = Alignment.Center,
                ) {
                    if (icon != null) {
                        Box(
                            modifier = Modifier.size(16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            icon()
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.onSurfaceVariant)
                        )
                    }
                }

                // 不撑满，让箭头紧跟在文字后面；文字过长时再收缩
                Box(modifier = Modifier.weight(1f, fill = false)) {
                    label()
                }

                if (extra != null) {
                    extra()
                }

                // 文本样式不画进度条，第二行的耗时直接跟在文字后面；失败与否看图标和文字的颜色
                progress?.label?.invoke()

                // onClick 打开详情，箭头始终朝右；可展开的步骤随展开状态旋转
                if (onClick != null || (hasContent && expandable)) {
                    RotatingChevron(expanded = onClick == null && expanded)
                }
            }

            // 展开内容：左侧竖线对齐图标中心，内容与文字对齐
            if (hasContent) {
                MotionExpandCollapse(
                    visible = showContent,
                    maxBlurRadius = 5.dp,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .drawBehind {
                                val x = (iconColumnWidth / 2).toPx()
                                drawLine(
                                    color = lineColor,
                                    start = Offset(x, 0f),
                                    end = Offset(x, size.height),
                                    strokeWidth = 1.dp.toPx(),
                                )
                            }
                            .padding(start = iconColumnWidth + 8.dp, top = 2.dp, bottom = 8.dp)
                    ) {
                        content?.invoke()
                    }
                }
            }
        }
    }

    /**
     * 卡片样式：步骤之间用竖线串成时间线。
     *
     * 这里没有步骤级的展开：内容是否露出只由整张卡片的展开状态决定（[contentVisible]），
     * 行内只保留「打开详情」一种点击（[onClick]，如工具详情），不再有第二层收放。
     */
    @Composable
    private fun CardStepContent(
        icon: @Composable (() -> Unit)?,
        label: @Composable (() -> Unit),
        extra: @Composable (() -> Unit)?,
        progress: ChainOfThoughtProgress?,
        onClick: (() -> Unit)?,
        collapsedAdaptiveWidth: Boolean,
        contentVisible: Boolean,
        content: @Composable (() -> Unit)?
    ) {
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

                // 指示器：只有「打开详情」一种，卡片样式的步骤不再有展开/折叠箭头
                if (onClick != null) {
                    Icon(
                        imageVector = HugeIcons.ArrowRight01,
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
