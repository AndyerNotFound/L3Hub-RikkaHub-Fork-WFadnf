package me.rerere.rikkahub.ui.pages.setting

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.moriafly.salt.ui.sheet.SheetDetent
import com.moriafly.salt.ui.sheet.SheetDisplayMode
import kotlin.uuid.Uuid
import me.rerere.ai.provider.DEFAULT_MAX_OUTPUT_TOKENS
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.availableKeys
import me.rerere.ai.registry.ModelRegistry
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.MoneyBag02
import me.rerere.hugeicons.stroke.Package01
import me.rerere.hugeicons.stroke.ScanText
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.Tools
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.model.applyContextMaxPreset
import me.rerere.rikkahub.ui.components.ai.ModelListSheet
import me.rerere.rikkahub.ui.components.ai.modelSettingItem
import me.rerere.rikkahub.ui.components.ai.rememberModelListState
import me.rerere.rikkahub.ui.components.ui.ActionMenuOverlay
import me.rerere.rikkahub.ui.components.ui.AutoAIIcon
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupScope
import me.rerere.rikkahub.ui.components.ui.LocalActionMenuHost
import me.rerere.rikkahub.ui.components.ui.NumberDraftField
import me.rerere.rikkahub.ui.components.ui.PagerTab
import me.rerere.rikkahub.ui.components.ui.PagerTabs
import me.rerere.rikkahub.ui.components.ui.actionMenuBackdrop
import me.rerere.rikkahub.ui.components.ui.rememberActionMenuHost
import me.rerere.rikkahub.ui.components.ui.rememberNumberDraft
import me.rerere.rikkahub.ui.components.ui.shadow.Button
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.pages.assistant.detail.CustomBodies
import me.rerere.rikkahub.ui.pages.assistant.detail.CustomHeaders
import me.rerere.rikkahub.ui.pages.setting.components.ModelOptionCard
import me.rerere.rikkahub.ui.pages.setting.components.PriceRuleSettings
import me.rerere.rikkahub.ui.pages.setting.components.PricingInput
import me.rerere.rikkahub.ui.pages.setting.components.ProviderConfigure
import me.rerere.rikkahub.ui.pages.setting.components.ProviderTypeIcon
import me.rerere.rikkahub.ui.pages.setting.components.editorType
import me.rerere.rikkahub.ui.style.IconButton
import me.rerere.rikkahub.ui.style.Switch
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.ui.components.SaltModalSheet
import org.koin.androidx.compose.koinViewModel

/** 每次打开都是新会话。关闭时保留草稿，让 Salt 播完退场。 */
internal class ModelEditorSession(
    val providerId: Uuid,
    val modelId: String? = null,
    val keyIndex: Int? = null,
    val accountId: String? = null,
) {
    var visible by mutableStateOf(true)
        private set

    fun close() { visible = false }
}

@Composable
internal fun ModelEditorSheet(session: ModelEditorSession?) {
    if (session == null) return
    key(session) {
        ModelEditorContent(session)
    }
}

