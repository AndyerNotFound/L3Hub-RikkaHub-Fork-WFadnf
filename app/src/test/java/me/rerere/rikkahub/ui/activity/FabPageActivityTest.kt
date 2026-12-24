package me.rerere.rikkahub.ui.activity

import android.app.Application
import android.content.Intent
import kotlin.uuid.Uuid
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.pages.setting.SETTINGS_DEFAULT_SCREEN
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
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
    fun `chat destinations stay in the navigation host while settings reuse their dedicated activity`() {
        val context = RuntimeEnvironment.getApplication()
        val chat = Screen.Chat(Uuid.random().toString(), assistantId = Uuid.random().toString())
        assertThrows(IllegalArgumentException::class.java) { FabPageActivity.intentFor(context, chat) }
        val settings = FabPageActivity.intentFor(context, Screen.Setting)
        assertEquals(SettingsCardActivity::class.java.name, settings.component?.className)
        assertEquals(SETTINGS_DEFAULT_SCREEN, settingsDestination(settings.getStringExtra("settings.entry")))
        assertFalse(settings.hasExtra("settings.duration"))
    }
}
