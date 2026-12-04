// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.library

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Locale

/** Brief P8a: the library index: scan, rescan by file times, versions, removals, sources side by side, 10 000 photos. */
class P8aLibraryIndexTest {
    @get:Rule val tmp = TemporaryFolder()
    private val db = JdbcSql()
    private val index = LibraryIndex(db)
    private var exifCalls = 0
    private val exif = ExifReader { f -> exifCalls++; if (f.name.startsWith("noexif")) null else ExifData("2024:05:18 10:21:07", "Canon EOS 5D", "EF 50mm", 50.0, 1.8, 0.004, 200, 6000, 4000) }
    private var clock = 1_000L
    private val scanner = LibraryScanner(index, exif, now = { clock })

    @After fun close() = db.close()

    private fun desktopXmp() = javaClass.getResourceAsStream("/xmp/desktop-5x-metadata.xmp")!!.readBytes()

    private fun photo(dir: File, name: String, bytes: Int = 16): File = File(dir, name).apply { parentFile.mkdirs(); writeBytes(ByteArray(bytes) { 1 }) }

    @Test
    fun scanReadsPhotosVersionsAndSidecars() {
        val root = tmp.newFolder("photos")
        val a = photo(root, "IMG_0042.CR2")
        File(root, "IMG_0042.CR2.xmp").writeBytes(desktopXmp())
        File(root, "IMG_0042_01.CR2.xmp").writeBytes(desktopXmp())
        photo(root, "noexif.RAF")
        photo(File(root, "trip"), "DSC_1.NEF")
        photo(root, "notes.txt")
        photo(File(root, ".hidden"), "x.CR2")
        // IMG_0042_02.CR2 is a photo of its own: its sidecar is not a version of IMG_0042.CR2
        photo(root, "IMG_0042_02.CR2")
        File(root, "IMG_0042_02.CR2.xmp").writeBytes(desktopXmp())
        index.addFolder(root.path)

        val r = scanner.scanAll()
        assertEquals(4, r.files)
        assertEquals(5, r.added)
        assertEquals(5, index.count())
        val v0 = index.get(a.path, 0)!!
        assertEquals(3, v0.rating)
        assertEquals(5, v0.colorLabels)
        assertEquals(listOf("places|Europe|harbour", "subjects|boats"), v0.tags)
        assertEquals("harbour at dawn", v0.title)
        assertTrue(v0.edited)
        assertEquals("cr2", v0.format)
        assertEquals("Canon EOS 5D", v0.camera)
        assertEquals(1.8, v0.aperture!!, 0.0)
        assertEquals(200, v0.iso)
        assertEquals(PhotoSourceKind.Folder, v0.source)
        assertEquals(root.path, v0.folder)
        val v1 = index.get(a.path, 1)!!
        assertEquals(File(root, "IMG_0042_01.CR2.xmp").path, v1.xmpPath)
        assertNull("a version of its own photo only", index.get(a.path, 2))
        assertEquals(0, index.get(File(root, "IMG_0042_02.CR2").path, 0)!!.let { if (it.edited) 0 else 1 })
        val noXmp = index.get(File(root, "noexif.RAF").path, 0)!!
        assertEquals("darktable's initial rating on import", LibraryScanner.DEFAULT_RATING_WITHOUT_XMP, noXmp.rating)
        assertFalse(noXmp.edited)
        assertFalse(noXmp.exifRead)
        assertEquals(File(root, "trip").path, index.get(File(root, "trip/DSC_1.NEF").path, 0)!!.folder)
        assertEquals("EXIF read once per file, not per version", 4, exifCalls)
    }

    @Test
    fun rescanReadsOnlyWhatChanged() {
        val root = tmp.newFolder("photos")
        val a = photo(root, "A.CR2")
        val b = photo(root, "B.CR2")
        index.addFolder(root.path)
        scanner.scanAll()
        val added = index.get(a.path, 0)!!.added
        exifCalls = 0
        clock = 2_000L
        val same = scanner.scanAll()
        assertEquals(2, same.unchanged)
        assertEquals(0, same.added + same.updated + same.removed)
        assertEquals("unchanged files are not read again", 0, exifCalls)

        // a sidecar appears: the row is updated from it, the file's EXIF is kept, the time it was added too
        File(root, "A.CR2.xmp").writeBytes(desktopXmp())
        val withXmp = scanner.scanAll()
        assertEquals(1, withXmp.updated)
        assertEquals(0, exifCalls)
        assertEquals(3, index.get(a.path, 0)!!.rating)
        assertEquals(added, index.get(a.path, 0)!!.added)

        // the sidecar changes (newer time): read again
        val x = File(root, "A.CR2.xmp")
        x.writeText(String(desktopXmp()).replace("xmp:Rating=\"3\"", "xmp:Rating=\"-1\""))
        x.setLastModified(x.lastModified() + 5_000)
        scanner.scanAll()
        assertEquals(-1, index.get(a.path, 0)!!.rating)

        // the photo itself changes: EXIF read again
        b.writeBytes(ByteArray(32))
        scanner.scanAll()
        assertEquals(1, exifCalls)

        // a version appears and goes; a photo goes
        File(root, "A_01.CR2.xmp").writeBytes(desktopXmp())
        assertEquals(1, scanner.scanAll().added)
        File(root, "A_01.CR2.xmp").delete()
        b.delete()
        val gone = scanner.scanAll()
        assertEquals(2, gone.removed)
        assertEquals(listOf(a.path to 0), index.all().map { it.path to it.version })
    }

