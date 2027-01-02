package me.rerere.rikkahub.ui.pages.setting

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import me.rerere.rikkahub.ui.components.dock.DockScaffold as Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.ModelType
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.AiBrain01
import me.rerere.hugeicons.stroke.AiEditing
import me.rerere.hugeicons.stroke.Brain02
import me.rerere.hugeicons.stroke.BubbleChat
import me.rerere.hugeicons.stroke.Flowchart01
import me.rerere.hugeicons.stroke.ScanText
import me.rerere.hugeicons.stroke.Translate
import me.rerere.hugeicons.stroke.Zap
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.ui.components.ai.ModelListSheet
import me.rerere.rikkahub.ui.components.ai.ModelMultiListSheet
import me.rerere.rikkahub.ui.components.ai.ReasoningButton
import me.rerere.rikkahub.ui.components.ai.modelSettingItem
import me.rerere.rikkahub.ui.components.ai.rememberModelListState
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.AutoAIIcon
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.NumberSlider
import me.rerere.rikkahub.ui.components.ui.PagerTab
import me.rerere.rikkahub.ui.components.ui.PagerTabs
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.style.LargeFlexibleTopAppBar
import me.rerere.rikkahub.ui.theme.CustomColors
import org.koin.androidx.compose.koinViewModel

private const val DisplayedSubAgentIcons = 4

private enum class ModelSettingTab(
    override val icon: ImageVector,
    @param:StringRes private val labelRes: Int,
) : PagerTab {
    MODEL(HugeIcons.AiBrain01, R.string.setting_model_page_tab_model),
    PROMPT(HugeIcons.AiEditing, R.string.setting_model_page_tab_prompt);

    override val label: String
        @Composable get() = stringResource(labelRes)
}

@Composable
fun SettingModelPage(vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val pagerState = rememberPagerState { ModelSettingTab.entries.size }

    Scaffold(
        containerColor = CustomColors.pageContainerColor,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.setting_model_page_title)) },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
        ) {
            PagerTabs(
                pagerState = pagerState,
                tabs = ModelSettingTab.entries,
                modifier = Modifier.padding(bottom = 4.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
            )

            // 导航条的位置留在列表的内边距里，内容可以滚到它下面
            // 横向 16dp 与上游一致：CardGroup 自身不带外距
            val contentPadding = PaddingValues(
                start = 16.dp,
                top = 8.dp,
                end = 16.dp,
                bottom = innerPadding.calculateBottomPadding() + 16.dp,
            )
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) { page ->
                when (ModelSettingTab.entries[page]) {
                    ModelSettingTab.MODEL -> ModelSettingsPage(
                        settings = settings,
                        vm = vm,
                        contentPadding = contentPadding,
                    )

                    ModelSettingTab.PROMPT -> PromptSettingsPage(
                        settings = settings,
                        vm = vm,
                        contentPadding = contentPadding,
                    )
                }
            }
        }
    }
}

