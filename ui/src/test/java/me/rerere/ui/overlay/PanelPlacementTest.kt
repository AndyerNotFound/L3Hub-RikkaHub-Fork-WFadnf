package me.rerere.ui.overlay

import org.junit.Assert.assertEquals
import org.junit.Test

class PanelPlacementTest {
    @Test
    fun handleKeepsPhysicalLeftWhileSettingsKeepCenter() {
        assertEquals(125, panelLeft(25, 925, 125, 400, 500, keepCenter = false, recenter = false))
        assertEquals(75, panelLeft(25, 925, 125, 400, 500, keepCenter = true, recenter = false))
        assertEquals(175, panelLeft(25, 925, 125, 400, 300, keepCenter = true, recenter = false))
    }

    @Test
    fun rotationAndResizeRespectBothInsets() {
        assertEquals(225, panelLeft(25, 925, 800, 400, 500, keepCenter = false, recenter = true))
        assertEquals(425, panelLeft(25, 925, 500, 400, 500, keepCenter = false, recenter = false))
        assertEquals(25, panelLeft(25, 925, 30, 400, 500, keepCenter = true, recenter = false))
        assertEquals(25, panelLeft(25, 925, 200, 400, 900, keepCenter = false, recenter = true))
    }
}
