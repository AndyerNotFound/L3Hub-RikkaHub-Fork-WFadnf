package me.rerere.rikkahub.ui.components.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.ui.navigation.containerTransformSource
import me.rerere.rikkahub.ui.navigation.rememberContainerTransformRecorder
import me.rerere.rikkahub.ui.style.OptionRowInnerCorner
import me.rerere.rikkahub.ui.style.OptionRowOuterCorner
import me.rerere.rikkahub.ui.style.optionRowItemShapes
import me.rerere.rikkahub.ui.style.optionRowShape
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.LocalUiSlots
import kotlin.math.roundToInt

private data class CardGroupItem(
    val onClick: (() -> Unit)?,
    val onLongClick: (() -> Unit)? = null,
    val modifier: Modifier,
    val overlineContent: (@Composable () -> Unit)?,
    val headlineContent: (@Composable () -> Unit)?,
    val supportingContent: (@Composable () -> Unit)?,
    val leadingContent: (@Composable () -> Unit)?,
    val trailingContent: (@Composable () -> Unit)?,
    val colors: ListItemColors?,
    // 不为空时是表单项，标题行下方接这块内容
    val formContent: (@Composable ColumnScope.() -> Unit)? = null,
    // 从属项：随开关出现/消失，渲染时这一项自己做尺寸收放，不牵动组内其它行
    val animatedVisible: (() -> Boolean)? = null,
)

@DslMarker
private annotation class CardGroupDsl

@CardGroupDsl
interface CardGroupScope {
    fun item(
        onClick: (() -> Unit)? = null,
        onLongClick: (() -> Unit)? = null,
        modifier: Modifier = Modifier,
        overlineContent: (@Composable () -> Unit)? = null,
        supportingContent: (@Composable () -> Unit)? = null,
        leadingContent: (@Composable () -> Unit)? = null,
        trailingContent: (@Composable () -> Unit)? = null,
        colors: ListItemColors? = null,
        headlineContent: @Composable () -> Unit,
        animatedVisible: (() -> Boolean)? = null,
    )

    // 表单项：标题行下方带一块自定义内容（输入框、滑块等），不传标题时整项都是自定义内容
    fun formItem(
        modifier: Modifier = Modifier,
        headlineContent: (@Composable () -> Unit)? = null,
        supportingContent: (@Composable () -> Unit)? = null,
        leadingContent: (@Composable () -> Unit)? = null,
        trailingContent: (@Composable () -> Unit)? = null,
        animatedVisible: (() -> Boolean)? = null,
        content: @Composable ColumnScope.() -> Unit,
    )
}

private class CardGroupScopeImpl : CardGroupScope {
    val items = mutableListOf<CardGroupItem>()

    override fun item(
        onClick: (() -> Unit)?,
        onLongClick: (() -> Unit)?,
        modifier: Modifier,
        overlineContent: (@Composable () -> Unit)?,
        supportingContent: (@Composable () -> Unit)?,
        leadingContent: (@Composable () -> Unit)?,
        trailingContent: (@Composable () -> Unit)?,
        colors: ListItemColors?,
        headlineContent: @Composable () -> Unit,
        animatedVisible: (() -> Boolean)?,
    ) {
        items.add(
            CardGroupItem(
                onClick = onClick,
                onLongClick = onLongClick,
                modifier = modifier,
                overlineContent = overlineContent,
                headlineContent = headlineContent,
                supportingContent = supportingContent,
                leadingContent = leadingContent,
                trailingContent = trailingContent,
                colors = colors,
                animatedVisible = animatedVisible,
            )
        )
    }

    override fun formItem(
        modifier: Modifier,
        headlineContent: (@Composable () -> Unit)?,
        supportingContent: (@Composable () -> Unit)?,
        leadingContent: (@Composable () -> Unit)?,
        trailingContent: (@Composable () -> Unit)?,
        animatedVisible: (() -> Boolean)?,
        content: @Composable ColumnScope.() -> Unit,
    ) {
        items.add(
            CardGroupItem(
                onClick = null,
                modifier = modifier,
                overlineContent = null,
                headlineContent = headlineContent,
                supportingContent = supportingContent,
                leadingContent = leadingContent,
                trailingContent = trailingContent,
                colors = null,
                formContent = content,
                animatedVisible = animatedVisible,
            )
        )
    }
}