@Composable
private fun ModelSettingsPage(settings: Settings, vm: SettingVM, contentPadding: PaddingValues) {
    // 分组里放不了弹窗，各项的选择状态先在这里建好，弹窗统一放在列表后面
    val chatModel = rememberModelListState(
        modelId = settings.chatModelId,
        providers = settings.providers,
        type = ModelType.CHAT,
    )
    val fastModel = rememberModelListState(
        modelId = settings.fastModelId,
        providers = settings.providers,
        type = ModelType.CHAT,
    )
    val memoryModel = rememberModelListState(
        modelId = settings.memoryModelId,
        providers = settings.providers,
        type = ModelType.CHAT,
    )
    val translateModel = rememberModelListState(
        modelId = settings.translateModeId,
        providers = settings.providers,
        type = ModelType.CHAT,
    )
    val ocrModel = rememberModelListState(
        modelId = settings.ocrModelId,
        providers = settings.providers,
        type = ModelType.CHAT,
        types = setOf(ModelType.CHAT, ModelType.OCR),
    )
    val subAgentModels = rememberModelListState(
        modelId = null,
        providers = settings.providers,
        type = ModelType.CHAT,
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            val containerColor = MaterialTheme.colorScheme.primaryContainer
            val contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            CardGroup {
                // modelSettingItem 内部还是旧版行容器（在 components/ai 里，那份文件不在本次范围内）
                formItem {
                    modelSettingItem(
                        icon = HugeIcons.BubbleChat,
                        title = R.string.setting_model_page_chat_model,
                        description = R.string.setting_model_page_chat_model_desc,
                        state = chatModel,
                        iconContainerColor = containerColor,
                        iconContentColor = contentColor,
                    )
                }
            }
        }
        item {
            val containerColor = MaterialTheme.colorScheme.tertiaryContainer
            val contentColor = MaterialTheme.colorScheme.onTertiaryContainer
            // 标题、聊天建议和工具审批都用快速模型，相关的选项跟它放在一组
            CardGroup {
                // modelSettingItem 内部还是旧版行容器（在 components/ai 里，那份文件不在本次范围内）
                formItem {
                    modelSettingItem(
                        icon = HugeIcons.Zap,
                        title = R.string.setting_model_page_fast_model,
                        description = R.string.setting_model_page_fast_model_desc,
                        state = fastModel,
                        iconContainerColor = containerColor,
                        iconContentColor = contentColor,
                    )
                }
                item(
                    headlineContent = { Text(text = stringResource(R.string.assistant_page_thinking_budget)) },
                    trailingContent = {
                        ReasoningButton(
                            reasoningLevel = settings.fastModelReasoningLevel,
                            onUpdateReasoningLevel = {
                                vm.updateSettings { latest -> latest.copy(fastModelReasoningLevel = it) }
                            },
                            useL3HubStyle = settings.displaySetting.useL3HubReasoningStyle,
                        )
                    },
                )
                switchItem(
                    checked = settings.enableAutoTitle,
                    onCheckedChange = {
                        vm.updateSettings { latest -> latest.copy(enableAutoTitle = it) }
                    },
                    headlineContent = { Text(text = stringResource(R.string.setting_model_page_enable_auto_title)) },
                )
                switchItem(
                    checked = settings.enableSuggestion,
                    onCheckedChange = {
                        vm.updateSettings { latest -> latest.copy(enableSuggestion = it) }
                    },
                    headlineContent = { Text(text = stringResource(R.string.setting_model_page_enable_suggestion)) },
                )
                switchItem(
                    checked = settings.enableToolAutoApproval,
                    onCheckedChange = {
                        vm.updateSettings { latest -> latest.copy(enableToolAutoApproval = it) }
                    },
                    headlineContent = { Text(stringResource(R.string.setting_model_page_enable_tool_auto_approval)) },
                    supportingContent = {
                        Text(stringResource(R.string.setting_model_page_enable_tool_auto_approval_desc))
                    },
                )
            }
        }
        item {
            // 没设置时用快速模型，配色和它保持一致
            val containerColor = MaterialTheme.colorScheme.tertiaryContainer
            val contentColor = MaterialTheme.colorScheme.onTertiaryContainer
            CardGroup {
                // 不设置时跟着快速模型走，所以要能清掉
                // modelSettingItem 内部还是旧版行容器（在 components/ai 里，那份文件不在本次范围内）
                formItem {
                    modelSettingItem(
                        icon = HugeIcons.Brain02,
                        title = R.string.setting_model_page_memory_model,
                        description = R.string.setting_model_page_memory_model_desc,
                        state = memoryModel,
                        iconContainerColor = containerColor,
                        iconContentColor = contentColor,
                        placeholder = R.string.setting_model_page_memory_model_follow_fast,
                        onClear = { vm.updateSettings { latest -> latest.copy(memoryModelId = null) } },
                        clearContentDescription = R.string.setting_model_page_memory_model_follow_fast,
                    )
                }
                // 没设置时推理强度也跟着快速模型
                if (memoryModel.currentModel != null) {
                    item(
                        headlineContent = { Text(text = stringResource(R.string.assistant_page_thinking_budget)) },
                        trailingContent = {
                            ReasoningButton(
                                reasoningLevel = settings.memoryModelReasoningLevel,
                                onUpdateReasoningLevel = {
                                    vm.updateSettings { latest -> latest.copy(memoryModelReasoningLevel = it) }
                                },
                                useL3HubStyle = settings.displaySetting.useL3HubReasoningStyle,
                            )
                        },
                    )
                }
            }
        }
        item {
            val containerColor = MaterialTheme.colorScheme.tertiaryContainer
            val contentColor = MaterialTheme.colorScheme.onTertiaryContainer
            val selectedSubAgentModels = settings.subAgentModelIds.mapNotNull { modelId ->
                settings.providers.findModelById(modelId)
            }
            CardGroup {
                item(
                    onClick = { subAgentModels.open() },
                    leadingContent = {
                        CardGroupIcon(
                            icon = HugeIcons.Flowchart01,
                            containerColor = containerColor,
                            contentColor = contentColor,
                        )
                    },
                    headlineContent = { Text(stringResource(R.string.setting_model_page_sub_agent_models)) },
                    supportingContent = { Text(stringResource(R.string.setting_model_page_sub_agent_models_desc)) },
                    trailingContent = {
                        if (selectedSubAgentModels.isEmpty()) {
                            Text(
                                text = stringResource(R.string.setting_model_page_sub_agent_models_empty),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                selectedSubAgentModels.take(DisplayedSubAgentIcons).forEach { model ->
                                    AutoAIIcon(
                                        name = model.modelId,
                                        modifier = Modifier.size(28.dp),
                                        color = Color.Transparent,
                                    )
                                }
                                if (selectedSubAgentModels.size > DisplayedSubAgentIcons) {
                                    Text(
                                        text = "+${selectedSubAgentModels.size - DisplayedSubAgentIcons}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    },
                )
            }
        }
        item {
            val containerColor = MaterialTheme.colorScheme.secondaryContainer
            val contentColor = MaterialTheme.colorScheme.onSecondaryContainer
            // 只在明确选了一个看不了图的模型时提示；没配过 OCR 模型属于正常情况
            val ocrWarning = ocrModel.currentModel
                ?.takeIf { it.type == ModelType.CHAT }
                ?.takeUnless { it.inputModalities.contains(Modality.IMAGE) }
                ?.let { R.string.setting_model_page_ocr_model_missing }
            CardGroup {
                // modelSettingItem 内部还是旧版行容器（在 components/ai 里，那份文件不在本次范围内）
                formItem {
                    modelSettingItem(
                        icon = HugeIcons.Translate,
                        title = R.string.setting_model_page_translate_model,
                        description = R.string.setting_model_page_translate_model_desc,
                        state = translateModel,
                        iconContainerColor = containerColor,
                        iconContentColor = contentColor,
                    )
                }
                formItem {
                    modelSettingItem(
                        icon = HugeIcons.ScanText,
                        title = R.string.setting_model_page_ocr_model,
                        description = R.string.setting_model_page_ocr_model_desc,
                        state = ocrModel,
                        iconContainerColor = containerColor,
                        iconContentColor = contentColor,
                        warning = ocrWarning,
                    )
                }
                formItem(
                    headlineContent = { Text(stringResource(R.string.setting_model_image_send_quality)) },
                    supportingContent = { Text(stringResource(R.string.setting_model_image_send_quality_desc)) },
                ) {
                    var quality by remember(settings.imageSendQuality) {
                        mutableIntStateOf(settings.imageSendQuality.coerceIn(0, 100))
                    }
                    NumberSlider(
                        value = quality,
                        valueRange = 0..100,
                        steps = 0,
                        onValueChange = { quality = it },
                        onValueChangeFinished = {
                            val committed = quality
                            vm.updateSettings { latest -> latest.copy(imageSendQuality = committed) }
                        },
                    )
                }
            }
        }
    }

    ModelListSheet(state = chatModel) {
        vm.updateSettings { latest -> latest.copy(chatModelId = it.id) }
    }
    ModelListSheet(state = fastModel) {
        vm.updateSettings { latest -> latest.copy(fastModelId = it.id) }
    }
    ModelListSheet(state = memoryModel) {
        vm.updateSettings { latest -> latest.copy(memoryModelId = it.id) }
    }
    ModelListSheet(state = translateModel) {
        vm.updateSettings { latest -> latest.copy(translateModeId = it.id) }
    }
    ModelListSheet(state = ocrModel) {
        vm.updateSettings { latest -> latest.copy(ocrModelId = it.id) }
    }
    ModelMultiListSheet(
        state = subAgentModels,
        selectedModelIds = settings.subAgentModelIds.toSet(),
        onSelectionChange = { selected ->
            // 保留选择顺序：已有项维持原位，新勾选的按选择结果追加。
            vm.updateSettings { latest ->
                val ordered = latest.subAgentModelIds.filter { it in selected }
                    .let { kept -> kept + selected.filter { it !in kept } }
                latest.copy(subAgentModelIds = ordered)
            }
        },
    )
}
