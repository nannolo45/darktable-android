// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.darkroom.ui.LtPreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** P12b: which photos the full-screen preview moves through and where it opens; its gesture and long-press entries. */
class P12bPreviewModelTest {
    private val order = listOf("a", "b", "c", "d", "e")

    @Test
    fun oneOrNoPhotoSelectedMovesThroughTheWholeCollection() {
        assertEquals(LtPreview(order, 2), LtPreview.start(order, setOf("c")))
        assertEquals(LtPreview(order, 0), LtPreview.start(order, emptySet()))
        assertEquals(LtPreview(order, 3), LtPreview.start(order, emptySet(), focus = "d"))
        // the long-pressed photo wins over the selected one
        assertEquals(LtPreview(order, 4), LtPreview.start(order, setOf("b"), focus = "e"))
    }

    @Test
    fun severalSelectedMovesThroughThemInTheOrderShown() {
        assertEquals(LtPreview(listOf("b", "d", "e"), 0), LtPreview.start(order, setOf("e", "b", "d")))
        assertEquals(LtPreview(listOf("b", "d", "e"), 1), LtPreview.start(order, setOf("e", "b", "d"), focus = "d"))
        // a focus outside the selection opens on the first selected photo
        assertEquals(LtPreview(listOf("b", "d"), 0), LtPreview.start(order, setOf("b", "d"), focus = "a"))
    }

    @Test
    fun nothingToShow() {
        assertNull(LtPreview.start(emptyList(), emptySet()))
        assertNull(LtPreview.start(order, setOf("x", "y")))
    }

    @Test
    fun twoFingerTapOpensItByDefaultAndLongPressCanBeSetToIt() {
        assertEquals(NavAction.FULL_PREVIEW, Gestures().action(NavView.LIGHTTABLE, NavGesture.TWO_TAP))
        assertEquals(NavAction.FULL_PREVIEW, NavAction.fromKey("full_preview"))
        assertEquals(LongPressAction.PREVIEW, LongPressAction.fromKey("preview"))
        // the darkroom keeps undo on its two-finger tap
        assertEquals(NavAction.UNDO, Gestures().action(NavView.DARKROOM, NavGesture.TWO_TAP))
    }
}
