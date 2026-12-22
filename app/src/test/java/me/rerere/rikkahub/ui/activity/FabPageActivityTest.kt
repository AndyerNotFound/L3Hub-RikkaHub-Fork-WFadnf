package me.rerere.rikkahub.ui.activity

import android.app.Application
import android.content.Intent
import kotlin.uuid.Uuid
import me.rerere.rikkahub.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class FabPageActivityTest {
    @Test
    fun `wheel pages survive intent recreation without a shared element or task reset`() {
        val context = RuntimeEnvironment.getApplication()
        val pages = listOf(
            Screen.Translator, Screen.MediaCreationSessions, Screen.MessageSearch, Screen.SettingProvider,
            Screen.Assistant, Screen.Favorite, Screen.History, Screen.Stats, Screen.ImageGen,
            Screen.Workspaces, Screen.Prompts, Screen.QuickMessages, Screen.SettingMcp,
        )
        for (page in pages) {
            val intent = FabPageActivity.intentFor(context, page)
            assertEquals(FabPageActivity::class.java.name, intent.component?.className)
            assertEquals(page, FabPageActivity.destination(Intent(intent)))
            assertEquals(0, intent.flags)
            assertFalse(intent.hasExtra("settings.duration"))
        }
        assertNull(FabPageActivity.destination(Intent()))
        assertNull(FabPageActivity.destination(Intent().putExtra("fab.page", "Home")))
    }

    @Test
    fun `chat and settings reuse their dedicated activities without a transform`() {
        val context = RuntimeEnvironment.getApplication()
        val chat = Screen.Chat(Uuid.random().toString(), assistantId = Uuid.random().toString())
        val fresh = FabPageActivity.intentFor(context, chat)
        assertEquals(HomeChatActivity::class.java.name, fresh.component?.className)
        assertEquals(chat, HomeChatActivity.destination(Intent(fresh)))
        assertFalse(fresh.hasExtra("settings.duration"))
        val settings = FabPageActivity.intentFor(context, Screen.Setting)
        assertEquals(SettingsCardActivity::class.java.name, settings.component?.className)
        assertEquals(Screen.Setting, settingsDestination(settings.getStringExtra("settings.entry")))
        assertFalse(settings.hasExtra("settings.duration"))
    }
}
