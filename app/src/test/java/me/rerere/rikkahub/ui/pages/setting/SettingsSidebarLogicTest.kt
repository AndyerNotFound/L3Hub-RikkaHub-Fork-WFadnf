package me.rerere.rikkahub.ui.pages.setting

import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.context.Navigator
import me.rerere.rikkahub.ui.context.settingsSidebarTargetStack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSidebarLogicTest {
    @Test
    fun `default settings destination is first sidebar page and not settings home`() {
        assertEquals(SettingsEntry.Preferences.screen, SETTINGS_DEFAULT_SCREEN)
        assertEquals(Screen.SettingPreferences, SETTINGS_DEFAULT_SCREEN)
        assertFalse(SETTINGS_DEFAULT_SCREEN == Screen.Setting)
    }

    @Test
    fun `sidebar switching replaces the whole stack so back closes instead of returning to old root`() {
        val deepStack = listOf(Screen.SettingProvider, Screen.SettingProviderDetail("p1"), Screen.SettingPreferencesTheme)
        assertEquals(listOf(Screen.SettingSearch), settingsSidebarTargetStack(deepStack, Screen.SettingSearch))
        assertEquals(listOf(Screen.SettingProvider), settingsSidebarTargetStack(listOf(Screen.SettingProvider), Screen.SettingProvider))

        val backStack = mutableListOf<androidx.navigation3.runtime.NavKey>(Screen.SettingPreferences)
        val navigator = Navigator(backStack)
        navigator.navigate(Screen.SettingPreferencesUI)
        navigator.selectSettingsDestination(Screen.SettingProvider)
        assertEquals(listOf(Screen.SettingProvider), backStack)
        navigator.selectSettingsDestination(Screen.SettingProvider)
        assertEquals(listOf(Screen.SettingProvider), backStack)
    }

    @Test
    fun `navigator replaces legacy setting stacks as well`() {
        val backStack = mutableListOf<androidx.navigation3.runtime.NavKey>(Screen.Setting, Screen.Backup)
        Navigator(backStack).selectSettingsDestination(Screen.SettingModels)
        assertEquals(listOf(Screen.SettingModels), backStack)
    }

    @Test
    fun `main window settings switch keeps home at the bottom`() {
        assertEquals(
            listOf(Screen.Home, Screen.SettingModels),
            settingsSidebarTargetStack(listOf(Screen.Home, Screen.Setting, Screen.Backup), Screen.SettingModels),
        )
        assertEquals(
            listOf(Screen.Home, Screen.SettingProvider),
            settingsSidebarTargetStack(listOf(Screen.Home, Screen.SettingProvider), Screen.SettingProvider),
        )

        val backStack = mutableListOf<androidx.navigation3.runtime.NavKey>(
            Screen.Home,
            Screen.SettingProvider,
        )
        val navigator = Navigator(backStack)
        navigator.selectSettingsDestination(Screen.SettingSearch)
        assertEquals(listOf(Screen.Home, Screen.SettingSearch), backStack)
        assertTrue(navigator.isImMode)
        navigator.selectSettingsDestination(Screen.SettingSearch)
        assertEquals(listOf(Screen.Home, Screen.SettingSearch), backStack)
    }

    @Test
    fun `active highlight maps detail pages to parent entry and legacy home to preferences`() {
        assertEquals(
            SettingsEntry.Providers.name,
            activeSettingsSidebarKey(listOf(Screen.Setting, Screen.SettingProviderDetail("p1"))),
        )
        assertEquals(
            SettingsEntry.Preferences.name,
            activeSettingsSidebarKey(listOf(Screen.Setting, Screen.SettingPreferencesUI)),
        )
        assertEquals(SettingsEntry.Preferences.name, activeSettingsSidebarKey(listOf(Screen.Setting)))
        assertEquals(SettingsEntry.Extensions.name, activeSettingsSidebarKey(listOf(Screen.Extensions, Screen.Skills)))
    }

    @Test
    fun `assistant management entry maps to assistants sidebar and settings remains a child route`() {
        assertEquals(Screen.Assistant, SettingsEntry.Assistants.screen)
        assertTrue(SettingsEntry.Assistants.screen != Screen.AssistantSettings())
        assertEquals(SettingsEntry.Assistants.name, activeSettingsSidebarKey(listOf(Screen.AssistantSettings())))
        assertEquals(
            SettingsEntry.Assistants.name,
            activeSettingsSidebarKey(listOf(Screen.AssistantSettings("id"), Screen.MemoryFile("m"))),
        )
        assertEquals(SettingsEntry.Assistants.name, activeSettingsSidebarKey(listOf(Screen.Assistant)))
        assertTrue(shouldShowSettingsSidebar(listOf(Screen.AssistantSettings()), isSettingsWindow = true))
        assertFalse(shouldShowSettingsSidebar(listOf(Screen.AssistantSettings()), isSettingsWindow = false))
        assertFalse(isSettingsSidebarDestination(Screen.AssistantSettings()))
        assertFalse(isSettingsSidebarDestination(Screen.AssistantSettings("id")))
        assertTrue(isSettingsSidebarDestination(Screen.Assistant))
    }

    @Test
    fun `sidebar visibility survives deep settings subpages and excludes non settings tops`() {
        assertFalse(shouldShowSettingsSidebar(listOf(Screen.Stats), isSettingsWindow = true))
        assertFalse(
            shouldShowSettingsSidebar(
                listOf(Screen.SettingProvider, Screen.Stats),
                isSettingsWindow = true,
            ),
        )
        assertFalse(shouldShowSettingsSidebar(listOf(Screen.SettingProvider), isSettingsWindow = false))
        assertTrue(shouldShowSettingsSidebar(listOf(Screen.SettingProvider), isSettingsWindow = true))
        assertTrue(
            shouldShowSettingsSidebar(
                listOf(Screen.Extensions, Screen.Skills, Screen.WebView(url = "https://example.com")),
                isSettingsWindow = true,
            ),
        )
        assertTrue(shouldShowSettingsSidebar(listOf(Screen.Setting, Screen.SettingProvider), isSettingsWindow = false))
    }

    @Test
    fun `row specs are fixed and omit overview and non page appearance`() {
        val specs = settingsRailRowSpecs()
        assertTrue(specs.isNotEmpty())
        assertEquals(specs.size, specs.map { it.key }.distinct().size)
        assertFalse(specs.any { it.key == "overview" || it.key == SettingsEntry.Appearance.name })
        assertEquals(SettingsEntry.Preferences.name, specs.first().key)
        assertTrue(SETTINGS_DOCUMENTATION_KEY in specs.map { it.key })
        assertTrue(SETTINGS_SHARE_KEY in specs.map { it.key })
    }

    @Test
    fun `glider offset includes fixed spacing and returns null for non rows`() {
        val specs = settingsRailRowSpecs()
        val key = SettingsEntry.Providers.name
        val offset = requireNotNull(sidebarGliderOffsetDp(specs, key))
        val index = specs.indexOfFirst { it.key == key }
        val expected = SETTINGS_RAIL_LIST_TOP_PADDING_DP +
            specs.take(index).sumOf { it.heightDp } +
            index * SETTINGS_RAIL_ITEM_SPACING_DP
        assertEquals(expected.toFloat(), offset, 0.001f)
        assertNull(sidebarGliderOffsetDp(specs, "overview"))
        assertNull(sidebarGliderOffsetDp(specs, "not-a-row"))
    }

    @Test
    fun `switch direction follows sidebar order including detail to parent`() {
        assertEquals(true, settingsSidebarSwitchForward(Screen.SettingPreferences, Screen.SettingProvider))
        assertEquals(false, settingsSidebarSwitchForward(Screen.SettingProvider, Screen.SettingPreferences))
        assertEquals(true, settingsSidebarSwitchForward(Screen.SettingProviderDetail("p1"), Screen.SettingProvider))
        assertNull(settingsSidebarSwitchForward(Screen.Home, Screen.SettingProvider))
        assertTrue(isSettingsSidebarDestination(Screen.SettingProvider))
        assertFalse(isSettingsSidebarDestination(Screen.SettingProviderDetail("p1")))
    }
}