// 带开关的项，点整行也能切换
fun CardGroupScope.switchItem(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    supportingContent: (@Composable () -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    headlineContent: @Composable () -> Unit,
) = item(
    onClick = if (enabled) {
        { onCheckedChange(!checked) }
    } else null,
    modifier = modifier,
    supportingContent = supportingContent,
    leadingContent = leadingContent,
    trailingContent = {
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    },
    headlineContent = headlineContent,
)

// 随开关出现的从属行：只有这一项自己做尺寸收放
fun CardGroupScope.animatedItem(
    visible: () -> Boolean,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    overlineContent: (@Composable () -> Unit)? = null,
    supportingContent: (@Composable () -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    colors: ListItemColors? = null,
    headlineContent: @Composable () -> Unit,
) = item(
    onClick = onClick,
    modifier = modifier,
    overlineContent = overlineContent,
    supportingContent = supportingContent,
    leadingContent = leadingContent,
    trailingContent = trailingContent,
    colors = colors,
    headlineContent = headlineContent,
    animatedVisible = visible,
)

// 随开关出现的从属开关项
fun CardGroupScope.animatedSwitchItem(
    visible: () -> Boolean,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    supportingContent: (@Composable () -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    headlineContent: @Composable () -> Unit,
) = item(
    onClick = if (enabled) {
        { onCheckedChange(!checked) }
    } else null,
    modifier = modifier,
    supportingContent = supportingContent,
    leadingContent = leadingContent,
    trailingContent = {
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    },
    headlineContent = headlineContent,
    animatedVisible = visible,
)

// 随开关出现的从属表单项
fun CardGroupScope.animatedFormItem(
    visible: () -> Boolean,
    modifier: Modifier = Modifier,
    headlineContent: (@Composable () -> Unit)? = null,
    supportingContent: (@Composable () -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) = formItem(
    modifier = modifier,
    headlineContent = headlineContent,
    supportingContent = supportingContent,
    leadingContent = leadingContent,
    trailingContent = trailingContent,
    animatedVisible = visible,
    content = content,
)

// 分组里第 index 项的形状，给不方便走 CardGroup 的列表（比如可拖拽排序的）用。
// 口径与选项行同一份：首项顶角、末项底角是大圆角，接缝处是小圆角，半径跟着「边角大小」缩放
@Composable
@ReadOnlyComposable
fun cardGroupItemShape(index: Int, count: Int): Shape = optionRowShape(index = index, count = count)

// 列表项开头带圆形底色的图标
@Composable
fun CardGroupIcon(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    val animatedContainerColor by animateColorAsState(
        targetValue = containerColor,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
    )
    val animatedContentColor by animateColorAsState(
        targetValue = contentColor,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
    )
    Box(
        modifier = modifier
            .size(40.dp)
            .background(animatedContainerColor, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = animatedContentColor,
        )
    }
}

// 标题行右侧显示当前取值的小标签，比如滑块的数值
@Composable
fun CardGroupValue(
    text: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            // 等宽数字，拖动滑块时标签宽度不跳
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            maxLines = 1,
        )
    }
}

@Composable
private fun CardGroupFormItem(
    item: CardGroupItem,
    formContent: @Composable ColumnScope.() -> Unit,
    count: Int,
    index: Int,
) {
    val shape = cardGroupItemShape(index, count)
    val colors = CustomColors.listItemColors
    Surface(
        modifier = item.modifier.fillMaxWidth(),
        shape = shape,
        color = colors.containerColor,
        contentColor = androidx.compose.material3.contentColorFor(colors.containerColor),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (item.headlineContent != null || item.leadingContent != null || item.trailingContent != null) {
                Row(
                    // 和 ListItem 一致：带说明文字时，两侧内容靠上对齐
                    verticalAlignment = if (item.supportingContent != null) Alignment.Top else Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    item.leadingContent?.invoke()
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        item.headlineContent?.let { headline ->
                            ProvideTextStyle(MaterialTheme.typography.bodyLarge, headline)
                        }
                        item.supportingContent?.let { supporting ->
                            CompositionLocalProvider(
                                LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant
                            ) {
                                ProvideTextStyle(MaterialTheme.typography.bodyMedium, supporting)
                            }
                        }
                    }
                    item.trailingContent?.invoke()
                }
            }
            formContent()
        }
    }
}

@Composable
private fun CardGroupEntry(
    item: CardGroupItem,
    count: Int,
    index: Int,
) {
    val formContent = item.formContent
    if (formContent != null) {
        CardGroupFormItem(item = item, formContent = formContent, count = count, index = index)
    } else {
        CardGroupListItem(item = item, count = count, index = index)
    }
}

// 遮罩裁剪：子内容按自然高度测量，容器只报出可见高度并裁掉溢出部分。
// 行本身不被压缩，露出的过程就是它被逐渐揭开的过程。
@Composable
private fun MaskReveal(
    progress: Float,
    content: @Composable () -> Unit,
) {
    Layout(content = content, modifier = Modifier.clipToBounds()) { measurables, constraints ->
        val placeable = measurables.first().measure(constraints.copy(minHeight = 0))
        val height = (placeable.height * progress).roundToInt().coerceIn(0, placeable.height)
        layout(placeable.width, height) {
            placeable.place(0, 0)
        }
    }
}

