package me.rerere.rikkahub

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import me.rerere.rikkahub.ui.components.dock.DockActionSpec
import me.rerere.rikkahub.ui.components.dock.DockState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RouteFallbackFabPolicyTest {
    private val icon = ImageVector.Builder(
        name = "test",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).build()

    private fun spec(label: String) = DockActionSpec(icon = icon, label = label, onClick = {})

    @Test
    fun `only the current route can show its own dock`() {
        val route = mutableStateOf<NavKey?>(Screen.SettingPreferencesGeneral)
        val state = DockState { route.value }
        val providerRoute = Screen.SettingProviderDetail("provider")
        val owner = Any()
        val providerFab = spec("provider configuration")

        // A retained page can still publish during a transition, but must not supply another page's dock.
        state.present(owner, providerFab, providerRoute)
        assertNull(state.current)
        route.value = providerRoute
        assertEquals(providerFab, state.current)
        route.value = Screen.SettingPreferencesUI
        assertNull(state.current)
        route.value = providerRoute
        assertEquals(providerFab, state.current)
        state.release(owner, providerRoute)
        assertNull(state.current)
        route.value = null
        assertNull(state.current)
    }
}
