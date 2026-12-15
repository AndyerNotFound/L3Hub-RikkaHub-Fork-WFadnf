package me.rerere.rikkahub.ui.activity

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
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

private const val EXTRA_ENTRY = "settings.entry"
private const val EXTRA_CHAT = "settings.chat"

/** 只接受设置首页已登记的站内入口。下一级仍由 RouteActivity 的 NavDisplay 管理。 */
class SettingsCardActivity : RouteActivity(), Navigator.ChildHost {
    private val store by inject<SettingsStore>()
    private val entry by lazy {
        val name = intent.getStringExtra(EXTRA_ENTRY)
        SettingsEntry.entries.firstOrNull { it.name == name && it.screen != null }
    }
    override val root: Screen? get() = entry?.screen
    private var closing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isFinishing) return
        val destination = entry ?: return
        installContainerTransform(destination.transitionName)
    }

    override fun close() {
        if (closing) return
        closing = true
        val display = store.settingsFlow.value.displaySetting
        finishContainer(display.settingsCardLayout && !display.disableAnimations)
    }

    override fun openChat(chat: Screen.Chat) {
        // 快速入门的「开始聊天」须替换主窗口的会话，而不是在设置栈里再建一个聊天页。
        setResult(RESULT_OK, Intent().putExtra(EXTRA_CHAT, JsonInstant.encodeToString(chat)))
        finish()
    }
}

@Composable
internal fun rememberSettingsCardLauncher(): (SettingsEntry, View) -> Unit {
    val activity = checkNotNull(LocalActivity.current)
    val navigator = LocalNavController.current
    val language = remember(activity) { AppLanguage.currentTag(activity) }
    var launching by remember { mutableStateOf(false) }
    val contract = remember { ActivityResultContracts.StartActivityForResult() }
    val launcher = rememberLauncherForActivityResult(contract) { result ->
        launching = false
        navigator.applyImMode(activity.readBooleanPreference(IM_MODE_PREFERENCE))
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringExtra(EXTRA_CHAT)?.let { json ->
                navigator.navigateToChat(JsonInstant.decodeFromString<Screen.Chat>(json))
            }
        }
        if (language != AppLanguage.currentTag(activity)) activity.recreate()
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
