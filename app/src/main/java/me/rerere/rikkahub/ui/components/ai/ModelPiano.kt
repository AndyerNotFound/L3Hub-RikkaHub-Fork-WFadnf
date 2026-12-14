package me.rerere.rikkahub.ui.components.ai

import androidx.compose.ui.graphics.Color
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.ProviderSetting
import me.rerere.rikkahub.R

internal enum class PianoTone(val color: Color) {
    WHITE(Color(0xFFF5F5F5)),
    BLACK(Color(0xFF191919)),
    BLUE(Color(0xFF4285F4)),
    GREEN(Color(0xFF34A853)),
    ORANGE(Color(0xFFF28C45)),
}

internal data class PianoKey(val tone: PianoTone, val label: Int)

private fun List<Modality>.keys() = Modality.entries.filter { it in this }.map { modality ->
    when (modality) {
        Modality.TEXT -> PianoKey(PianoTone.WHITE, R.string.setting_provider_page_text)
        Modality.IMAGE -> PianoKey(PianoTone.BLUE, R.string.setting_provider_page_image)
        Modality.VIDEO -> PianoKey(PianoTone.GREEN, R.string.video)
        Modality.AUDIO -> PianoKey(PianoTone.ORANGE, R.string.audio)
    }
}

// 固定琴键顺序，不依赖导入配置或模型注册表的列表顺序。
internal fun Model.pianoGroups(parentProvider: ProviderSetting? = null): List<List<PianoKey>> {
    val providerTone = when (val provider = providerOverwrite ?: parentProvider) {
        is ProviderSetting.OpenAI -> if (provider.useResponseApi) PianoTone.BLUE else PianoTone.WHITE
        is ProviderSetting.Google -> PianoTone.GREEN
        is ProviderSetting.Claude -> PianoTone.ORANGE
        is ProviderSetting.Account, null -> null
    }
    val kind = when (type) {
        ModelType.CHAT -> PianoKey(PianoTone.WHITE, R.string.setting_provider_page_chat_model)
        ModelType.IMAGE -> PianoKey(PianoTone.BLUE, R.string.setting_provider_page_image_model)
        ModelType.EMBEDDING -> PianoKey(PianoTone.GREEN, R.string.setting_provider_page_embedding_model)
        ModelType.OCR -> PianoKey(PianoTone.BLACK, R.string.setting_provider_page_ocr_model)
    }
    return listOf(
        providerTone?.let { listOf(PianoKey(it, 0)) }.orEmpty(),
        listOf(kind),
        inputModalities.keys(),
        outputModalities.keys(),
        buildList {
            if (ModelAbility.REASONING in abilities) add(PianoKey(PianoTone.WHITE, R.string.setting_provider_page_reasoning))
            if (ModelAbility.TOOL in abilities) add(PianoKey(PianoTone.BLUE, R.string.setting_provider_page_tool))
        },
    )
}

// 组内 1dp，组间 4dp；跳过空组，末端不留间距。
internal fun List<List<PianoKey>>.pianoWidth(keyWidth: Float): Float {
    val keys = sumOf { it.size }
    val groups = count { it.isNotEmpty() }
    return keys * keyWidth + (keys - groups) + (groups - 1).coerceAtLeast(0) * 4
}
