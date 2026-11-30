// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.darkroom.ui.SharedUi
import app.dtandroid.lpl.SharedConflict
import app.dtandroid.lpl.SharedKey
import app.dtandroid.lpl.SharedKind
import app.dtandroid.lpl.SharedMeta
import app.dtandroid.lpl.SharedRow
import org.junit.Assert.assertEquals
import org.junit.Test

/** Brief P6j item 1: the review sheet's groups, their ticks (all / none / some) and "n need a choice". */
class P6jSharedReviewTest {
    private fun meta(id: Long, kind: SharedKind, deleted: Boolean = false) =
        SharedMeta(id, SharedKey(kind, if (kind == SharedKind.STYLE) "" else "exposure", if (kind == SharedKind.STYLE) 0 else 1, "item $id"),
            2, id, "h$id", 1_764_000_000.0, "pc", "Desktop", deleted, 100)

    private val styles = (1L..3L).map { SharedRow(meta(it, SharedKind.STYLE), SharedRow.Change.NEW) }
    private val presets = listOf(
        SharedRow(meta(10, SharedKind.PRESET), SharedRow.Change.CHANGED),
        SharedRow(meta(11, SharedKind.PRESET), SharedRow.Change.CONFLICT, SharedConflict(11, 1.0, false)),
        SharedRow(meta(12, SharedKind.PRESET), SharedRow.Change.CONFLICT, SharedConflict(12, 1.0, false)),
        SharedRow(meta(13, SharedKind.PRESET), SharedRow.Change.UNUSABLE),
    )
    private val deleted = (20L..22L).map { SharedRow(meta(it, SharedKind.STYLE, deleted = true), SharedRow.Change.DELETED) }
    private val rows = styles + presets + deleted

    @Test fun groupsInOrderWithDeletionsApart() {
        val g = SharedUi.groups(rows)
        assertEquals(listOf("Styles", "Presets", SharedUi.DELETED_GROUP), g.map { it.first })
        assertEquals(listOf(3, 4, 3), g.map { it.second.size })
    }

    @Test fun groupTickStates() {
        var r = SharedUi.Review(rows, take = emptySet())
        assertEquals(SharedUi.Tick.NONE, SharedUi.tick(styles, r))
        r = r.copy(take = setOf(1L))
        assertEquals(SharedUi.Tick.SOME, SharedUi.tick(styles, r))
        r = SharedUi.toggleGroup(styles, r)
        assertEquals(setOf(1L, 2L, 3L), r.take)
        assertEquals(SharedUi.Tick.ALL, SharedUi.tick(styles, r))
        r = SharedUi.toggleGroup(styles, r)
        assertEquals(emptySet<Long>(), r.take)
        assertEquals(SharedUi.Tick.NONE, SharedUi.tick(styles, r))
    }

    @Test fun conflictsAndDeletionsAreNotDecidedByTheGroupTick() {
        var r = SharedUi.Review(rows, take = emptySet())
        assertEquals(2, SharedUi.needChoice(presets, r))
        assertEquals(3, SharedUi.needChoice(deleted, r))
        r = SharedUi.toggleGroup(presets, r)
        // the changed preset is ticked; the two conflicts still need their dialog; the greyed line does not count
        assertEquals(setOf(10L), r.take)
        assertEquals(SharedUi.Tick.SOME, SharedUi.tick(presets, r))
        assertEquals(2, SharedUi.needChoice(presets, r))
        r = r.copy(conflicts = mapOf(11L to "mine", 12L to "theirs"))
        assertEquals(0, SharedUi.needChoice(presets, r))
        assertEquals(SharedUi.Tick.ALL, SharedUi.tick(presets, r))
        // deletions: the tick follows the decisions only
        val d = SharedUi.toggleGroup(deleted, r)
        assertEquals(r, d)
        assertEquals(SharedUi.Tick.SOME, SharedUi.tick(deleted, r.copy(deletions = mapOf(20L to true))))
        assertEquals(2, SharedUi.needChoice(deleted, r.copy(deletions = mapOf(20L to false))))
    }

    @Test fun compactDetailLine() {
        val (line, action) = SharedUi.detail(styles[0], SharedUi.Review(rows, emptySet()))
        assertEquals("new · Desktop · ${SharedUi.day(1_764_000_000.0)}", line)
        assertEquals(null, action)
        assertEquals("Decide ›", SharedUi.detail(deleted[0], SharedUi.Review(rows, emptySet())).second)
    }
}
