package me.rerere.rikkahub.ui.hooks

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * 界面专用的查询/计时：退到后台或面板隐藏就取消，重新可见立即从头刷新。
 * 不管理生成或 Shell 等后台任务。enabled 必须包含保留在组合里的 Sheet/标签的可见状态。
 */
@Composable
internal fun VisibleLaunchedEffect(
    vararg keys: Any?,
    enabled: Boolean = true,
    block: suspend CoroutineScope.() -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentEnabled by rememberUpdatedState(enabled)
    val currentBlock by rememberUpdatedState(block)
    LaunchedEffect(lifecycle, *keys) {
        lifecycle.repeatWhenVisible(snapshotFlow { currentEnabled }) { currentBlock() }
    }
}

/** 使用 AndroidX 的串行重启/销毁语义，同时取消保留在组合里的隐藏面板。 */
internal suspend fun Lifecycle.repeatWhenVisible(
    visible: Flow<Boolean>,
    block: suspend CoroutineScope.() -> Unit,
) {
    repeatOnLifecycle(Lifecycle.State.STARTED) {
        visible.distinctUntilChanged().collectLatest { enabled ->
            if (enabled) coroutineScope(block)
        }
    }
}
