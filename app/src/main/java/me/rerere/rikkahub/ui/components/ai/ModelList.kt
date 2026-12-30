package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastFilter
import androidx.compose.ui.util.fastForEach
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.filterByKeywords
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Brain02
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Image03
import me.rerere.hugeicons.stroke.MusicNote03
import me.rerere.hugeicons.stroke.Video01
import me.rerere.rikkahub.ui.pages.setting.ModelEditorSession
import me.rerere.rikkahub.ui.pages.setting.ModelEditorSheet
import me.rerere.hugeicons.stroke.Text
import me.rerere.hugeicons.stroke.Tools
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.ui.components.ui.AutoAIIcon
import me.rerere.rikkahub.ui.components.ui.Tag
import me.rerere.rikkahub.ui.components.ui.TagType
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.style.IconButton
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.rikkahub.utils.toDp
import me.rerere.ui.components.SaltModalSheet
import org.koin.compose.koinInject
import kotlin.uuid.Uuid

class ModelListState internal constructor(
    modelId: Uuid?,
    providers: List<ProviderSetting>,
    type: ModelType,
    types: Set<ModelType> = setOf(type),
    groups: List<String> = emptyList(),
    assignments: Map<String, String> = emptyMap(),
) {
    var modelId by mutableStateOf(modelId)
        private set

    var providers by mutableStateOf(providers)
        private set

    var type by mutableStateOf(type)
        private set

    var types by mutableStateOf(types)
        private set

    var visible by mutableStateOf(false)
        private set

    var groups by mutableStateOf(groups)
        private set

    var assignments by mutableStateOf(assignments)
        private set

    val currentModel: Model?
        get() = modelId?.let { providers.findModelById(it) }

    val filteredProviders: List<ProviderSetting>
        get() {
            val rank = groups.withIndex().associate { (index, name) -> name to index }
            return providers.fastFilter { provider ->
                provider.enabled
            }.sortedBy { provider ->
                val group = assignments[provider.id.toString()]
                when {
                    group == null -> groups.size + 1
                    rank[group] != null -> rank.getValue(group)
                    else -> groups.size
                }
            }
        }

    fun groupOf(provider: ProviderSetting): String? = assignments[provider.id.toString()]

    var filtersOpen by mutableStateOf(false)
        internal set

    fun open() {
        filtersOpen = false
        visible = true
    }

    fun close() {
        filtersOpen = false
        visible = false
    }

    internal fun update(
        modelId: Uuid?,
        providers: List<ProviderSetting>,
        type: ModelType,
        types: Set<ModelType> = setOf(type),
        groups: List<String> = this.groups,
        assignments: Map<String, String> = this.assignments,
    ) {
        this.modelId = modelId
        this.providers = providers
        this.type = type
        this.types = types
        this.groups = groups
        this.assignments = assignments
    }
}

@Composable
fun rememberModelListState(
    modelId: Uuid?,
    providers: List<ProviderSetting>,
    type: ModelType,
    types: Set<ModelType> = setOf(type),
): ModelListState {
    val settings = me.rerere.rikkahub.ui.context.LocalSettings.current
    return remember {
        ModelListState(
            modelId = modelId,
            providers = providers,
            type = type,
            types = types,
        )
    }.also {
        it.update(
            modelId = modelId,
            providers = providers,
            type = type,
            types = types,
            groups = settings.providerGroups,
            assignments = settings.providerGroupAssignments,
        )
    }
}

@Composable
fun ModelSelector(
    modelId: Uuid?,
    providers: List<ProviderSetting>,
    type: ModelType,
    modifier: Modifier = Modifier,
    onlyIcon: Boolean = false,
    allowClear: Boolean = false,
    onSelect: (Model) -> Unit
) {
    val state = rememberModelListState(
        modelId = modelId,
        providers = providers,
        type = type,
    )

    ModelSelectorButton(
        state = state,
        modifier = modifier,
        onlyIcon = onlyIcon,
        allowClear = allowClear,
        onClear = { onSelect(Model()) },
    )

    ModelListSheet(
        state = state,
        onSelect = onSelect,
    )
}

