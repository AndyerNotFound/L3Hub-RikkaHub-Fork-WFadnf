package me.rerere.rikkahub.ui.pages.setting

import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.context.Navigator
import me.rerere.rikkahub.ui.context.settingsSidebarTargetStack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSidebarLogicTest {
    @Test
    fun `switching within settings home stack pops back to Setting before pushing target`() {
        val stack = listOf(Screen.Setting, Screen.SettingPreferences, Screen.SettingPreferencesTheme)
        assertEquals(
            listOf(Screen.Setting, Screen.SettingProvider),
            settingsSidebarTargetStack(stack, Screen.SettingProvider),
        )
        assertEquals(listOf(Screen.Setting), settingsSidebarTargetStack(stack, Screen.Setting))
    }

    @Test
    fun `switching inside card window without Setting preserves card root`() {
        val root = Screen.SettingProvider
        assertEquals(
            listOf(root, Screen.SettingSearch),
            settingsSidebarTargetStack(listOf(root), Screen.SettingSearch),
        )
        assertEquals(
            listOf(root, Screen.SettingSearch),
            settingsSidebarTargetStack(listOf(root, Screen.Backup), Screen.SettingSearch),
        )
    }

    @Test
    fun `navigator applies selection without duplicating active destination`() {
        val backStack = mutableListOf<androidx.navigation3.runtime.NavKey>(Screen.Setting)
        val navigator = Navigator(backStack)
        navigator.selectSettingsDestination(Screen.SettingProvider)
        navigator.selectSettingsDestination(Screen.SettingProvider)
        assertEquals(listOf(Screen.Setting, Screen.SettingProvider), backStack)
        navigator.selectSettingsDestination(Screen.Setting)
        assertEquals(listOf(Screen.Setting), backStack)
    }

    @Test
    fun `active highlight maps detail pages to parent entry and inherits through stack`() {
        assertEquals(
            SettingsEntry.Providers.name,
            activeSettingsSidebarKey(listOf(Screen.Setting, Screen.SettingProviderDetail("p1"))),
        )
        assertEquals(
            SettingsEntry.Preferences.name,
            activeSettingsSidebarKey(listOf(Screen.Setting, Screen.SettingPreferencesUI)),
        )
        assertEquals(SETTINGS_OVERVIEW_KEY, activeSettingsSidebarKey(listOf(Screen.Setting)))
    }

    @Test
    fun `sidebar visibility excludes stats windows and FAB standalone windows`() {
        assertFalse(shouldShowSettingsSidebar(listOf(Screen.Stats), isSettingsWindow = true))
        assertFalse(shouldShowSettingsSidebar(listOf(Screen.SettingProvider), isSettingsWindow = false))
        assertTrue(shouldShowSettingsSidebar(listOf(Screen.SettingProvider), isSettingsWindow = true))
        assertTrue(shouldShowSettingsSidebar(listOf(Screen.Setting, Screen.SettingProvider), isSettingsWindow = false))
    }

    @Test
    fun `glider offset matches row heights and omits group headers when collapsed`() {
        val expandedSpecs = settingsRailRowSpecs(expanded = true)
        val collapsedSpecs = settingsRailRowSpecs(expanded = false)
        assertTrue(expandedSpecs.size > collapsedSpecs.size)
        assertTrue(collapsedSpecs.none { it.section != null })

        val key = SettingsEntry.Providers.name
        val offset = requireNotNull(sidebarGliderOffsetDp(expandedSpecs, key))
        val index = expandedSpecs.indexOfFirst { it.key == key }
        val expected = SETTINGS_RAIL_LIST_TOP_PADDING_DP + expandedSpecs.take(index).sumOf { it.heightDp }
        assertEquals(expected.toFloat(), offset, 0.001f)
        assertEquals(null, sidebarGliderOffsetDp(expandedSpecs, "not-a-row"))
    }
}
