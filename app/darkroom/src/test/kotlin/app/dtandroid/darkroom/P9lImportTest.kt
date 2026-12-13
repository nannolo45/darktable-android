// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.darkroom.work.WorkFolder
import app.dtandroid.engine.api.DarktableEngine
import app.dtandroid.engine.api.EngineError
import app.dtandroid.engine.api.EngineException
import app.dtandroid.engine.api.EnginePaths
import app.dtandroid.engine.fake.FakeEngine
import app.dtandroid.library.ExifData
import app.dtandroid.library.ImportParams
import app.dtandroid.library.LibraryImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDateTime
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Brief P9l: item 1 and 2 (what is written to a new photo, the background job with progress and stop, the settings),
 * item 3 (copy & import into film roll folders under the naming rules) and the settings that hold the parameters.
 */
class P9lImportTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun row(dir: File, name: String, rating: Int = 1, xmp: Boolean = false): LibraryImage {
        val f = File(dir, name).apply { parentFile.mkdirs(); writeBytes(ByteArray(8)) }
        if (xmp) File(f.path + ".xmp").writeText("<x/>")
        return LibraryImage(path = f.path, version = 0, xmpPath = f.path + ".xmp", folder = dir.path, fileName = name, format = "raf", size = 8, fileMtime = 1, xmpMtime = 0,
            rating = rating, source = app.dtandroid.library.PhotoSourceKind.Folder, added = 1)
    }

    private fun item(r: LibraryImage) = SeriesItem(r.fileName, r.path, r.xmpPath, r.version)

    // ------------------------------------------------------------------ what is written

    @Test fun `the rating is written only when darktable's engine would not hold it, metadata only when switched on`() {
        assertNull("one star is what the engine gives: nothing to write", ImportApply.values(ImportParams(), 1))
        assertEquals(3, ImportApply.values(ImportParams(), 3)!!["rating"]!!.jsonPrimitive.int)
        assertEquals("zero stars is written", 0, ImportApply.values(ImportParams(), 0)!!["rating"]!!.jsonPrimitive.int)
        val meta = ImportParams(title = "T", creator = " C ", tags = "a, b|c")
        assertNull("the fields are not written while apply metadata is off", ImportApply.values(meta, 1))
        val v = ImportApply.values(meta.copy(applyMetadata = true), 1)!!
        assertEquals(setOf("title", "creator", "tags"), v.keys)
        assertEquals("C", v["creator"]!!.jsonPrimitive.content)
        assertEquals(JsonArray(listOf(JsonPrimitive("a"), JsonPrimitive("b|c"))), v["tags"])
        assertNull("nothing typed: nothing written", ImportApply.values(ImportParams(applyMetadata = true), 1))
        val both = ImportApply.values(ImportParams(applyMetadata = true, rights = "CC"), 4)!!
        assertEquals(setOf("rating", "rights"), both.keys)
    }

    @Test fun `only new photos without a sidecar are pending, and the unwritten ones take the engine's rating`() {
        val dir = File(tmp.root, "a")
        val a = row(dir, "A.RAF", 3); val b = row(dir, "B.RAF", 3, xmp = true); val c = row(dir, "C.RAF", 1)
        val p = ImportParams(initialRating = 3)
        assertEquals(listOf("A.RAF"), ImportApply.pending(p, listOf(a, b, c)).map { it.fileName })
        assertEquals("a photo with a sidecar is never touched", emptyList<LibraryImage>(), ImportApply.pending(p, listOf(b)))
        assertEquals(listOf("A.RAF"), ImportApply.unwritten(listOf(a, c), emptySet()).map { it.fileName })
        assertTrue(ImportApply.unwritten(listOf(a), setOf("${a.path}#0")).isEmpty())
    }

    // ------------------------------------------------------------------ the job

    private class Rig(val c: DarkroomController, val calls: CopyOnWriteArrayList<Pair<String, JsonObject>>)

    private fun rig(dir: File, fail: Set<String> = emptySet()): Rig {
        val fake = InterfacePreview.engine(TestSetup.schemaText, FakeEngine.Timing.NONE)
        runBlocking { fake.init(EnginePaths(dir.path, dir.path, dir.path, dir.path, dir.path)) }
        val calls = CopyOnWriteArrayList<Pair<String, JsonObject>>()
        val engine = object : DarktableEngine by fake {
            override suspend fun metadataSet(rawPath: String, xmpPath: String, values: JsonObject) {
                if (File(rawPath).name in fail) throw EngineException(EngineError.READ_ONLY, "refused")
                calls += File(rawPath).name to values
                File(xmpPath).writeText("<x/>")
            }
        }
        val c = DarkroomController(engine, TestSetup.schema, TestSetup.builtins, TestSetup.layouts(dir), CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), previewMaxSize = 900)
        runBlocking { c.start(InterfacePreview.series(File(dir, "series")), 0, false, true) }
        return Rig(c, calls)
    }

    private suspend fun done(c: DarkroomController) = withTimeout(30_000) { while (c.importJob.job.value?.running != false) delay(10) }

    @Test fun `the job writes each new photo's values once and reports the photos written`() = runBlocking<Unit> {
        val r = rig(File(tmp.root, "e"))
        val dir = File(tmp.root, "photos")
        val rows = listOf(row(dir, "A.RAF", 3), row(dir, "B.RAF", 3, xmp = true), row(dir, "C.RAF", 3))
        val p = ImportParams(initialRating = 3, applyMetadata = true, title = "Trip")
        var written = emptyList<SeriesItem>(); var all = emptyList<SeriesItem>()
        r.c.importJob.submit(rows.map { item(it) }, { i -> ImportApply.values(p, 3) }) { w, a -> written = w; all = a }
        done(r.c)
        assertEquals("the photo with a sidecar is not touched", listOf("A.RAF", "C.RAF"), r.calls.map { it.first }.sorted())
        assertEquals(listOf("A.RAF", "C.RAF"), written.map { it.fileName })
        assertEquals(3, all.size)
        for ((_, v) in r.calls) { assertEquals(3, v["rating"]!!.jsonPrimitive.int); assertEquals("Trip", v["title"]!!.jsonPrimitive.content) }
        val j = r.c.importJob.job.value!!
        assertFalse(j.running); assertEquals(3, j.done); assertEquals(0, j.failed)
        assertEquals("import parameters: 2 photos", j.message)
    }

    @Test fun `progress is shown while it runs and a failure is counted, not fatal`() = runBlocking<Unit> {
        val r = rig(File(tmp.root, "e"), fail = setOf("B.RAF"))
        val dir = File(tmp.root, "photos")
        val rows = listOf(row(dir, "A.RAF", 2), row(dir, "B.RAF", 2), row(dir, "C.RAF", 2))
        val seen = CopyOnWriteArrayList<String>()
        r.c.importJob.submit(rows.map { item(it) }, { seen += r.c.importJob.job.value!!.label; ImportApply.values(ImportParams(initialRating = 2), 2) })
        done(r.c)
        assertEquals(listOf("import parameters · photo 1 of 3", "import parameters · photo 2 of 3", "import parameters · photo 3 of 3"), seen.toList())
        val j = r.c.importJob.job.value!!
        assertEquals(2, j.done); assertEquals(1, j.failed)
        assertTrue(j.message!!, j.message!!.contains("B.RAF") && j.message!!.contains("refused"))
        assertEquals(listOf("A.RAF", "C.RAF"), r.calls.map { it.first }.sorted())
    }

    @Test fun `stop ends the job after the photo in hand and says which were written`() = runBlocking<Unit> {
        val r = rig(File(tmp.root, "e"))
        val dir = File(tmp.root, "photos")
        val rows = (1..5).map { row(dir, "P$it.RAF", 4) }
        var n = 0
        var written = emptyList<SeriesItem>()
        r.c.importJob.submit(rows.map { item(it) }, { if (++n == 2) r.c.importJob.stop(); ImportApply.values(ImportParams(initialRating = 4), 4) }) { w, _ -> written = w }
        done(r.c)
        assertEquals(listOf("P1.RAF", "P2.RAF"), written.map { it.fileName })
        assertTrue(r.c.importJob.job.value!!.message!!.contains("stopped"))
        // the photos not reached are those the app gives the engine's rating
        assertEquals(listOf("P3.RAF", "P4.RAF", "P5.RAF"), ImportApply.unwritten(rows, written.map { "${it.rawPath}#${it.version}" }.toSet()).map { it.fileName })
    }

    @Test fun `a second batch waits for the first`() = runBlocking<Unit> {
        val r = rig(File(tmp.root, "e"))
        val dir = File(tmp.root, "photos")
        val order = CopyOnWriteArrayList<String>()
        val a = listOf(row(dir, "A1.RAF", 2), row(dir, "A2.RAF", 2)); val b = listOf(row(dir, "B1.RAF", 2))
        r.c.importJob.submit(a.map { item(it) }, { ImportApply.values(ImportParams(initialRating = 2), 2) }) { _, _ -> order += "a done" }
        r.c.importJob.submit(b.map { item(it) }, { ImportApply.values(ImportParams(initialRating = 2), 2) }) { _, _ -> order += "b done" }
        withTimeout(30_000) { while (order.size < 2) delay(10) }
        assertEquals(listOf("a done", "b done"), order.toList())
        assertEquals(listOf("A1.RAF", "A2.RAF", "B1.RAF"), r.calls.map { it.first })
    }

    // ------------------------------------------------------------------ settings

    @Test fun `the import parameters are kept between starts and default to desktop's`() {
        val f = File(tmp.root, "settings/app.json")
        assertEquals(ImportParams(), AppSettings(f).values.value.import)
        val p = ImportParams(initialRating = 4, applyMetadata = true, title = "t", description = "d", creator = "c", publisher = "p", rights = "r", tags = "a, b|c",
            jobName = "job", overrideDate = true, overrideDateText = "2020-01-02", filmRollPattern = "\$(YEAR)/x", keepOriginalName = false, filePattern = "\$(SEQUENCE).\$(FILE_EXTENSION)")
        AppSettings(f).update { it.copy(import = p) }
        assertEquals(p, AppSettings(f).values.value.import)
        f.writeText("""{"import_initial_rating":9,"import_apply_metadata":"x"}""")
        assertEquals("out of range is held; a wrong type is the default", ImportParams(initialRating = 5), AppSettings(f).values.value.import)
        assertEquals(1, ImportParams().initialRating)
        assertFalse("desktop's session/use_filename default (X8b)", ImportParams().keepOriginalName)
        assertFalse(ImportParams().applyMetadata)
        assertEquals("\$(YEAR)\$(MONTH)\$(DAY)_\$(JOBCODE)", ImportParams().filmRollPattern)
    }

    // ------------------------------------------------------------------ copy & import

    private fun incoming(name: String, text: String) = WorkFolder.Incoming(name) { text.byteInputStream() }
    private val noon = LocalDateTime.of(2026, 12, 6, 12, 0, 0)

    @Test fun `copies land in a film roll folder named by the pattern, under their own names`() {
        val w = WorkFolder(File(tmp.root, "work"))
        val r = w.import(listOf(incoming("A.RAF", "raw a"), incoming("A.RAF.xmp", "xmp a"), incoming("B.CR2", "raw b")),
            WorkFolder.Naming(ImportParams(jobName = "wedding", keepOriginalName = true), noon))
        val roll = File(w.dir, "20261206_wedding")
        assertEquals("raw a", File(roll, "A.RAF").readText())
        assertEquals("raw b", File(roll, "B.CR2").readText())
        assertEquals("the picked sidecar goes with its photo", "xmp a", File(roll, "A.RAF.xmp").readText())
        assertTrue("nothing at the top of the copy folder", w.dir.listFiles()!!.none { it.isFile })
        assertEquals(listOf("A.RAF", "B.CR2"), r.imported.map { it.fileName })
        assertEquals(File(roll, "A.RAF").path, r.imported[0].rawPath)
        assertEquals(File(roll, "A.RAF.xmp").path, r.imported[0].xmpPath)
    }

    @Test fun `without naming rules a copy goes where it always went, and existing copies stay`() {
        val w = WorkFolder(File(tmp.root, "work"))
        w.import(listOf(incoming("A.RAF", "raw a")))
        assertEquals("raw a", File(w.dir, "A.RAF").readText())
        w.import(listOf(incoming("B.RAF", "raw b")), WorkFolder.Naming(ImportParams(keepOriginalName = true), noon))
        assertEquals("raw a", File(w.dir, "A.RAF").readText())
        assertEquals(listOf("A.RAF"), w.items().map { it.fileName })
        assertEquals("raw b", File(w.dir, "20261206_no_name/B.RAF").readText())
    }

    @Test fun `the pattern names the files, in the order of their names, numbered from 1`() {
        val w = WorkFolder(File(tmp.root, "work"))
        val p = ImportParams(keepOriginalName = false, filmRollPattern = "\$(YEAR)-\$(MONTH)_\$(JOBCODE)", jobName = "trip",
            filePattern = "\$(YEAR)\$(MONTH)\$(DAY)_\$(SEQUENCE)_\$(FILE_NAME).\$(FILE_EXTENSION)")
        val r = w.import(listOf(incoming("B.CR2", "b"), incoming("A.RAF", "a"), incoming("A.RAF.xmp", "xa")), WorkFolder.Naming(p, noon))
        val roll = File(w.dir, "2026-12_trip")
        assertEquals(setOf("20261206_0001_A.RAF", "20261206_0001_A.RAF.xmp", "20261206_0002_B.CR2"), roll.list()!!.toSet())
        assertEquals("the sidecar is named after the new name", "xa", File(roll, "20261206_0001_A.RAF.xmp").readText())
        assertTrue(r.messages.toString(), r.messages.any { it.contains("A.RAF: copied as 20261206_0001_A.RAF in 2026-12_trip") })
    }

    @Test fun `a photo is read for its own EXIF date, and the override date stands for today`() {
        val w = WorkFolder(File(tmp.root, "work"))
        val naming = WorkFolder.Naming(ImportParams(filmRollPattern = "\$(EXIF.YEAR)\$(EXIF.MONTH)\$(EXIF.DAY)_\$(YEAR)", keepOriginalName = true), noon) { ExifData(dateTaken = "2025:03:08 07:30:01") }
        w.import(listOf(incoming("A.RAF", "a")), naming)
        assertTrue(File(w.dir, "20250308_2026/A.RAF").isFile)
        val over = WorkFolder.Naming(ImportParams(overrideDate = true, overrideDateText = "2019-07-04 10:00:00", jobName = "x", keepOriginalName = true), noon)
        w.import(listOf(incoming("B.RAF", "b")), over)
        assertTrue(File(w.dir, "20190704_x/B.RAF").isFile)
    }

    @Test fun `a name that is taken, the same photo is kept with its edit, another one gets a new name`() {
        val w = WorkFolder(File(tmp.root, "work"))
        val n = WorkFolder.Naming(ImportParams(jobName = "j", keepOriginalName = true), noon)
        w.import(listOf(incoming("A.RAF", "raw a"), incoming("A.RAF.xmp", "edit 1")), n)
        val again = w.import(listOf(incoming("A.RAF", "raw a")), n)
        assertTrue(again.messages.single().contains("already in 20261206_j"))
        assertEquals("edit 1", File(w.dir, "20261206_j/A.RAF.xmp").readText())
        w.import(listOf(incoming("A.RAF", "other")), n)
        assertEquals("other", File(w.dir, "20261206_j/A_2.RAF").readText())
        assertEquals("raw a", File(w.dir, "20261206_j/A.RAF").readText())
        // a file pattern with no way to tell two photos apart: the second is numbered, never refused or overwritten
        val p = ImportParams(jobName = "k", keepOriginalName = false, filePattern = "same.\$(FILE_EXTENSION)")
        w.import(listOf(incoming("X.RAF", "x1")), WorkFolder.Naming(p, noon))
        w.import(listOf(incoming("Y.RAF", "y1")), WorkFolder.Naming(p, noon))
        assertEquals("x1", File(w.dir, "20261206_k/same.RAF").readText())
        assertEquals("y1", File(w.dir, "20261206_k/same_2.RAF").readText())
    }

    @Test fun `a film roll pattern cannot take a copy out of the copy folder`() {
        val w = WorkFolder(File(tmp.root, "work"))
        w.import(listOf(incoming("A.RAF", "a")), WorkFolder.Naming(ImportParams(filmRollPattern = "../../outside", keepOriginalName = true), noon))
        assertFalse(File(tmp.root, "outside").exists())
        assertTrue(File(w.dir, "outside/A.RAF").isFile)
    }
}
