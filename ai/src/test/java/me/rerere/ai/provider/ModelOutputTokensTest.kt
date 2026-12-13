package me.rerere.ai.provider

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class ModelOutputTokensTest {
    @Test
    fun `new models use 65536 output tokens by default`() {
        assertEquals(65_536, Model().maxOutputTokens)
    }

    @Test
    fun `legacy model settings receive the output default without changing input limits`() {
        val model = Json.decodeFromString<Model>(
            """{"modelId":"legacy-model","maxContextTokens":524288,"contextThresholdsAuto":false}""",
        )

        assertEquals(65_536, model.maxOutputTokens)
        assertEquals(524_288, model.maxContextTokens)
        assertEquals(false, model.contextThresholdsAuto)
    }

    @Test
    fun `custom output limit survives serialization`() {
        val model = Model(modelId = "test-model", maxOutputTokens = 32_768)

        val restored = Json.decodeFromString<Model>(Json.encodeToString(model))

        assertEquals(model, restored)
        assertEquals(32_768, restored.maxOutputTokens)
    }

    @Test
    fun `changing output limit preserves input limits and enforcement`() {
        val model = Model(
            contextLength = 128_000,
            maxContextTokens = 115_200,
            contextThresholdsAuto = false,
            enforceMaxContext = false,
        )

        val edited = model.copy(maxOutputTokens = 16_384)

        assertEquals(model, edited.copy(maxOutputTokens = model.maxOutputTokens))
        assertEquals(16_384, edited.maxOutputTokens)
    }
}
