package me.rerere.rikkahub.ui.activity

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.ui.pages.setting.SETTINGS_DEFAULT_SCREEN
import me.rerere.rikkahub.ui.pages.setting.SettingsEntry
import org.koin.android.ext.android.inject

private const val STATS = "chat.statistics"
private const val HOME = "settings.home"
private const val EXTRA_ENTRY = "settings.entry"

internal fun settingsDestination(name: String?): Screen? = when (name) {
    HOME -> SETTINGS_DEFAULT_SCREEN
    STATS -> Screen.Stats
    else -> SettingsEntry.entries.firstOrNull { it.name == name }?.screen
}

/** 设置容器窗口直达一个侧边栏入口；仅允许打开已登记的站内页面。 */
class SettingsCardActivity : ChildRouteActivity() {
    override val isSettingsWindow = true
    private val store by inject<SettingsStore>()
    private val entryName by lazy { intent.getStringExtra(EXTRA_ENTRY) }
    override val isSettingsHomeWindow: Boolean by lazy { entryName == HOME }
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
}

// One launcher per window, not one ActivityResult registration per lazy item.
internal val LocalStatsLauncher = androidx.compose.runtime.staticCompositionLocalOf<((ContainerSource) -> Unit)?> { null }

@Composable
internal fun rememberStatsLauncher(): (ContainerSource) -> Unit {
    val activity = checkNotNull(LocalActivity.current)
    val launch = androidx.compose.runtime.rememberUpdatedState(
        rememberContainerLauncher(STATS, rememberRouteResultHandler()),
    )
    return remember(activity) {
        { source: ContainerSource ->
            launch.value(Intent(activity, SettingsCardActivity::class.java).putExtra(EXTRA_ENTRY, STATS), source)
        }
    }
}

internal fun settingsHomeIntent(context: Context): Intent =
    Intent(context, SettingsCardActivity::class.java).putExtra(EXTRA_ENTRY, HOME)

@Composable
internal fun rememberSettingsLauncher(): (ContainerSource) -> Unit {
    val activity = checkNotNull(LocalActivity.current)
    val launch = rememberContainerLauncher(HOME, rememberRouteResultHandler())
    return { source ->
        launch(settingsHomeIntent(activity), source)
    }
}
