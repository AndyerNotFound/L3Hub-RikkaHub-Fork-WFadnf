package me.rerere.rikkahub.ui.pages.stats

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/** 首页内嵌统计与外部宿主（HomePage 的全局 FAB）之间共享的导出会话状态。 */
@Stable
class StatsExportController {
    var dialogVisible by mutableStateOf(false)
        private set
    var exporting by mutableStateOf(false)
        internal set
    internal var ready by mutableStateOf(false)

    fun requestExport() {
        if (ready && !exporting) dialogVisible = true
    }

    internal fun dismissDialog() {
        dialogVisible = false
    }
}

@Composable
fun rememberStatsExportController(): StatsExportController =
    remember { StatsExportController() }
