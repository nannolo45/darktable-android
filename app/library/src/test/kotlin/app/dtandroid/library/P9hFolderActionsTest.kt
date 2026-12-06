// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.library

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Brief P9h: the folder tree's long press: "remove" takes a folder out of the library (a folder below an added one stays
 * out of later scans, until it is added again) and "rename" follows a folder renamed on disk without losing the rows.
 * Also: DNG files are read by the scan, in any letter case, with "ignore non-raw files" on or off.
 */
class P9hFolderActionsTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var db: JdbcSql
    private lateinit var index: LibraryIndex
    private lateinit var scanner: LibraryScanner
    private var rawOnly = false

    @Before fun open() {
        db = JdbcSql("jdbc:sqlite:${File(tmp.root, "library.db").path}")
        index = LibraryIndex(db)
        scanner = LibraryScanner(index, ExifReader { null }, now = { 1000L }, rawOnly = { rawOnly })
    }

    @After fun close() { db.close() }

    private fun photo(dir: File, name: String): File = File(dir, name).apply { parentFile.mkdirs(); writeBytes(ByteArray(16) { 1 }) }

    private fun names() = index.all().map { it.fileName }.sorted()

    @Test fun `removing a folder below an added folder keeps it out of later scans`() {
        val root = File(tmp.root, "DCIM")
        photo(root, "A.RAF"); photo(File(root, "100NIKON"), "B.NEF"); photo(File(root, "100NIKON/sub"), "C.NEF")
        index.addFolder(root.path); scanner.scanAll()
        assertEquals(listOf("A.RAF", "B.NEF", "C.NEF"), names())

        index.removeTree(File(root, "100NIKON").path)
        assertEquals(listOf("A.RAF"), names())
        scanner.scanAll()
        assertEquals("the removed folder does not come back with a scan", listOf("A.RAF"), names())
        assertTrue("the files are untouched", File(root, "100NIKON/B.NEF").isFile && File(root, "100NIKON/sub/C.NEF").isFile)
        assertEquals(listOf(root.path), index.folders())

        index.addFolder(File(root, "100NIKON").path); scanner.scanAll()
        assertEquals("added again: back", listOf("A.RAF", "B.NEF", "C.NEF"), names())
    }

    @Test fun `removing an added folder removes it and the added folders below it`() {
        val root = File(tmp.root, "Photos")
        val sub = File(root, "trip")
        photo(root, "A.RAF"); photo(sub, "B.RAF")
        index.addFolder(root.path); index.addFolder(sub.path); scanner.scanAll()
        index.removeTree(root.path)
        assertEquals(emptyList<String>(), index.folders())
        assertEquals(emptyList<String>(), names())
        assertEquals(emptySet<String>(), index.excluded())
        scanner.scanAll()
        assertEquals(emptyList<String>(), names())
    }

    @Test fun `a renamed folder keeps its rows and a scan finds nothing new`() {
        val root = File(tmp.root, "Photos")
        val old = File(root, "100NIKON")
        photo(old, "B.NEF"); File(old, "B.NEF.xmp").writeText("<x/>"); photo(File(old, "sub"), "C.NEF"); photo(root, "A.RAF")
        val gone = File(root, "100NIKON/skip").apply { mkdirs() }
        photo(gone, "D.NEF")
        index.addFolder(root.path); scanner.scanAll()
        index.removeTree(gone.path)
        val before = index.get(File(old, "B.NEF").path, 0)!!

        val new = File(root, "2026-12-06_Walk")
        assertTrue(old.renameTo(new))
        index.renameFolder(old.path, new.path)

        val after = index.get(File(new, "B.NEF").path, 0)
        assertNotNull(after)
        assertEquals("the same row", before.id, after!!.id)
        assertEquals(new.path, after.folder)
        assertEquals(File(new, "B.NEF.xmp").path, after.xmpPath)
        assertNull(index.get(File(old, "B.NEF").path, 0))
        assertEquals(File(new, "sub").path, index.get(File(new, "sub/C.NEF").path, 0)!!.folder)
        assertEquals("the folder left out follows the rename", setOf(File(new, "skip").path), index.excluded())

        val r = scanner.scanAll()
        assertEquals("nothing added, nothing gone", 0 to 0, r.added to r.removed)
        assertEquals(listOf("A.RAF", "B.NEF", "C.NEF"), names())
    }

    @Test fun `renaming an added folder moves the added folder`() {
        val old = File(tmp.root, "Old")
        photo(old, "A.RAF")
        index.addFolder(old.path); scanner.scanAll()
        val new = File(tmp.root, "New")
        assertTrue(old.renameTo(new))
        index.renameFolder(old.path, new.path) { "/sidecars/x" }
        assertEquals(listOf(new.path), index.folders())
        assertEquals("/sidecars/x/A.RAF.xmp", index.all().single().xmpPath)
    }

    @Test fun `a folder whose name starts like another is not touched`() {
        val a = File(tmp.root, "Trip"); val b = File(tmp.root, "Trip2")
        photo(a, "A.RAF"); photo(b, "B.RAF")
        index.addFolder(tmp.root.path); scanner.scanAll()
        index.removeTree(a.path)
        assertEquals(listOf("B.RAF"), names())
    }

    @Test fun `folder names`() {
        assertNull(LibraryScanner.folderNameProblem("2026-12-06_Walk"))
        assertNull(LibraryScanner.folderNameProblem("Città vecchia"))
        assertNotNull(LibraryScanner.folderNameProblem(""))
        assertNotNull(LibraryScanner.folderNameProblem("a/b"))
        assertNotNull(LibraryScanner.folderNameProblem(".hidden"))
        assertNotNull(LibraryScanner.folderNameProblem(" x"))
    }

    @Test fun `dng files are read by the scan in any letter case`() {
        val root = File(tmp.root, "Camera")
        photo(root, "IMG_1.dng"); photo(root, "IMG_2.DNG"); photo(root, "IMG_3.jpg")
        index.addFolder(root.path)
        rawOnly = true
        scanner.scanAll()
        assertEquals(listOf("IMG_1.dng", "IMG_2.DNG"), names())
        rawOnly = false
        scanner.scanAll()
        assertEquals(listOf("IMG_1.dng", "IMG_2.DNG", "IMG_3.jpg"), names())
        assertTrue(RawFormats.isRaw("IMG_2.DNG"))
    }

    // ---- brief P9i

    @Test fun `ignore non-raw files of a folder takes its non-raw photos out and holds below it`() {
        val root = File(tmp.root, "Documents")
        val cam = File(root, "Cam")
        photo(cam, "S_1.dng"); File(cam, "S_1.dng.xmp.xml").writeText("<x/>"); photo(cam, "S_1_look.jpg"); photo(File(cam, "sub"), "S_2.jpg")
        photo(root, "other.jpg")
        index.addFolder(root.path); scanner.scanAll()
        assertEquals("a sidecar named .xmp.xml is not a photo and hides nothing", listOf("S_1.dng", "S_1_look.jpg", "S_2.jpg", "other.jpg"), names())

        index.setRawOnly(cam.path, true)
        val r = scanner.scan(cam, PhotoSourceKind.Folder)
        assertEquals(2, r.removed)
        assertEquals(listOf("S_1.dng", "other.jpg"), names())
        assertTrue("the files stay", File(cam, "S_1_look.jpg").isFile)
        scanner.scanAll()
        assertEquals(listOf("S_1.dng", "other.jpg"), names())

        index.setRawOnly(cam.path, false); scanner.scanAll()
        assertEquals(listOf("S_1.dng", "S_1_look.jpg", "S_2.jpg", "other.jpg"), names())
    }

    @Test fun `scanning one folder below an added folder leaves the others alone`() {
        val root = File(tmp.root, "Documents")
        val a = File(root, "A"); val b = File(root, "B")
        photo(a, "1.dng"); photo(b, "2.dng")
        index.addFolder(root.path); scanner.scanAll()
        photo(a, "3.dng"); File(b, "2.dng").delete()
        val r = scanner.scan(a, PhotoSourceKind.Folder)
        assertEquals(1 to 0, r.added to r.removed)
        assertEquals(listOf("1.dng", "2.dng", "3.dng"), names())
    }

    @Test fun `the folder tree counts the formats of a folder and below`() {
        val root = File(tmp.root, "Documents")
        photo(root, "a.dng"); photo(root, "b.jpg"); photo(File(root, "sub"), "c.jpg"); photo(File(root, "sub"), "d.RAF")
        index.addFolder(root.path); scanner.scanAll()
        val n = folderTree(index.all(), listOf(root.path)).single()
        assertEquals(mapOf("dng" to 1, "jpg" to 2, "raf" to 1), n.formats)
        assertEquals("1 dng · 1 raf · 2 jpg", n.formatLine)
        assertEquals(mapOf("jpg" to 1, "raf" to 1), n.children.single().formats)
    }

    @Test fun `removing or renaming a folder carries its ignore non-raw setting`() {
        val root = File(tmp.root, "Documents")
        val cam = File(root, "Cam")
        photo(cam, "S_1.dng")
        index.addFolder(root.path); index.setRawOnly(cam.path, true)
        val new = File(root, "Camera")
        assertTrue(cam.renameTo(new)); index.renameFolder(cam.path, new.path)
        assertEquals(setOf(new.path), index.rawOnlyFolders())
        index.removeTree(new.path)
        assertEquals(emptySet<String>(), index.rawOnlyFolders())
    }

    // ---- brief P9k

    @Test fun `a folder without subfolders is read alone and gets them back when asked`() {
        val root = File(tmp.root, "Documents")
        photo(root, "a.dng"); photo(File(root, "sub"), "b.dng"); photo(File(root, "sub/deep"), "c.dng")
        index.addFolder(root.path); index.setFlat(root.path, true); scanner.scanAll()
        assertEquals(listOf("a.dng"), names())
        index.setFlat(root.path, false); scanner.scanAll()
        assertEquals(listOf("a.dng", "b.dng", "c.dng"), names())
        index.setFlat(root.path, true)
        val r = scanner.scan(root, PhotoSourceKind.Folder)
        assertEquals("the subfolders' photos leave the library", 2, r.removed)
        assertEquals(listOf("a.dng"), names())
        // a folder below it that was added itself is still read
        index.addFolder(File(root, "sub/deep").path); scanner.scanAll()
        assertEquals(listOf("a.dng", "c.dng"), names())
    }

    @Test fun `update path to files keeps the rows when the files were moved outside the app`() {
        val root = File(tmp.root, "Documents")
        val old = File(root, "Trip")
        photo(old, "a.dng"); File(old, "a.dng.xmp").writeText("<x/>"); photo(File(old, "day2"), "b.dng")
        index.addFolder(old.path); index.setRawOnly(old.path, true); scanner.scanAll()
        val before = index.get(File(old, "a.dng").path, 0)!!
        // moved with a file manager; the scan has not run since
        val new = File(tmp.root, "Pictures/2026-12-06_Trip")
        new.parentFile.mkdirs()
        assertTrue(old.renameTo(new))
        index.renameFolder(old.path, new.path)
        val r = scanner.scanAll()
        assertEquals("nothing added, nothing gone", 0 to 0, r.added to r.removed)
        assertEquals(before.id, index.get(File(new, "a.dng").path, 0)!!.id)
        assertEquals(before.added, index.get(File(new, "a.dng").path, 0)!!.added)
        assertEquals(listOf(new.path), index.folders())
        assertEquals(setOf(new.path), index.rawOnlyFolders())
        assertEquals(File(new, "day2").path, index.get(File(new, "day2/b.dng").path, 0)!!.folder)
    }
}
