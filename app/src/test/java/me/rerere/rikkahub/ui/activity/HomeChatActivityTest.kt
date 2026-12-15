package me.rerere.rikkahub.ui.activity

import android.app.Application
import android.content.Intent
import kotlin.uuid.Uuid
import me.rerere.rikkahub.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class HomeChatActivityTest {
    @Test
    fun `existing conversation and fresh assistant chat retain their ids across recreation`() {
        val context = RuntimeEnvironment.getApplication()
        val existing = Screen.Chat(Uuid.random().toString())
        val fresh = Screen.Chat(Uuid.random().toString(), assistantId = Uuid.random().toString())
        for (chat in listOf(existing, fresh)) {
            val intent = HomeChatActivity.intentFor(context, chat)
            assertEquals(HomeChatActivity::class.java.name, intent.component?.className)
            assertEquals(chat, HomeChatActivity.destination(Intent(intent)))
        }
    }

    @Test
    fun `invalid destinations are rejected before rendering chat`() {
        val context = RuntimeEnvironment.getApplication()
        assertNull(HomeChatActivity.destination(Intent()))
        for (chat in listOf(Screen.Chat("bad"), Screen.Chat(Uuid.random().toString(), assistantId = "bad"))) {
            assertNull(HomeChatActivity.destination(HomeChatActivity.intentFor(context, chat)))
        }
    }
}
