package com.l3hub.database.wfadnf.ui.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch

/**
 * 抽屉内容里的按钮要关窗时先走这里：把抽屉收下去，演完退场再执行动作。
 *
 * 直接改宿主状态会把审计这个抽屉从组合里拿掉，退场没有机会播；和主工程的
 * `LocalSheetDismiss` 是同一个约定，只是数据中心模块不依赖 `:ui`，这里自己留一份。
 */
internal val LocalHubSheetDismiss = compositionLocalOf<((() -> Unit) -> Unit)?> { null }

/** 取当前抽屉的「播完退场再执行」入口；不在抽屉里时直接执行。 */
@Composable
internal fun rememberHubSheetDismiss(): (() -> Unit) -> Unit {
    val dismiss = LocalHubSheetDismiss.current
    return dismiss ?: { action -> action() }
}

/**
 * 数据中心统一的底部抽屉入口：关闭先播退场，再通知宿主把抽屉从组合里拿掉。
 *
 * 主工程用 SaltUI 的 Sheet，这个模块只依赖 Material3，所以统一走 M3 的
 * [ModalBottomSheet]；行为上对齐主工程：用户下滑/点遮罩与内容里的动作都先收完再关闭。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HubModalSheet(
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState()
    var closing by remember { mutableStateOf(false) }
    val dismissThen: (() -> Unit) -> Unit = remember(sheetState) {
        { action ->
            if (!closing) {
                closing = true
                scope.launch {
                    sheetState.hide()
                    action()
                }
            }
        }
    }
    CompositionLocalProvider(LocalHubSheetDismiss provides dismissThen) {
        ModalBottomSheet(
            onDismissRequest = { dismissThen { onDismissRequest() } },
            sheetState = sheetState,
            content = content,
        )
    }
}
