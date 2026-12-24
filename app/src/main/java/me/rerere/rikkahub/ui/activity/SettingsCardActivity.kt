package me.rerere.rikkahub.ui.activity

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.ui.components.ui.GridCardCorner
import me.rerere.rikkahub.ui.pages.setting.SETTINGS_DEFAULT_SCREEN
import me.rerere.rikkahub.ui.pages.setting.SettingsEntry
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled
import me.rerere.rikkahub.ui.theme.slideDurationMillis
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

// One launcher per chat window, not one ActivityResult registration per lazy item.
internal val LocalStatsLauncher = androidx.compose.runtime.staticCompositionLocalOf<((ContainerSource) -> Unit)?> { null }

@Composable
internal fun rememberStatsLauncher(): (ContainerSource) -> Unit {
    val activity = checkNotNull(LocalActivity.current)
    val launch by androidx.compose.runtime.rememberUpdatedState(rememberContainerLauncher(STATS, rememberRouteResultHandler()))
    return remember(activity) {
        { source: ContainerSource -> launch(Intent(activity, SettingsCardActivity::class.java).putExtra(EXTRA_ENTRY, STATS), source) }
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

@Composable
internal fun rememberSettingsCardLauncher(): (SettingsEntry, View) -> Unit {
    val activity = checkNotNull(LocalActivity.current)
    val onResult = rememberRouteResultHandler()
    var launching by remember { mutableStateOf(false) }
    val contract = remember { ActivityResultContracts.StartActivityForResult() }
    val launcher = rememberLauncherForActivityResult(contract) { result ->
        launching = false
        onResult(result)
    }
    val durationMs = if (LocalAnimationsEnabled.current) slideDurationMillis().toLong() else 0L
    val corner = with(LocalDensity.current) { GridCardCorner.toPx() }
    val color = me.rerere.rikkahub.ui.theme.LocalUiSlots.current.topBar.toArgb()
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
