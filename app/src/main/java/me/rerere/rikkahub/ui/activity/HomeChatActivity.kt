package me.rerere.rikkahub.ui.activity

import android.content.Context
import android.content.Intent
import android.os.Bundle
import kotlin.uuid.Uuid
import me.rerere.rikkahub.RouteActivity
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.ui.context.Navigator
import org.koin.android.ext.android.inject

/** 单栏 IM 的聊天窗口。首页及其分页、筛选和滚动位置留在主窗口。 */
class HomeChatActivity : RouteActivity(), Navigator.ChildHost {
    private val store by inject<SettingsStore>()
    private var closing = false
    override val root: Screen.Chat? by lazy { destination(intent) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!isFinishing) installContainerTransform(TRANSITION_NAME)
    }

    override fun close() {
        if (closing) return
        closing = true
        finishContainer(!store.settingsFlow.value.displaySetting.disableAnimations)
    }

    override fun openChat(chat: Screen.Chat) = replaceChatRoot(chat)

    internal companion object {
        const val TRANSITION_NAME = "home.chat.row"
        private const val CHAT_ID = "home.chat.id"
        private const val ASSISTANT_ID = "home.chat.assistant"

        fun destination(intent: Intent): Screen.Chat? {
            val id = intent.getStringExtra(CHAT_ID)?.let { Uuid.parseOrNull(it) } ?: return null
            val assistantId = intent.getStringExtra(ASSISTANT_ID)
            if (assistantId != null && Uuid.parseOrNull(assistantId) == null) return null
            return Screen.Chat(id.toString(), assistantId = assistantId)
        }

        fun intentFor(context: Context, chat: Screen.Chat) = Intent(context, HomeChatActivity::class.java)
            .putExtra(CHAT_ID, chat.id)
            .putExtra(ASSISTANT_ID, chat.assistantId)
    }
}
