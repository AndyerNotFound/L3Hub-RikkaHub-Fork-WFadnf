package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.time.Instant
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.supportsQuota
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Connect
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.formatGuardTime
import me.rerere.rikkahub.ui.components.ai.PianoTone
import me.rerere.rikkahub.ui.components.ai.ProviderQuotaText
import me.rerere.rikkahub.ui.components.ai.modelBandFraction
import me.rerere.rikkahub.ui.components.ui.Tag
import me.rerere.rikkahub.ui.components.ui.TagType
import me.rerere.rikkahub.ui.theme.JetbrainsMono
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import me.rerere.rikkahub.ui.theme.LocalUiSlots
import me.rerere.rikkahub.ui.theme.adaptiveShape
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberSizeSpec
import me.rerere.rikkahub.ui.theme.rememberSpatialSpec
import me.rerere.rikkahub.ui.theme.separationBorder

/** 开启后提供商卡与配置分区用 OpenAGW 详细样式；关闭回到原来的琴键简洁卡。 */
internal const val PROVIDER_OPENAGW_STYLE_KEY = "provider_openagw_detailed_style"

internal enum class ProviderTypeTagTone { OPENAI, CLAUDE, GOOGLE, NEUTRAL }

internal fun providerTypeTagLabel(provider: ProviderSetting): String = when (provider) {
    is ProviderSetting.OpenAI -> "OpenAI"
    is ProviderSetting.Claude -> "Claude"
    is ProviderSetting.Google -> "Gemini"
    is ProviderSetting.ChatGPT -> "ChatGPT"
    is ProviderSetting.Grok -> "Grok"
    is ProviderSetting.DeepSeekAccount -> "DeepSeek"
}

internal fun providerTypeTagTone(provider: ProviderSetting): ProviderTypeTagTone = when (provider) {
    is ProviderSetting.OpenAI, is ProviderSetting.ChatGPT -> ProviderTypeTagTone.OPENAI
    is ProviderSetting.Claude -> ProviderTypeTagTone.CLAUDE
    is ProviderSetting.Google -> ProviderTypeTagTone.GOOGLE
    is ProviderSetting.Grok, is ProviderSetting.DeepSeekAccount -> ProviderTypeTagTone.NEUTRAL
}

internal fun providerUsesResponsesTag(provider: ProviderSetting): Boolean =
    (provider as? ProviderSetting.OpenAI)?.useResponseApi == true

/** OpenAGW 摘要行的模型预览：最多取前 maxItems 个，优先展示远端模型 ID。 */
internal fun modelPreviewNames(models: List<Model>, maxItems: Int = 3): String =
    models.take(maxItems).joinToString("、") { model ->
        model.modelId.ifBlank { model.displayName }
    }

/** 提供商列表顶部的样式开关，直接读写 SharedPreferences。 */
@Composable
internal fun ProviderStyleSwitchRow(
    detailed: Boolean,
    onDetailedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = stringResource(R.string.setting_provider_openagw_style),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(R.string.setting_provider_openagw_style_desc),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Switch(
            checked = detailed,
            onCheckedChange = onDetailedChange,
        )
    }
}

/**
 * 简洁琴键卡与 OpenAGW 详细卡之间的 Material 3 容器变换：
 * sharedBounds 对同一张卡的边界做形变，OverlayClip 保持圆角裁剪，内容按 effects spec 交叉淡化。
 */
@Composable
internal fun AnimatedProviderCard(
    detailed: Boolean,
    transitionKey: String,
    modifier: Modifier = Modifier,
    compact: @Composable () -> Unit,
    detailedContent: @Composable () -> Unit,
) {
    val spatial = rememberSpatialSpec<Rect>()
    val effects = rememberEffectsSpec<Float>()
    val size = rememberSizeSpec()
    val clipShape = RoundedCornerShape(20.dp)

    SharedTransitionLayout(modifier = modifier) {
        AnimatedContent(
            targetState = detailed,
            transitionSpec = {
                (fadeIn(effects) togetherWith fadeOut(effects)) using SizeTransform { _, _ -> size }
            },
            label = "Provider card style",
        ) { isDetailed ->
            val bounds = if (!LocalAnimationsEnabled.current) {
                Modifier
            } else {
                Modifier.sharedBounds(
                    sharedContentState = rememberSharedContentState(transitionKey),
                    animatedVisibilityScope = this@AnimatedContent,
                    boundsTransform = BoundsTransform { _, _ -> spatial },
                    clipInOverlayDuringTransition = OverlayClip(clipShape),
                    enter = fadeIn(effects),
                    exit = fadeOut(effects),
                )
            }
            Box(modifier = bounds.fillMaxWidth()) {
                if (isDetailed) detailedContent() else compact()
            }
        }
    }
}

/**
 * OpenAGW `.card-item` 骨架（头行名称+胶囊+余额 / 摘要三行 / 分隔线+底部操作栏），
 * 右侧保留 LWA 的模型数琴键音带与启用状态竖条。
 */
