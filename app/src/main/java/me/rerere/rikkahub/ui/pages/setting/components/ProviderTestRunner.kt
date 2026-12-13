package me.rerere.rikkahub.ui.pages.setting.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderManager
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.ui.StreamChunk
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.findProvider
import java.io.ByteArrayOutputStream

internal enum class ProviderTest(val label: Int) {
    STREAM(R.string.setting_provider_page_test_streaming),
    BUFFERED(R.string.setting_provider_page_test_non_streaming),
    TOOL(R.string.setting_provider_page_test_tool_call),
    VISION(R.string.provider_test_vision),
}

internal data class ProbeResult(
    val text: String,
    val metrics: ProviderTestMetrics,
    val error: Exception? = null,
)

private const val CLOCK_TOOL = "get_current_time"

private fun visionMessage(): UIMessage {
    val pixels = IntArray(128 * 64) { if (it % 128 < 64) Color.RED else Color.BLUE }
    val bitmap = Bitmap.createBitmap(pixels, 128, 64, Bitmap.Config.ARGB_8888)
    val bytes = ByteArrayOutputStream()
    try {
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes))
    } finally {
        bitmap.recycle()
    }
    val image = Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
    val prompt = UIMessage.user("Name the two colors from left to right. Reply with only two English words.")
    return prompt.copy(parts = prompt.parts + UIMessagePart.Image("data:image/png;base64,$image"))
}

internal suspend fun runProviderTest(
    context: Context,
    manager: ProviderManager,
    setting: ProviderSetting,
    model: Model,
    level: ReasoningLevel,
    test: ProviderTest,
    onText: (String) -> Unit,
): ProbeResult {
    var timer = ProbeTimer()
    try {
        val config = model.findProvider(listOf(setting)) ?: setting
        val provider = manager.getProviderByType(config)
        val user = when (test) {
            ProviderTest.VISION -> withContext(Dispatchers.Default) { visionMessage() }
            ProviderTest.TOOL -> UIMessage.user("Use the get_current_time tool.")
            else -> UIMessage.user("Count from one to ten in English, without explanation.")
        }
        val params = TextGenerationParams(
            model = model,
            customHeaders = model.customHeaders,
            customBody = model.customBodies,
            reasoningLevel = level,
            tools = if (test == ProviderTest.TOOL) {
                listOf(Tool(CLOCK_TOOL, "Get the current date and time.", execute = { emptyList() }))
            } else emptyList(),
        )
        val messages = listOf(UIMessage.system("You are a helpful assistant"), user)
        timer = ProbeTimer()
        val answer = if (test == ProviderTest.STREAM) {
            val output = StringBuilder()
            provider.streamText(providerSetting = config, messages = messages, params = params).collect { chunk ->
                when (chunk) {
                    is StreamChunk.Usage -> timer.record(chunk.usage)
                    is StreamChunk.ReasoningDelta -> timer.delta(chunk.text)
                    is StreamChunk.TextDelta -> {
                        timer.delta(chunk.text)
                        output.append(chunk.text)
                        if (output.length <= 512) onText(output.toString())
                    }
                    else -> Unit
                }
            }
            output.toString()
        } else {
            val result = provider.generateText(providerSetting = config, messages = messages, params = params)
            (result.usage ?: result.message.usage)?.let(timer::record)
            val parts = result.message.parts
            val text = parts.filterIsInstance<UIMessagePart.Text>().joinToString("") { it.text }
            when (test) {
                ProviderTest.TOOL -> {
                    val call = parts.filterIsInstance<UIMessagePart.Tool>().firstOrNull { it.toolName == CLOCK_TOOL }
                    checkNotNull(call) { context.getString(R.string.setting_provider_page_test_tool_not_called, text) }
                    context.getString(R.string.setting_provider_page_test_tool_called, call.toolName, call.input)
                }
                ProviderTest.VISION -> {
                    val words = text.lowercase().split(Regex("[^a-z]+")).filter { it.isNotEmpty() }
                    check(words == listOf("red", "blue")) { context.getString(R.string.provider_test_mismatch, text) }
                    text
                }
                else -> text
            }
        }
        check(answer.isNotBlank()) { context.getString(R.string.provider_test_empty) }
        return ProbeResult(answer, timer.metrics())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        return ProbeResult(error.message ?: error.javaClass.simpleName, timer.metrics(), error)
    }
}
