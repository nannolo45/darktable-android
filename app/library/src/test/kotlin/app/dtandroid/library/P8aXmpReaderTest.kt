// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Brief P8a: the read-only XMP reader on sidecars in desktop darktable 5's form and on sidecars written by this app
 * (through the engine, i.e. darktable's own writer: docs/experiments/P1b-results and P2f-results).
 */
class P8aXmpReaderTest {
    private fun res(name: String) = javaClass.getResourceAsStream("/xmp/$name")!!.readBytes()
    private val repo = File("../..").canonicalFile

    @Test
    fun desktopSidecarWithEveryField() {
        val x = XmpReader.read(res("desktop-5x-metadata.xmp"))!!
        assertEquals(3, x.rating)
        assertEquals((1 shl 0) or (1 shl 2), x.colorLabels)
        // hierarchical tags win over the flat keywords; darktable's own tags are left out
        assertEquals(listOf("places|Europe|harbour", "subjects|boats"), x.tags)
        assertEquals("harbour at dawn", x.title)
        assertEquals("boats & fog", x.description)
        assertEquals("a photographer", x.creator)
        assertEquals("CC BY-SA 4.0", x.rights)
        assertEquals("print 30x40", x.notes)
        assertEquals(2, x.historyItems)
        assertEquals(2, x.historyEnd)
        assertTrue(x.edited)
        assertEquals("2024:05:18 10:21:07.250", x.dateTaken)
    }

    @Test
    fun rejectedInElementForm() {
        val x = XmpReader.read(res("rejected-element-form.xmp"))!!
        assertEquals(-1, x.rating)
        assertEquals(1 shl 4, x.colorLabels)
        assertEquals(1, x.historyItems)
        assertEquals(0, x.historyEnd)
        assertFalse("history_end 0: nothing of the history is applied", x.edited)
        assertTrue(x.tags.isEmpty())
        assertNull(x.title)
    }

    @Test
    fun sidecarsWrittenByThisApp() {
        val heavy = XmpReader.read(File(repo, "docs/experiments/P2f-results/p2f-heavy-edit.xmp"))!!
        assertEquals(1, heavy.rating)
        assertEquals(15, heavy.historyEnd)
        assertTrue(heavy.historyItems >= 15)
        assertTrue(heavy.edited)
        assertEquals(0, heavy.colorLabels)
        val default = XmpReader.read(File(repo, "docs/experiments/P1b-results/default-edit-mire1.xmp"))!!
        assertEquals(1, default.rating)
        assertEquals(11, default.historyEnd)
        assertTrue(default.edited)
        // the engine's sidecar carries only darktable's own tags (darktable|format|…): none of them is the user's
        assertTrue(default.tags.toString(), default.tags.none { it.startsWith("darktable") })
    }

    @Test
    fun brokenFilesGiveNothing() {
        assertNull(XmpReader.read("not xml".toByteArray()))
        assertNull(XmpReader.read("<?xml version=\"1.0\"?><!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><x>&e;</x>".toByteArray()))
        assertNull(XmpReader.read(File("does-not-exist.xmp")))
        val empty = XmpReader.read("<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"/>".toByteArray())!!
        assertNull(empty.rating)
        assertFalse(empty.edited)
    }
}
