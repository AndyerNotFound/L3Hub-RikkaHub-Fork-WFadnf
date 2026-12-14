package me.rerere.rikkahub.ui.pages.setting.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.res.stringResource
import me.rerere.ai.provider.ClaudePromptCacheTtl
import me.rerere.ai.provider.ProviderSetting
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupScope
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceButtons
import me.rerere.rikkahub.ui.components.ui.ConnectedChoiceLabel
import me.rerere.rikkahub.ui.components.ui.animatedFormItem
import me.rerere.rikkahub.ui.components.ui.animatedSwitchItem
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberOffsetSpec
import me.rerere.rikkahub.ui.theme.rememberSizeSpec
import me.rerere.rikkahub.ui.theme.rememberSpatialSpec

@Composable
internal fun ProviderOptions(provider: ProviderSetting.ApiKey, onEdit: (ProviderSetting) -> Unit) {
    val spatial = rememberSpatialSpec<Rect>()
    val effects = rememberEffectsSpec<Float>()
    val offset = rememberOffsetSpec()
    val size = rememberSizeSpec()
    SharedTransitionLayout {
        AnimatedContent(
            targetState = provider,
            // 只在协议变更时切换整组；改字段和开关不重建控件。
            contentKey = { it.editorType },
            transitionSpec = {
                (fadeIn(effects) togetherWith fadeOut(effects)) using SizeTransform { _, _ -> size }
            },
            label = "Provider options",
        ) { current ->
            val bounds = if (!LocalAnimationsEnabled.current) Modifier else Modifier.sharedBounds(
                sharedContentState = rememberSharedContentState("provider.options"),
                animatedVisibilityScope = this@AnimatedContent,
                boundsTransform = BoundsTransform { _, _ -> spatial },
                enter = fadeIn(effects),
                exit = fadeOut(effects),
            )
            val title = Modifier.animateEnterExit(
                enter = slideInVertically(offset) { it },
                exit = slideOutVertically(offset) { -it },
            )
            // 退场中的旧开关不能把已经切换的协议改回去。
            val edit: (ProviderSetting) -> Unit = { if (current.editorType == provider.editorType) onEdit(it) }
            CardGroup(modifier = bounds) {
                when (current) {
                    is ProviderSetting.OpenAI -> switchItem(
                        checked = current.includeHistoryReasoning,
                        onCheckedChange = { edit(current.copy(includeHistoryReasoning = it)) },
                        headlineContent = { Text(stringResource(R.string.setting_provider_page_include_history_reasoning), title) },
                    )
                    is ProviderSetting.Claude -> claudeOptions(current, title, edit)
                    is ProviderSetting.Google -> googleOptions(current, title, edit)
                }
            }
        }
    }
}

private fun CardGroupScope.claudeOptions(
    provider: ProviderSetting.Claude,
    title: Modifier,
    onEdit: (ProviderSetting) -> Unit,
) {
    switchItem(
        checked = provider.promptCaching,
        onCheckedChange = { onEdit(provider.copy(promptCaching = it)) },
        headlineContent = { Text(stringResource(R.string.setting_provider_page_claude_prompt_caching), title) },
    )
    animatedFormItem(
        visible = { provider.promptCaching },
        headlineContent = { Text(stringResource(R.string.setting_provider_page_claude_prompt_cache_ttl), title) },
    ) {
        ConnectedChoiceButtons(
            options = ClaudePromptCacheTtl.entries,
            selected = provider.promptCacheTtl,
            onSelect = { onEdit(provider.copy(promptCacheTtl = it)) },
        ) { ttl, selected ->
            ConnectedChoiceLabel(
                text = when (ttl) {
                    ClaudePromptCacheTtl.FIVE_MINUTES -> stringResource(R.string.setting_provider_page_claude_prompt_cache_ttl_5m)
                    ClaudePromptCacheTtl.ONE_HOUR -> stringResource(R.string.setting_provider_page_claude_prompt_cache_ttl_1h)
                },
                selected = selected,
            )
        }
    }
}

private fun CardGroupScope.googleOptions(
    provider: ProviderSetting.Google,
    title: Modifier,
    onEdit: (ProviderSetting) -> Unit,
) {
    val useServiceAccount = provider.vertexAI && provider.useServiceAccount
    switchItem(
        checked = provider.vertexAI,
        onCheckedChange = { onEdit(provider.copy(vertexAI = it)) },
        headlineContent = { Text(stringResource(R.string.setting_provider_page_vertex_ai), title) },
    )
    animatedSwitchItem(
        visible = { provider.vertexAI },
        checked = provider.useServiceAccount,
        onCheckedChange = { onEdit(provider.copy(useServiceAccount = it)) },
        headlineContent = { Text(stringResource(R.string.setting_provider_page_use_service_account), title) },
    )
    animatedSwitchItem(
        visible = { !provider.vertexAI || useServiceAccount },
        checked = provider.useInteractionsApi,
        onCheckedChange = { onEdit(provider.copy(useInteractionsApi = it)) },
        headlineContent = { Text("Interactions API (Beta)", title) },
        supportingContent = if (useServiceAccount) {
            { Text("Vertex AI only supports the global, us and eu locations; other locations use generateContent") }
        } else null,
    )
}
