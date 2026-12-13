package me.rerere.rikkahub.ui.pages.setting

import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelPricing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 模型编辑器草稿的对齐规则：外部写 settings（余额、联网搜索、WebUI 工具、价目表）不能覆盖用户
 * 正在编辑的草稿，但重新进入编辑器时必须读到最新已保存值。
 */
class ModelDraftStateTest {
    private val key = ModelDraftKey(providerId = "provider-1", modelId = "model-1")

    private fun model(id: String = "model-1", max: Int? = 128, price: Double = 0.0) = Model(
        modelId = id,
        displayName = "Display $id",
        maxContextTokens = max,
        pricing = ModelPricing(input = price),
    )

    @Test
    fun `first composition seeds from the saved model`() {
        val state = (null as ModelDraftState?).reconcile(key, model(), providerLoaded = true)

        assertEquals(key, state.key)
        assertEquals("Display model-1", state.model.displayName)
        assertEquals(128, state.model.maxContextTokens)
        assertTrue(state.locked)
    }

    @Test
    fun `provider not loaded yet does not lock the draft`() {
        val loading = (null as ModelDraftState?).reconcile(key, null, providerLoaded = false)
        assertFalse(loading.locked)

        // settings 读出来之后补上已保存值
        val loaded = loading.reconcile(key, model(), providerLoaded = true)
        assertEquals("Display model-1", loaded.model.displayName)
        assertTrue(loaded.locked)
    }

    @Test
    fun `external write does not clobber the draft`() {
        val initial = (null as ModelDraftState?).reconcile(key, model(), providerLoaded = true)
        val edited = initial.withModel(initial.model.copy(displayName = "编辑中"))

        // 别处写了同一条 provider/model：新的 Model 实例换了价目和门限
        val afterExternalWrite = edited.reconcile(key, model(max = 512, price = 9.0), providerLoaded = true)

        assertEquals("编辑中", afterExternalWrite.model.displayName)
        assertEquals(128, afterExternalWrite.model.maxContextTokens)
        assertEquals(0.0, afterExternalWrite.model.pricing.input, 0.0)
    }

    @Test
    fun `switching to another model rebuilds the draft`() {
        val initial = (null as ModelDraftState?).reconcile(key, model(), providerLoaded = true)
        val edited = initial.withModel(initial.model.copy(displayName = "编辑中"))

        val other = ModelDraftKey(providerId = "provider-1", modelId = "model-2")
        val switched = edited.reconcile(other, model(id = "model-2", max = 256), providerLoaded = true)

        assertEquals(other, switched.key)
        assertEquals("Display model-2", switched.model.displayName)
        assertEquals(256, switched.model.maxContextTokens)
    }

    @Test
    fun `re-entering the editor shows externally saved changes`() {
        // 上次编辑保存了 512，重新进入是新的组合：状态为 null
        val reentered = (null as ModelDraftState?).reconcile(key, model(max = 512), providerLoaded = true)

        assertEquals(512, reentered.model.maxContextTokens)
    }

    @Test
    fun `output edits survive external writes and reentry reads the saved value`() {
        val saved = model().copy(maxOutputTokens = 65_536)
        val initial = (null as ModelDraftState?).reconcile(key, saved, providerLoaded = true)
        val edited = initial.withModel(initial.model.copy(maxOutputTokens = 32_768))

        val afterExternalWrite = edited.reconcile(
            key,
            saved.copy(maxOutputTokens = 8_192),
            providerLoaded = true,
        )
        assertEquals(32_768, afterExternalWrite.model.maxOutputTokens)

        val reentered = (null as ModelDraftState?).reconcile(key, edited.model, providerLoaded = true)
        assertEquals(32_768, reentered.model.maxOutputTokens)
        assertEquals(saved.maxContextTokens, reentered.model.maxContextTokens)
    }

    @Test
    fun `edits made before the provider loads are dropped when it arrives`() {
        // provider 还没读出来时页面上是一张空表单，这时敲进去的东西不能当成用户的编辑
        val loading = (null as ModelDraftState?).reconcile(key, null, providerLoaded = false)
        val typedTooEarly = loading.withModel(loading.model.copy(displayName = "还没加载"), lock = false)

        val loaded = typedTooEarly.reconcile(key, model(), providerLoaded = true)
        assertEquals("Display model-1", loaded.model.displayName)
        assertTrue(loaded.locked)
    }

    @Test
    fun `new model seeds from the requested key group`() {
        val newKey = ModelDraftKey(providerId = "provider-1", modelId = null)
        val seed = Model(apiKeys = listOf("sk-group"))

        val state = (null as ModelDraftState?).reconcile(newKey, null, providerLoaded = true, seed = seed)

        assertEquals(listOf("sk-group"), state.model.apiKeys)
        assertTrue(state.locked)
    }

    @Test
    fun `provider loading late realigns the seed`() {
        // provider 还没读出来时解析不出分组，seed 是空的那一份
        val newKey = ModelDraftKey(providerId = "provider-1", modelId = null)
        val loading = (null as ModelDraftState?).reconcile(newKey, null, providerLoaded = false)
        assertFalse(loading.locked)
        assertTrue(loading.model.apiKeys.isEmpty())

        // 还没加载完就敲进去的名称不能丢
        val typed = loading.withModel(loading.model.copy(modelId = "gpt-5.2", displayName = "gpt-5.2"), lock = false)

        // provider 出来之后 seed 才带上分组：解锁状态下补上分组，已输入内容保留
        val seeded = Model(apiKeys = listOf("sk-group"))
        val loaded = typed.reconcile(newKey, null, providerLoaded = true, seed = seeded)

        assertEquals(listOf("sk-group"), loaded.model.apiKeys)
        assertEquals("gpt-5.2", loaded.model.modelId)
        assertTrue(loaded.locked)
    }

    @Test
    fun `new model starts empty and keeps what the user typed`() {
        val newKey = ModelDraftKey(providerId = "provider-1", modelId = null)
        val state = (null as ModelDraftState?).reconcile(newKey, null, providerLoaded = true)

        assertEquals("", state.model.modelId)
        assertTrue(state.locked)

        val edited = state.withModel(state.model.copy(modelId = "gpt-5.2", displayName = "gpt-5.2"))
        assertEquals("gpt-5.2", edited.reconcile(newKey, null, providerLoaded = true).model.modelId)
    }
}
