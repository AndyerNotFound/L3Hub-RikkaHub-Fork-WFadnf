package me.rerere.rikkahub.ui.components.ai

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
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
import me.rerere.rikkahub.data.datastore.MotionBlurSetting
import me.rerere.rikkahub.ui.components.ui.SnapTestMotionScheme
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import me.rerere.rikkahub.ui.theme.LocalMotionBlur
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
    private val expanded = mutableStateOf(false)
    private val obscured = mutableStateOf(false)
    private val balance = ChatQuotaStripData(quota = Result.success(ProviderQuota.Balance("42")), quotaRefreshId = 1)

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
    fun `identical balance refresh restarts the timeout and can wake the hidden card`() {
        host()
        summary().assertDoesNotExist()
        update(balance, 2_000)
        summary().assertIsDisplayed()
        update(balance.copy(quotaRefreshId = 2), 2_800)
        summary().assertIsDisplayed()
        advanceBy(500)
        summary().assertDoesNotExist()
        update(balance.copy(quotaRefreshId = 3))
        summary().assertIsDisplayed()
    }

    @Test
    fun `expansion survives refresh and collapse starts a full preview`() {
        host()
        val section = RuntimeEnvironment.getApplication().getString(R.string.chat_quota_bar_quota)
        update(balance, 2_500)
        summary().performClick()
        advanceBy(4_000)
        compose.onNodeWithText(section).assertIsDisplayed()
        update(balance.copy(quotaRefreshId = 2), 4_000)
        compose.onNodeWithText(section).assertIsDisplayed()
        summary().performClick()
        advanceBy(2_800)
        compose.onNodeWithText(section).assertDoesNotExist()
        summary().assertIsDisplayed()
        advanceBy(500)
        summary().assertDoesNotExist()
    }

    @Test
    fun `only changes to configured local usage or lock state cause another preview`() {
        val guard = ProviderGuard(rpmLimit = 10, locks = listOf(ProviderLockSchedule()))
        host(provider.copy(guard = guard, quotaQuery = QuotaQuery(enabled = false)))
        val first = ProviderGateStatus(null, null, rpmUsed = 1, tpmUsed = 0, windows = emptyList())
        update(ChatQuotaStripData(status = first.forChatQuota(guard)))
        summary().assertIsDisplayed()
        advanceBy(5_000)
        update(ChatQuotaStripData(status = first.copy(tpmUsed = 100).forChatQuota(guard)))
        summary().assertDoesNotExist()
        update(ChatQuotaStripData(status = first.copy(rpmUsed = 2).forChatQuota(guard)))
        summary().assertIsDisplayed()
        advanceBy(5_000)
        val lock = ProviderLockState(lockedUntil = Instant.fromEpochMilliseconds(2_000_000_000_000L))
        update(data.value.copy(lockState = lock))
        summary().assertIsDisplayed()
        advanceBy(5_000)
        update(data.value.copy(lockState = lock.copy()))
        summary().assertDoesNotExist()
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

    // The refresh effect shows the card on a subsequent composition. Give Android a
    // layout/draw pass between frames without adding time to the 3 s preview window.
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
                LocalMotionBlur provides MotionBlurSetting(enabled = false),
            ) {
                MaterialTheme(motionScheme = SnapTestMotionScheme) {
                    // Like ChatPage, keep a measured host even when the overlay is absent.
                    Box(Modifier.fillMaxSize()) {
                        ChatQuotaStrip(
                            provider = channel,
                            expanded = expanded.value,
                            onToggle = { expanded.value = !expanded.value },
                            obscured = obscured.value,
                            running = false,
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
