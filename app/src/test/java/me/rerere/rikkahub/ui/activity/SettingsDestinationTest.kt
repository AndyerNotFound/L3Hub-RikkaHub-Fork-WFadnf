package me.rerere.rikkahub.ui.activity

import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.pages.setting.SettingsEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsDestinationTest {
    @Test
    fun `settings home and registered subpages are distinct destinations`() {
        assertEquals(Screen.Stats, settingsDestination("chat.statistics"))
        assertEquals(Screen.Setting, settingsDestination("settings.home"))
        assertEquals(Screen.SettingPreferences, settingsDestination(SettingsEntry.Preferences.name))
        SettingsEntry.entries.forEach { entry ->
            assertEquals(entry.screen, settingsDestination(entry.name))
        }
    }

    @Test
    fun `unknown destinations and non page actions cannot open a window`() {
        listOf(null, "", "Chat", "Appearance", "Documentation", "Share").forEach {
            assertNull(settingsDestination(it))
        }
    }
}
