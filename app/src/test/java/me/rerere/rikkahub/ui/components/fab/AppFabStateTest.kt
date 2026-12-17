package me.rerere.rikkahub.ui.components.fab

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppFabStateTest {
    private val icon = ImageVector.Builder(
        name = "test",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).build()

    private fun spec(label: String) = AppFabSpec(icon = icon, label = label, onClick = {})

    @Test
    fun `only the page that claimed the fab can release it`() {
        val state = AppFabState()
        val first = spec("first")
        val second = spec("second")
        val releaseFirst = state.claim(first)
        val releaseSecond = state.claim(second)
        assertEquals(second, state.current)
        releaseFirst()
        assertEquals(second, state.current)
        releaseSecond()
        assertNull(state.current)
    }

    @Test
    fun `releasing the same fab twice leaves it cleared`() {
        val state = AppFabState()
        val release = state.claim(spec("only"))
        release()
        assertNull(state.current)
        release()
        assertNull(state.current)
    }
}