@Composable
private fun ModelEditorContent(session: ModelEditorSession, vm: SettingVM = koinViewModel()) {
    val providerId = session.providerId
    val modelId = session.modelId
    val keyIndex = session.keyIndex
    val accountId = session.accountId
    val settings by vm.settings.collectAsStateWithLifecycle()
    val provider = settings.providers.find { it.id == providerId }

    // 已保存值每次组合都重新取一份：外部写入要能看见，但不进草稿的键
    val saved = modelId?.let { id -> provider?.models?.find { it.id.toString() == id } }
    val key = remember(providerId, modelId) {
        ModelDraftKey(providerId = providerId.toString(), modelId = modelId)
    }
    // 分组不放进 ModelDraftKey：它只决定新建时默认绑谁，换分组不该把已经改了一半的草稿重建
    val groupKey = remember(provider, keyIndex) {
        keyIndex?.let { index -> (provider as? ProviderSetting.ApiKey)?.availableKeys?.getOrNull(index) }
    }
    val groupAccountId = remember(accountId) {
        accountId?.let { runCatching { Uuid.parse(it) }.getOrNull() }
    }
    val seed = remember(groupKey, groupAccountId) {
        Model(
            apiKeys = listOfNotNull(groupKey),
            accountIds = listOfNotNull(groupAccountId),
        )
    }
    // 草稿只按身份记住：外部写 settings 换掉 provider / model 实例不会冲掉用户正在改的内容
    var stored by remember { mutableStateOf<ModelDraftState?>(null) }
    val draftState = stored.reconcile(
        key = key,
        saved = saved,
        providerLoaded = provider != null,
        seed = seed,
    )
    val draft = draftState.model
    val isEdit = saved != null

    // 新建这条不幂等：addModel 是 models + model，不去重。转场那 300ms 里按钮还能点，
    // 连点两下会写进两条同 id 的模型，列表的 LazyColumn 拿重复 key 会直接崩
    var saving by remember { mutableStateOf(false) }
    fun save() {
        if (saving) return
        val target = provider ?: return
        saving = true
        val edited = draft.copy(displayName = draft.displayName.trim())
        vm.updateSettings { latest ->
            latest.copy(
                providers = latest.providers.map { item ->
                    when {
                        item.id != target.id -> item
                        isEdit -> item.editModel(edited)
                        else -> item.addModel(edited)
                    }
                }
            )
        }
        session.close()
    }

    SaltModalSheet(
        visible = session.visible,
        onDismissRequest = session::close,
        displayMode = SheetDisplayMode.Bottom,
        detents = listOf(SheetDetent.Large),
        title = stringResource(
            if (isEdit) R.string.setting_provider_page_edit_model else R.string.setting_provider_page_add_model
        ),
        actions = {
            TextButton(
                enabled = !saving && provider != null && draft.displayName.isNotBlank() &&
                    (isEdit || draft.modelId.isNotBlank()),
                onClick = { save() },
            ) {
                Text(stringResource(R.string.confirm))
            }
        },
    ) {
        ModelSettingsForm(
            model = draft,
            onModelChange = { model -> stored = draftState.withModel(model, lock = provider != null) },
            isEdit = isEdit,
            parentProvider = provider,
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
        )
    }
}

private enum class ModelFormTab(
    override val icon: ImageVector,
    @param:StringRes private val labelRes: Int,
) : PagerTab {
    BASIC(HugeIcons.Package01, R.string.setting_provider_page_basic_settings),
    ADVANCED(HugeIcons.Settings03, R.string.setting_provider_page_advanced_settings),
    BUILT_IN_TOOLS(HugeIcons.Tools, R.string.setting_page_built_in_tools),
    OTHER(HugeIcons.MoneyBag02, R.string.setting_provider_page_other_settings);

    override val label: String
        @Composable get() = stringResource(labelRes)
}

@Composable
private fun ModelSettingsForm(
    model: Model,
    onModelChange: (Model) -> Unit,
    isEdit: Boolean,
    parentProvider: ProviderSetting? = null,
    modifier: Modifier = Modifier,
) {
    ModelEditorMenuHost(modifier) { formModifier ->
        ModelSettingsPagerForm(model, onModelChange, isEdit, parentProvider, formModifier)
    }
}

