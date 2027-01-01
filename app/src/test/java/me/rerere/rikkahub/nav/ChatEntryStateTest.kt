package me.rerere.rikkahub.nav

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation3.runtime.NavKey
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.routeNavEntry
import me.rerere.rikkahub.ui.context.Navigator
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ChatEntryStateTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `outgoing and reopened chat can register together without sharing saved state`() {
        val navigator = Navigator(mutableListOf<NavKey>(Screen.Home))
        val request = Screen.Chat("same-conversation")
        fun openChatKey(): Any {
            navigator.navigateToChat(request)
            return routeNavEntry(requireNotNull(navigator.currentChat), emptyMap()).contentKey
        }
        val outgoing = openChatKey()
        navigator.popBackStack()
        val incoming = openChatKey()
        val showOutgoing = mutableStateOf(true)
        val showIncoming = mutableStateOf(false)
        var initialValue = "new"
        var restored = ""
        compose.setContent {
            val holder = rememberSaveableStateHolder()
            if (showOutgoing.value) {
                holder.SaveableStateProvider(outgoing) { rememberSaveable<String> { "old" } }
            }
            if (showIncoming.value) {
                holder.SaveableStateProvider(incoming) {
                    restored = rememberSaveable { initialValue }
                }
            }
        }
        // 先让旧页面持有注册，再模拟通知重开；旧页面在下一帧才离开组合。
        compose.runOnIdle { showIncoming.value = true }
        compose.runOnIdle {
            assertEquals("new", restored)
            showOutgoing.value = false
            showIncoming.value = false
        }
        compose.runOnIdle {
            restored = ""
            initialValue = "unexpected reinitialization"
            showIncoming.value = true
        }
        compose.runOnIdle { assertEquals("new", restored) }
    }
}
