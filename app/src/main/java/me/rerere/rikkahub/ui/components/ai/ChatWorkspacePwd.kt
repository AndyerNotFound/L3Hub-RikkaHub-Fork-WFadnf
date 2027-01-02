package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.BackgroundEffectType
import me.rerere.rikkahub.data.datastore.effectiveBackgroundEffect
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.model.WorkspaceFolderBinding
import me.rerere.rikkahub.ui.components.ui.LocalGlassHazeState
import me.rerere.rikkahub.ui.components.ui.effectSurface
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.theme.LocalDarkMode
import me.rerere.rikkahub.ui.theme.LocalUiSlots
import me.rerere.rikkahub.ui.theme.motionFastFloatAsState

private val WorkspacePwdHeight = 32.dp

/** 胶囊离输入栏留一点缝，不然两段玻璃会贴成一块看不出边界。 */
private val WorkspacePwdGap = 6.dp

/**
 * 输入栏外侧上方的会话工作目录。
 *
 * 每条是一枚玻璃胶囊：和输入栏共用 `inputBar` 底色与 `effectSurface` 特效，左侧圆形目录图标、
 * 右侧下拉箭头提示可点。单工作区只显示路径并占满一条；多个工作区按绑定顺序横滑，
 * 每项等宽，主工作区在前，显示「工作区名 · 路径」。长路径省略开头，保留目录末尾。
 */
@Composable
internal fun ChatWorkspacePwd(
    workspaces: List<WorkspaceEntity>,
    effectiveCwds: Map<String, String>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = LocalGlassHazeState.current,
) {
    if (workspaces.isEmpty()) return
    val multiple = workspaces.size > 1
    val selectLabel = stringResource(R.string.workspace_cwd_select_directory)
    BoxWithConstraints(modifier.fillMaxWidth().padding(bottom = WorkspacePwdGap)) {
        // 横滑容器会给子项无限宽。固定每项宽度，长路径保留尾部，也总是露出下一个工作区。
        val itemWidth = if (multiple) maxWidth * 0.85f else maxWidth
        Row(
            modifier = if (multiple) Modifier.horizontalScroll(rememberScrollState()) else Modifier,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            workspaces.forEach { workspace ->
                key(workspace.id) {
                    val cwd = effectiveCwds[workspace.id]
                    val path = remember(workspace, cwd) { WorkspaceFolderBinding.displayDefaultPath(workspace, cwd) }
                    WorkspacePwdChip(
                        workspaceName = workspace.name.takeIf { multiple },
                        path = path,
                        width = itemWidth,
                        onClick = { onSelect(workspace.id) },
                        onClickLabel = selectLabel,
                        hazeState = hazeState,
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkspacePwdChip(
    workspaceName: String?,
    path: String,
    width: Dp,
    onClick: () -> Unit,
    onClickLabel: String,
    hazeState: HazeState?,
) {
    val colors = MaterialTheme.colorScheme
    val displaySetting = LocalSettings.current.displaySetting
    val effects = displaySetting.effectiveBackgroundEffect != BackgroundEffectType.OFF
    // 和输入栏同一块底色、同一条特效路径，胶囊浮在消息列表上时底是同一层玻璃。
    val baseColor = LocalUiSlots.current.inputBar
    val dark = LocalDarkMode.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // 按下整条轻轻缩一下，和 dock 按钮同一档手指手感。
    val scale by motionFastFloatAsState(if (pressed) 0.97f else 1f, label = "workspacePwdPress")
    val shape = RoundedCornerShape(percent = 50)
    val border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.65f))
    Row(
        modifier = Modifier
            .width(width)
            .heightIn(min = WorkspacePwdHeight)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .then(
                if (effects) {
                    Modifier.effectSurface(
                        shape = shape,
                        baseColor = baseColor,
                        hazeState = hazeState,
                        displaySetting = displaySetting,
                    )
                } else {
                    Modifier.background(baseColor)
                }
            )
            // 顶部一道很淡的高光：深色下像玻璃边缘，浅色下几乎看不见。
            .drawBehind {
                drawRect(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = if (dark) 0.10f else 0.30f),
                            Color.Transparent,
                        ),
                        endY = size.height,
                    )
                )
            }
            .border(border, shape)
            .clickable(
                interactionSource = interaction,
                indication = ripple(),
                role = Role.Button,
                onClickLabel = onClickLabel,
                onClick = onClick,
            )
            .padding(start = 5.dp, end = 9.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(colors.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = HugeIcons.Folder01,
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = colors.onPrimaryContainer,
            )
        }
        Spacer(Modifier.width(7.dp))
        if (workspaceName != null) {
            Text(
                text = workspaceName,
                modifier = Modifier.widthIn(max = width * 0.35f),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = " · ",
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Text(
            text = path,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelMedium.copy(textDirection = TextDirection.Ltr),
            color = colors.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.StartEllipsis,
        )
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = HugeIcons.ArrowDown01,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = colors.onSurfaceVariant.copy(alpha = 0.72f),
        )
    }
}
