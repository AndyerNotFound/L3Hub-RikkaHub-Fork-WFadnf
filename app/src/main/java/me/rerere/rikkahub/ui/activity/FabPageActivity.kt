package me.rerere.rikkahub.ui.activity

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.context.Navigator
import me.rerere.rikkahub.ui.theme.LocalAnimationsEnabled

/** 只允许轮盘中独立成页的入口。子页面仍由窗口内的 NavDisplay 负责。 */
private enum class FabPage(val screen: Screen) {
    Translator(Screen.Translator),
    Media(Screen.MediaCreationSessions),
    Search(Screen.MessageSearch),
    Providers(Screen.SettingProvider),
    Assistant(Screen.Assistant),
    Favorite(Screen.Favorite),
    History(Screen.History),
    Stats(Screen.Stats),
    ImageGen(Screen.ImageGen),
    Workspaces(Screen.Workspaces),
    Prompts(Screen.Prompts),
    QuickMessages(Screen.QuickMessages),
    Mcp(Screen.SettingMcp),
}

class FabPageActivity : ChildRouteActivity() {
    override val root: Screen? by lazy { destination(intent) }

    internal companion object {
        private const val EXTRA_PAGE = "fab.page"

        fun destination(intent: Intent): Screen? {
            val name = intent.getStringExtra(EXTRA_PAGE)
            return FabPage.entries.firstOrNull { it.name == name }?.screen
        }

        fun intentFor(context: Context, screen: Screen): Intent {
            if (screen is Screen.Chat) return HomeChatActivity.intentFor(context, screen)
            if (screen == Screen.Setting) return settingsHomeIntent(context)
            val page = FabPage.entries.first { it.screen == screen }
            return Intent(context, FabPageActivity::class.java).putExtra(EXTRA_PAGE, page.name)
        }
    }
}

internal val LocalFabLauncher = staticCompositionLocalOf<(Screen) -> Unit> { error("No FAB launcher") }

/** 一个窗口共用一次启动登记。快速连点期间，直到返回都不能叠开第二个窗口。 */
@Composable
internal fun rememberFabLauncher(
    navigator: Navigator,
    twoPane: Boolean,
): (Screen) -> Unit {
    val activity = checkNotNull(LocalActivity.current)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val animations = LocalAnimationsEnabled.current
    val onResult = rememberRouteResultHandler(navigator)
    var launching by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        launching = false
        onResult(result)
    }
    return open@{ screen ->
        if (launching || navigator.isCurrent(screen) || activity.isFinishing || activity.isDestroyed ||
            !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        ) return@open
        // 双栏更新右侧；从现有会话换到新会话只替换聊天页，返回时直接回首页。
        if (screen is Screen.Chat && (twoPane || navigator.currentChat != null)) {
            navigator.navigateToChat(screen)
            return@open
        }
        val intent = FabPageActivity.intentFor(activity, screen)
        if (!animations || !ValueAnimator.areAnimatorsEnabled()) intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        launching = true
        launcher.launch(intent)
    }
}