@Composable
internal fun ModelSelectorButton(
    state: ModelListState,
    modifier: Modifier = Modifier,
    onlyIcon: Boolean = false,
    allowClear: Boolean = false,
    onClear: () -> Unit = {},
) {
    val model = state.currentModel

    if (!onlyIcon) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = {
                    state.open()
                },
                modifier = modifier
            ) {
                model?.modelId?.let {
                    AutoAIIcon(
                        it, Modifier
                            .padding(end = 4.dp)
                            .size(36.dp),
                        color = Color.Transparent
                    )
                }
                Text(
                    text = model?.displayName ?: stringResource(R.string.model_list_select_model),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (allowClear && model != null) {
                IconButton(
                    onClick = onClear,
                ) {
                    Icon(
                        imageVector = HugeIcons.Cancel01,
                        contentDescription = stringResource(R.string.clear)
                    )
                }
            }
        }
    } else {
        IconButton(
            onClick = {
                state.open()
            },
        ) {
            if (model != null) {
                AutoAIIcon(
                    modifier = Modifier.size(36.dp),
                    name = model.modelId,
                    color = Color.Transparent
                )
            } else {
                Icon(
                    imageVector = HugeIcons.Brain02,
                    contentDescription = stringResource(R.string.setting_model_page_chat_model),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

// 显示当前模型的胶囊按钮，样式和 Select 保持一致，点击后由调用方打开模型列表
// 给了 onClear 时，选了模型后右侧显示清除按钮；placeholder 是没选模型时显示的文字
@Composable
internal fun ModelField(
    model: Model?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = stringResource(R.string.model_list_select_model),
    onClear: (() -> Unit)? = null,
    clearContentDescription: String? = null,
) {
    Surface(
        onClick = onClick,
        tonalElevation = 4.dp,
        shape = CircleShape,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (model != null) {
                AutoAIIcon(
                    name = model.modelId,
                    modifier = Modifier.size(24.dp),
                    color = Color.Transparent,
                )
            }
            Text(
                text = model?.displayName ?: placeholder,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (onClear != null && model != null) {
                Icon(
                    imageVector = HugeIcons.Cancel01,
                    contentDescription = clearContentDescription ?: stringResource(R.string.clear),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onClear),
                )
            } else {
                Icon(
                    imageVector = HugeIcons.ArrowDown01,
                    contentDescription = null,
                )
            }
        }
    }
}

@Composable
fun ModelListSheet(
    state: ModelListState,
    header: (@Composable () -> Unit)? = null,
    onSelect: (Model) -> Unit,
) {
    ModelListSheetContent(
        state = state,
        header = header,
        onSelect = onSelect,
        onMultiSelect = null,
    )
}

@Composable
fun ModelMultiListSheet(
    state: ModelListState,
    selectedModelIds: Set<Uuid>,
    header: (@Composable () -> Unit)? = null,
    onSelectionChange: (Set<Uuid>) -> Unit,
) {
    var selection by remember(state, selectedModelIds) { mutableStateOf(selectedModelIds) }
    ModelListSheetContent(
        state = state,
        header = header,
        onSelect = {},
        selectedModelIds = selection,
        onMultiSelect = { selected ->
            selection = selected
            onSelectionChange(selected)
        },
    )
}

@Composable
private fun ModelListSheetContent(
    state: ModelListState,
    header: (@Composable () -> Unit)?,
    onSelect: (Model) -> Unit,
    selectedModelIds: Set<Uuid>? = null,
    onMultiSelect: ((Set<Uuid>) -> Unit)?,
) {
    // 页面被导航走时就地关掉，回来时这张 sheet 不会自己再冒出来
    DisposableEffect(Unit) {
        onDispose { state.close() }
    }

    SaltModalSheet(
        // 关窗统一走 state：wrapper 先播完退场再拆窗口，点外部 / 返回键 / X 走同一条
        visible = state.visible,
        onDismissRequest = {
            if (state.filtersOpen) state.filtersOpen = false else state.close()
        },
        // 列表本身要上下滑，抽屉的下拉手势很容易在滚动时误触关闭；
        // 只留三种关法：点抽屉外部、返回键，或右上角的关闭按钮
        dismissible = true,
        closeButton = true,
        // 没有把手，也就没有「拖一下就关」这条路，免得看起来能拖却拖不动
        dragEnabled = false,
    ) {
        ModelListContent(
            state = state,
            header = header,
            onSelect = onSelect,
            selectedModelIds = selectedModelIds,
            onMultiSelect = onMultiSelect,
            onDismiss = { state.close() },
        )
    }
}

@Composable
fun ModelListContent(
    state: ModelListState,
    onSelect: (Model) -> Unit,
    onDismiss: () -> Unit,
    header: (@Composable () -> Unit)? = null,
    selectedModelIds: Set<Uuid>? = null,
    onMultiSelect: ((Set<Uuid>) -> Unit)? = null,
    // 高度由外层决定：底部弹层里是 80% 半屏，横屏右侧栏里铺满整栏
    modifier: Modifier = Modifier.fillMaxHeight(0.8f),
) {
    val coroutineScope = rememberCoroutineScope()
    val settingsStore = koinInject<SettingsStore>()
    val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle()
    val navController = LocalNavController.current
    var editor by remember { mutableStateOf<ModelEditorSession?>(null) }
    ModelEditorSheet(editor)

    Column(
        modifier = Modifier
            .padding(8.dp)
            .then(modifier)
            .imePadding(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        header?.invoke()
        ModelPickerTwoPane(
            expanded = state.filtersOpen,
            onExpandedChange = { state.filtersOpen = it },
            maximum = remember(settings.providers) { settings.providers.maxEnabledModels() },
            currentModel = state.modelId,
            providers = state.filteredProviders,
            modelTypes = state.types,
            assignments = settings.providerGroupAssignments,
            favoriteIds = settings.favoriteModels,
            selectedModelIds = selectedModelIds,
            onMultiSelect = onMultiSelect,
            onSelect = {
                if (onMultiSelect == null) {
                    onSelect(it)
                    onDismiss()
                }
            },
            onToggleFavorite = { modelId ->
                coroutineScope.launch {
                    settingsStore.update { current ->
                        current.copy(
                            favoriteModels = if (modelId in current.favoriteModels) {
                                current.favoriteModels - modelId
                            } else {
                                current.favoriteModels + modelId
                            }
                        )
                    }
                }
            },
            onDismiss = onDismiss,
            onOpenProvider = { provider ->
                onDismiss()
                navController.navigate(Screen.SettingProviderDetail(provider.id.toString()))
            },
            onEditModel = { model, provider ->
                editor = ModelEditorSession(provider.id, model.id.toString())
            },
            onOpenProviderSettings = {
                onDismiss()
                navController.navigate(Screen.SettingProvider)
            },
        )
    }
}

@Composable
internal fun ModelItem(
    model: Model,
    providerSetting: ProviderSetting,
    select: Boolean,
    onSelect: (Model) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    tail: @Composable RowScope.() -> Unit = {},
    onLongClick: (() -> Unit)? = null,
) {
    val navController = LocalNavController.current
    val interactionSource = remember { MutableInteractionSource() }
    val clickable = Modifier.combinedClickable(
        enabled = true,
        onLongClick = onLongClick ?: {
            onDismiss()
            navController.navigate(
                Screen.SettingProviderDetail(
                    providerSetting.id.toString()
                )
            )
        },
        onClick = { onSelect(model) },
        interactionSource = interactionSource,
        indication = LocalIndication.current
    )
    ModelPianoCard(
        model = model,
        provider = providerSetting,
        title = model.displayName,
        providerName = providerSetting.name,
        groupName = model.keyGroupLabel(
            provider = providerSetting,
            allKeysName = stringResource(R.string.model_key_group_all),
            missingName = stringResource(R.string.model_key_group_missing),
        ) ?: (model.providerOverwrite ?: providerSetting).singleKeyLabel(),
        modifier = modifier,
        action = clickable,
        selected = select,
        tail = tail,
    )
}

// 模型的供应商覆盖来自另一份配置，这里只露出它的类型名，跟供应商详情页的显示保持一致
@Composable
fun ModelProviderOverrideTag(model: Model) {
    val providerOverwrite = model.providerOverwrite ?: return
    Tag(
        type = TagType.INFO
    ) {
        Text(
            text = providerOverwrite.javaClass.simpleName ?: providerOverwrite.name,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ModelTypeTag(model: Model) {
    Tag(
        type = TagType.INFO
    ) {
        Text(
            text = stringResource(
                when (model.type) {
                    ModelType.CHAT -> R.string.setting_provider_page_chat_model
                    ModelType.EMBEDDING -> R.string.setting_provider_page_embedding_model
                    ModelType.IMAGE -> R.string.setting_provider_page_image_model
                    ModelType.OCR -> R.string.setting_provider_page_ocr_model
                }
            )
        )
    }
}

@Composable
fun ModelModalityTag(model: Model) {
    Tag(
        type = TagType.SUCCESS
    ) {
        model.inputModalities.fastForEach { modality ->
            Icon(
                imageVector = when (modality) {
                    Modality.TEXT -> HugeIcons.Text
                    Modality.IMAGE -> HugeIcons.Image03
                    Modality.VIDEO -> HugeIcons.Video01
                    Modality.AUDIO -> HugeIcons.MusicNote03
                },
                contentDescription = null,
                modifier = Modifier
                    .size(LocalTextStyle.current.lineHeight.toDp())
                    .padding(1.dp)
            )
        }
        Icon(
            imageVector = HugeIcons.ArrowRight01,
            contentDescription = null,
            modifier = Modifier.size(LocalTextStyle.current.lineHeight.toDp())
        )
        model.outputModalities.fastForEach { modality ->
            Icon(
                imageVector = when (modality) {
                    Modality.TEXT -> HugeIcons.Text
                    Modality.IMAGE -> HugeIcons.Image03
                    Modality.VIDEO -> HugeIcons.Video01
                    Modality.AUDIO -> HugeIcons.MusicNote03
                },
                contentDescription = null,
                modifier = Modifier
                    .size(LocalTextStyle.current.lineHeight.toDp())
                    .padding(1.dp)
            )
        }
    }
}

@Composable
fun ModelAbilityTag(model: Model) {
    model.abilities.fastForEach { ability ->
        when (ability) {
            ModelAbility.TOOL -> {
                Tag(
                    type = TagType.WARNING
                ) {
                    Icon(
                        imageVector = HugeIcons.Tools,
                        contentDescription = null,
                        modifier = Modifier.size(LocalTextStyle.current.lineHeight.toDp())
                    )
                }
            }

            ModelAbility.REASONING -> {
                Tag(
                    type = TagType.INFO
                ) {
                    Icon(
                        painter = painterResource(R.drawable.deepthink),
                        contentDescription = null,
                        modifier = Modifier.size(LocalTextStyle.current.lineHeight.toDp()),
                    )
                }
            }
        }
    }
}
