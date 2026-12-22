package me.rerere.rikkahub.ui.activity

import android.content.Context
import android.content.Intent
import kotlin.uuid.Uuid
import me.rerere.rikkahub.Screen

/** 单栏 IM 的聊天窗口。首页及其分页、筛选和滚动位置留在主窗口。 */
class HomeChatActivity : ChildRouteActivity() {
    override val root: Screen.Chat? by lazy { destination(intent) }

    override fun openChat(chat: Screen.Chat) = replaceChatRoot(chat)

    internal companion object {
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
