// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Brief P8b item 1: the l1 divider's stops, snapping and full photo; the l1 choices kept in a file. */
class P8bL1DividerTest {
    // a phone of 844 dp less the bottom rows (56 + 48) and the handle (44): 696 dp shared by photo and panel
    private val room = 696f
    private val h = L1Divider.heights(room, topBar = 48f, split = 300f, toolsShare = 0.6f, photoStrip = 96f)
    private val hyst = 24f
    private val pull = 48f

    @Test
    fun heightsOfEveryStop() {
        assertEquals(0f, h[L1Stop.PHOTO])
        assertEquals(300f, h[L1Stop.SPLIT])
        assertEquals(0.6f * (696f - 48f), h[L1Stop.TOOLS], 0.01f)
        assertEquals(600f, h[L1Stop.FULL_TOOLS])
        // a short screen: the stops never pass each other
        val small = L1Divider.heights(300f, 48f, 300f, 0.6f, 96f)
        assertTrue(small.photo <= small.split && small.split <= small.tools && small.tools <= small.fullTools)
        assertEquals(204f, small.fullTools)
        val none = L1Divider.heights(50f, 48f, 300f, 0.6f, 96f)
        assertEquals(0f, none.fullTools)
    }

    @Test
    fun releaseOnEveryStopLandsThere() {
        for (target in L1Divider.SNAP_STOPS) for (from in L1Divider.SNAP_STOPS) {
            assertEquals("$from -> $target", target, L1Divider.snap(from, h[target], h, hyst, pull))
        }
        // near a stop (beyond the hysteresis of the start): the nearest
        assertEquals(L1Stop.SPLIT, L1Divider.snap(L1Stop.FULL_TOOLS, 330f, h, hyst, pull))
        assertEquals(L1Stop.TOOLS, L1Divider.snap(L1Stop.PHOTO, 400f, h, hyst, pull))
        assertEquals(L1Stop.FULL_TOOLS, L1Divider.snap(L1Stop.SPLIT, 560f, h, hyst, pull))
        assertEquals(L1Stop.PHOTO, L1Divider.snap(L1Stop.SPLIT, 100f, h, hyst, pull))
    }

    @Test
    fun hysteresisKeepsTheStartingStop() {
        // 20 dp from split toward photo: stays split
        assertEquals(L1Stop.SPLIT, L1Divider.snap(L1Stop.SPLIT, 280f, h, hyst, pull))
        // two stops 30 dp apart: a release nearer the other stop but within 24 dp of the start stays at the start
        val close = L1Heights(0f, 300f, 330f, 600f)
        assertEquals(L1Stop.SPLIT, L1Divider.snap(L1Stop.SPLIT, 318f, close, hyst, pull))
        assertEquals(L1Stop.TOOLS, L1Divider.snap(L1Stop.TOOLS, 312f, close, hyst, pull))
        // from elsewhere the same spots go to the nearest
        assertEquals(L1Stop.TOOLS, L1Divider.snap(L1Stop.PHOTO, 318f, close, hyst, pull))
        assertEquals(L1Stop.SPLIT, L1Divider.snap(L1Stop.FULL_TOOLS, 312f, close, hyst, pull))
        // just past the hysteresis: the nearest
        assertEquals(L1Stop.PHOTO, L1Divider.snap(L1Stop.SPLIT, 120f, h, hyst, pull))
    }

    @Test
    fun pullBelowPhotoIsFullPhoto() {
        assertEquals(L1Stop.PHOTO, L1Divider.snap(L1Stop.PHOTO, -47f, h, hyst, pull))
        assertEquals(L1Stop.FULL_PHOTO, L1Divider.snap(L1Stop.PHOTO, -48f, h, hyst, pull))
        assertEquals(L1Stop.FULL_PHOTO, L1Divider.snap(L1Stop.SPLIT, -200f, h, hyst, pull))
        // what is drawn while pulled: the panel stays between photo and full tools
        assertEquals(0f, L1Divider.shown(-200f, h))
        assertEquals(600f, L1Divider.shown(900f, h))
    }

    @Test
    fun doubleTapTogglesSplitAndTools() {
        assertEquals(L1Stop.TOOLS, L1Divider.toggle(L1Stop.SPLIT))
        assertEquals(L1Stop.SPLIT, L1Divider.toggle(L1Stop.TOOLS))
        assertEquals(L1Stop.TOOLS, L1Divider.toggle(L1Stop.PHOTO))
        assertEquals(L1Stop.TOOLS, L1Divider.toggle(L1Stop.FULL_TOOLS))
    }