/** 标签 + 翻页在所有窗口尺寸下共用。 */
@Composable
private fun ModelSettingsPagerForm(
    model: Model,
    onModelChange: (Model) -> Unit,
    isEdit: Boolean,
    parentProvider: ProviderSetting?,
    modifier: Modifier = Modifier,
) {
    val pagerState = rememberPagerState { ModelFormTab.entries.size }

    Column(modifier = modifier) {
        PagerTabs(
            pagerState = pagerState,
            tabs = ModelFormTab.entries,
        )

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth()
        ) { page ->
            when (ModelFormTab.entries[page]) {
                ModelFormTab.BASIC -> {
                    // 基本设置页面
                    Column(
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        ModelIdentityFields(model, onModelChange, isEdit)
                        ModelOptionCard(
                            model = model,
                            allowOcr = parentProvider.supportsOcrModels(),
                            onModelChange = onModelChange,
                        )
                        if (model.type == ModelType.CHAT) {
                            ModelOcrHelperSetting(model, onModelChange)
                            ModelContextMaxSettings(model, onModelChange)
                        }
                    }
                }

                ModelFormTab.ADVANCED -> {
                    // 高级设置页面
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        ModelAdvancedOptions(model, onModelChange, parentProvider)
                    }
                }

                ModelFormTab.OTHER -> {
                    // 其它设置页面
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        ModelOtherOptions(model, onModelChange)
                    }
                }

                ModelFormTab.BUILT_IN_TOOLS -> {
                    // 内置工具页面
                    BuiltInToolsSettings(
                        tools = model.tools,
                        onUpdateTools = { tools ->
                            onModelChange(model.copy(tools = tools))
                        },
                        parentProvider = parentProvider,
                    )
                }
            }
        }
    }
}

/** 模型身份：ID 和显示名称。 */
@Composable
private fun ModelIdentityFields(
    model: Model,
    onModelChange: (Model) -> Unit,
    isEdit: Boolean,
) {
    fun setModelId(id: String) {
        val inputModality = ModelRegistry.MODEL_INPUT_MODALITIES.getData(id)
        val outputModality = ModelRegistry.MODEL_OUTPUT_MODALITIES.getData(id)
        val abilities = ModelRegistry.MODEL_ABILITIES.getData(id)
        onModelChange(
            model.copy(
                modelId = id,
                displayName = id,
                inputModalities = inputModality,
                outputModalities = outputModality,
                abilities = abilities
            )
        )
    }

    OutlinedTextField(
        value = model.modelId,
        onValueChange = {
            if (isEdit) {
                onModelChange(model.copy(modelId = it.trim()))
            } else {
                setModelId(it.trim())
            }
        },
        label = { Text(stringResource(R.string.setting_provider_page_model_id)) },
        modifier = Modifier.fillMaxWidth(),
        placeholder = {
            if (!isEdit) {
                Text(stringResource(R.string.setting_provider_page_model_id_placeholder))
            }
        },
    )

    OutlinedTextField(
        value = model.displayName,
        onValueChange = {
            onModelChange(model.copy(displayName = it))
        },
        label = { Text(stringResource(if (isEdit) R.string.setting_provider_page_model_name else R.string.setting_provider_page_model_display_name)) },
        modifier = Modifier.fillMaxWidth(),
        placeholder = {
            if (!isEdit) {
                Text(stringResource(R.string.setting_provider_page_model_display_name_placeholder))
            }
        }
    )
}

/**
 * 这个模型单独的 OCR 辅助模型：模型自己看不了图时，把图片交给它识别。
 * 不设置时跟着「默认模型」页的全局 OCR 模型走，所以这一项要能清掉。
 */
