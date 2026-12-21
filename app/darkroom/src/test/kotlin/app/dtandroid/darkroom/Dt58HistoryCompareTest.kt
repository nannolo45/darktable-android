// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.History
import app.dtandroid.engine.api.HistoryItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * darktable 5.8 release notes: "Added a compare icon to each step of the history module … the comparison ends when an
 * edit discards the compared step" (libs/history.c). The phone shows it in the snapshots' split view without using a
 * snapshot slot.
 */
class Dt58HistoryCompareTest {
    private fun item(n: Int, op: String) = HistoryItem(n, op, 0, op, "", true)
    private val h3 = History(3, listOf(item(1, "exposure"), item(2, "colorbalancergb"), item(3, "sharpen")))

    @Test fun compareShowsTheStepAndASecondTapEndsIt() {
        val s = SnapshotRules.compareStep(SnapshotsState(), h3, emptyList(), 1)
        assertEquals(SnapshotRules.COMPARE_ID, s.selected)
        assertEquals(1, s.comparedEnd)
        assertEquals(1, s.selectedSnapshot?.historyEnd)
        assertEquals(0, s.list.size) // no snapshot slot used
        val other = SnapshotRules.compareStep(s, h3, emptyList(), 2)
        assertEquals(2, other.comparedEnd)
        val off = SnapshotRules.compareStep(other, h3, emptyList(), 2)
        assertNull(off.selected)
        assertNull(off.comparedEnd)
    }

    @Test fun choosingASnapshotEndsTheComparison() {
        val withSnap = SnapshotRules.take(SnapshotsState(), h3, emptyList())!!
        val cmp = SnapshotRules.compareStep(withSnap, h3, emptyList(), 0)
        assertEquals(0, cmp.comparedEnd)
        val sel = SnapshotRules.select(cmp, withSnap.list.first().id)
        assertEquals(withSnap.list.first().id, sel.selected)
        assertNull(sel.compare)
    }

    @Test fun anEditThatDiscardsTheComparedStepEndsIt() {
        val cmp = SnapshotRules.compareStep(SnapshotsState(), h3, emptyList(), 2)
        // a new change on top: the compared step is still there
        val h4 = History(4, h3.items + item(4, "vignette"))
        assertEquals(2, SnapshotRules.prune(cmp, h3, h4).comparedEnd)
        // back to step 1, then a change: steps 2 and 3 are discarded
        val back = History(1, h3.items)
        val changed = History(2, listOf(item(1, "exposure"), item(2, "vignette")))
        val after = SnapshotRules.prune(cmp, back, changed)
        assertNull(after.selected)
        assertNull(after.compare)
        // a compress ends it too
        assertNull(SnapshotRules.prune(cmp, h3, h3, compressed = true).compare)
        // going to another step (navigation) keeps it
        assertEquals(2, SnapshotRules.prune(cmp, h3, History(1, h3.items), navigation = true).comparedEnd)
    }
}
