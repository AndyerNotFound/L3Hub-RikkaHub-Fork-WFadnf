package me.rerere.rikkahub

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import me.rerere.rikkahub.ui.components.dock.DockActionSpec
import me.rerere.rikkahub.ui.components.dock.DockState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun `general preferences page omits only the generic fallback and provider page keeps its own FAB`() {
        val route = mutableStateOf<NavKey?>(Screen.SettingPreferencesGeneral)
        val state = DockState { route.value }
        val generic = spec("generic")

        assertFalse(shouldShowGenericFallbackFab(route.value))
        state.presentFallback(generic.takeIf { shouldShowGenericFallbackFab(route.value) })
        assertNull(state.current)

        assertTrue(shouldShowGenericFallbackFab(Screen.SettingPreferencesUI))

        val providerRoute = Screen.SettingProviderDetail("provider")
        route.value = providerRoute
        assertTrue(shouldShowGenericFallbackFab(route.value))
        state.presentFallback(generic.takeIf { shouldShowGenericFallbackFab(route.value) })
        val providerOwner = Any()
        val providerFab = spec("provider configuration")
        state.present(providerOwner, providerFab, providerRoute)
        assertEquals(providerFab, state.current)
    }
}