    @Test
    fun filmstripNeedsRoom() {
        assertTrue(L1Divider.filmstripFits(room, h.split, 360f))
        assertFalse(L1Divider.filmstripFits(room, h.tools, 360f))
        assertFalse(L1Divider.filmstripFits(room, h.fullTools, 360f))
        assertTrue(L1Divider.filmstripFits(room, h.photo, 360f))
    }

    @Test
    fun fullPhotoReturnsToThePreviousStop() {
        val st = L1Store()
        assertFalse("not in full photo: back is not taken", st.back())
        st.setStop("modules", L1Stop.TOOLS)
        st.setStop("modules", L1Stop.FULL_PHOTO)
        assertEquals(L1Stop.TOOLS, st.fullPhoto.value)
        // full photo is not remembered as the tab's stop
        assertEquals(L1Stop.TOOLS, st.prefs.value.stopFor("modules"))
        assertTrue(st.back())
        assertNull(st.fullPhoto.value)
        assertEquals(L1Stop.TOOLS, st.prefs.value.stopFor("modules"))
        // full photo from photo returns to photo
        st.setStop("modules", L1Stop.PHOTO)
        st.setStop("modules", L1Stop.FULL_PHOTO)
        assertEquals(L1Stop.PHOTO, st.fullPhoto.value)
        // a stop chosen otherwise (screen reader action) also leaves full photo
        st.setStop("modules", L1Stop.SPLIT)
        assertNull(st.fullPhoto.value)
    }

    @Test
    fun oneStopForEveryTabOrOnePerTab() {
        val st = L1Store()
        st.setStop("modules", L1Stop.TOOLS)
        assertEquals("shared by default", L1Stop.TOOLS, st.prefs.value.stopFor("styles"))
        st.update { it.copy(stopPerTab = true) }
        st.setStop("styles", L1Stop.PHOTO)
        assertEquals(L1Stop.PHOTO, st.prefs.value.stopFor("styles"))
        assertEquals("a tab without its own stop takes the shared one", L1Stop.TOOLS, st.prefs.value.stopFor("modules"))
        st.setStop("modules", L1Stop.FULL_TOOLS)
        assertEquals(L1Stop.FULL_TOOLS, st.prefs.value.stopFor("modules"))
        assertEquals(L1Stop.PHOTO, st.prefs.value.stopFor("styles"))
        st.update { it.copy(stopPerTab = false) }
        assertEquals(L1Stop.TOOLS, st.prefs.value.stopFor("styles"))
    }

    @Test
    fun choicesAreKeptInTheirFile() {
        val dir = Files.createTempDirectory("p8b").toFile()
        val f = File(dir, "settings/l1-darkroom.json")
        val a = L1Store().apply { file = f }
        assertEquals(L1Prefs(), a.prefs.value)
        a.update { it.copy(stopPerTab = true, labels = L1Labels.NEVER, moreAsList = true, modulesView = L1ModulesView.RAIL, stylesView = L1StylesView.GRID) }
        a.setStop("history", L1Stop.FULL_TOOLS)
        a.setStop("history", L1Stop.FULL_PHOTO)
        val b = L1Store().apply { file = f }
        assertEquals(a.prefs.value, b.prefs.value)
        assertEquals(L1Stop.FULL_TOOLS, b.prefs.value.stopFor("history"))
        assertNull("full photo is not kept", b.fullPhoto.value)
        // unreadable or strange values: defaults
        f.writeText("{\"stop\": \"full_photo\", \"labels\": 3, \"bar\": [\"more\", \"bogus\", \"styles\"], \"stops\": {\"x\": \"nowhere\"}}")
        val c = L1Store().apply { file = f }
        assertEquals(L1Stop.SPLIT, c.prefs.value.stop)
        assertEquals(L1Labels.ALWAYS, c.prefs.value.labels)
        assertEquals(listOf(L1Tab.STYLES, L1Tab.MORE), c.prefs.value.bar)
        assertEquals(emptyMap<String, L1Stop>(), c.prefs.value.stops)
        f.writeText("not json")
        assertEquals(L1Prefs(), L1Store().apply { file = f }.prefs.value)
        dir.deleteRecursively()
    }
}
