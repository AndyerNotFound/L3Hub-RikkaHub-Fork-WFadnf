package me.rerere.rikkahub.ui.pages.setting

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.components.ui.SnapTestMotionScheme
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.Navigator
import me.rerere.rikkahub.ui.theme.SettingsSubpageTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h960dp-mdpi")
class SettingsSubpageLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    private val stack = mutableListOf<NavKey>(Screen.SettingPreferences)
    private val navigator = Navigator(stack)
    private val cards = mutableStateOf(true)

    private fun host() {
        val settings = Settings()
        compose.setContent {
            val display = settings.displaySetting.copy(settingsCardLayout = cards.value)
            MaterialTheme(motionScheme = SnapTestMotionScheme) {
                CompositionLocalProvider(
                    LocalNavController provides navigator,
                    LocalSettings provides settings.copy(displaySetting = display),
                ) {
                    Box(Modifier.width(360.dp)) {
                        SettingsSubpageTheme { SettingPreferencesPage() }
                    }
                }
            }
        }
    }

    private fun entry(title: Int) = compose.onNodeWithText(RuntimeEnvironment.getApplication().getString(title))

    @Test
    fun `changing homepage card layout leaves the preferences subpage as the original list`() {
        host()
        val originalLayout = preferenceLinkLayout()
        assertTrue(originalLayout.zipWithNext().all { (first, second) -> second.first.y > first.first.y })
        assertTrue(originalLayout.all { it.first.x == originalLayout.first().first.x })

        compose.runOnIdle { cards.value = false }
        assertEquals(originalLayout, preferenceLinkLayout())
        compose.runOnIdle { cards.value = true }
        assertEquals(originalLayout, preferenceLinkLayout())
    }

    private fun preferenceLinkLayout(): List<Pair<Offset, IntSize>> = listOf(
        R.string.setting_page_preferences_general,
        R.string.setting_page_preferences_theme,
        R.string.setting_page_preferences_ui,
        R.string.setting_page_preferences_notification,
        R.string.setting_page_preferences_network,
    ).map { title ->
        val node = entry(title).fetchSemanticsNode()
        node.positionInRoot to node.size
    }

    @Test
    fun `switching to the list keeps the same preference destinations`() {
        host()
        val network = R.string.setting_page_preferences_network
        entry(network).performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(Screen.SettingPreferencesNetwork, stack.last())
            navigator.popBackStack()
            cards.value = false
        }
        val first = entry(R.string.setting_page_preferences_general).fetchSemanticsNode()
        val second = entry(R.string.setting_page_preferences_theme).fetchSemanticsNode()
        assertTrue(second.positionInRoot.y > first.positionInRoot.y)
        entry(network).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(Screen.SettingPreferences, Screen.SettingPreferencesNetwork), stack) }
    }
}
