package me.rerere.rikkahub.ui.pages.chat

import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.GeneralClickAction
import androidx.test.espresso.action.Press
import androidx.test.espresso.action.Tap
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.pressBackUnconditionally
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.isRoot
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.model.FloatingBarItem
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeFloatingMenuHostTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun fabOpensMenuAndSelectingEntryClosesBeforeInvokingAction() {
        val selected = AtomicReference<FloatingBarItem?>()
        val overlayGoneWhenSelected = AtomicBoolean(false)
        setContent(selected, onClick = {
            selected.set(it)
            overlayGoneWhenSelected.set(
                composeRule.activity.findViewById<android.view.View>(
                    R.id.l3_native_floating_menu_panel,
                ) == null,
            )
        })

        onView(withContentDescription(composeRule.activity.getString(R.string.floating_bar_open_menu)))
            .perform(click())
        onView(withText(composeRule.activity.getString(R.string.floating_bar_item_chat)))
            .check(matches(isDisplayed()))
        onView(withText(composeRule.activity.getString(R.string.floating_bar_item_history))).perform(click())

        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertEquals(FloatingBarItem.HISTORY, selected.get())
            assertEquals(true, overlayGoneWhenSelected.get())
        }
        onView(withText(composeRule.activity.getString(R.string.floating_bar_item_history)))
            .check(doesNotExist())
    }

    @Test
    fun systemBackAndOutsideTapDismissMenuWithoutSelecting() {
        val selected = AtomicReference<FloatingBarItem?>()
        setContent(selected)

        onView(withContentDescription(composeRule.activity.getString(R.string.floating_bar_open_menu)))
            .perform(click())
        onView(withText(composeRule.activity.getString(R.string.floating_bar_item_chat)))
            .check(matches(isDisplayed()))
        onView(isRoot()).perform(pressBackUnconditionally())
        composeRule.waitForIdle()
        onView(withText(composeRule.activity.getString(R.string.floating_bar_item_chat)))
            .check(doesNotExist())
        composeRule.runOnIdle { assertEquals(null, selected.get()) }

        onView(withContentDescription(composeRule.activity.getString(R.string.floating_bar_open_menu)))
            .perform(click())
        onView(withText(composeRule.activity.getString(R.string.floating_bar_item_chat)))
            .check(matches(isDisplayed()))
        onView(isRoot()).perform(
            GeneralClickAction(
                Tap.SINGLE,
                { view -> floatArrayOf(view.width / 2f, view.height * 0.3f) },
                Press.FINGER,
                InputDevice.SOURCE_TOUCHSCREEN,
                MotionEvent.BUTTON_PRIMARY,
            ),
        )
        composeRule.waitForIdle()
        onView(withText(composeRule.activity.getString(R.string.floating_bar_item_chat)))
            .check(doesNotExist())
        composeRule.runOnIdle { assertEquals(null, selected.get()) }
    }

    @Test
    fun animatedMenuCanOpenAndCloseWithSystemBack() {
        val selected = AtomicReference<FloatingBarItem?>()
        setContent(selected, animationsEnabled = true)

        onView(withContentDescription(composeRule.activity.getString(R.string.floating_bar_open_menu)))
            .perform(click())
        onView(withText(composeRule.activity.getString(R.string.floating_bar_item_chat)))
            .check(matches(isDisplayed()))
        onView(isRoot()).perform(pressBackUnconditionally())
        composeRule.waitUntil(5_000) {
            composeRule.runOnUiThread {
                composeRule.activity.findViewById<android.view.View>(
                    R.id.l3_native_floating_menu_panel,
                ) == null
            }
        }
        composeRule.waitForIdle()
        onView(withText(composeRule.activity.getString(R.string.floating_bar_item_chat)))
            .check(doesNotExist())
        composeRule.runOnIdle { assertEquals(null, selected.get()) }
    }

    private fun setContent(
        selected: AtomicReference<FloatingBarItem?>,
        onClick: (FloatingBarItem) -> Unit = { selected.set(it) },
        animationsEnabled: Boolean = false,
    ) {
        composeRule.runOnUiThread { composeRule.activity.enableEdgeToEdge() }
        composeRule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalAnimationsEnabled provides animationsEnabled) {
                    Box(Modifier.fillMaxSize()) {
                        NativeFloatingMenuHost(
                            items = listOf(FloatingBarItem.CHAT, FloatingBarItem.HISTORY),
                            scale = 1f,
                            visible = true,
                            onItemClick = onClick,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(72.dp),
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }
}
