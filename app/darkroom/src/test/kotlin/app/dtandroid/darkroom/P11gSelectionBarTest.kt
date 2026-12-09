// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Brief P11g: the selection bar's buttons: order, add, remove, limit, storage. */
class P11gSelectionBarTest {
    private val d = SelectionBar()

    @Test fun defaultIsTheBarBeforeP11g() =
        assertEquals(listOf("clear", "rating_tags", "delete", "open"), d.stored())

    @Test fun moveAndBounds() {
        assertEquals(listOf(SelectionAction.RATING_TAGS, SelectionAction.CLEAR, SelectionAction.DELETE, SelectionAction.OPEN),
            d.move(SelectionAction.CLEAR, 1).actions)
        assertEquals(d, d.move(SelectionAction.CLEAR, -1))
        assertEquals(d, d.move(SelectionAction.OPEN, 1))
    }

    @Test fun fullBarTakesNothingMore() {
        assertTrue(d.addable.isEmpty())
        assertEquals(d, d.add(SelectionAction.EXPORT))
        val swapped = d.remove(SelectionAction.DELETE).add(SelectionAction.EXPORT)
        assertEquals(listOf(SelectionAction.CLEAR, SelectionAction.RATING_TAGS, SelectionAction.OPEN, SelectionAction.EXPORT), swapped.actions)
        assertTrue(SelectionAction.DELETE !in swapped.addable) // full again
        assertTrue(SelectionAction.DELETE in swapped.remove(SelectionAction.OPEN).addable)
    }

    @Test fun storedRoundTripDropsUnknownAndRepeats() {
        assertEquals(d, SelectionBar.fromStored(null))
        assertEquals(listOf(SelectionAction.EXPORT, SelectionAction.CLEAR),
            SelectionBar.fromStored(listOf("export", "nope", "export", "clear")).actions)
        assertEquals(SelectionBar.MAX_SLOTS, SelectionBar.fromStored(SelectionAction.entries.map { it.key }).actions.size)
        assertEquals(emptyList<SelectionAction>(), SelectionBar.fromStored(emptyList()).actions)
    }
}
