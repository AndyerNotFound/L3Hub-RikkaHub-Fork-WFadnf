package me.rerere.rikkahub.ui.pages.chat

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ChatBlankTapTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun onlyUnclaimedShortTapsRequestFolding() {
        val requests = MutableSharedFlow<Unit>(replay = 8)
        var clicks = 0
        compose.setContent {
            Box(Modifier.fillMaxSize().testTag("messages").onChatBlankTap(requests)) {
                Box(Modifier.size(48.dp).testTag("link").clickable { clicks++ })
            }
        }
        val messages = compose.onNodeWithTag("messages")
        compose.onNodeWithTag("link").performTouchInput { click() }
        messages.performTouchInput { longClick() }
        messages.performTouchInput { swipeUp() }
        messages.performTouchInput {
            down(center)
            cancel()
        }
        compose.runOnIdle {
            assertEquals(1, clicks)
            assertEquals(0, requests.replayCache.size)
        }
        messages.performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, requests.replayCache.size) }
    }
}
