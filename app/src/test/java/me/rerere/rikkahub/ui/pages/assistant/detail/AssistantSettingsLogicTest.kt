package me.rerere.rikkahub.ui.pages.assistant.detail

import kotlin.uuid.Uuid
import me.rerere.rikkahub.data.model.Assistant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AssistantSettingsLogicTest {
    private val a = Uuid.random()
    private val b = Uuid.random()
    private val c = Uuid.random()
    private val assistants = listOf(
        Assistant(id = a, name = "A"),
        Assistant(id = b, name = "B"),
    )

    @Test
    fun `initial assistant prefers valid requested id then global fallback then first`() {
        assertEquals(c, resolveInitialAssistantId(listOf(assistants[0], Assistant(id = c)), c.toString(), fallbackId = a))
        assertEquals(a, resolveInitialAssistantId(assistants, c.toString(), fallbackId = a))
        assertEquals(a, resolveInitialAssistantId(assistants, "not-a-uuid", fallbackId = a))
        assertEquals(b, resolveInitialAssistantId(assistants, requestedId = null, fallbackId = b))
        assertEquals(a, resolveInitialAssistantId(assistants, requestedId = null, fallbackId = c))
        assertNull(resolveInitialAssistantId(emptyList(), requestedId = null, fallbackId = c))
    }

    @Test
    fun `displayed assistant falls back smoothly when selected assistant was deleted`() {
        assertEquals(b, resolveDisplayedAssistant(assistants, selectedId = b, fallbackId = a)?.id)
        assertEquals(a, resolveDisplayedAssistant(assistants, selectedId = c, fallbackId = a)?.id)
        assertEquals(a, resolveDisplayedAssistant(assistants, selectedId = c, fallbackId = Uuid.random())?.id)
        assertNull(resolveDisplayedAssistant(emptyList(), selectedId = b, fallbackId = a))
    }
}
