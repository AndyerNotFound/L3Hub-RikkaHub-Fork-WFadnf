package me.rerere.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SheetVisibilityCoordinatorTest {
    @Test
    fun singleRequestBecomesVisible() {
        val coordinator = SheetVisibilityCoordinator()
        val entry = coordinator.createEntry()

        coordinator.update(entry, requestedVisible = true)

        assertTrue(coordinator.isVisible(entry))
    }

    @Test
    fun mostRecentlyOpenedSiblingTakesOverAndEarlierRequestResumes() {
        val coordinator = SheetVisibilityCoordinator()
        val first = coordinator.createEntry()
        val second = coordinator.createEntry()

        coordinator.update(first, requestedVisible = true)
        coordinator.update(second, requestedVisible = true)

        assertFalse(coordinator.isVisible(first))
        assertTrue(coordinator.isVisible(second))

        coordinator.update(second, requestedVisible = false)

        assertTrue(coordinator.isVisible(first))
        assertFalse(coordinator.isVisible(second))
    }

    @Test
    fun threeRequestsRestoreInLastInFirstOutOrder() {
        val coordinator = SheetVisibilityCoordinator()
        val entries = List(3) { coordinator.createEntry() }

        entries.forEach { coordinator.update(it, requestedVisible = true) }
        assertTrue(coordinator.isVisible(entries[2]))
        assertFalse(coordinator.isVisible(entries[0]))
        assertFalse(coordinator.isVisible(entries[1]))

        coordinator.update(entries[2], requestedVisible = false)
        assertTrue(coordinator.isVisible(entries[1]))
        coordinator.update(entries[1], requestedVisible = false)
        assertTrue(coordinator.isVisible(entries[0]))
    }

    @Test
    fun closingObscuredRequestDoesNotRestoreItLater() {
        val coordinator = SheetVisibilityCoordinator()
        val first = coordinator.createEntry()
        val second = coordinator.createEntry()
        coordinator.update(first, requestedVisible = true)
        coordinator.update(second, requestedVisible = true)

        coordinator.update(first, requestedVisible = false)
        assertTrue(coordinator.isVisible(second))

        coordinator.update(second, requestedVisible = false)
        assertFalse(coordinator.isVisible(first))
        assertFalse(coordinator.isVisible(second))
    }

    @Test
    fun reopeningRequestMovesItBackToTheTop() {
        val coordinator = SheetVisibilityCoordinator()
        val first = coordinator.createEntry()
        val second = coordinator.createEntry()
        coordinator.update(first, requestedVisible = true)
        coordinator.update(second, requestedVisible = true)
        coordinator.update(first, requestedVisible = false)
        coordinator.update(first, requestedVisible = true)

        assertFalse(coordinator.isVisible(second))
        assertTrue(coordinator.isVisible(first))

        coordinator.update(first, requestedVisible = false)
        assertTrue(coordinator.isVisible(second))
    }

    @Test
    fun unregisteringActiveSheetRestoresEarlierRequest() {
        val coordinator = SheetVisibilityCoordinator()
        val first = coordinator.createEntry()
        val second = coordinator.createEntry()
        coordinator.update(first, requestedVisible = true)
        coordinator.update(second, requestedVisible = true)

        coordinator.unregister(second)

        assertTrue(coordinator.isVisible(first))
        assertFalse(coordinator.isVisible(second))
    }

    @Test
    fun unregisteringLastSheetClearsActiveRequest() {
        val coordinator = SheetVisibilityCoordinator()
        val entry = coordinator.createEntry()
        coordinator.update(entry, requestedVisible = true)

        coordinator.unregister(entry)

        assertFalse(coordinator.isVisible(entry))
    }

    @Test
    fun separateWindowCoordinatorsCanEachShowASheet() {
        val firstWindow = SheetVisibilityCoordinator()
        val secondWindow = SheetVisibilityCoordinator()
        val first = firstWindow.createEntry()
        val second = secondWindow.createEntry()
        firstWindow.update(first, requestedVisible = true)
        secondWindow.update(second, requestedVisible = true)

        assertTrue(firstWindow.isVisible(first))
        assertTrue(secondWindow.isVisible(second))
    }
}
