// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.library

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Brief P9d: LightPhotoLibrary's photos show as film rolls and folders named like their NAS folder (item 1); the lighttable
 * thumbnail cache rule (item 2).
 */
class P9dFilmRollsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val db = JdbcSql()
    private val index = LibraryIndex(db)
    private val exif = ExifReader { null }
    @After fun close() = db.close()

    private fun lplPhoto(root: File, id: Long, name: String) = File(File(root, id.toString()), name).apply { parentFile.mkdirs(); writeBytes(ByteArray(8) { 1 }) }

    @Test
    fun scanNamesLplPhotosAfterTheirNasFolderWithoutMovingFiles() {
        val root = tmp.newFolder("lpl", "http_nas_8080")
        val a = lplPhoto(root, 11, "DSCF0011.RAF"); val b = lplPhoto(root, 12, "DSCF0012.RAF"); val c = lplPhoto(root, 13, "DSCF0013.RAF")
        val nas = mapOf("11" to "2026/2026-11-28_Safelight", "12" to "2026/2026-11-28_Safelight", "13" to "2026/2026-12-02_Market")
        val scanner = LibraryScanner(index, exif, nasFolderOf = { nas[it.name] })
        val src = PhotoSourceKind.Lpl("http_nas_8080")
        scanner.scan(root, src)
        val ra = index.get(a.path, 0)!!
        assertEquals("2026/2026-11-28_Safelight", ra.rollFolder)
        assertEquals("2026-11-28_Safelight", ra.rollFolder.substringAfterLast('/'))
        // the real directory stays what the files are
        assertEquals(a.parentFile.path, ra.folder)
        assertEquals(ra.rollFolder, index.get(b.path, 0)!!.rollFolder)
        // film roll: the folders' last names, two photos in one roll; folder: the NAS tree
        val rows = index.all()
        val rolls = rows.flatMap { CollectionKind.FILM_ROLL.valuesOf(it) }.groupingBy { it }.eachCount()
        assertEquals(mapOf("2026/2026-11-28_Safelight" to 2, "2026/2026-12-02_Market" to 1), rolls)
        val tree = folderTree(rows, listOf("2026"))
        assertEquals(3, tree.single().count)
        assertEquals(listOf("2026-11-28_Safelight", "2026-12-02_Market"), tree.single().children.map { it.name })
        assertEquals(2, rows.count { CollectionRule(CollectionKind.FOLDER, "2026/2026-11-28_Safelight").matches(it) })
        assertEquals(3, rows.count { CollectionRule(CollectionKind.FOLDER, "2026").matches(it) })
        assertEquals(1, rows.count { CollectionRule(CollectionKind.FILM_ROLL, "2026/2026-12-02_Market").matches(it) })
        // a rescan with nothing changed reads nothing; a folder that becomes known later is applied
        assertEquals(3, scanner.scan(root, src).unchanged)
    }

    @Test
    fun aPhotoWhoseFolderIsNotKnownYetShowsItsFolderOnThePhoneAndGetsTheNasFolderLater() {
        val root = tmp.newFolder("lpl", "s")
        val a = lplPhoto(root, 11, "DSCF0011.RAF")
        var nas: String? = null
        val scanner = LibraryScanner(index, exif, nasFolderOf = { nas })
        val src = PhotoSourceKind.Lpl("s")
        scanner.scan(root, src)
        assertEquals(a.parentFile.path, index.get(a.path, 0)!!.rollFolder)
        nas = "2026-11-28_Safelight"
        assertEquals(1, scanner.scan(root, src).updated)
        assertEquals("2026-11-28_Safelight", index.get(a.path, 0)!!.rollFolder)
    }

    @Test
    fun p9eAFolderOnceKnownIsNeverReplacedByUnknown() {
        // the agent's records were not there (yet) when the scan asked: the row keeps what it had (P9e)
        val root = tmp.newFolder("lpl", "s")
        val a = lplPhoto(root, 11, "DSCF0011.RAF")
        var nas: String? = "Grecia/Athens/Bnw/02"
        val scanner = LibraryScanner(index, exif, nasFolderOf = { nas })
        val src = PhotoSourceKind.Lpl("s")
        scanner.scan(root, src)
        nas = null
        assertEquals(1, scanner.scan(root, src).unchanged)
        assertEquals("Grecia/Athens/Bnw/02", index.get(a.path, 0)!!.rollFolder)
        // a new place still wins
        nas = "2026/2026-11-28_Safelight"
        assertEquals(1, scanner.scan(root, src).updated)
        assertEquals("2026/2026-11-28_Safelight", index.get(a.path, 0)!!.rollFolder)
    }

    @Test
    fun collectionsSavedBeforeStillFindTheirPhotos() {
        val root = tmp.newFolder("lpl", "s")
        val a = lplPhoto(root, 11, "DSCF0011.RAF")
        val scanner = LibraryScanner(index, exif, nasFolderOf = { "2026-11-28_Safelight" })
        scanner.scan(root, PhotoSourceKind.Lpl("s"))
        val img = index.get(a.path, 0)!!
        // the value an old collection holds: the photo's directory on the phone
        assertTrue(CollectionRule(CollectionKind.FILM_ROLL, a.parentFile.path).matches(img))
        assertTrue(CollectionRule(CollectionKind.FOLDER, a.parentFile.path).matches(img))
        assertTrue(CollectionRule(CollectionKind.FOLDER, root.path).matches(img))
        assertFalse(CollectionRule(CollectionKind.FILM_ROLL, "other").matches(img))
        assertTrue(Collection(CollectionRule(CollectionKind.FILM_ROLL, "2026-11-28_Safelight")).matches(img))
    }

    @Test
    fun indexesMadeBeforeGetTheColumn() {
        val old = JdbcSql()
        old.exec("""CREATE TABLE images (id INTEGER PRIMARY KEY AUTOINCREMENT, path TEXT NOT NULL, version INTEGER NOT NULL, xmp_path TEXT NOT NULL,
            folder TEXT NOT NULL, file_name TEXT NOT NULL, format TEXT NOT NULL, size INTEGER NOT NULL, file_mtime INTEGER NOT NULL, xmp_mtime INTEGER NOT NULL,
            date_taken TEXT, camera TEXT, lens TEXT, focal_length REAL, aperture REAL, exposure_time REAL, iso INTEGER, width INTEGER, height INTEGER,
            rating INTEGER NOT NULL DEFAULT 0, color_labels INTEGER NOT NULL DEFAULT 0, tags TEXT NOT NULL DEFAULT '', title TEXT, description TEXT,
            edited INTEGER NOT NULL DEFAULT 0, source TEXT NOT NULL, added INTEGER NOT NULL, exif_read INTEGER NOT NULL DEFAULT 0, UNIQUE(path, version))""")
        old.exec("INSERT INTO images (path, version, xmp_path, folder, file_name, format, size, file_mtime, xmp_mtime, source, added) VALUES ('/w/1/a.raf', 0, '/w/1/a.raf.xmp', '/w/1', 'a.raf', 'raf', 1, 1, 0, 'lpl:s', 1)")
        val idx = LibraryIndex(old)
        val row = idx.get("/w/1/a.raf", 0)!!
        assertNull(row.nasFolder)
        assertEquals("/w/1", row.rollFolder)
        idx.put(row.copy(nasFolder = "x/y"))
        assertEquals("x/y", idx.get("/w/1/a.raf", 0)!!.nasFolder)
        old.close()
    }

    // ------------------------------------------------------------------ item 2: the thumbnail cache rule

    @Test
    fun thumbnailKeyFollowsTheFilesNotTheIndexRow() {
        val k = ThumbCachePolicy.key("/p/a.raf", 0, 1000, 500, 77)
        assertEquals(k, ThumbCachePolicy.key("/p/a.raf", 0, 1000, 500, 77))
        assertNotEquals(k, ThumbCachePolicy.key("/p/a.raf", 0, 2000, 500, 77))   // the sidecar was written again
        assertNotEquals(k, ThumbCachePolicy.key("/p/a.raf", 0, 1000, 640, 77))   // same second, other content
        assertNotEquals(k, ThumbCachePolicy.key("/p/a.raf", 0, 0, 0, 77))        // the sidecar appeared or went
        assertNotEquals(k, ThumbCachePolicy.key("/p/a.raf", 0, 1000, 500, 78))   // the photo changed
        assertNotEquals(k, ThumbCachePolicy.key("/p/a.raf", 1, 1000, 500, 77))   // another version
        assertTrue(k.endsWith(ThumbCachePolicy.FORMAT))
    }

    @Test
    fun theCameraPreviewIsNeverKeptForAnEditedPhoto() {
        // unedited: the embedded preview is the picture, kept and final
        assertTrue(ThumbCachePolicy.mayStore(edited = false, renderedByEngine = false))
        assertTrue(ThumbCachePolicy.isFinal(edited = false, renderedByEngine = false))
        // edited, engine rendered: kept, final
        assertTrue(ThumbCachePolicy.mayStore(edited = true, renderedByEngine = true))
        assertTrue(ThumbCachePolicy.isFinal(edited = true, renderedByEngine = true))
        // edited, engine not ready or failed: the embedded preview is a placeholder: not kept, not final (asked again)
        assertFalse(ThumbCachePolicy.mayStore(edited = true, renderedByEngine = false))
        assertFalse(ThumbCachePolicy.isFinal(edited = true, renderedByEngine = false))
    }
}
