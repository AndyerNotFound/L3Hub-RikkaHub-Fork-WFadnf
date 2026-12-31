package me.rerere.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import java.util.WeakHashMap

/** A sheet call site's identity within its owning Compose window. */
internal class SheetVisibilityEntry internal constructor()

/**
 * Keeps one active Salt Sheet request per owning Compose window.
 *
 * The activation order is the single source of truth: opening a request moves it to the top,
 * closing or disposing it removes it, and the previous request becomes active automatically.
 */
internal class SheetVisibilityCoordinator {
    private var activationOrder by mutableStateOf<List<SheetVisibilityEntry>>(emptyList())

    internal fun createEntry(): SheetVisibilityEntry = SheetVisibilityEntry()

    internal fun update(entry: SheetVisibilityEntry, requestedVisible: Boolean) {
        val wasRequested = entry in activationOrder
        if (wasRequested == requestedVisible) return

        activationOrder = if (requestedVisible) {
            activationOrder.filterNot { it === entry } + entry
        } else {
            activationOrder.filterNot { it === entry }
        }
    }

    internal fun unregister(entry: SheetVisibilityEntry) {
        activationOrder = activationOrder.filterNot { it === entry }
    }

    internal fun isVisible(entry: SheetVisibilityEntry): Boolean =
        activationOrder.lastOrNull() === entry
}

// Do not let this registry keep a native Dialog's LocalWindowInfo alive after its window is gone.
// The coordinator deliberately does not hold its key, so weak-key collection can release the bucket.
private val coordinatorsByWindow = WeakHashMap<WindowInfo, SheetVisibilityCoordinator>()

internal class CoordinatedSheetVisibility internal constructor(
    /** The caller still wants this Sheet shown, even when another request currently owns the host. */
    internal val requested: Boolean,
    internal val visible: Boolean,
)

/**
 * Serializes Salt Sheet calls that share the same LocalWindowInfo instance. A Sheet hosted inside
 * Salt's native Dialog has its own LocalWindowInfo and is intentionally coordinated independently.
 */
@Composable
internal fun rememberCoordinatedSheetVisibility(visible: Boolean): CoordinatedSheetVisibility {
    val window = LocalWindowInfo.current
    val coordinator = remember(window) {
        coordinatorsByWindow.getOrPut(window) { SheetVisibilityCoordinator() }
    }
    val entry = remember(coordinator) { coordinator.createEntry() }

    DisposableEffect(coordinator, entry) {
        onDispose { coordinator.unregister(entry) }
    }
    // Commit requests after composition; changing activationOrder invalidates each reader so Salt
    // receives the selected visibility on the next pass without mutating snapshot state in compose.
    SideEffect {
        coordinator.update(entry, visible)
    }

    return CoordinatedSheetVisibility(
        requested = visible,
        visible = coordinator.isVisible(entry),
    )
}