@Composable
private fun ModelOcrHelperSetting(
    model: Model,
    onModelChange: (Model) -> Unit,
) {
    val state = rememberModelListState(
        modelId = model.ocrModelId,
        providers = LocalSettings.current.providers,
        type = ModelType.CHAT,
        types = setOf(ModelType.CHAT, ModelType.OCR),
    )
    val containerColor = MaterialTheme.colorScheme.secondaryContainer
    val contentColor = MaterialTheme.colorScheme.onSecondaryContainer
    // 只有选了看不懂图的模型才需要提醒，没配过是正常情况
    val warning = state.currentModel
        ?.takeIf { it.type == ModelType.CHAT }
        ?.takeUnless { it.inputModalities.contains(Modality.IMAGE) }
        ?.let { R.string.setting_model_page_ocr_model_missing }

    CardGroup {
        // modelSettingItem 内部还是旧版行容器（在 components/ai 里，那份文件不在本次范围内）；
        // 用无标题的 formItem 把它当整块自定义内容放进分组
        formItem {
            modelSettingItem(
                icon = HugeIcons.ScanText,
                title = R.string.setting_provider_page_ocr_helper_model,
                description = R.string.setting_provider_page_ocr_helper_model_desc,
                state = state,
                iconContainerColor = containerColor,
                iconContentColor = contentColor,
                placeholder = R.string.setting_provider_page_ocr_helper_model_follow_global,
                onClear = { onModelChange(model.copy(ocrModelId = null)) },
                clearContentDescription = R.string.setting_provider_page_ocr_helper_model_follow_global,
                warning = warning,
            )
        }
    }
    ModelListSheet(state = state) {
        onModelChange(model.copy(ocrModelId = it.id))
    }
}

/** 高级设置：覆盖配置、自定义请求头和请求体 */
@Composable
private fun ModelAdvancedOptions(
    model: Model,
    onModelChange: (Model) -> Unit,
    parentProvider: ProviderSetting?,
) {
    ModelKeyGroupSetting(
        model = model,
        onModelChange = onModelChange,
        parentProvider = parentProvider,
    )

    ModelAccountGroupSetting(
        model = model,
        onModelChange = onModelChange,
        parentProvider = parentProvider,
    )

    // 覆盖配置是提供商的独立副本，账号凭据不能复制出去，账号型提供商不支持覆盖
    if (parentProvider !is ProviderSetting.Account) {
        ProviderOverrideSettings(
            providerOverride = model.providerOverwrite,
            onUpdateProviderOverride = { providerOverride ->
                onModelChange(model.copy(providerOverwrite = providerOverride))
            },
            parentProvider = parentProvider
        )
    }

    CustomHeaders(
        headers = model.customHeaders,
        onUpdate = { headers ->
            onModelChange(model.copy(customHeaders = headers))
        }
    )

    CustomBodies(
        customBodies = model.customBodies,
        onUpdate = { bodies ->
            onModelChange(model.copy(customBodies = bodies))
        }
    )
}

