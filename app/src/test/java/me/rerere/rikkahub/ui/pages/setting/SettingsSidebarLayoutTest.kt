package me.rerere.rikkahub.ui.pages.setting

import android.app.Application
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalSharedTransitionScope
import me.rerere.rikkahub.ui.context.Navigator
import me.rerere.rikkahub.ui.pages.assistant.detail.AssistantSettingsMenu
import me.rerere.rikkahub.ui.pages.assistant.detail.AssistantSettingsTab
import me.rerere.rikkahub.ui.pages.assistant.detail.LocalAssistantSettingsMenu
import me.rerere.rikkahub.ui.style.LargeFlexibleTopAppBar
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h800dp-mdpi")
class SettingsSidebarLayoutTest {
    @get:Rule val compose = createComposeRule()

    private val stack = mutableListOf<NavKey>(Screen.SettingPreferences, Screen.SettingPreferencesUI)
    private val navigator = Navigator(stack)
    private var pageBounds = Rect.Zero
    private var pageTaps = 0
    private var selected: Screen? = null
    private val tab = mutableStateOf(AssistantSettingsTab.BASIC)

    private fun row(label: Int) = compose.onNodeWithText(RuntimeEnvironment.getApplication().getString(label))

    private fun button(label: Int) = compose.onNodeWithContentDescription(
        RuntimeEnvironment.getApplication().getString(label),
    )

    private fun host(
        width: Int = 360,
        window: Boolean = true,
        animated: Boolean = true,
        assistant: Boolean = false,
    ) {
        if (assistant) {
            stack.clear()
            if (window) stack.add(Screen.Assistant)
            stack.add(Screen.AssistantSettings("editor"))
        }
        compose.setContent {
            MaterialTheme {
                SharedTransitionLayout {
                    CompositionLocalProvider(
                        LocalSharedTransitionScope provides this,
                        LocalNavController provides navigator,
                        LocalAnimationsEnabled provides animated,
                    ) {
                        Box(Modifier.width(width.dp)) {
                            SettingsSidebarShell(
                                backStack = stack.filterIsInstance<Screen>(),
                                isSettingsWindow = window,
                                onSelectScreen = { selected = it },
                            ) {
                                Scaffold(
                                    modifier = Modifier.fillMaxSize().onGloballyPositioned {
                                        pageBounds = it.boundsInRoot()
                                    },
                                    topBar = {
                                        val menu = if (assistant) {
                                            AssistantSettingsMenu("Ada", tab.value) { tab.value = it }
                                        } else {
                                            null
                                        }
                                        CompositionLocalProvider(LocalAssistantSettingsMenu provides menu) {
                                            LargeFlexibleTopAppBar(
                                                navigationIcon = { BackButton() },
                                                title = { Text("Provider settings") },
                                                actions = {
                                                    repeat(3) { index ->
                                                        IconButton(onClick = {}) { Text("A$index") }
                                                    }
                                                },
                                            )
                                        }
                                    },
                                ) { _ ->
                                    Box(Modifier.fillMaxSize().clickable { pageTaps++ })
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun openingAndDismissingNeverMovesOrNarrowsThePage() {
        host()
        val initial = compose.runOnIdle { pageBounds }
        assertEquals(360f, initial.width, 0.5f)
        button(R.string.settings_sidebar_expand).performClick()
        button(R.string.settings_sidebar_collapse).assertIsDisplayed()
        compose.runOnIdle { assertEquals(initial, pageBounds) }
        compose.onRoot().performTouchInput { click(Offset(340f, 250f)) }
        button(R.string.settings_sidebar_expand).assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(initial, pageBounds)
            assertEquals(0, pageTaps)
            assertEquals(2, stack.size)
        }
        button(R.string.back).performClick()
        compose.runOnIdle { assertEquals(listOf(Screen.SettingPreferences), stack) }
    }

    @Test
    fun narrowHeaderPreservesActionsAndSelectionClosesTheCardWithoutMotion() {
        host(width = 320, animated = false)
        val menu = button(R.string.settings_sidebar_expand).fetchSemanticsNode().boundsInRoot
        val back = button(R.string.back).fetchSemanticsNode().boundsInRoot
        val label = compose.onNodeWithText("Provider settings").fetchSemanticsNode().boundsInRoot
        assertTrue(menu.right <= back.left)
        repeat(3) { index ->
            val action = compose.onNodeWithText("A$index").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue(action.left >= back.right)
            assertTrue(action.bottom <= label.top)
        }
        button(R.string.settings_sidebar_expand).performClick()
        compose.onNodeWithText(RuntimeEnvironment.getApplication().getString(R.string.setting_page_providers))
            .performClick()
        button(R.string.settings_sidebar_collapse).assertDoesNotExist()
        button(R.string.settings_sidebar_expand).assertIsDisplayed()
        compose.runOnIdle { assertEquals(Screen.SettingProvider, selected) }
    }

    @Test
    fun standaloneAssistantShowsOnlyCategoriesAndKeepsSelectionOnReopen() {
        host(window = false, assistant = true)
        button(R.string.settings_sidebar_expand).performClick()
        compose.onNodeWithText("Ada").assertIsDisplayed()
        row(R.string.assistant_page_tab_basic).assertIsSelected()
        row(R.string.setting_page_providers).assertDoesNotExist()
        row(R.string.assistant_settings_manage).assertDoesNotExist()
        button(R.string.back).assertDoesNotExist()
        row(R.string.assistant_page_tab_prompt).performClick()
        button(R.string.settings_sidebar_expand).performClick()
        row(R.string.assistant_page_tab_prompt).assertIsSelected()
        button(R.string.settings_sidebar_collapse).performClick()
        compose.runOnIdle {
            assertEquals(AssistantSettingsTab.PROMPT, tab.value)
            assertEquals(listOf(Screen.AssistantSettings("editor")), stack)
            assertEquals(null, selected)
        }
    }

    @Test
    fun nestedAssistantSwitchesLevelsInsideTheCardWithoutLeavingTheEditor() {
        host(window = true, assistant = true)
        button(R.string.settings_sidebar_expand).performClick()
        row(R.string.assistant_page_tab_basic).assertIsSelected()
        button(R.string.back).performClick()
        row(R.string.setting_page_providers).assertIsDisplayed()
        row(R.string.setting_page_assistant).assertIsSelected().performClick()
        compose.onNodeWithText("Ada").assertIsDisplayed()
        row(R.string.assistant_page_tab_memory).performClick()
        button(R.string.settings_sidebar_expand).assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(AssistantSettingsTab.MEMORY, tab.value)
            assertEquals(listOf(Screen.Assistant, Screen.AssistantSettings("editor")), stack)
            assertEquals(null, selected)
        }
        button(R.string.settings_sidebar_expand).performClick()
        row(R.string.assistant_settings_manage).performClick()
        compose.runOnIdle { assertEquals(Screen.Assistant, selected) }
    }

    @Test
    fun samePageOutsideSettingsWindowKeepsItsOriginalNavigation() {
        host(window = false)
        button(R.string.settings_sidebar_expand).assertDoesNotExist()
        button(R.string.back).assertIsDisplayed()
    }
}
