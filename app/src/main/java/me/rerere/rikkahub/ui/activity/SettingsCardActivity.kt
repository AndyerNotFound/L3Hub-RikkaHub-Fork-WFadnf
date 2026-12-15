package me.rerere.rikkahub.ui.activity

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import me.rerere.rikkahub.IM_MODE_PREFERENCE
import me.rerere.rikkahub.RouteActivity
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.ui.components.ui.GridCardCorner
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.Navigator
import me.rerere.rikkahub.ui.hooks.readBooleanPreference
import me.rerere.rikkahub.ui.pages.setting.SettingsEntry
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import me.rerere.rikkahub.ui.theme.slideDurationMillis
import me.rerere.rikkahub.utils.AppLanguage
import me.rerere.rikkahub.utils.JsonInstant
import org.koin.android.ext.android.inject

private const val STATS = "chat.statistics"
private const val HOME = "settings.home"
private const val EXTRA_ENTRY = "settings.entry"
private const val EXTRA_CHAT = "settings.chat"

internal fun settingsDestination(name: String?): Screen? = when (name) {
    HOME -> Screen.Setting
    STATS -> Screen.Stats
    else -> SettingsEntry.entries.firstOrNull { it.name == name }?.screen
}

/** 首页和卡片子页分别持有自己的窗口；仅允许打开已登记的站内入口。 */
class SettingsCardActivity : RouteActivity(), Navigator.ChildHost {
    private val store by inject<SettingsStore>()
    private val entryName by lazy { intent.getStringExtra(EXTRA_ENTRY) }
    override val root: Screen? by lazy { settingsDestination(entryName) }
    private var closing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isFinishing) return
        val name = entryName ?: return
        installContainerTransform(if (name == HOME || name == STATS) name else SettingsEntry.valueOf(name).transitionName)
    }

    override fun close() {
        if (closing) return
        closing = true
        val display = store.settingsFlow.value.displaySetting
        finishContainer(!display.disableAnimations)
    }

    override fun openChat(chat: Screen.Chat) {
        // 快速入门的「开始聊天」须替换主窗口的会话，而不是在设置栈里再建一个聊天页。
        setResult(RESULT_OK, chatResult(chat))
        finish()
    }
}

private fun chatResult(chat: Screen.Chat) = Intent().putExtra(EXTRA_CHAT, JsonInstant.encodeToString(chat))

@Composable
internal fun rememberSettingsResultHandler(): (ActivityResult) -> Unit {
    val activity = checkNotNull(LocalActivity.current)
    val navigator = LocalNavController.current
    val language = remember(activity) { AppLanguage.currentTag(activity) }
    return { result ->
        val imMode = activity.readBooleanPreference(IM_MODE_PREFERENCE)
        val chat = result.data?.getStringExtra(EXTRA_CHAT)?.takeIf { result.resultCode == Activity.RESULT_OK }
            ?.let { JsonInstant.decodeFromString<Screen.Chat>(it) }
        if (activity is HomeChatActivity && !imMode) {
            // 在独立聊天窗口内关闭 IM 时，把当前会话交还主窗口，不创建空会话。
            (chat ?: navigator.currentChat ?: activity.root)?.let { activity.setResult(Activity.RESULT_OK, chatResult(it)) }
            activity.finish()
        } else {
            navigator.applyImMode(imMode)
            if (chat != null) navigator.navigateToChat(chat)
            if (!activity.isFinishing && language != AppLanguage.currentTag(activity)) activity.recreate()
        }
    }
}

// One launcher per chat window, not one ActivityResult registration per lazy item.
internal val LocalStatsLauncher = androidx.compose.runtime.staticCompositionLocalOf<((ContainerSource) -> Unit)?> { null }

@Composable
internal fun rememberStatsLauncher(): (ContainerSource) -> Unit {
    val activity = checkNotNull(LocalActivity.current)
    val launch by androidx.compose.runtime.rememberUpdatedState(rememberContainerLauncher(STATS) {})
    return remember(activity) {
        { source: ContainerSource -> launch(Intent(activity, SettingsCardActivity::class.java).putExtra(EXTRA_ENTRY, STATS), source) }
    }
}

@Composable
internal fun rememberSettingsLauncher(): (ContainerSource) -> Unit {
    val activity = checkNotNull(LocalActivity.current)
    val launch = rememberContainerLauncher(HOME, rememberSettingsResultHandler())
    return { source ->
        launch(Intent(activity, SettingsCardActivity::class.java).putExtra(EXTRA_ENTRY, HOME), source)
    }
}

@Composable
internal fun rememberSettingsCardLauncher(): (SettingsEntry, View) -> Unit {
    val activity = checkNotNull(LocalActivity.current)
    val onResult = rememberSettingsResultHandler()
    var launching by remember { mutableStateOf(false) }
    val contract = remember { ActivityResultContracts.StartActivityForResult() }
    val launcher = rememberLauncherForActivityResult(contract) { result ->
        launching = false
        onResult(result)
    }
    val durationMs = if (LocalAnimationsEnabled.current) slideDurationMillis().toLong() else 0L
    val corner = with(LocalDensity.current) { GridCardCorner.toPx() }
    val color = MaterialTheme.colorScheme.surfaceContainer.toArgb()
    return launch@{ entry, source ->
        if (launching || !source.isAttachedToWindow) return@launch
        launching = true
        val intent = Intent(activity, SettingsCardActivity::class.java).putExtra(EXTRA_ENTRY, entry.name)
        if (durationMs > 0 && ValueAnimator.areAnimatorsEnabled()) {
            launcher.launch(intent, activity.containerOptions(intent, source, durationMs, color, corner))
        } else {
            launcher.launch(intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION))
        }
    }
}
