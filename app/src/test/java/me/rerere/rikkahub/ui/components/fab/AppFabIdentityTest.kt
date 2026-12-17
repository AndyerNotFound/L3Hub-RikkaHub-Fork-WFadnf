package me.rerere.rikkahub.ui.components.fab

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.BubbleChat
import me.rerere.hugeicons.stroke.MessageAdd01
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AppFabIdentityTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `one body survives scroll, route gaps, wheel and editor changes`() {
        val route = mutableStateOf("home")
        val hidden = mutableStateOf(false)
        val expanded = mutableStateOf(false)
        val state = AppFabState { route.value }
        val anchor = FabAnchor()
        val clicks = mutableListOf<String>()
        val icon = HugeIcons.BubbleChat
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalAppFab provides state, LocalAnimationsEnabled provides false) {
                    Box(Modifier.fillMaxSize()) {
                        CompositionLocalProvider(LocalFabRoute provides "home") {
                            ProvideAppFab(
                                HugeIcons.MessageAdd01, "new", { clicks += "home" },
                                sides = List(4) { AppFabSide(icon, "side$it", Color.Blue) {} },
                                wheel = listOf(AppFabWheelItem(icon, "wheel", Color.Red) {}),
                            )
                        }
                        if (route.value == "chat") {
                            CompositionLocalProvider(LocalFabRoute provides "chat") {
                                Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().then(anchor.slot()))
                                PublishFab(
                                    AppFabSpec(icon, "write", { clicks += "chat" }), anchor,
                                    FabComposer(
                                        expanded = expanded.value, fullscreen = 0f, editorColor = Color.White,
                                        opaqueColor = Color.White, ring = false, microphone = false, heldIcon = icon,
                                        noticeCount = 0, voiceLabel = "voice", onHold = null, capture = { null },
                                        onAnchor = { _, _ -> }, onBounds = {}, decoration = { Modifier }, water = { Modifier },
                                        editor = { Spacer(Modifier.height(96.dp).testTag("editor")) },
                                    ),
                                )
                            }
                        }
                        AppFabHost(state, hidden = hidden.value)
                    }
                }
            }
        }
        fun bodyId() = compose.onNodeWithTag(APP_FAB_TAG, useUnmergedTree = true).fetchSemanticsNode().id
        val id = bodyId()
        compose.onNodeWithContentDescription("new").performClick()
        compose.runOnIdle { hidden.value = true }
        assertEquals(id, bodyId())
        compose.runOnIdle { route.value = "none" }
        assertEquals(id, bodyId())
        compose.runOnIdle { route.value = "chat" }
        assertEquals(id, bodyId())
        compose.onNodeWithContentDescription("write").performClick()
        compose.runOnIdle { expanded.value = true }
        compose.onNodeWithTag("editor").assertExists()
        assertEquals(id, bodyId())
        compose.runOnIdle { hidden.value = false; route.value = "home" }
        assertEquals(id, bodyId())
        compose.onNodeWithContentDescription("new").performClick()
        compose.runOnIdle { assertEquals(listOf("home", "chat", "home"), clicks) }
    }
}
