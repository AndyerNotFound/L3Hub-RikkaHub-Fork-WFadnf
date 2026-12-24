package me.rerere.rikkahub.ui.pages.stats

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
    fun exportControllerOnlyOpensWhenReadyAndIdle() {
        val controller = StatsExportController()
        controller.requestExport()
        assertFalse(controller.dialogVisible)

        controller.ready = true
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
    }
}