    @Test
    fun sourcesLiveSideBySide() {
        val folder = tmp.newFolder("photos")
        val copied = tmp.newFolder("work")
        val lpl = tmp.newFolder("lpl")
        photo(folder, "A.CR2"); photo(copied, "B.CR2"); photo(File(lpl, "192.0.2.10_8080/17"), "C.RAF")
        index.addFolder(folder.path)
        scanner.scanAll()
        scanner.scan(copied, PhotoSourceKind.Copied)
        scanner.scan(File(lpl, "192.0.2.10_8080"), PhotoSourceKind.Lpl("192.0.2.10_8080"))
        assertEquals(3, index.count())
        assertEquals(listOf("C.RAF"), index.bySource(PhotoSourceKind.Lpl("192.0.2.10_8080")).map { it.fileName })
        // a scan of one source never removes another's rows
        File(folder, "A.CR2").delete()
        scanner.scan(copied, PhotoSourceKind.Copied)
        assertEquals(3, index.count())
        // removing a folder removes its photos from the index, files untouched
        index.removeFolder(folder.path)
        assertEquals(2, index.count())
        assertTrue(File(copied, "B.CR2").isFile)
        // remove from library: index only
        val b = index.bySource(PhotoSourceKind.Copied).first()
        index.deletePhoto(b.path)
        assertEquals(1, index.count())
        assertTrue(File(b.path).isFile)
    }

    @Test
    fun sidecarsKeptOutsideThePhotoFolder() {
        val root = tmp.newFolder("photos")
        val side = tmp.newFolder("app-sidecars")
        val a = photo(root, "A.CR2")
        File(root, "A.CR2.xmp").writeBytes(desktopXmp())   // left by another program: not read with the setting off
        File(side, "A.CR2.xmp").writeText(String(desktopXmp()).replace("xmp:Rating=\"3\"", "xmp:Rating=\"5\""))
        File(side, "A_01.CR2.xmp").writeBytes(desktopXmp())
        val s = LibraryScanner(index, exif, { clock }, sidecarFolder = { side })
        index.addFolder(root.path)
        s.scanAll()
        assertEquals(5, index.get(a.path, 0)!!.rating)
        assertEquals(File(side, "A.CR2.xmp").path, index.get(a.path, 0)!!.xmpPath)
        assertEquals(File(side, "A_01.CR2.xmp").path, index.get(a.path, 1)!!.xmpPath)
    }

    @Test
    fun versionNamesAsDarktable() {
        val v = LibraryScanner.versionsOf(setOf("IMG.CR2", "IMG_02.CR2", "X.NEF"),
            setOf("IMG.CR2.xmp", "IMG_01.CR2.xmp", "IMG_02.CR2.xmp", "IMG_100.CR2.xmp", "IMG_7.CR2.xmp", "X_01.NEF.xmp", "Y_01.NEF.xmp"))
        assertEquals(listOf(0, 1, 100), v["IMG.CR2"])
        assertEquals(listOf(0), v["IMG_02.CR2"])
        assertEquals(listOf(1), v["X.NEF"])
        assertNull(v["Y.NEF"])
    }

    /** Brief P8a acceptance: a scan of 10 000 photos (x86_64 workspace numbers, not phone numbers). */
    @Test
    fun tenThousandPhotos() {
        val root = tmp.newFolder("big")
        val n = 10_000
        val t0 = System.nanoTime()
        for (i in 0 until n) {
            val dir = File(root, "d${i / 500}")
            photo(dir, String.format(Locale.ROOT, "IMG_%05d.CR2", i), 8)
            if (i % 4 == 0) File(dir, String.format(Locale.ROOT, "IMG_%05d.CR2.xmp", i)).writeBytes(desktopXmp())
        }
        val makeMs = (System.nanoTime() - t0) / 1_000_000
        index.addFolder(root.path)
        val first = scanner.scanAll()
        assertEquals(n, first.files)
        assertEquals(n, first.added)
        assertEquals(n, index.count())
        val again = scanner.scanAll()
        assertEquals(n, again.unchanged)
        assertEquals(0, again.added + again.updated)
        val t1 = System.nanoTime()
        val all = index.all()
        val readMs = (System.nanoTime() - t1) / 1_000_000
        assertEquals(n, all.size)
        val line = "P8A_TIMING scan of $n photos (2 500 sidecars, 20 folders), x86_64 workspace, not phone numbers: " +
            "first scan ${first.ms} ms, rescan without changes ${again.ms} ms, reading all rows $readMs ms (making the files $makeMs ms)"
        println(line)
        File(System.getProperty("dta.p8aTimingFile") ?: "build/p8a-scan-timing.txt").apply { parentFile?.mkdirs() }.writeText(line + "\n")
    }
}
