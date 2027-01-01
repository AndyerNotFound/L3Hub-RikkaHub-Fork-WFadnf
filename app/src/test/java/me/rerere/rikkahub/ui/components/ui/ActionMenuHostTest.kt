package me.rerere.rikkahub.ui.components.ui

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.data.datastore.BackgroundEffectType
import me.rerere.rikkahub.data.datastore.DisplaySetting
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.ui.components.LocalSeparateWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h800dp-mdpi")
class ActionMenuHostTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun placementUsesHostBoundsAndFlipsAboveBottomAnchor() {
        val area = IntSize(400, 500)
        val menu = IntSize(300, 160)
        assertEquals(IntOffset(70, 88), actionMenuOffset(IntRect(310, 20, 370, 80), area, menu, 8))
        assertEquals(IntOffset(0, 252), actionMenuOffset(IntRect(0, 420, 80, 480), area, menu, 8))
        assertEquals(IntOffset(0, 40), actionMenuOffset(
            IntRect(40, 50, 210, 120), IntSize(180, 200), IntSize(180, 160), 8,
        ))
    }

    @Test
    fun effectsFollowTheSelectedSliderAndHonorOff() {
        val blur = DisplaySetting(enableBlurEffect = true, backgroundEffectType = BackgroundEffectType.BLUR,
            blurOpacity = 0.15f, glassOpacity = 0.25f)
        assertTrue(blur.supportsPaneEffect)
        assertEquals(0.15f, blur.effectSurfaceAlpha, 0f)
        val glass = blur.copy(backgroundEffectType = BackgroundEffectType.GLASS)
        assertTrue(glass.supportsPaneEffect)
        assertEquals(0.25f, glass.effectSurfaceAlpha, 0f)
        assertFalse(glass.copy(enableBlurEffect = false).supportsPaneEffect)
        assertFalse(glass.copy(backgroundEffectType = BackgroundEffectType.OFF).supportsPaneEffect)
    }

    @Test
    @Config(sdk = [30])
    fun unsupportedBlurFallsBackToSolid() {
        assertFalse(DisplaySetting(enableBlurEffect = true, backgroundEffectType = BackgroundEffectType.BLUR)
            .supportsPaneEffect)
    }

    @Test
    fun outsideTapNeverReachesPageAndDisposingTheAnchorReleasesItsMenu() {
        val expanded = mutableStateOf(true)
        val mounted = mutableStateOf(true)
        var pageClicks = 0
        var actions = 0
        lateinit var host: ActionMenuHostState
        compose.setContent {
            MaterialTheme(motionScheme = SnapTestMotionScheme) {
                CompositionLocalProvider(LocalSettings provides Settings(), LocalSeparateWindow provides true) {
                    host = rememberActionMenuHost()
                    CompositionLocalProvider(LocalActionMenuHost provides host) {
                        Box(Modifier.fillMaxSize()) {
                            Box(Modifier.fillMaxSize().actionMenuBackdrop(host).clickable { pageClicks++ }) {
                                if (mounted.value) {
                                    Box(Modifier.align(Alignment.Center).size(64.dp)) {
                                        if (expanded.value) {
                                            AnchoredActionMenu({ expanded.value = false }) { after ->
                                                ActionMenuItem("Choose") { after { actions++ } }
                                            }
                                        }
                                    }
                                }
                            }
                            ActionMenuOverlay(host)
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("Choose").assertIsDisplayed()
        compose.onRoot().performTouchInput { click(Offset(10f, 10f)) }
        compose.onNodeWithText("Choose").assertDoesNotExist()
        compose.runOnIdle {
            assertNull(host.menu)
            assertEquals(0, pageClicks)
            assertEquals(0, actions)
            expanded.value = true
        }
        compose.onNodeWithText("Choose").performClick()
        compose.runOnIdle {
            assertEquals(1, actions)
            assertNull(host.menu)
            expanded.value = true
        }
        compose.onNodeWithText("Choose").assertIsDisplayed()
        compose.runOnIdle { mounted.value = false }
        compose.onNodeWithText("Choose").assertDoesNotExist()
        compose.runOnIdle { assertNull(host.menu) }
    }
}