@Composable
private fun CardGroupListItem(
    item: CardGroupItem,
    count: Int,
    index: Int,
) {
    // 分组形状：首项顶角、末项底角是大圆角，中间的小圆角；按下时圆角带弹性缩回。
    // 不可点的行没有交互源，交回静止形状就行，不动画。
    val interactionSource = remember { MutableInteractionSource() }
    val shapes = optionRowItemShapes(
        index = index,
        count = count,
        interactionSource = if (item.onClick != null) interactionSource else null,
    )
    // 点这一行会开一页时，容器变换从这一行展开、返回时收回这一行
    val corner = if (index == 0 || index == count - 1) OptionRowOuterCorner else OptionRowInnerCorner
    val containerTransform = rememberContainerTransformRecorder(corner = corner)
    // TEMP-DIAG：验完删掉
    val context = androidx.compose.ui.platform.LocalContext.current
    val onItemClick = item.onClick
    // Explicit row colors (selection, warnings) remain owned by the caller.
    val colors = item.colors ?: CustomColors.listItemColors

    SegmentedListItem(
        shapes = shapes,
        modifier = item.modifier
            .fillMaxWidth()
            .containerTransformSource(containerTransform),
        overlineContent = item.overlineContent,
        supportingContent = item.supportingContent,
        leadingContent = item.leadingContent,
        trailingContent = item.trailingContent,
        colors = colors,
        onClick = {
            if (onItemClick != null) {
                containerTransform.record()
                // TEMP-DIAG：验完删掉
                android.widget.Toast.makeText(
                    context,
                    "容器变换·${containerTransform.debugText()}",
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            }
            onItemClick?.invoke()
        },
        onLongClick = item.onLongClick,
        interactionSource = interactionSource,
        content = item.headlineContent ?: {},
    )
}

@Composable
fun CardGroup(
    modifier: Modifier = Modifier,
    title: (@Composable () -> Unit)? = null,
    content: CardGroupScope.() -> Unit,
) {
    val scope = CardGroupScopeImpl()
    scope.content()

    // 卡片高度不在这里做动画：整卡 animateContentSize 会把不相关的行一起拉伸。
    // 需要收放的从属项由 animatedItem / animatedFormItem / animatedSwitchItem 自己处理。
    Column(modifier = modifier) {
        if (title != null) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary) {
                ProvideTextStyle(MaterialTheme.typography.titleSmallEmphasized) {
                    Box(modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 8.dp)) {
                        title()
                    }
                }
            }
        }
        // 从属项走遮罩裁剪：行按自然高度排版，只露出可见的那一段。
        // 行本身不缩放，高度变化自然带动下方让位，圆角与间距因此不会错位。
        val items = scope.items
        val progresses = ArrayList<Float>(items.size)
        items.forEach { item ->
            val check = item.animatedVisible
            if (check == null) {
                progresses += 1f
            } else {
                val shown = check()
                val progress by animateFloatAsState(
                    targetValue = if (shown) 1f else 0f,
                    animationSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>(),
                    label = "cardGroupReveal",
                )
                progresses += progress
            }
        }
        // 高度归零的项才让出形状名额与间距；收到一半的仍占着，
        // 否则末项会中途换人，圆角跳一下
        val laidOut = BooleanArray(items.size) { items[it].animatedVisible == null || progresses[it] > 0f }
        val visibleCount = laidOut.count { it }
        var shapeIndex = 0
        var rendered = 0
        items.forEachIndexed { index, item ->
            if (!laidOut[index]) return@forEachIndexed
            val slot = shapeIndex++
            val needsGap = rendered++ > 0
            if (item.animatedVisible == null) {
                if (needsGap) Spacer(modifier = Modifier.height(ListItemDefaults.SegmentedGap))
                CardGroupEntry(item = item, count = visibleCount, index = slot)
            } else {
                MaskReveal(progress = progresses[index]) {
                    Column {
                        if (needsGap) Spacer(modifier = Modifier.height(ListItemDefaults.SegmentedGap))
                        CardGroupEntry(item = item, count = visibleCount, index = slot)
                    }
                }
            }
        }

    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun CardGroupPreview() {
    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = {
                    Text("Card Group")
                },
                colors = CustomColors.topBarColors,
            )
        },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
        ) {
            CardGroup(
                modifier = Modifier.padding(horizontal = 16.dp),
                title = { Text("About") },
            ) {
                item(
                    headlineContent = { Text("第一项") },
                )
                item(
                    headlineContent = { Text("第二项") },
                    supportingContent = { Text("支持文本") },
                )
                item(
                    onClick = {},
                    headlineContent = { Text("第三项") },
                    trailingContent = { Text("→") },
                )
            }
        }
    }
}