/** 其它设置：模型计费。价格单位跟随「以二进制量计数」，十进制按 1M、二进制按 Mi */
@Composable
private fun ModelOtherOptions(
    model: Model,
    onModelChange: (Model) -> Unit,
) {
    val binaryUnits = LocalSettings.current.displaySetting.binaryUnits
    val unit = if (binaryUnits) "Mi" else "1M"
    val perCallUnit = stringResource(R.string.setting_provider_page_price_per_call_unit)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(R.string.setting_provider_page_pricing),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = stringResource(R.string.setting_provider_page_pricing_desc, unit),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        CardGroup {
            pricingItem(
                label = R.string.setting_provider_page_price_input,
                value = model.pricing.input,
                modelKey = model.id,
                unit = unit,
                onValueChange = { onModelChange(model.copy(pricing = model.pricing.copy(input = it))) },
            )
            pricingItem(
                label = R.string.setting_provider_page_price_output,
                value = model.pricing.output,
                modelKey = model.id,
                unit = unit,
                onValueChange = { onModelChange(model.copy(pricing = model.pricing.copy(output = it))) },
            )
            pricingItem(
                label = R.string.setting_provider_page_price_cache_hit,
                value = model.pricing.cacheHit,
                modelKey = model.id,
                unit = unit,
                onValueChange = { onModelChange(model.copy(pricing = model.pricing.copy(cacheHit = it))) },
            )
            pricingItem(
                label = R.string.setting_provider_page_price_cache_write,
                value = model.pricing.cacheWrite,
                modelKey = model.id,
                unit = unit,
                onValueChange = { onModelChange(model.copy(pricing = model.pricing.copy(cacheWrite = it))) },
            )
            pricingItem(
                label = R.string.setting_provider_page_price_cache_read,
                value = model.pricing.cacheRead,
                modelKey = model.id,
                unit = unit,
                onValueChange = { onModelChange(model.copy(pricing = model.pricing.copy(cacheRead = it))) },
            )
            pricingItem(
                label = R.string.setting_provider_page_price_per_call,
                value = model.pricing.perCall,
                modelKey = model.id,
                unit = perCallUnit,
                onValueChange = { onModelChange(model.copy(pricing = model.pricing.copy(perCall = it))) },
            )
        }
        Text(
            text = stringResource(R.string.setting_provider_page_price_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PriceRuleSettings(
            modelKey = model.id,
            rules = model.pricing.rules,
            basePrice = model.pricing.priceTable(),
            unit = unit,
            perCallUnit = perCallUnit,
            onRulesChange = { rules ->
                onModelChange(model.copy(pricing = model.pricing.copy(rules = rules)))
            },
        )
    }
}

/** 单价一行：标题在左，输入框挂在尾部 */
private fun CardGroupScope.pricingItem(
    @StringRes label: Int,
    value: Double,
    unit: String,
    modelKey: Any,
    onValueChange: (Double) -> Unit,
) = item(
    headlineContent = { Text(text = stringResource(label)) },
    trailingContent = {
        PricingInput(value = value, unit = unit, modelKey = modelKey, onValueChange = onValueChange)
    },
)

@Composable
private fun ModelContextMaxSettings(
    model: Model,
    onModelChange: (Model) -> Unit,
) {
    val max = model.maxContextTokens
    val draft = rememberNumberDraft(max)
    val outputMax = model.maxOutputTokens.takeIf { it > 0 } ?: DEFAULT_MAX_OUTPUT_TOKENS
    val outputDraft = rememberNumberDraft(outputMax)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.setting_provider_page_context_thresholds),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            if (!model.contextThresholdsAuto) {
                TextButton(
                    onClick = { onModelChange(model.applyContextMaxPreset()) },
                ) {
                    Text(stringResource(R.string.setting_provider_page_context_threshold_use_preset))
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.setting_provider_page_context_max),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            NumberDraftField(
                draft = draft,
                externalValue = max,
                onCommit = { value ->
                    onModelChange(model.copy(maxContextTokens = value, contextThresholdsAuto = false))
                },
                modifier = Modifier.width(136.dp),
                maxDigits = 8,
                suffix = "tokens",
                placeholder = "-",
                normalize = { tokens -> tokens.takeIf { it > 0 } },
                commitEmpty = true,
            )
        }
        Text(
            text = stringResource(R.string.setting_provider_page_context_threshold_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.setting_provider_page_output_max),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            NumberDraftField(
                draft = outputDraft,
                externalValue = outputMax,
                onCommit = { value ->
                    onModelChange(model.copy(maxOutputTokens = value ?: DEFAULT_MAX_OUTPUT_TOKENS))
                },
                modifier = Modifier.width(136.dp),
                maxDigits = 8,
                suffix = "tokens",
                placeholder = DEFAULT_MAX_OUTPUT_TOKENS.toString(),
                accepts = { it > 0 },
                commitEmpty = true,
                resetOnFocusLost = true,
            )
        }
        Text(
            text = stringResource(R.string.setting_provider_page_output_max_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.setting_provider_page_context_block),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = stringResource(R.string.setting_provider_page_context_block_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = model.enforceMaxContext,
                onCheckedChange = { onModelChange(model.copy(enforceMaxContext = it)) },
            )
        }
    }
}

