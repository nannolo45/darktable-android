// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.darkroom.ui.LtSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Brief P8f item 4: the lighttable's tap and selection transitions (desktop model). */
class P8fSelectionTest {
    private val all = listOf("a", "b", "c", "d")

    @Test
    fun tapSelectsOnlyThatPhotoAndTapAgainOpens() {
        val (s1, open1) = LtSelection().tap("a")
        assertEquals(LtSelection(setOf("a")), s1)
        assertFalse(open1)
        // a tap on another photo replaces the selection, nothing opens
        val (s2, open2) = s1.tap("b")
        assertEquals(setOf("b"), s2.keys)
        assertFalse(open2)
        assertFalse(s2.multiActive)
        // brief P11h: a tap on the selected photo deselects it, nothing opens
        val (s3, open3) = s2.tap("b")
        assertEquals(LtSelection(), s3)
        assertFalse(open3)
        // a double tap opens any photo
        assertEquals(LtSelection(setOf("c")) to true, s2.doubleTap("c"))
    }

    @Test
    fun returnFromDarkroomThenTapAnother() {
        val back = LtSelection.returnedFromDarkroom("c")
        assertEquals(setOf("c"), back.keys)
        // P8e: this tap added to a multi-selection; now it replaces it
        val (s, open) = back.tap("a")
        assertEquals(LtSelection(setOf("a")), s)
        assertFalse(open)
        // brief P11h: a tap on the darkroom photo itself deselects it; a double tap opens it again
        assertEquals(LtSelection() to false, back.tap("c"))
        assertTrue(back.doubleTap("c").second)
    }

    @Test
    fun multiSelectTogglesUntilDone() {
        val m = LtSelection(setOf("a")).enterMulti("b")
        assertEquals(LtSelection(setOf("b"), multi = true), m)
        val (m2, o2) = m.tap("c")
        assertEquals(setOf("b", "c"), m2.keys)
        assertFalse(o2)
        val (m3, o3) = m2.tap("b")
        assertEquals(setOf("c"), m3.keys)
        assertTrue("still in the mode with one photo", m3.multiActive)
        assertFalse(o3)
        // in the mode a tap on a selected photo takes it out, it does not open
        val (m4, o4) = m3.tap("c")
        assertEquals(LtSelection(), m4)
        assertFalse(o4)
        // "select" while already in the mode adds
        assertEquals(setOf("b", "c", "d"), m2.enterMulti("d").keys)
        assertEquals(LtSelection(), m2.done())
    }

    @Test
    fun selectAllNoneInvert() {
        val s = LtSelection(setOf("a")).selectAll(all)
        assertEquals(all.toSet(), s.keys)
        assertTrue(s.multiActive)
        // more than one selected (without the mode flag): taps toggle
        val two = LtSelection(setOf("a", "b"))
        assertTrue(two.multiActive)
        assertEquals(setOf("a", "b", "c") to false, two.tap("c").let { it.first.keys to it.second })
        assertEquals(setOf("b", "c", "d"), LtSelection(setOf("a")).invert(all).keys)
        assertEquals(LtSelection(), s.invert(all))
        assertEquals(LtSelection(), s.none())
    }
}
