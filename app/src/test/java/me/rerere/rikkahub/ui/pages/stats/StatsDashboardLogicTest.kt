package me.rerere.rikkahub.ui.pages.stats

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class StatsDashboardLogicTest {
    @Test
    fun activeDaysCountsOnlyPositiveRequestDays() {
        val days = mapOf(
            LocalDate.parse("2026-01-01") to 3,
            LocalDate.parse("2026-01-02") to 0,
            LocalDate.parse("2026-01-03") to 1,
        )
        assertEquals(2, activeRequestDays(days))
        assertEquals(0, activeRequestDays(emptyMap()))
    }

    @Test
    fun axisCeilingKeepsNiceTicks() {
        assertEquals(0L, niceCeil(0))
        assertEquals(10L, niceCeil(10))
        assertEquals(15L, niceCeil(12))
        assertEquals(100L, niceCeil(85))
    }

    @Test
    fun smoothTrendKeepsPeaksPlateausAndZeroesWithinTheMeasuredRange() {
        val values = floatArrayOf(0f, 0f, 1f, 990f, 5f, 0f, 0f, 42f, 42f)
        val curve = UsageCurve(values)
        for (i in 0 until values.lastIndex) {
            val range = minOf(values[i], values[i + 1])..maxOf(values[i], values[i + 1])
            assertTrue(curve.outgoing(i) in range)
            assertTrue(curve.incoming(i + 1) in range)
        }
        // 峰顶两侧水平，连续上升处的切线不能被抹平。
        assertEquals(990f, curve.incoming(3), 0f)
        assertEquals(990f, curve.outgoing(3), 0f)
        assertTrue(curve.outgoing(2) > values[2])
        assertEquals(values[2] - curve.incoming(2), curve.outgoing(2) - values[2], 0.0001f)
    }

    @Test
    fun exportControllerOpensImmediatelyAndOnlyPausesWhileExporting() {
        val controller = StatsExportController()
        // 统计仍在加载时也直接弹格式选择，不做静默无响应的 ready 门控
        controller.requestExport()
        assertTrue(controller.dialogVisible)
        controller.dismissDialog()
        assertFalse(controller.dialogVisible)

        controller.exporting = true
        controller.requestExport()
        assertFalse(controller.dialogVisible)
        controller.exporting = false
        controller.requestExport()
        assertTrue(controller.dialogVisible)

        controller.requestExport(StatsExportFormat.Pdf)
        assertEquals(StatsExportFormat.Pdf, controller.takePendingFormat())
        assertNull(controller.takePendingFormat())
    }
}