@Composable
internal fun ProviderOpenAgwCard(
    provider: ProviderSetting,
    group: String?,
    proxyUrl: String?,
    maximum: Int,
    lockedUntil: Instant?,
    onClick: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onTest: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val stripe = 8.dp
    val band = 48.dp * modelBandFraction(provider.models.size, maximum)
    val statusColor = if (provider.enabled) PianoTone.GREEN.color else Color(0xFFE53935)
    val cardShape = MaterialTheme.shapes.large
    val cardContainer = LocalUiSlots.current.card

    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = cardShape,
        color = cardContainer,
        border = separationBorder(containerColor = cardContainer),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    val ltr = layoutDirection == LayoutDirection.Ltr
                    val statusX = if (ltr) size.width - stripe.toPx() else 0f
                    val bandX = if (ltr) size.width - stripe.toPx() - band.toPx() else stripe.toPx()
                    drawRect(
                        color = Color(0xFF90CAF9),
                        topLeft = Offset(bandX, 0f),
                        size = Size(band.toPx(), size.height),
                        alpha = 0.76f,
                    )
                    drawRect(
                        color = statusColor,
                        topLeft = Offset(statusX, 0f),
                        size = Size(stripe.toPx(), size.height),
                    )
                }
        ) {
            Column(
                modifier = Modifier.padding(
                    start = 12.dp,
                    end = stripe + band + 8.dp,
                    top = 10.dp,
                    bottom = 6.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // 头行：状态点 + 名称（弹性省略）+ 类型胶囊 + 右侧余额
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(
                                color = if (provider.enabled) colors.primary else colors.outline,
                                shape = CircleShape,
                            )
                    )
                    Text(
                        text = provider.name,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        ProviderTypeTag(provider)
                        if (providerUsesResponsesTag(provider)) {
                            ProviderSmallChip(
                                label = "Responses",
                                background = colors.primaryContainer,
                                foreground = colors.onPrimaryContainer,
                            )
                        }
                    }
                    if (provider.supportsQuota) {
                        ProviderQuotaText(
                            providerSetting = provider,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = colors.primary,
                            refreshIntervalMillis = provider.guard.quotaRefreshSeconds * 1_000L,
                            maxLines = 1,
                            modifier = Modifier.widthIn(max = 104.dp),
                        )
                    }
                }

                // 摘要行：Base URL（等宽）/ 模型数与预览 / 分组与代理附加行
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val addressLine = when (val p = provider) {
                        is ProviderSetting.ApiKey -> p.baseUrl.ifBlank { "-" }
                        is ProviderSetting.Account -> p.credential?.email
                            ?: p.credential?.displayName
                            ?: stringResource(R.string.setting_provider_page_account)
                    }
                    Text(
                        text = addressLine,
                        fontFamily = JetbrainsMono,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val countText = stringResource(R.string.setting_provider_page_model_count, provider.models.size)
                    val preview = modelPreviewNames(provider.models)
                    Text(
                        text = if (preview.isEmpty()) {
                            "$countText · ${stringResource(R.string.setting_provider_card_no_models)}"
                        } else {
                            "$countText · $preview"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val extras = buildList {
                        if (!group.isNullOrBlank()) add(group)
                        if (!proxyUrl.isNullOrBlank()) add(proxyUrl)
                    }
                    if (extras.isNotEmpty()) {
                        Text(
                            text = extras.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (lockedUntil != null || provider.name == "AiHubMix") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (lockedUntil != null) {
                            Tag(type = TagType.ERROR) {
                                Text(stringResource(R.string.setting_provider_page_locked, formatGuardTime(context, lockedUntil)))
                            }
                        }
                        if (provider.name == "AiHubMix") {
                            Tag(type = TagType.INFO) {
                                Text(stringResource(R.string.setting_provider_page_aihubmix_discount))
                            }
                        }
                    }
                }

                // 底部操作栏：左开关，右侧紧凑图标；顶部分隔线，整卡仍可点击进入详情
                Column {
                    HorizontalDivider(color = colors.outlineVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Switch(
                            checked = provider.enabled,
                            onCheckedChange = onToggleEnabled,
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        IconButton(onClick = onTest, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = HugeIcons.Connect,
                                contentDescription = stringResource(R.string.setting_provider_page_test_connection),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = HugeIcons.Delete01,
                                contentDescription = stringResource(R.string.delete),
                                tint = colors.error,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProviderTypeTag(provider: ProviderSetting) {
    val colors = MaterialTheme.colorScheme
    val (background, foreground) = when (providerTypeTagTone(provider)) {
        ProviderTypeTagTone.OPENAI -> Color(0xFF10A37F) to Color.White
        ProviderTypeTagTone.CLAUDE -> Color(0xFFD97757) to Color.White
        ProviderTypeTagTone.GOOGLE -> Color(0xFF4285F4) to Color.White
        ProviderTypeTagTone.NEUTRAL -> colors.secondaryContainer to colors.onSecondaryContainer
    }
    ProviderSmallChip(label = providerTypeTagLabel(provider), background = background, foreground = foreground)
}

@Composable
private fun ProviderSmallChip(label: String, background: Color, foreground: Color) {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = background,
        contentColor = foreground,
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
            ),
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** OpenAGW `.card-head` 分区卡：标题 + 副标题 + 右侧操作槽，分隔线下放内容。 */
@Composable
internal fun ProviderOpenAgwSectionCard(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val cardContainer = LocalUiSlots.current.card
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = adaptiveShape(20.dp),
        color = cardContainer,
        border = separationBorder(containerColor = cardContainer),
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmallEmphasized,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (subtitle != null) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                trailing?.invoke()
            }
            HorizontalDivider(color = colors.outlineVariant)
            content()
        }
    }
}
