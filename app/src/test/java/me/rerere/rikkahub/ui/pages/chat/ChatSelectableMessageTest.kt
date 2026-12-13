package me.rerere.rikkahub.ui.pages.chat

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertLeftPositionInRootIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.ui.theme.LocalFullWidthComponents
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ChatSelectableMessageTest {
    @get:Rule val compose = createComposeRule()
    private val progress = mutableStateOf(0f)
    private val checked = mutableStateOf(false)

    private fun host(endAligned: Boolean = false, fullWidth: Boolean = false) {
        compose.setContent {
            CompositionLocalProvider(LocalFullWidthComponents provides fullWidth) {
                Box(Modifier.width(240.dp).padding(horizontal = if (fullWidth) 0.dp else 16.dp)) {
                    ChatSelectableMessage(
                        progress = progress,
                        endAligned = endAligned,
                        checked = checked.value,
                        enabled = progress.value > 0f,
                        onSelectChange = { checked.value = !checked.value },
                    ) {
                        Box(Modifier.fillMaxWidth().height(48.dp).testTag("message"))
                    }
                }
            }
        }
    }

    private fun checkFrame(fraction: Float, left: Int, width: Int) {
        compose.runOnIdle { progress.value = fraction }
        compose.onNodeWithTag("message")
            .assertLeftPositionInRootIsEqualTo(left.dp)
            .assertWidthIsEqualTo(width.dp)
    }

    @Test
    fun slideKeepsWidthAndRestoresOriginalPosition() {
        host()
        checkFrame(0f, 16, 208)
        checkFrame(0.5f, 24, 208)
        checkFrame(1f, 32, 208)
        compose.onNode(isToggleable()).performClick().assertIsOn()
        checkFrame(0f, 16, 208)
        compose.onNode(isToggleable()).assertDoesNotExist()
    }

    @Test
    fun endAlignedMessageStaysInPlace() {
        host(endAligned = true)
        checkFrame(1f, 16, 208)
    }

    @Test
    fun fullWidthKeepsTrailingEdgeInsideViewport() {
        host(fullWidth = true)
        checkFrame(0f, 0, 240)
        checkFrame(1f, 32, 208)
    }
}
