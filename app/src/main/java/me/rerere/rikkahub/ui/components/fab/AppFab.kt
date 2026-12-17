package me.rerere.rikkahub.ui.components.fab

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.ui.style.ExtendedFloatingActionButton
import me.rerere.rikkahub.ui.style.FloatingActionButton

internal const val APP_FAB_TAG = "app_fab"

/** 这一条单独占住屏幕底部的高度，页面内容压在它上面，不会被 FAB 挡住。 */
private val FabStripPadding = 12.dp

/** 当前页面对全局 FAB 的声明：图标、说法、点下去做什么。 */
@Immutable
data class AppFabSpec(
    val icon: ImageVector,
    val label: String,
    val onClick: () -> Unit,
    /** 展开成带文字的 Extended FAB；收起来只剩图标。 */
    val expanded: Boolean = false,
    /** 正在忙：图标换成进度圈。 */
    val loading: Boolean = false,
    val containerColor: Color = Color.Unspecified,
)

@Stable
class AppFabState {
    var current: AppFabSpec? by mutableStateOf(null)
        internal set

    /** 页面认领这一个 FAB，返回的函数只会收回自己认领的那个。 */
    internal fun claim(spec: AppFabSpec): () -> Unit {
        current = spec
        return { if (current === spec) current = null }
    }
}

/** 挂在 AppRoutes 上：FAB 的外观和位置归应用，做什么归当前页面。 */
val LocalAppFab = staticCompositionLocalOf<AppFabState> { error("No AppFabState provided") }

/** 让当前页面把主操作交给全局 FAB；离开组合时自动收回。 */
@Composable
fun ProvideAppFab(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    expanded: Boolean = false,
    loading: Boolean = false,
    containerColor: Color = Color.Unspecified,
) {
    val state = LocalAppFab.current
    val latestOnClick by rememberUpdatedState(onClick)
    val spec = remember(icon, label, expanded, loading, containerColor) {
        AppFabSpec(
            icon = icon,
            label = label,
            onClick = { latestOnClick() },
            expanded = expanded,
            loading = loading,
            containerColor = containerColor,
        )
    }
    DisposableEffect(state, spec) {
        val release = state.claim(spec)
        onDispose { release() }
    }
}

/** 没有页面认领时不占高度；认领了就长出一条自己的底栏。 */
@Composable
fun AppFabHost(state: AppFabState, modifier: Modifier = Modifier) {
    val spec = state.current ?: return
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(vertical = FabStripPadding),
        contentAlignment = Alignment.Center,
    ) {
        FabButton(spec)
    }
}

@Composable
private fun FabButton(spec: AppFabSpec) {
    val container = if (spec.containerColor == Color.Unspecified) {
        FloatingActionButtonDefaults.containerColor
    } else {
        spec.containerColor
    }
    if (spec.expanded) {
        ExtendedFloatingActionButton(
            text = { Text(spec.label) },
            icon = { FabIcon(spec) },
            expanded = true,
            onClick = spec.onClick,
            containerColor = container,
            modifier = Modifier.testTag(APP_FAB_TAG),
        )
    } else {
        FloatingActionButton(
            onClick = spec.onClick,
            containerColor = container,
            modifier = Modifier.testTag(APP_FAB_TAG),
        ) {
            FabIcon(spec)
        }
    }
}

@Composable
private fun FabIcon(spec: AppFabSpec) {
    if (spec.loading) {
        CircularProgressIndicator(
            modifier = Modifier.size(24.dp),
            strokeWidth = 3.dp,
        )
    } else {
        Icon(spec.icon, contentDescription = spec.label.takeIf { !spec.expanded })
    }
}
