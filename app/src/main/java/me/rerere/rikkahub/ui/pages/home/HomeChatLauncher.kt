package me.rerere.rikkahub.ui.pages.home

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.activity.ContainerSource
import me.rerere.rikkahub.ui.activity.HomeChatActivity
import me.rerere.rikkahub.ui.activity.rememberContainerLauncher
import me.rerere.rikkahub.ui.activity.rememberSettingsResultHandler
import me.rerere.rikkahub.ui.context.LocalNavController

@Composable
internal fun rememberHomeChatLauncher(twoPane: Boolean): (Screen.Chat, ContainerSource) -> Unit {
    val activity = checkNotNull(LocalActivity.current)
    val navigator = LocalNavController.current
    val launch = rememberContainerLauncher(HomeChatActivity.TRANSITION_NAME, rememberSettingsResultHandler())
    return { chat, row ->
        if (twoPane) navigator.navigateToChat(chat) else launch(HomeChatActivity.intentFor(activity, chat), row)
    }
}
