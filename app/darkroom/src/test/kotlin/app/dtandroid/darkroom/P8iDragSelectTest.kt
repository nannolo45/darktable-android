// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.darkroom.ui.DeleteLeft
import app.dtandroid.darkroom.ui.DeleteResult
import app.dtandroid.darkroom.ui.LtDrag
import app.dtandroid.darkroom.ui.LtSelection
import app.dtandroid.darkroom.ui.deletedSnack
import app.dtandroid.library.LibraryImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Brief P8i: drag to select (the range logic, the edge scroll), the long-press setting, the delete result's words. */
class P8iDragSelectTest {
    private val order = listOf("a", "b", "c", "d", "e", "f")

    @Test
    fun longPressAloneSelectsThePhotoAndStartsMultiSelect() {
        val d = LtSelection().dragStart(order, "c")
        assertEquals(LtSelection(setOf("c"), multi = true), d.at("c"))
        assertTrue(d.at("c").multiActive)
    }

    @Test
    fun draggingSelectsTheRangeAndDraggingBackShrinksIt() {
        val d = LtSelection().dragStart(order, "c")
        assertEquals(setOf("c", "d", "e"), d.at("e").keys)
        assertEquals(setOf("c", "d"), d.at("d").keys)
        assertEquals(setOf("a", "b", "c"), d.at("a").keys)
        assertEquals(setOf("c"), d.at("c").keys)
        // a key that is not in the list (an arriving tile, a gap): just the start
        assertEquals(setOf("c"), d.at("zzz").keys)
    }

    @Test
    fun aSingleTapSelectionIsNotKeptButAMultiSelectionIs() {
        // one photo selected by a tap (not multi-select): the long press starts a new selection
        assertEquals(setOf("e", "f"), LtSelection(setOf("a")).dragStart(order, "e").at("f").keys)
        // in multi-select the photos selected before stay, also when the range moves away from them
        val d = LtSelection(setOf("a"), multi = true).dragStart(order, "d")
        assertFalse(d.remove)
        assertEquals(setOf("a", "d", "e", "f"), d.at("f").keys)
        assertEquals(setOf("a", "d"), d.at("d").keys)
    }

    @Test
    fun aDragStartingOnASelectedPhotoDeselects() {
        val d = LtSelection(setOf("a", "b", "c", "d", "e"), multi = true).dragStart(order, "c")
        assertTrue(d.remove)
        assertEquals(setOf("a", "b", "d", "e"), d.at("c").keys)
        assertEquals(setOf("a", "b"), d.at("e").keys)
        // brief P8j item 4 (the owner's decision, replacing P8i's "stays on"): everything taken out ends multi-select,
        // as the last tap does; dragging back selects again
        val all = LtSelection(setOf("c", "d"), multi = true).dragStart(order, "c").at("d")
        assertEquals(emptySet<String>(), all.keys)
        assertFalse(all.multi)
    }

    @Test
    fun edgeScrollSpeed() {
        assertEquals(0f, LtDrag.edgeSpeed(500f, 1000f, 100f, 20f), 0f)
        assertTrue(LtDrag.edgeSpeed(10f, 1000f, 100f, 20f) < 0f)
        assertTrue(LtDrag.edgeSpeed(990f, 1000f, 100f, 20f) > 0f)
        assertTrue(LtDrag.edgeSpeed(990f, 1000f, 100f, 20f) > LtDrag.edgeSpeed(950f, 1000f, 100f, 20f))
        // past the edge: the fastest, no faster
        assertEquals(-20f, LtDrag.edgeSpeed(-40f, 1000f, 100f, 20f), 0f)
        assertEquals(20f, LtDrag.edgeSpeed(1200f, 1000f, 100f, 20f), 0f)
        // a short list: the band is at most a quarter of it
        assertEquals(0f, LtDrag.edgeSpeed(100f, 200f, 100f, 20f), 0f)
    }

    @Test
    fun longPressSettingDefaultsToSelectAndIsStored() {
        assertEquals(LongPressAction.SELECT, AppPrefs().longPress)
        assertEquals(LongPressAction.SELECT, LongPressAction.fromKey(null))
        assertEquals(LongPressAction.SELECT, LongPressAction.fromKey("nonsense"))
        val dir = Files.createTempDirectory("p8i").toFile()
        val f = File(dir, "settings.json")
        AppSettings(f).update { it.copy(longPress = LongPressAction.ACTIONS) }
        assertEquals(LongPressAction.ACTIONS, AppSettings(f).values.value.longPress)
        AppSettings(f).update { it.copy(longPress = LongPressAction.QUICK) }
        assertEquals(LongPressAction.QUICK, AppSettings(f).values.value.longPress)
        dir.deleteRecursively()
    }

    private fun img(n: Int) = LibraryImage(path = "/x/IMG_$n.CR2", version = 0, xmpPath = "/x/IMG_$n.CR2.xmp", folder = "/x",
        fileName = "IMG_$n.CR2", format = "cr2", size = 1, fileMtime = 1)

    @Test
    fun deleteResultWords() {
        assertEquals("Deleted 5 photos", deletedSnack(5))
        assertEquals("Deleted 1 photo", deletedSnack(1))
        val two = listOf(DeleteLeft(img(1), "edits not synced yet", unsynced = true), DeleteLeft(img(2), "open in the darkroom"))
        assertEquals("Deleted 5 photos. 2 were not deleted:", DeleteResult(5, two).headline)
        assertEquals("Deleted 1 photo. 1 was not deleted:", DeleteResult(1, two.take(1)).headline)
        assertEquals("2 were not deleted:", DeleteResult(0, two).headline)
        assertEquals(listOf(img(1)), DeleteResult(5, two).unsynced)
        assertEquals("2 photos synced. Delete them now?", DeleteResult(0, two, syncedAgain = true).headline)
    }
}
