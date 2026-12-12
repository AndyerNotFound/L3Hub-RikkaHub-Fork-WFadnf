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
import androidx.core.app.ActivityOptionsCompat
import com.google.android.material.shape.ShapeAppearanceModel
import com.google.android.material.transition.platform.MaterialContainerTransform
import com.google.android.material.transition.platform.MaterialContainerTransformSharedElementCallback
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
private const val EXTRA_DURATION = "settings.duration"
private const val EXTRA_CORNER = "settings.corner"
private const val EXTRA_COLOR = "settings.color"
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
        val durationMs = intent.getLongExtra(EXTRA_DURATION, 0L)
        if (durationMs == 0L) return

        checkNotNull(findViewById<View>(android.R.id.content)).transitionName = destination.transitionName
        setEnterSharedElementCallback(MaterialContainerTransformSharedElementCallback())
        window.enterTransition = null
        window.returnTransition = null
        val card = ShapeAppearanceModel.builder().setAllCornerSizes(intent.getFloatExtra(EXTRA_CORNER, 0f)).build()
        val page = ShapeAppearanceModel.builder().build()
        fun transform(entering: Boolean) = MaterialContainerTransform(this, entering).apply {
            addTarget(android.R.id.content)
            duration = durationMs
            setAllContainerColors(intent.getIntExtra(EXTRA_COLOR, 0))
            startShapeAppearanceModel = if (entering) card else page
            endShapeAppearanceModel = if (entering) page else card
            fadeMode = MaterialContainerTransform.FADE_MODE_THROUGH
        }
        window.sharedElementEnterTransition = transform(entering = true)
        window.sharedElementReturnTransition = transform(entering = false)
    }

    override fun close() {
        if (closing) return
        closing = true
        val display = store.settingsFlow.value.displaySetting
        val canReturn = display.settingsCardLayout && !display.disableAnimations &&
            ValueAnimator.areAnimatorsEnabled() && window.sharedElementReturnTransition is MaterialContainerTransform
        if (canReturn) {
            finishAfterTransition()
        } else {
            finish()
        }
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
            intent.putExtra(EXTRA_DURATION, durationMs).putExtra(EXTRA_CORNER, corner).putExtra(EXTRA_COLOR, color)
            val options = ActivityOptionsCompat.makeSceneTransitionAnimation(activity, source, entry.transitionName)
            launcher.launch(intent, options)
        } else {
            launcher.launch(intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION))
        }
    }
}
