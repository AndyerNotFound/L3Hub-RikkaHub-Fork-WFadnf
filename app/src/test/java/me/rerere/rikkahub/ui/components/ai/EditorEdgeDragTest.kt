package me.rerere.rikkahub.ui.components.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorEdgeDragTest {
    @Test fun onlyContinuousExcessDragCanExpand() {
        val drag = EditorEdgeDrag(48f)
        assertFalse(drag.drag(-200f, false, false))
        assertFalse(drag.drag(-30f, true, false))
        assertFalse(drag.drag(1f, true, false))
        assertFalse(drag.drag(-30f, true, false))
        assertTrue(drag.drag(-18f, true, false))
        assertFalse(drag.drag(100f, true, true))
    }

    @Test fun collapseNeedsOneDownwardGestureAtTop() {
        val drag = EditorEdgeDrag(48f)
        assertFalse(drag.drag(100f, false, true))
        assertFalse(drag.drag(-100f, true, true))
        assertFalse(drag.drag(40f, true, true))
        drag.reset()
        assertFalse(drag.drag(10f, true, true))
        assertTrue(drag.drag(40f, true, true))
    }
}