@Composable
private fun ProviderOverrideSettings(
    providerOverride: ProviderSetting?,
    onUpdateProviderOverride: (ProviderSetting?) -> Unit,
    parentProvider: ProviderSetting?
) {
    var showProviderConfig by remember { mutableStateOf(false) }
    var editingProvider by remember { mutableStateOf<ProviderSetting?>(null) }

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.setting_provider_page_provider_override),
            style = MaterialTheme.typography.titleSmall
        )

        Text(
            text = stringResource(R.string.setting_provider_page_provider_override_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (providerOverride != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, top = 8.dp, end = 4.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (providerOverride is ProviderSetting.ApiKey) {
                            val type = providerOverride.editorType
                            ProviderTypeIcon(type, contentDescription = type.displayName)
                        } else {
                            AutoAIIcon(providerOverride.name, color = Color.Transparent)
                        }
                        Text(
                            text = "${providerOverride.name} (Override)",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                editingProvider = providerOverride
                                showProviderConfig = true
                            }
                        ) {
                            Icon(HugeIcons.Tools, contentDescription = stringResource(R.string.setting_provider_page_configure_provider_override))
                        }
                        IconButton(
                            onClick = {
                                onUpdateProviderOverride(null)
                            }
                        ) {
                            Icon(HugeIcons.Cancel01, contentDescription = stringResource(R.string.setting_provider_page_remove_provider_override))
                        }
                    }
                }
            }
        } else {
            Button(
                onClick = {
                    editingProvider = parentProvider?.copyProvider(
                        id = Uuid.random(),
                        builtIn = false,
                        models = emptyList(), // 这里必须设置为空，不然会导致循环依赖JSON
                        description = {},
                    )
                    showProviderConfig = true
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(HugeIcons.Add01, contentDescription = null)
                Spacer(modifier = Modifier.size(8.dp))
                Text(stringResource(R.string.setting_provider_page_add_provider_override))
            }
        }

        // Provider configuration modal
        // 收起动画期间 editingProvider 已经是 null，用最后一份把退场演完
        // （里面的 internalProvider 是 remember(editingProvider) 初始化的，读到 null 会炸）
        var shownProvider by remember { mutableStateOf(editingProvider) }
        LaunchedEffect(editingProvider) { if (editingProvider != null) shownProvider = editingProvider }
        shownProvider?.let { provider ->
            SaltModalSheet(
                visible = showProviderConfig,
                onDismissRequest = {
                    showProviderConfig = false
                    editingProvider = null
                },
                title = stringResource(R.string.setting_provider_page_configure_provider_override),
            ) {
                var internalProvider by remember(provider) { mutableStateOf(provider) }

                ProviderOverrideSheetContent {
                    ProviderConfigure(
                        provider = internalProvider,
                        modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        allowTypeSwitch = true,
                        onEdit = { internalProvider = it },
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    ) {
                        TextButton(
                            onClick = {
                                showProviderConfig = false
                                editingProvider = null
                            },
                        ) {
                            Text(stringResource(R.string.cancel))
                        }
                        Button(
                            onClick = {
                                onUpdateProviderOverride(internalProvider.copyProvider(name = internalProvider.name.trim()))
                                showProviderConfig = false
                                editingProvider = null
                            },
                        ) {
                            Text(stringResource(R.string.setting_provider_page_save))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProviderOverrideSheetContent(content: @Composable ColumnScope.() -> Unit) {
    ModelEditorMenuHost(Modifier.fillMaxWidth().fillMaxHeight(0.9f)) { modifier ->
        Column(
            modifier = modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content,
        )
    }
}

// 编辑面板和供应商覆写面板各有独立窗口，选单要在各自的滚动表单之上绘制。
@Composable
internal fun ModelEditorMenuHost(modifier: Modifier, content: @Composable (Modifier) -> Unit) {
    val host = rememberActionMenuHost()
    Box(modifier) {
        CompositionLocalProvider(LocalActionMenuHost provides host) {
            content(Modifier.fillMaxSize().actionMenuBackdrop(host))
        }
        ActionMenuOverlay(host)
    }
}

// DeepSeek 账号也能用 OCR 工具端点，同样允许建 OCR 模型
private fun ProviderSetting?.supportsOcrModels(): Boolean =
    this == null || this is ProviderSetting.OpenAI || this is ProviderSetting.DeepSeekAccount
