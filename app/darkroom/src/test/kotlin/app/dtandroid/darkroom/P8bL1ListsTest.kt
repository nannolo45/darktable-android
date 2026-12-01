// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Brief P8b item 2: bottom bar configuration, "more", history folded by module. */
class P8bL1ListsTest {
    @Test
    fun barLimitsAndMoreLast() {
        assertEquals(listOf(L1Tab.STYLES, L1Tab.MODULES, L1Tab.MASKS, L1Tab.HISTORY, L1Tab.MORE), L1Tab.DEFAULT_BAR)
        // more is added when missing, moved last, never doubled; at most 5 slots with it; unknown or repeated tabs go
        assertEquals(listOf(L1Tab.MORE), L1Tab.normalize(emptyList()))
        assertEquals(listOf(L1Tab.HISTORY, L1Tab.STYLES, L1Tab.MORE), L1Tab.normalize(listOf(L1Tab.MORE, L1Tab.HISTORY, L1Tab.HISTORY, L1Tab.STYLES, L1Tab.MORE)))
        val many = L1Tab.normalize(L1Tab.CANDIDATES)
        assertEquals(L1Tab.MAX_SLOTS, many.size)
        assertEquals(L1Tab.MORE, many.last())
        assertEquals(L1Tab.CANDIDATES.take(4), many.dropLast(1))
    }

    @Test
    fun addRemoveMove() {
        val bar = L1Tab.DEFAULT_BAR
        assertEquals(emptyList<L1Tab>(), L1BarEdit.addable(bar))
        val less = L1BarEdit.remove(bar, L1Tab.MASKS)
        assertEquals(listOf(L1Tab.STYLES, L1Tab.MODULES, L1Tab.HISTORY, L1Tab.MORE), less)
        assertEquals(L1Tab.CANDIDATES - setOf(L1Tab.STYLES, L1Tab.MODULES, L1Tab.HISTORY), L1BarEdit.addable(less))
        val snap = L1BarEdit.add(less, L1Tab.SNAPSHOTS)
        assertEquals(listOf(L1Tab.STYLES, L1Tab.MODULES, L1Tab.HISTORY, L1Tab.SNAPSHOTS, L1Tab.MORE), snap)
        // a full bar takes nothing more
        assertEquals(snap, L1BarEdit.add(snap, L1Tab.EXPORT))
        // "more" cannot be removed
        assertEquals(snap, L1BarEdit.remove(snap, L1Tab.MORE))
        assertEquals(listOf(L1Tab.MODULES, L1Tab.STYLES, L1Tab.HISTORY, L1Tab.SNAPSHOTS, L1Tab.MORE), L1BarEdit.move(snap, L1Tab.STYLES, 1))
        assertEquals(listOf(L1Tab.STYLES, L1Tab.MODULES, L1Tab.SNAPSHOTS, L1Tab.HISTORY, L1Tab.MORE), L1BarEdit.move(snap, L1Tab.SNAPSHOTS, -1))
        // not past the ends, and never after "more"
        assertEquals(snap, L1BarEdit.move(snap, L1Tab.STYLES, -1))
        assertEquals(snap, L1BarEdit.move(snap, L1Tab.SNAPSHOTS, 1))
        assertEquals(snap, L1BarEdit.move(snap, L1Tab.MORE, -1))
    }

    @Test
    fun moreHasWhatIsNotOnTheBar() {
        val all = L1MoreItem.entries.toSet()
        for (bar in listOf(L1Tab.DEFAULT_BAR, listOf(L1Tab.MORE), L1Tab.normalize(listOf(L1Tab.SNAPSHOTS, L1Tab.COPY_PASTE, L1Tab.EXPORT, L1Tab.QUICK)))) {
            val sections = L1More.sections(bar)
            val items = sections.flatMap { it.items }
            assertEquals("no item twice", items.size, items.toSet().size)
            for (i in items) assertTrue("$i is on the bar $bar", i.tab == null || i.tab !in bar)
            for (i in all - items.toSet()) assertTrue("$i missing from more with $bar", i.tab != null && i.tab in bar)
            assertTrue(sections.all { it.items.isNotEmpty() })
        }
        val default = L1More.sections(L1Tab.DEFAULT_BAR)
        assertEquals(listOf("this photo", "copy & paste", "workspace"), default.map { it.title })
        assertEquals(listOf(L1MoreItem.SNAPSHOTS, L1MoreItem.VERSIONS, L1MoreItem.EXPORT, L1MoreItem.INFO), default[0].items)
        assertEquals(listOf(L1MoreItem.LAYOUT, L1MoreItem.QUICK, L1MoreItem.SETTINGS), default[2].items)
        // copy & paste on the bar: its section leaves "more"
        val cp = L1More.sections(L1Tab.normalize(listOf(L1Tab.COPY_PASTE)))
        assertFalse(cp.any { it.title == "copy & paste" })
        // snapshots on the bar: gone from "more"
        assertFalse(L1More.sections(L1Tab.normalize(listOf(L1Tab.SNAPSHOTS))).flatMap { it.items }.contains(L1MoreItem.SNAPSHOTS))
    }

    @Test
    fun historyFoldedByModule() {
        fun st(op: String, p: Int = 0, on: Boolean = true) = L1Step(op, p, if (p == 0) op else "$op $p", on)
        val steps = listOf(st("exposure"), st("exposure"), st("exposure"), st("sigmoid"), st("exposure"), st("colorbalancergb"),
            st("colorbalancergb", 1), st("colorbalancergb"), st("sigmoid", on = false))
        val rows = L1HistoryFold.byModule(steps)
        assertEquals(listOf("sigmoid", "colorbalancergb", "colorbalancergb 1", "exposure"), rows.map { it.label })
        assertEquals(listOf(2, 2, 1, 4), rows.map { it.count })
        assertEquals(listOf(9, 8, 7, 5), rows.map { it.latest })
        assertEquals(listOf(false, true, true, true), rows.map { it.enabled })
        assertEquals(steps.size, rows.sumOf { it.count })
        assertEquals(emptyList<L1FoldedRow>(), L1HistoryFold.byModule(emptyList()))
    }

    @Test
    fun scrubberSteps() {
        assertEquals(0, L1HistoryFold.scrubStep(0f, 10))
        assertEquals(10, L1HistoryFold.scrubStep(1f, 10))
        assertEquals(5, L1HistoryFold.scrubStep(0.5f, 10))
        assertEquals(1, L1HistoryFold.scrubStep(0.06f, 10))
        assertEquals(0, L1HistoryFold.scrubStep(-2f, 10))
        assertEquals(10, L1HistoryFold.scrubStep(3f, 10))
        assertEquals(0, L1HistoryFold.scrubStep(0.7f, 0))
    }
}
