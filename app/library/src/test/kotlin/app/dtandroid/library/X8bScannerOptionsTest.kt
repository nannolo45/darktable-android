// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.library

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Brief X8b: desktop's "look for updated XMP files on startup" (`run_crawler_on_start`). Off, a rescan leaves a row whose
 * photo did not change even when its sidecar did; on, the row is read again. A rescan of known rows only adds nothing.
 */
class X8bScannerOptionsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val db = JdbcSql()
    private val index = LibraryIndex(db)
    private val exif = ExifReader { ExifData("2024:05:18 10:21:07", "Canon EOS 5D", "EF 50mm", 50.0, 1.8, 0.004, 200, 6000, 4000) }
    private val scanner = LibraryScanner(index, exif, now = { 1_000L })

    @After fun close() = db.close()

    private fun desktopXmp() = javaClass.getResourceAsStream("/xmp/desktop-5x-metadata.xmp")!!.readBytes()
    private fun photo(dir: File, name: String): File = File(dir, name).apply { writeBytes(ByteArray(16) { 1 }) }

    @Test fun `without the crawler a changed sidecar is left, with it the row is read again`() {
        val root = tmp.newFolder("photos")
        val a = photo(root, "A.CR2")
        val x = File(root, "A.CR2.xmp").apply { writeBytes(desktopXmp()) }
        index.addFolder(root.path)
        scanner.scanAll()
        assertEquals(3, index.get(a.path, 0)!!.rating)
        // another program changes the sidecar
        x.writeText(String(desktopXmp()).replace("xmp:Rating=\"3\"", "xmp:Rating=\"5\""))
        x.setLastModified(x.lastModified() + 5_000)
        val off = scanner.scanAll(sidecars = false)
        assertEquals(0, off.updated)
        assertEquals(3, index.get(a.path, 0)!!.rating)
        val on = scanner.scanAll(sidecars = true)
        assertEquals(1, on.updated)
        assertEquals(5, index.get(a.path, 0)!!.rating)
    }

    @Test fun `a rescan of known rows adds no photo, but a gone file still leaves`() {
        val root = tmp.newFolder("photos")
        val a = photo(root, "A.CR2")
        val b = photo(root, "B.CR2")
        index.addFolder(root.path)
        scanner.scanAll()
        val c = photo(root, "C.CR2")
        b.delete()
        val r = scanner.scanAll(addNew = false)
        assertEquals(0, r.added)
        assertEquals(1, r.removed)
        assertNull(index.get(c.path, 0))
        assertEquals(listOf(a.path), index.all().map { it.path })
        assertEquals(1, scanner.scanAll().added)
    }
}
