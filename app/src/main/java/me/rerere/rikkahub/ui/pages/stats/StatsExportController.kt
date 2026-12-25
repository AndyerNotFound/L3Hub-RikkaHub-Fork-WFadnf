package me.rerere.rikkahub.ui.pages.stats

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/** 首页内嵌统计与外部宿主（HomePage 的全局 FAB）之间共享的导出会话状态。 */
internal enum class StatsExportFormat { Image, Pdf }

@Stable
class StatsExportController {
    var dialogVisible by mutableStateOf(false)
        private set
    var exporting by mutableStateOf(false)
        internal set
    internal var pendingFormat by mutableStateOf<StatsExportFormat?>(null)
        private set

    /** 打开导出格式选择总是响应；导出的是当前画面快照，不需要等统计加载完成才给弹窗。 */
    fun requestExport() {
        if (!exporting) dialogVisible = true
    }

    /** 首页的快捷按钮直接选择格式，不再多弹一层格式选择。 */
    internal fun requestExport(format: StatsExportFormat) {
        if (!exporting) pendingFormat = format
    }

    internal fun takePendingFormat(): StatsExportFormat? {
        val format = pendingFormat
        pendingFormat = null
        return format
    }

    internal fun dismissDialog() {
        dialogVisible = false
    }
}

@Composable
fun rememberStatsExportController(): StatsExportController =
    remember { StatsExportController() }
