// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Brief P11a: the navigation gestures' model (defaults, changes, storage) and the swipe directions. */
class P11aGesturesTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun defaultsKeepWhatTheAppDidBefore() {
        val g = Gestures()
        assertEquals(NavAction.LEFT_PANEL, g.action(NavView.LIGHTTABLE, NavGesture.EDGE_LEFT))
        assertEquals(NavAction.RIGHT_PANEL, g.action(NavView.LIGHTTABLE, NavGesture.EDGE_RIGHT))
        assertEquals(NavAction.UNDO, g.action(NavView.DARKROOM, NavGesture.TWO_TAP))
        assertEquals(NavAction.SWITCH_VIEW, g.action(NavView.LIGHTTABLE, NavGesture.TWO_LEFT))
        assertEquals(NavAction.SWITCH_VIEW, g.action(NavView.DARKROOM, NavGesture.TWO_RIGHT))
        assertEquals(NavAction.NEXT_PHOTO, g.action(NavView.DARKROOM, NavGesture.SWIPE_LEFT))
        assertEquals(NavAction.PREVIOUS_PHOTO, g.action(NavView.DARKROOM, NavGesture.SWIPE_RIGHT))
        // a gesture a view does not have does nothing there
        assertEquals(NavAction.NONE, g.action(NavView.DARKROOM, NavGesture.EDGE_LEFT))
        assertEquals(NavAction.NONE, g.action(NavView.LIGHTTABLE, NavGesture.SWIPE_LEFT))
        // every default is an action of its view
        for (v in NavView.entries) for (ge in NavGesture.of(v)) assertTrue(v in Gestures.defaultFor(v, ge).views)
    }

    @Test
    fun aChangeIsKeptAndSettingTheDefaultAgainForgetsIt() {
        var g = Gestures().set(NavView.LIGHTTABLE, NavGesture.TWO_DOWN, NavAction.SETTINGS)
        assertEquals(NavAction.SETTINGS, g.action(NavView.LIGHTTABLE, NavGesture.TWO_DOWN))
        assertTrue(g.on(NavView.LIGHTTABLE, NavGesture.TWO_DOWN))
        g = g.set(NavView.LIGHTTABLE, NavGesture.EDGE_LEFT, NavAction.NONE)
        assertFalse(g.on(NavView.LIGHTTABLE, NavGesture.EDGE_LEFT))
        assertEquals(2, g.chosen.size)
        g = g.set(NavView.LIGHTTABLE, NavGesture.EDGE_LEFT, NavAction.LEFT_PANEL)
        assertEquals(setOf("lighttable_two_down"), g.chosen.keys)
    }

    @Test
    fun storedFormLeavesOutUnknownGesturesAndActionsOfAnotherView() {
        val g = Gestures.fromStored(mapOf(
            "lighttable_two_up" to "select_all",
            "darkroom_two_up" to "select_all",      // not a darkroom action
            "darkroom_edge_left" to "undo",         // not a darkroom gesture
            "lighttable_three_tap" to "settings",   // no such gesture
            "darkroom_two_down" to "filmstrip",
        ))
        assertEquals(mapOf("lighttable_two_up" to NavAction.SELECT_ALL, "darkroom_two_down" to NavAction.FILMSTRIP), g.chosen)
        assertEquals(g, Gestures.fromStored(g.stored()))
    }

    @Test
    fun settingsFileKeepsTheGestures() {
        val f = File(tmp.root, "settings/app.json")
        val s = AppSettings(f)
        s.update { it.copy(gestures = it.gestures.set(NavView.DARKROOM, NavGesture.TWO_DOWN, NavAction.SETTINGS)) }
        val again = AppSettings(f).values.value.gestures
        assertEquals(NavAction.SETTINGS, again.action(NavView.DARKROOM, NavGesture.TWO_DOWN))
        assertEquals(NavAction.UNDO, again.action(NavView.DARKROOM, NavGesture.TWO_TAP))
        // a file from before P11a has no gestures: the defaults
        f.writeText("{\"interface\": \"darktable\"}")
        assertEquals(Gestures(), AppSettings(f).values.value.gestures)
    }

    @Test
    fun swipeDirections() {
        assertEquals(NavGesture.TWO_LEFT, NavGesture.twoFingerSwipe(-100f, 10f, 72f))
        assertEquals(NavGesture.TWO_RIGHT, NavGesture.twoFingerSwipe(100f, -30f, 72f))
        assertEquals(NavGesture.TWO_UP, NavGesture.twoFingerSwipe(5f, -90f, 72f))
        assertEquals(NavGesture.TWO_DOWN, NavGesture.twoFingerSwipe(0f, 200f, 72f))
        assertNull(NavGesture.twoFingerSwipe(50f, 0f, 72f))      // too short
        assertNull(NavGesture.twoFingerSwipe(100f, 80f, 72f))    // diagonal
        assertEquals(NavGesture.SWIPE_LEFT, NavGesture.oneFingerSwipe(-120f, 20f, 72f))
        assertEquals(NavGesture.SWIPE_RIGHT, NavGesture.oneFingerSwipe(120f, 0f, 72f))
        assertNull(NavGesture.oneFingerSwipe(0f, 200f, 72f))     // vertical: not a photo swipe
    }

    @Test
    fun theOppositeOrTheSameSwipeClosesAPanel() {
        val g = Gestures()
        // the left panel opens with swipes to the right (edge, top and bottom bar): a swipe left closes it
        assertTrue(g.closes(NavView.LIGHTTABLE, NavAction.LEFT_PANEL, SwipeDir.LEFT))
        assertFalse(g.closes(NavView.LIGHTTABLE, NavAction.LEFT_PANEL, SwipeDir.RIGHT))
        assertFalse(g.closes(NavView.LIGHTTABLE, NavAction.LEFT_PANEL, SwipeDir.NONE))
        val same = g.copy(close = PanelClose.SAME)
        assertTrue(same.closes(NavView.LIGHTTABLE, NavAction.LEFT_PANEL, SwipeDir.RIGHT))
        assertFalse(same.closes(NavView.LIGHTTABLE, NavAction.LEFT_PANEL, SwipeDir.LEFT))
        val either = g.copy(close = PanelClose.EITHER)
        assertTrue(either.closes(NavView.LIGHTTABLE, NavAction.RIGHT_PANEL, SwipeDir.LEFT))
        assertTrue(either.closes(NavView.LIGHTTABLE, NavAction.RIGHT_PANEL, SwipeDir.RIGHT))
        // a vertical swipe closes only when a vertical gesture opens the panel
        assertFalse(g.closes(NavView.LIGHTTABLE, NavAction.LEFT_PANEL, SwipeDir.UP))
        val up = g.set(NavView.LIGHTTABLE, NavGesture.TWO_UP, NavAction.LEFT_PANEL)
        assertTrue(up.closes(NavView.LIGHTTABLE, NavAction.LEFT_PANEL, SwipeDir.DOWN))
        // the darkroom's filmstrip on two fingers up: two fingers down hide it
        val fs = g.set(NavView.DARKROOM, NavGesture.TWO_UP, NavAction.FILMSTRIP)
        assertTrue(fs.closes(NavView.DARKROOM, NavAction.FILMSTRIP, SwipeDir.DOWN))
        // the choice is stored, and read back
        assertEquals(PanelClose.EITHER, Gestures.fromStored(either.stored()).close)
        assertEquals(PanelClose.OPPOSITE, Gestures.fromStored(mapOf("close" to "sideways")).close)
    }

    @Test
    fun barSwipeDefaults() {
        val g = Gestures()
        assertEquals(NavAction.LEFT_PANEL, g.action(NavView.LIGHTTABLE, NavGesture.TOP_RIGHT))
        assertEquals(NavAction.RIGHT_PANEL, g.action(NavView.LIGHTTABLE, NavGesture.BOTTOM_LEFT))
        assertEquals(NavAction.SWITCH_VIEW, g.action(NavView.DARKROOM, NavGesture.TOP_RIGHT))
        assertEquals(NavAction.NONE, g.action(NavView.DARKROOM, NavGesture.BOTTOM_RIGHT)) // no bottom bar swipe there
    }
}
