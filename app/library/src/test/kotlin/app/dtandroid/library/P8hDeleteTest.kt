// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.library

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Brief P8h item 4: multi-select → delete… left photos in the lighttable, openable in the darkroom (which downloads an
 * LPL photo again when its folder is gone) and still there after the app was closed and opened again. The delete
 * stopped at the first LightPhotoLibrary photo it could not remove (open in the darkroom, or with an unsynced edit):
 * the rest of the list was never removed, and the index rows of those already removed stayed (no scan ran, and the
 * app's start reads the index without a scan unless "check folders when the app opens" is on).
 */
class P8hDeleteTest {
    @get:Rule val tmp = TemporaryFolder()
    private val dbFile get() = File(tmp.root, "library.db")
    private lateinit var db: JdbcSql
    private lateinit var index: LibraryIndex
    private lateinit var scanner: LibraryScanner

    private fun open() {
        db = JdbcSql("jdbc:sqlite:${dbFile.path}")
        index = LibraryIndex(db)
        scanner = LibraryScanner(index, ExifReader { null })
    }

    @After fun close() { if (::db.isInitialized) db.close() }

    private fun photo(dir: File, name: String): File = File(dir, name).apply { parentFile.mkdirs(); writeBytes(ByteArray(16) { 1 }) }

    /** Five LPL photos as the agent keeps them (`<work>/<server>/<id>/<name>`), one with a version, and a folder photo. */
    private fun library(): Pair<File, File> {
        val work = tmp.newFolder("work")
        val server = File(work, "srv")
        for (id in 1..5) photo(File(server, "$id"), "IMG_000$id.CR2")
        File(server, "2/IMG_0002_01.CR2.xmp").writeText("<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"/>")
        val folder = tmp.newFolder("photos")
        photo(folder, "DSC_1.NEF")
        index.addFolder(folder.path)
        scanner.scan(server, PhotoSourceKind.Lpl("srv"))
        scanner.scanAll()
        return server to folder
    }

    /** What the app's [LibraryDelete.run] gets for LPL photos: the agent's remove (refusals as the agent gives them). */
    private fun agent(server: File, open: Set<String>, unsynced: Set<String>): (LibraryImage) -> LibraryDelete.Outcome = { r ->
        when {
            r.source !is PhotoSourceKind.Lpl -> LibraryDelete.Outcome.NotMine
            r.fileName in open -> LibraryDelete.Outcome.Refused(LibraryDelete.Problem.OPEN)
            r.fileName in unsynced -> LibraryDelete.Outcome.Refused(LibraryDelete.Problem.UNSYNCED)
            else -> { File(r.folder).deleteRecursively(); LibraryDelete.Outcome.Deleted(wholePhoto = true) }
        }
    }

    @Test
    fun everyPhotoIsProcessedAndRefusalsAreCollected() {
        open()
        val (server, _) = library()
        assertEquals(7, index.count())
        // the selection as the lighttable gives it: the photo last opened in the darkroom first
        val selection = index.all().sortedBy { it.fileName }
        val report = LibraryDelete(index, scanner).run(selection, agent(server, open = setOf("IMG_0001.CR2"), unsynced = setOf("IMG_0003.CR2")))

        assertEquals(listOf("DSC_1.NEF", "IMG_0002.CR2", "IMG_0002.CR2", "IMG_0004.CR2", "IMG_0005.CR2"), report.deleted.map { it.fileName }.sorted())
        assertEquals(listOf("IMG_0001.CR2" to LibraryDelete.Problem.OPEN, "IMG_0003.CR2" to LibraryDelete.Problem.UNSYNCED),
            report.refused.map { it.first.fileName to it.second })
        assertEquals("deleted 5 · 2 not deleted: 1 open in the darkroom; 1 edits not synced yet", report.text)
        for (id in listOf(2, 4, 5)) assertFalse(File(server, "$id").exists())
        assertTrue(File(server, "1/IMG_0001.CR2").isFile)
        assertTrue(File(server, "3/IMG_0003.CR2").isFile)
        assertEquals(listOf("IMG_0001.CR2", "IMG_0003.CR2"), index.all().map { it.fileName })
    }

    @Test
    fun deletedPhotosAreNotBackAfterTheAppOpensAgain() {
        open()
        val (server, _) = library()
        val selection = index.all().sortedBy { it.fileName }
        LibraryDelete(index, scanner).run(selection, agent(server, open = setOf("IMG_0001.CR2"), unsynced = emptySet()))
        db.close()
        // the app opens again: with "check folders when the app opens" off it shows the index as it is
        open()
        assertEquals(listOf("IMG_0001.CR2"), index.all().map { it.fileName })
        assertNull(index.get(File(server, "2/IMG_0002.CR2").path, 1))
        // and a scan of the LPL folders finds nothing to bring back
        scanner.scan(server, PhotoSourceKind.Lpl("srv"))
        assertEquals(listOf("IMG_0001.CR2"), index.all().map { it.fileName })
    }

    @Test
    fun aVersionAloneTakesOnlyItsRow() {
        open()
        val (_, folder) = library()
        val f = photo(folder, "DSC_2.NEF")
        File(folder, "DSC_2_01.NEF.xmp").writeText("<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"/>")
        scanner.scanAll()
        val v1 = index.get(f.path, 1)!!
        val report = LibraryDelete(index, scanner).run(listOf(v1)) { LibraryDelete.Outcome.NotMine }
        assertEquals("deleted 1", report.text)
        assertNull(index.get(f.path, 1))
        assertNotNull(index.get(f.path, 0))
        assertTrue(f.isFile)
    }

    @Test
    fun onePhotoRefusedNamesIt() {
        val r = LibraryImage(path = "/a/IMG_1.CR2", xmpPath = "/a/IMG_1.CR2.xmp", folder = "/a", fileName = "IMG_1.CR2", format = "cr2", size = 1, fileMtime = 1)
        assertEquals("deleted 0 · 1 not deleted: IMG_1.CR2: edits not synced yet",
            LibraryDelete.Report(emptyList(), listOf(r to LibraryDelete.Problem.UNSYNCED)).text)
    }
}
