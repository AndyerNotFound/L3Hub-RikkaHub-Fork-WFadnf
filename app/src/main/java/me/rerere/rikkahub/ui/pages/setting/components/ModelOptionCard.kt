package me.rerere.rikkahub.ui.pages.setting.components

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.ModelType
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.Tick01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.ui.ActionMenuItemShapes
import me.rerere.rikkahub.ui.components.ui.AnchoredActionMenu
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupScope
import me.rerere.rikkahub.ui.theme.motionFastFloatAsState

@Composable
internal fun ModelOptionCard(
    model: Model,
    allowOcr: Boolean,
    onModelChange: (Model) -> Unit,
) {
    // 只记展开的是哪一行。勾选和摘要始终读同一份模型草稿。
    var expandedTitle by remember(model.id) { mutableStateOf<Int?>(null) }
    val chatOnly = { model.type == ModelType.CHAT }

    fun <T> CardGroupScope.optionItem(
        @StringRes title: Int,
        options: List<T>,
        selected: List<T>,
        label: (T) -> Int,
        multiple: Boolean,
        animatedVisible: (() -> Boolean)? = null,
        onPick: (T) -> Unit,
    ) = item(
        animatedVisible = animatedVisible,
        onClick = { expandedTitle = title },
        modifier = Modifier.semantics { role = Role.DropdownList },
        headlineContent = { Text(stringResource(title)) },
        supportingContent = {
            val summary = selected.map { stringResource(label(it)) }.joinToString(" · ")
            Text(summary.ifEmpty { stringResource(R.string.quick_start_page_not_selected) })
        },
        trailingContent = {
            val expanded = expandedTitle == title
            val rotation by motionFastFloatAsState(if (expanded) 180f else 0f, label = "Model option arrow")
            Box {
                Icon(HugeIcons.ArrowDown01, contentDescription = null, modifier = Modifier.rotate(rotation))
                if (expanded) {
                    ModelOptionMenu(
                        options = options,
                        selected = selected,
                        label = label,
                        multiple = multiple,
                        onDismiss = { expandedTitle = null },
                        onPick = onPick,
                    )
                }
            }
        },
    )

    CardGroup {
        optionItem(
            title = R.string.setting_provider_page_model_type,
            options = ModelType.entries.filter { allowOcr || it != ModelType.OCR },
            selected = listOf(model.type),
            label = ::typeLabel,
            multiple = false,
        ) { onModelChange(model.copy(type = it)) }
        optionItem(
            title = R.string.setting_provider_page_input_modality,
            options = Modality.entries,
            selected = model.inputModalities,
            label = ::modalityLabel,
            multiple = true,
            animatedVisible = chatOnly,
        ) { onModelChange(model.copy(inputModalities = model.inputModalities.toggled(it))) }
        optionItem(
            title = R.string.setting_provider_page_output_modality,
            options = Modality.entries,
            selected = model.outputModalities,
            label = ::modalityLabel,
            multiple = true,
            animatedVisible = chatOnly,
        ) { onModelChange(model.copy(outputModalities = model.outputModalities.toggled(it))) }
        optionItem(
            title = R.string.setting_provider_page_abilities,
            options = ModelAbility.entries,
            selected = model.abilities,
            label = ::abilityLabel,
            multiple = true,
            animatedVisible = chatOnly,
        ) { onModelChange(model.copy(abilities = model.abilities.toggled(it))) }
    }
}

@Composable
private fun <T> ModelOptionMenu(
    options: List<T>,
    selected: List<T>,
    label: (T) -> Int,
    multiple: Boolean,
    onDismiss: () -> Unit,
    onPick: (T) -> Unit,
) {
    AnchoredActionMenu(onDismissRequest = onDismiss) { runAfterDismiss ->
        val colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            selectedContainerColor = Color.Transparent,
            selectedContentColor = MaterialTheme.colorScheme.primary,
            selectedTrailingContentColor = MaterialTheme.colorScheme.primary,
        )
        val scroll = Modifier.verticalScroll(rememberScrollState())
        Column(if (multiple) scroll else scroll.selectableGroup()) {
            options.forEach { option ->
                val active = option in selected
                val tick: (@Composable () -> Unit)? = if (active) ({ Icon(HugeIcons.Tick01, null) }) else null
                if (multiple) {
                    ListItem(
                        checked = active,
                        onCheckedChange = { onPick(option) },
                        modifier = Modifier.fillMaxWidth(),
                        shapes = ActionMenuItemShapes,
                        colors = colors,
                        trailingContent = tick,
                    ) { Text(stringResource(label(option))) }
                } else {
                    ListItem(
                        selected = active,
                        onClick = { runAfterDismiss { if (!active) onPick(option) } },
                        modifier = Modifier.fillMaxWidth(),
                        shapes = ActionMenuItemShapes,
                        colors = colors,
                        trailingContent = tick,
                    ) { Text(stringResource(label(option))) }
                }
            }
        }
    }
}

private fun <T> List<T>.toggled(value: T): List<T> = if (value in this) this - value else this + value

@StringRes
private fun typeLabel(type: ModelType): Int = when (type) {
    ModelType.CHAT -> R.string.setting_provider_page_chat_model
    ModelType.EMBEDDING -> R.string.setting_provider_page_embedding_model
    ModelType.IMAGE -> R.string.setting_provider_page_image_model
    ModelType.OCR -> R.string.setting_provider_page_ocr_model
}

@StringRes
private fun modalityLabel(modality: Modality): Int = when (modality) {
    Modality.TEXT -> R.string.setting_provider_page_text
    Modality.IMAGE -> R.string.setting_provider_page_image
    Modality.VIDEO -> R.string.video
    Modality.AUDIO -> R.string.audio
}

@StringRes
private fun abilityLabel(ability: ModelAbility): Int = when (ability) {
    ModelAbility.TOOL -> R.string.setting_provider_page_tool
    ModelAbility.REASONING -> R.string.setting_provider_page_reasoning
}
