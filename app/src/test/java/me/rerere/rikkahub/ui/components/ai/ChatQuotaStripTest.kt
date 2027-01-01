package me.rerere.rikkahub.ui.components.ai

import android.app.Application
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.chrisbanes.haze.rememberHazeState
import me.rerere.ai.provider.ProviderGuard
import me.rerere.ai.provider.ProviderLockSchedule
import me.rerere.ai.provider.ProviderLockState
import me.rerere.ai.provider.ProviderQuota
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.QuotaQuery
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.ProviderGateStatus
import me.rerere.rikkahub.data.datastore.DisplaySetting
import me.rerere.rikkahub.ui.components.ui.SnapTestMotionScheme
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ChatQuotaStripTest {
    @get:Rule
    val compose = createComposeRule()

    private val provider = ProviderSetting.OpenAI(name = "Test provider", quotaQuery = QuotaQuery(enabled = true))
    private val data = mutableStateOf(ChatQuotaStripData(), neverEqualPolicy())
    private val running = mutableStateOf(true)
    private val expanded = mutableStateOf(false)
    private val obscured = mutableStateOf(false)
    private val balance = ChatQuotaStripData(quota = Result.success(ProviderQuota.Balance("42")))

    @Composable
    private fun dashboard(hasProvider: Boolean, hasUsage: Boolean) = updateTransition(
        chatQuotaView(
            hasProvider = hasProvider,
            hasUsage = hasUsage,
            running = running.value,
            expanded = expanded.value,
            obscured = obscured.value,
        ),
    )

    @Test
    fun `unconfigured providers and disabled lock schedules do not host an empty card`() {
        val empty = provider.copy(quotaQuery = QuotaQuery(enabled = false))
        val lock = ProviderLockSchedule(enabled = false)
        assertFalse(empty.hasChatQuota)
        assertFalse(empty.copy(guard = ProviderGuard(locks = listOf(lock))).hasChatQuota)
        assertTrue(empty.copy(guard = ProviderGuard(locks = listOf(lock.copy(enabled = true)))).hasChatQuota)
        assertTrue(empty.copy(guard = ProviderGuard(rpmLimit = 10)).hasChatQuota)
        assertTrue(provider.hasChatQuota)
    }

    @Test
    fun `idle refreshes stay hidden and generation keeps the summary visible`() {
        running.value = false
        host()
        update(balance)
        summary().assertDoesNotExist()
        compose.runOnIdle { running.value = true }
        advanceBy(5_000)
        summary().assertIsDisplayed()
        update(balance, 4_000)
        summary().assertIsDisplayed()
    }

    @Test
    fun `stopping generation hides even an expanded dashboard`() {
        host()
        update(balance)
        val section = RuntimeEnvironment.getApplication().getString(R.string.chat_quota_bar_quota)
        summary().performClick()
        update(balance, 4_000)
        compose.onNodeWithText(section).assertIsDisplayed()
        // ChatPage resets the explicit request when its loading job changes.
        compose.runOnIdle {
            running.value = false
            expanded.value = false
        }
        advanceBy(200)
        compose.onNodeWithText(section).assertDoesNotExist()
        summary().assertDoesNotExist()
    }

    @Test
    fun `provider alone can be opened manually while idle and closes without a summary`() {
        running.value = false
        host()
        update(balance)
        summary().assertDoesNotExist()
        compose.runOnIdle { expanded.value = true }
        advanceBy(200)
        summary().assertIsDisplayed().performClick()
        advanceBy(200)
        summary().assertDoesNotExist()
    }

    @Test
    fun `local usage and lock changes cannot wake an idle dashboard`() {
        running.value = false
        val guard = ProviderGuard(rpmLimit = 10, locks = listOf(ProviderLockSchedule()))
        host(provider.copy(guard = guard, quotaQuery = QuotaQuery(enabled = false)))
        val first = ProviderGateStatus(null, null, rpmUsed = 1, tpmUsed = 0, windows = emptyList())
        update(ChatQuotaStripData(status = first.forChatQuota(guard)))
        summary().assertDoesNotExist()
        val lock = ProviderLockState(lockedUntil = Instant.fromEpochMilliseconds(2_000_000_000_000L))
        update(data.value.copy(lockState = lock))
        summary().assertDoesNotExist()
    }

    @Test
    fun `conversation dashboard stays hidden until the usage button expands it`() {
        compose.setContent {
            CompositionLocalProvider(
                LocalAnimationsEnabled provides false,
            ) {
                MaterialTheme(motionScheme = SnapTestMotionScheme) {
                    Box(Modifier.fillMaxSize()) {
                        ChatQuotaStrip(
                            provider = null,
                            dashboard = dashboard(hasProvider = false, hasUsage = true),
                            onToggle = { expanded.value = !expanded.value },
                            running = running.value,
                            displaySetting = DisplaySetting(showQuotaBar = true),
                            hazeState = rememberHazeState(),
                            usageContent = { Text("Usage panel") },
                        )
                    }
                }
            }
        }
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Usage panel").assertDoesNotExist()
        compose.runOnIdle { expanded.value = true }
        advanceBy(200)
        compose.onNodeWithText("Usage panel").assertIsDisplayed()
    }

    @Test
    fun `usage button reverses an in-flight exit without a provider summary`() {
        compose.setContent {
            MaterialTheme {
                val transition = dashboard(hasProvider = false, hasUsage = true)
                val toggle = { expanded.value = !expanded.value }
                Column {
                    ChatUsageButton(
                        usage = FabUsage(input = 25, limit = 100, running = false),
                        visible = true,
                        dashboard = transition,
                        onToggle = toggle,
                        onShowStats = {},
                    )
                    ChatQuotaStrip(
                        provider = null,
                        dashboard = transition,
                        onToggle = toggle,
                        running = false,
                        displaySetting = DisplaySetting(showQuotaBar = false),
                        hazeState = rememberHazeState(),
                        usageContent = { Text("Usage panel") },
                    )
                }
            }
        }
        compose.mainClock.autoAdvance = false
        val button = compose.onNodeWithText("25%")
        val panel = compose.onNodeWithText("Usage panel")
        panel.assertDoesNotExist()
        button.performClick()
        advanceBy(1_000)
        panel.assertIsDisplayed()
        button.performClick()
        advanceBy(64)
        panel.assertExists()
        button.performClick()
        advanceBy(1_000)
        panel.assertIsDisplayed()
        button.performClick()
        advanceBy(1_000)
        panel.assertDoesNotExist()
    }

    @Test
    fun `conversation details take precedence without dismissing an expanded dashboard`() {
        host()
        update(balance)
        summary().performClick()
        advanceBy(200)
        compose.runOnIdle { obscured.value = true }
        advanceBy(4_000)
        summary().assertDoesNotExist()
        compose.runOnIdle { obscured.value = false }
        advanceBy(200)
        summary().assertIsDisplayed()
    }

    private fun summary() = compose.onNodeWithText(provider.name)

    private fun update(value: ChatQuotaStripData, elapsed: Long = 200) {
        compose.runOnIdle { data.value = value }
        advanceBy(elapsed)
    }

    private fun advanceBy(millis: Long) {
        val clock = compose.mainClock
        val deadline = clock.currentTime + millis
        while (clock.currentTime < deadline) {
            clock.advanceTimeByFrame()
            compose.waitForIdle()
        }
    }

    private fun host(channel: ProviderSetting = provider) {
        compose.setContent {
            CompositionLocalProvider(
                LocalAnimationsEnabled provides false,
            ) {
                MaterialTheme(motionScheme = SnapTestMotionScheme) {
                    // Like ChatPage, keep a measured host even when the overlay is absent.
                    Box(Modifier.fillMaxSize()) {
                        ChatQuotaStrip(
                            provider = channel,
                            dashboard = dashboard(hasProvider = true, hasUsage = false),
                            onToggle = { expanded.value = !expanded.value },
                            running = running.value,
                            displaySetting = DisplaySetting(showQuotaBar = true),
                            hazeState = rememberHazeState(),
                            data = data.value,
                        )
                    }
                }
            }
        }
        compose.mainClock.autoAdvance = false
    }
}
