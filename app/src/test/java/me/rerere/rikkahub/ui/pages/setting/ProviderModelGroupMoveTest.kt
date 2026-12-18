package me.rerere.rikkahub.ui.pages.setting

import kotlin.uuid.Uuid
import me.rerere.ai.provider.Model
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ProviderModelGroupMoveTest {
    @Test
    fun movingSelectedModelsChangesOnlyCredentialGroupBindings() {
        val selectedId = Uuid.parse("00000000-0000-0000-0000-000000000001")
        val untouchedId = Uuid.parse("00000000-0000-0000-0000-000000000002")
        val destinationAccount = Uuid.parse("00000000-0000-0000-0000-000000000003")
        val selected = Model(
            id = selectedId,
            modelId = "vendor/model-a",
            displayName = "Model A",
            apiKeys = listOf("old-key"),
            contextLength = 32_000,
        )
        val untouched = Model(
            id = untouchedId,
            modelId = "vendor/model-b",
            apiKeys = listOf("other-key"),
        )

        val moved = moveModelsToGroup(
            models = listOf(selected, untouched),
            selectedIds = setOf(selectedId),
            apiKey = null,
            accountId = destinationAccount,
        )

        assertEquals(listOf(selected.copy(apiKeys = emptyList(), accountIds = listOf(destinationAccount))), moved.first())
        assertEquals(untouched, moved.last())
        assertNotEquals(selected.apiKeys, moved.first().apiKeys)
    }

    @Test
    fun movingToAllCredentialsClearsBothBindingsForEverySelectedModel() {
        val id = Uuid.parse("00000000-0000-0000-0000-000000000004")
        val model = Model(id = id, modelId = "vendor/model", apiKeys = listOf("key"))

        val moved = moveModelsToGroup(listOf(model), setOf(id), apiKey = null, accountId = null).single()

        assertEquals(emptyList<String>(), moved.apiKeys)
        assertEquals(emptyList<Uuid>(), moved.accountIds)
        assertEquals(model.id, moved.id)
        assertEquals(model.modelId, moved.modelId)
    }
}
