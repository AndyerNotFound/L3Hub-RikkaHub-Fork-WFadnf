package me.rerere.rikkahub.ui.pages.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import java.util.Locale
import me.rerere.ai.provider.ProviderSetting
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.pages.setting.providerTypeTagLabel
import me.rerere.rikkahub.ui.pages.stats.formatCount
import me.rerere.rikkahub.ui.pages.stats.formatTokens
import me.rerere.rikkahub.ui.style.Card
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.adaptiveShape

/** 缓存占输入 Token 的比例；输入为 0 时返回 null，由调用方决定显示占位符。 */
internal fun cacheHitRatePercent(promptTokens: Long, cachedTokens: Long): Double? =
    if (promptTokens <= 0L) null else cachedTokens.coerceAtLeast(0L).toDouble() * 100.0 / promptTokens

internal fun formatCacheHitRate(promptTokens: Long, cachedTokens: Long): String =
    cacheHitRatePercent(promptTokens, cachedTokens)
        ?.let { String.format(Locale.US, "%.1f%%", it) }
        ?: "-"

internal data class ProfileLinePart(val text: String, val emphasized: Boolean = false)

private val PROFILE_PLACEHOLDER = Regex("%([1-9])\\$[ds]")

/**
 * 把带 %1$s / %2$d 占位符的本地化模板拆成片段，占位符位置标为 emphasized，交给 UI 加粗上色。
 * 纯 Kotlin 实现，方便直接在 JVM 单测里验证占位符顺序与多余数字不丢字。
 */
internal fun profileLineParts(template: String, values: List<String>): List<ProfileLinePart> {
    val parts = mutableListOf<ProfileLinePart>()
    var cursor = 0
    PROFILE_PLACEHOLDER.findAll(template).forEach { match ->
        if (match.range.first > cursor) {
            parts += ProfileLinePart(template.substring(cursor, match.range.first))
        }
        val index = match.groupValues[1].toInt() - 1
        parts += ProfileLinePart(values.getOrNull(index) ?: match.value, emphasized = true)
        cursor = match.range.last + 1
    }
    if (cursor < template.length) {
        parts += ProfileLinePart(template.substring(cursor))
    }
    return parts
}

/** OpenAGW `md-filled-card` + `.card-head`：标题、副标题、右侧文字按钮槽，下面接内容。 */
@Composable
internal fun ProfileAgwSectionCard(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = adaptiveShape(20.dp),
        colors = CustomColors.cardColorsOnSurfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (subtitle != null) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                trailing?.invoke()
            }
            content()
        }
    }
}

@Composable
internal fun ProfileAboutText(template: String, values: List<String>) {
    val parts = profileLineParts(template, values)
    val emphasisColor = MaterialTheme.colorScheme.primary
    val annotated = buildAnnotatedString {
        parts.forEach { part ->
            if (part.emphasized) {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = emphasisColor)) { append(part.text) }
            } else {
                append(part.text)
            }
        }
    }
    Text(
        text = annotated,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** OpenAGW `.stat-box`：细描边小框，主色粗数字在上，弱色标签在下。 */
@Composable
internal fun ProfileStatBox(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = adaptiveShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLargeEmphasized,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** OpenAGW「运行概览」：2×2 移动版 stat-row + 横向 ov-car 渠道小卡；只读本地配置，不发余额网络请求。 */
@Composable
internal fun ProfileProvidersOverviewCard(
    settings: Settings,
    groupOf: (ProviderSetting) -> String?,
    onOpenProvider: (ProviderSetting) -> Unit,
    onManageProviders: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val providers = settings.providers
    val enabledCount = providers.count { it.enabled }
    val totalModels = providers.sumOf { it.models.size }

    ProfileAgwSectionCard(
        title = stringResource(R.string.setting_page_providers),
        subtitle = stringResource(R.string.profile_page_providers_overview_subtitle),
        trailing = {
            TextButton(onClick = onManageProviders) {
                Text(stringResource(R.string.profile_page_manage_providers))
            }
        },
        modifier = modifier,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                ProfileStatBox(
                    label = stringResource(R.string.profile_page_stat_channels),
                    value = providers.size.toString(),
                    modifier = Modifier.weight(1f),
                )
                ProfileStatBox(
                    label = stringResource(R.string.profile_page_stat_enabled),
                    value = enabledCount.toString(),
                    modifier = Modifier.weight(1f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                ProfileStatBox(
                    label = stringResource(R.string.profile_page_stat_models),
                    value = formatCount(totalModels.toLong(), false),
                    modifier = Modifier.weight(1f),
                )
                ProfileStatBox(
                    label = stringResource(R.string.profile_page_stat_assistants),
                    value = settings.assistants.size.toString(),
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (providers.isEmpty()) {
            Text(
                text = stringResource(R.string.profile_page_providers_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(end = 4.dp),
            ) {
                items(items = providers, key = { it.id.toString() }) { provider ->
                    ProviderMiniCard(
                        provider = provider,
                        group = groupOf(provider),
                        onClick = { onOpenProvider(provider) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ProviderMiniCard(
    provider: ProviderSetting,
    group: String?,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier.width(236.dp),
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainerHigh,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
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
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = HugeIcons.ArrowRight01,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(14.dp),
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    shape = adaptiveShape(4.dp),
                    color = colors.secondaryContainer,
                    contentColor = colors.onSecondaryContainer,
                ) {
                    Text(
                        text = providerTypeTagLabel(provider),
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                    )
                }
                Text(
                    text = (group ?: stringResource(R.string.setting_provider_group_none)) +
                        " · " +
                        stringResource(R.string.setting_provider_page_model_count, provider.models.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** OpenAGW「统计」卡：横向可滑的 .stat-box 条，右侧「查看统计」。 */
@Composable
internal fun ProfileUsageOverviewCard(
    stats: ProfileOverviewStats,
    onOpenStats: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val metrics = listOf(
        stringResource(R.string.profile_page_stat_conversations) to formatCount(stats.conversations.toLong(), false),
        stringResource(R.string.profile_page_stat_prompt_tokens) to formatTokens(stats.promptTokens, false),
        stringResource(R.string.profile_page_stat_completion_tokens) to formatTokens(stats.completionTokens, false),
        stringResource(R.string.profile_page_stat_cache_hit) to formatCacheHitRate(stats.promptTokens, stats.cachedTokens),
    )
    ProfileAgwSectionCard(
        title = stringResource(R.string.stats_page_title),
        subtitle = stringResource(R.string.profile_page_usage_subtitle),
        trailing = {
            TextButton(onClick = onOpenStats) {
                Text(stringResource(R.string.profile_page_view_stats))
            }
        },
        modifier = modifier,
    ) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(end = 4.dp),
        ) {
            items(items = metrics) { (label, value) ->
                ProfileStatBox(
                    label = label,
                    value = if (stats.loaded) value else "···",
                    modifier = Modifier.width(132.dp),
                )
            }
        }
    }
}
