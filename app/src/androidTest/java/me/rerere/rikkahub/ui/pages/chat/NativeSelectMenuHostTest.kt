package me.rerere.rikkahub.ui.pages.chat

import android.graphics.Rect
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.widget.ScrollView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.doOnNextLayout
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.GeneralClickAction
import androidx.test.espresso.action.Press
import androidx.test.espresso.action.Tap
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.longClick
import androidx.test.espresso.action.ViewActions.pressBackUnconditionally
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.matcher.RootMatchers.isPlatformPopup
import androidx.test.espresso.matcher.ViewMatchers.isRoot as isWindowRoot
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Pin
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import me.rerere.rikkahub.ui.views.chat.NativeSelectMenu
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeSelectMenuHostTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun menuWithComposeIconCanOpenDismissReopenAndLeaveComposition() {
        val expanded = mutableStateOf(false)
        val mounted = mutableStateOf(true)
        var menu: NativeSelectMenu? = null
        var dismisses = 0
        composeRule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalAnimationsEnabled provides false) {
                    Box(Modifier.fillMaxSize())
                    if (mounted.value) {
                        val currentMenu = rememberNativeSelectMenu(
                            expanded = expanded.value,
                            onDismiss = {
                                dismisses++
                                expanded.value = false
                            },
                            anchorBounds = Rect(16, 16, 64, 64),
                            icons = listOf(HugeIcons.Pin),
                        ) {
                            addItem("Pin", null, false) {}
                        }
                        SideEffect { menu = currentMenu }
                    }
                }
            }
        }

        try {
            composeRule.waitForIdle()
            composeRule.onAllNodes(isRoot()).assertCountEquals(1)

            repeat(2) {
                composeRule.runOnIdle { expanded.value = true }
                composeRule.waitForIdle()
                composeRule.runOnIdle { assertTrue(requireNotNull(menu).isShowing) }
                // The second Compose root is the icon in the separate popup window.
                composeRule.onAllNodes(isRoot()).assertCountEquals(2)

                composeRule.runOnIdle { expanded.value = false }
                composeRule.waitForIdle()
                composeRule.runOnIdle { assertFalse(requireNotNull(menu).isShowing) }
                composeRule.onAllNodes(isRoot()).assertCountEquals(1)
            }

            composeRule.runOnIdle { expanded.value = true }
            composeRule.waitForIdle()
            composeRule.runOnIdle { mounted.value = false }
            composeRule.waitForIdle()
            composeRule.runOnIdle {
                assertFalse(requireNotNull(menu).isShowing)
                assertEquals(0, dismisses)
            }
            composeRule.onAllNodes(isRoot()).assertCountEquals(1)
        } finally {
            composeRule.runOnUiThread { menu?.dismiss() }
        }
    }

    @Test
    fun longPressAnchorsMenuAndRowRemainsClickableAfterRelayout() {
        var actions = 0
        var showingDuringAction = true
        lateinit var host: MenuHost
        host = setUpMenu {
            addItem("Alpha", null, false) {
                actions++
                showingDuringAction = host.menu.isShowing
            }
        }
        val root = openMenu()
        val initial = composeRule.runOnIdle {
            val anchorBounds = host.anchor.screenBounds()
            val viewportBounds = root.findViewById<View>(R.id.l3_native_select_viewport).screenBounds()
            assertEquals(anchorBounds, root.findViewById<View>(R.id.l3_native_select_anchor).screenBounds())
            assertTrue(root.screenBounds().contains(viewportBounds))
            assertTrue(
                "menu should align with the anchor horizontally",
                anchorBounds.left in viewportBounds.left until viewportBounds.right,
            )
            assertTrue(
                "expected menu to touch anchor in screen coordinates, anchor=$anchorBounds menu=$viewportBounds",
                abs(viewportBounds.top - anchorBounds.bottom) <= 1 ||
                    abs(viewportBounds.bottom - anchorBounds.top) <= 1,
            )
            viewportBounds
        }

        val relaidOut = AtomicBoolean(false)
        composeRule.runOnUiThread {
            root.doOnNextLayout { relaidOut.set(true) }
            root.requestLayout()
        }
        composeRule.waitUntil { relaidOut.get() }
        composeRule.runOnIdle {
            assertEquals(initial, root.findViewById<View>(R.id.l3_native_select_viewport).screenBounds())
        }

        onView(withText("Alpha")).inRoot(isPlatformPopup()).perform(click())
        composeRule.runOnIdle {
            assertFalse(root.isAttachedToWindow)
            assertFalse(host.menu.isShowing)
            assertFalse(showingDuringAction)
            assertFalse(host.expanded)
            assertEquals(1, actions)
            assertEquals(1, host.dismisses)
            assertEquals(0, host.clicks)
        }
    }

    @Test
    fun tappingOutsideDismissesWithoutReachingHost() {
        val host = setUpMenu { addItem("Alpha", null, false) {} }
        val root = openMenu()
        val tapOutside = GeneralClickAction(
            Tap.SINGLE,
            { backdrop ->
                val x = backdrop.screenBounds().centerX()
                val y = host.anchor.screenBounds().centerY()
                val viewport = root.findViewById<View>(R.id.l3_native_select_viewport)
                check(!viewport.screenBounds().contains(x, y))
                floatArrayOf(x.toFloat(), y.toFloat())
            },
            Press.FINGER,
            InputDevice.SOURCE_TOUCHSCREEN,
            MotionEvent.BUTTON_PRIMARY,
        )
        onView(withId(R.id.l3_native_select_backdrop)).inRoot(isPlatformPopup()).perform(tapOutside)
        composeRule.runOnIdle {
            assertFalse(host.menu.isShowing)
            assertFalse(host.expanded)
            assertEquals(1, host.dismisses)
            assertEquals(0, host.clicks)
        }
    }

    @Test
    fun systemBackClosesMenuBeforeHostAndMenuCanReopen() {
        val host = setUpMenu { addItem("Alpha", null, false) {} }
        openMenu()
        onView(isWindowRoot()).inRoot(isPlatformPopup()).perform(pressBackUnconditionally())
        composeRule.runOnIdle {
            assertFalse(host.menu.isShowing)
            assertFalse(host.expanded)
            assertEquals(1, host.dismisses)
            assertEquals(0, host.backs)
        }

        val reopened = openMenu()
        composeRule.runOnIdle {
            assertTrue(reopened.isShown)
            assertTrue(host.menu.isShowing)
            assertEquals(1, host.dismisses)
        }
    }

    @Test
    fun tallGroupedMenuCanScrollToLastAction() {
        var actions = 0
        val host = setUpMenu {
            repeat(3) { group ->
                if (group > 0) startGroup()
                repeat(12) { addItem("Item $group:$it", null, false) {} }
            }
            addItem("Last action", null, false) { actions++ }
        }
        val root = openMenu()
        composeRule.runOnIdle {
            assertTrue(root.findViewById<ScrollView>(R.id.l3_native_select_viewport).canScrollVertically(1))
        }
        onView(withText("Last action")).inRoot(isPlatformPopup()).perform(scrollTo(), click())
        composeRule.runOnIdle {
            assertEquals(1, actions)
            assertEquals(1, host.dismisses)
            assertFalse(host.menu.isShowing)
        }
    }

    private class MenuHost {
        var expanded by mutableStateOf(false)
        lateinit var anchor: View
        lateinit var menu: NativeSelectMenu
        var dismisses = 0
        var clicks = 0
        var backs = 0
    }

    private fun setUpMenu(content: NativeSelectMenu.() -> Unit): MenuHost {
        val host = MenuHost()
        val activity = composeRule.activity
        composeRule.runOnUiThread { activity.enableEdgeToEdge() }
        composeRule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalAnimationsEnabled provides false) {
                    BackHandler { host.backs++ }
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.matchParentSize().clickable { host.clicks++ })
                        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                            AndroidView(
                                factory = { context ->
                                    View(context).apply {
                                        contentDescription = ANCHOR
                                        setOnClickListener { host.clicks++ }
                                        setOnLongClickListener {
                                            host.expanded = true
                                            true
                                        }
                                        host.anchor = this
                                    }
                                },
                                modifier = Modifier
                                    .align(Alignment.CenterStart)
                                    .padding(start = 44.dp)
                                    .size(56.dp),
                            )
                        }
                    }
                    val expanded = host.expanded
                    val menu = rememberNativeSelectMenu(
                        expanded = expanded,
                        onDismiss = {
                            host.dismisses++
                            host.expanded = false
                        },
                        anchorBounds = if (expanded) host.anchor.windowRect() else null,
                        content = content,
                    )
                    SideEffect { host.menu = menu }
                }
            }
        }
        return host
    }

    private fun openMenu(): View {
        onView(withContentDescription(ANCHOR)).perform(longClick())
        lateinit var root: View
        onView(withId(R.id.l3_native_select_root)).inRoot(isPlatformPopup()).check { view, error ->
            if (error != null) throw error
            root = requireNotNull(view)
        }
        composeRule.waitUntil(5_000) {
            composeRule.runOnUiThread { root.findViewById<View>(R.id.l3_native_select_viewport).isShown }
        }
        return root
    }

    private fun View.screenBounds(): Rect {
        val location = IntArray(2)
        getLocationOnScreen(location)
        return Rect(location[0], location[1], location[0] + width, location[1] + height)
    }

    private companion object {
        const val ANCHOR = "Conversation row"
    }
}
