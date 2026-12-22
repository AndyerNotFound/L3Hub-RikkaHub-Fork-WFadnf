package me.rerere.rikkahub.ui.activity

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.LocalActivity
import androidx.activity.result.ActivityResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import me.rerere.rikkahub.RouteActivity
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.context.HomeRequest
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.Navigator
import me.rerere.rikkahub.utils.AppLanguage
import me.rerere.rikkahub.utils.JsonInstant

private const val EXTRA_HOME = "route.home"
private const val EXTRA_CHAT = "settings.chat"

/** 普通返回只关闭本窗口；明确选择首页或会话时，结果沿原调用链交给持有该栈的窗口。 */
abstract class ChildRouteActivity : RouteActivity(), Navigator.ChildHost {
    override fun close() = finish()

    override fun openHome(request: HomeRequest) {
        setResult(RESULT_OK, Intent().putExtra(EXTRA_HOME, request.name))
        finish()
    }

    override fun openChat(chat: Screen.Chat) {
        setResult(RESULT_OK, Intent().putExtra(EXTRA_CHAT, JsonInstant.encodeToString(chat)))
        finish()
    }
}

@Composable
internal fun rememberRouteResultHandler(
    navigator: Navigator = LocalNavController.current,
): (ActivityResult) -> Unit {
    val activity = checkNotNull(LocalActivity.current)
    val language = remember(activity) { AppLanguage.currentTag(activity) }
    return { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            val home = data.getStringExtra(EXTRA_HOME)
            val chat = data.getStringExtra(EXTRA_CHAT)
            when {
                home != null -> HomeRequest.entries.firstOrNull { it.name == home }?.let(navigator::openHome)
                chat != null -> navigator.navigateToChat(JsonInstant.decodeFromString<Screen.Chat>(chat))
            }
        }
        if (!activity.isFinishing && language != AppLanguage.currentTag(activity)) activity.recreate()
    }
}
