package me.rerere.rikkahub.ui.components.message

import kotlin.uuid.Uuid
import me.rerere.ai.core.MessageRole
import me.rerere.rikkahub.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatAvatarDestinationTest {
    private val id = Uuid.random()

    @Test
    fun assistantOpensItsOwnSettings() {
        assertEquals(Screen.AssistantSettings(id.toString()), avatarDestination(MessageRole.ASSISTANT, id, true))
        assertNull(avatarDestination(MessageRole.ASSISTANT, null, true))
    }

    @Test
    fun userOpensProfileShortcutsRegardlessOfAssistant() {
        assertEquals(Screen.Profile, avatarDestination(MessageRole.USER, null, true))
        assertEquals(Screen.Profile, avatarDestination(MessageRole.USER, id, true))
    }

    @Test
    fun disabledNavigationSuppressesBothAvatars() {
        assertNull(avatarDestination(MessageRole.USER, id, false))
        assertNull(avatarDestination(MessageRole.ASSISTANT, id, false))
    }
}
