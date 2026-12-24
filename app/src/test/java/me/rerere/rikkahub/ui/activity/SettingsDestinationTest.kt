package me.rerere.rikkahub.ui.activity

import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.pages.setting.SETTINGS_DEFAULT_SCREEN
import me.rerere.rikkahub.ui.pages.setting.SettingsEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsDestinationTest {
    @Test
    fun `legacy settings home lands on default sidebar page and entries map to their screens`() {
        assertEquals(Screen.Stats, settingsDestination("chat.statistics"))
        assertEquals(SETTINGS_DEFAULT_SCREEN, settingsDestination("settings.home"))
        assertEquals(Screen.SettingPreferences, settingsDestination(SettingsEntry.Preferences.name))
        SettingsEntry.entries.forEach { entry ->
            assertEquals(entry.screen, settingsDestination(entry.name))
            if (entry.screen != null) assertNotEquals(Screen.Setting, entry.screen)
        }
    }

    @Test
    fun `unknown destinations and non page actions cannot open a window`() {
        listOf(null, "", "Chat", "Appearance", "Documentation", "Share").forEach {
            assertNull(settingsDestination(it))
        }
    }
}
