package me.rerere.rikkahub.data.model

import org.junit.Assert.assertEquals
import org.junit.Test

class MoreFeaturesTest {
    private val all = FloatingBarItem.entries.toList()

    @Test
    fun allFeaturesCanBeEnabledOnceWithoutChangingTheExistingOrder() {
        val selected = all.fold(emptyList<FloatingBarItem>()) { items, item ->
            items.setFeatureEnabled(item, true)
        }
        assertEquals(all, selected.setFeatureEnabled(all.first(), true))
        assertEquals(emptyList<FloatingBarItem>(), selected.fold(selected) { items, item ->
            items.setFeatureEnabled(item, false)
        })
    }

    @Test
    fun wheelCapsOnlyItsOwnListAndKeepsTheFirstOccurrence() {
        val full = (listOf(all.first()) + all).wheelItems()
        assertEquals(all.take(8), full)
        assertEquals(full, full.setFeatureEnabled(all.last(), true, FAB_WHEEL_LIMIT))
        val shorter = full.setFeatureEnabled(full.first(), false, FAB_WHEEL_LIMIT)
        assertEquals(shorter + all.last(), shorter.setFeatureEnabled(all.last(), true, FAB_WHEEL_LIMIT))
        assertEquals(full + all.last(), full.setFeatureEnabled(all.last(), true))
    }

    @Test
    fun disabledItemCannotParticipateInDragAndRejoinsAtEnd() {
        val feature = all[1]
        val remaining = all.setFeatureEnabled(feature, false)
        assertEquals(remaining, remaining.moveFeature(feature, all.last()))
        assertEquals(remaining, remaining.moveFeature(all.first(), feature))
        assertEquals(remaining + feature, remaining.setFeatureEnabled(feature, true))
    }

    @Test
    fun draggingWorksInBothDirectionsBeyondTheOldLimit() {
        val moved = all.moveFeature(all.first(), all.last())
        assertEquals(all.drop(1) + all.first(), moved)
        assertEquals(all, moved.moveFeature(all.first(), all[1]))
    }
}
