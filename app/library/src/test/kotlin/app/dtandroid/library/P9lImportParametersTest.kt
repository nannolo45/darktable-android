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
import java.time.LocalDateTime

/**
 * Brief P9l: the import module's parameters. Item 1: the initial rating of photos that come in without a sidecar (the
 * scan); item 3: darktable's variables for copy & import naming. (Item 2 and the copy are in the darkroom module's tests.)
 */
class P9lImportParametersTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var db: JdbcSql
    private lateinit var index: LibraryIndex
    private lateinit var scanner: LibraryScanner
    private var initial = 1
    private val seen = ArrayList<List<LibraryImage>>()

    @Before fun open() {
        db = JdbcSql("jdbc:sqlite:${File(tmp.root, "library.db").path}")
        index = LibraryIndex(db)
        scanner = LibraryScanner(index, ExifReader { null }, now = { 1000L }, initialRating = { initial }, onNewWithoutSidecar = { seen += it })
    }

    @After fun close() { db.close() }

    private fun photo(dir: File, name: String, size: Int = 16): File = File(dir, name).apply { parentFile.mkdirs(); writeBytes(ByteArray(size) { 1 }) }

    private fun xmp(photo: File, rating: Int) {
        File(photo.path + ".xmp").writeText("""<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">""" +
            """<rdf:Description xmlns:xmp="http://ns.adobe.com/xap/1.0/" xmp:Rating="$rating"/></rdf:RDF></x:xmpmeta>""")
    }

    // ------------------------------------------------------------------ item 1

    @Test fun `a new photo without a sidecar gets the initial rating, one with a sidecar keeps its own`() {
        val root = File(tmp.root, "DCIM")
        photo(root, "A.RAF"); val b = photo(root, "B.RAF"); xmp(b, 4)
        initial = 3
        index.addFolder(root.path)
        val r = scanner.scanAll()
        assertEquals(3, index.get(File(root, "A.RAF").path, 0)!!.rating)
        assertEquals("the sidecar wins", 4, index.get(b.path, 0)!!.rating)
        assertEquals("only the photo without a sidecar is reported new", listOf("A.RAF"), r.newWithoutSidecar.map { it.fileName })
        assertEquals(listOf("A.RAF"), seen.single().map { it.fileName })
    }

    @Test fun `photos already in the library do not change when the initial rating does`() {
        val root = File(tmp.root, "DCIM")
        val a = photo(root, "A.RAF")
        index.addFolder(root.path); scanner.scanAll()
        assertEquals(1, index.get(a.path, 0)!!.rating)
        initial = 5
        photo(root, "B.RAF")
        val r = scanner.scanAll()
        assertEquals("A stays", 1, index.get(a.path, 0)!!.rating)
        assertEquals(5, index.get(File(root, "B.RAF").path, 0)!!.rating)
        assertEquals(listOf("B.RAF"), r.newWithoutSidecar.map { it.fileName })
        // A's file changes: still its own rating, and it is not new
        a.writeBytes(ByteArray(40) { 2 }); a.setLastModified(a.lastModified() + 5000)
        val r2 = scanner.scanAll()
        assertEquals(1, r2.updated)
        assertEquals("a changed file keeps the rating it has", 1, index.get(a.path, 0)!!.rating)
        assertTrue(r2.newWithoutSidecar.isEmpty())
    }

    @Test fun `zero stars is an initial rating too, and a value out of range is held to 0 to 5`() {
        val root = File(tmp.root, "DCIM")
        photo(root, "A.RAF"); photo(root, "B.RAF")
        initial = 0
        index.addFolder(root.path); scanner.scanAll()
        assertEquals(0, index.get(File(root, "A.RAF").path, 0)!!.rating)
        photo(root, "C.RAF"); initial = 9
        scanner.scanAll()
        assertEquals(5, index.get(File(root, "C.RAF").path, 0)!!.rating)
    }

    @Test fun `a version row and a LightPhotoLibrary photo are not given the initial rating`() {
        val root = File(tmp.root, "lpl")
        val a = photo(root, "A.RAF"); xmp(a, 2)
        File(root, "A_01.RAF.xmp").writeText(File(a.path + ".xmp").readText())
        initial = 4
        val lpl = scanner.scan(root, PhotoSourceKind.Lpl("srv"))
        assertTrue("LightPhotoLibrary's photos are not reported", lpl.newWithoutSidecar.isEmpty())
        val c = photo(File(tmp.root, "lpl2"), "C.RAF")
        scanner.scan(c.parentFile, PhotoSourceKind.Lpl("srv"))
        assertEquals("what LightPhotoLibrary holds is not the import's rating", 1, index.get(c.path, 0)!!.rating)
        val copied = photo(File(tmp.root, "work/20261206_x"), "D.RAF")
        val r = scanner.scan(File(tmp.root, "work"), PhotoSourceKind.Copied)
        assertEquals(4, index.get(copied.path, 0)!!.rating)
        assertEquals("a copy is new too", listOf("D.RAF"), r.newWithoutSidecar.map { it.fileName })
    }

    @Test fun `the default is darktable's one star`() {
        assertEquals(1, ImportParams().initialRating)
        assertEquals(LibraryScanner.DEFAULT_RATING_WITHOUT_XMP, ImportParams().initialRating)
        val plain = LibraryScanner(index, ExifReader { null })
        val root = File(tmp.root, "DCIM"); val a = photo(root, "A.RAF")
        index.addFolder(root.path); plain.scanAll()
        assertEquals(1, index.get(a.path, 0)!!.rating)
    }

    // ------------------------------------------------------------------ item 3: variables

    private val t = LocalDateTime.of(2026, 12, 6, 14, 5, 9, 42_000_000)
    private val photoT = LocalDateTime.of(2025, 3, 8, 7, 30, 1)
    private fun ctx(seq: Int = 1, conflict: Int = 0, name: String = "IMG_0042.CR2", exif: ExifData? = null) =
        ImportNaming.Context(t, photoT, "wedding", seq, name, conflict, exif)

    private fun x(p: String, c: ImportNaming.Context = ctx()) = ImportNaming.expand(p, c).text

    @Test fun `desktop's default film roll name and file pattern`() {
        assertEquals("20261206_wedding", x(ImportParams.DEFAULT_FILM_ROLL_PATTERN))
        assertEquals("20261206_0001.CR2", x(ImportParams.DEFAULT_FILE_PATTERN))
        assertEquals("20261206_0007.CR2", x(ImportParams.DEFAULT_FILE_PATTERN, ctx(seq = 7)))
    }

    @Test fun `date and time variables, today's and the photo's`() {
        assertEquals("2026 26 12 Dec December 06 14 02 PM 05 09 042", x("\$(YEAR) \$(YEAR.SHORT) \$(MONTH) \$(MONTH.SHORT) \$(MONTH.LONG) \$(DAY) \$(HOUR) \$(HOUR.AMPM) \$(MINUTE) \$(SECOND) \$(MSEC)"))
        assertEquals("2025-03-08 07:30:01", x("\$(EXIF.YEAR)-\$(EXIF.MONTH)-\$(EXIF.DAY) \$(EXIF.HOUR):\$(EXIF.MINUTE):\$(EXIF.SECOND)"))
        assertEquals("darktable's underscore forms", "2025 25 Mar", x("\$(EXIF_YEAR) \$(EXIF.YEAR.SHORT) \$(EXIF.MONTH.SHORT)"))
        assertEquals("midnight is 12 AM", "12 AM", x("\$(HOUR.AMPM)", ImportNaming.Context(LocalDateTime.of(2026, 1, 1, 0, 0), null)))
    }

    @Test fun `file, job and exif variables`() {
        assertEquals("IMG_0042 CR2 wedding", x("\$(FILE_NAME) \$(FILE.EXTENSION) \$(JOBCODE)"))
        val e = ExifData(camera = "Canon EOS 5D", lens = "EF 50mm", focalLength = 50.0, aperture = 1.8, iso = 400)
        assertEquals("400 1.8 50 Canon EOS 5D EF 50mm", x("\$(EXIF.ISO) \$(EXIF.APERTURE) \$(EXIF.FOCAL.LENGTH) \$(EXIF.MAKER) \$(EXIF.MODEL) \$(EXIF.LENS)", ctx(exif = e)))
        assertEquals("", x("\$(EXIF.ISO)"))
    }

    @Test fun `sequence digits and start, conflict`() {
        // [5,3]: 5 digits, starting at 3 (1 + 3 - 1); [2,12]: 2 digits from 12; SEQUENCE4: the old form, 4 digits
        assertEquals("0001 00003 12 0001", x("\$(SEQUENCE) \$(SEQUENCE[5,3]) \$(SEQUENCE[2,12]) \$(SEQUENCE4)"))
        assertEquals("", x("\$(CONFLICT)"))
        assertEquals("02", x("\$(CONFLICT)", ctx(conflict = 2)))
        assertEquals("002", x("\$(CONFLICT[3])", ctx(conflict = 2)))
    }

    @Test fun `a variable that is not supported expands to nothing and is listed`() {
        val e = ImportNaming.expand("a\$(GPS.LATITUDE)b\$(YEAR)\$(nope)", ctx())
        assertEquals("ab2026", e.text)
        assertEquals(setOf("GPS.LATITUDE", "nope"), e.unknown)
        assertEquals(setOf("GPS.LATITUDE"), ImportNaming.unknownIn("x\$(GPS.LATITUDE)\$(YEAR)"))
        assertTrue(ImportNaming.unknownIn(ImportParams.DEFAULT_FILM_ROLL_PATTERN).isEmpty())
        assertTrue(ImportNaming.unknownIn(ImportParams.DEFAULT_FILE_PATTERN).isEmpty())
        assertEquals("text without variables is kept, an unclosed one too", "plain \$(YEAR", x("plain \$(YEAR"))
    }

    @Test fun `film roll folders are plain folder names inside the copy folder`() {
        assertEquals("20261206_wedding", ImportNaming.rollFolder(ImportParams.DEFAULT_FILM_ROLL_PATTERN, ctx()))
        assertEquals("2026/12/trip", ImportNaming.rollFolder("\$(YEAR)/\$(MONTH)/trip", ctx()))
        assertEquals("a pattern cannot leave the copy folder", "x/y", ImportNaming.rollFolder("../../x/./y", ctx()))
        assertEquals("a_b", ImportNaming.rollFolder("a:b", ctx()))
        assertEquals("nothing left: a name of its own", ImportParams.DEFAULT_JOB, ImportNaming.rollFolder("", ctx()))
        assertEquals("hidden folders are not read by the library", "hidden", ImportNaming.rollFolder(".hidden", ctx()))
    }

    @Test fun `file names, kept or by the pattern, and what is done when a name is taken`() {
        val keep = ImportParams(keepOriginalName = true)
        assertEquals("IMG_0042.CR2", ImportNaming.fileName(keep, ctx(), 0))
        assertEquals("IMG_0042_2.CR2", ImportNaming.fileName(keep, ctx(), 1))
        val pat = ImportParams(keepOriginalName = false)
        assertEquals("20261206_0001.CR2", ImportNaming.fileName(pat, ctx(), 0))
        assertEquals("a pattern without \$(CONFLICT): the next number after the name", "20261206_0001_2.CR2", ImportNaming.fileName(pat, ctx(), 1))
        val withC = pat.copy(filePattern = "\$(FILE_NAME)\$(CONFLICT).\$(FILE_EXTENSION)")
        assertEquals("IMG_0042.CR2", ImportNaming.fileName(withC, ctx(), 0))
        assertEquals("IMG_004201.CR2", ImportNaming.fileName(withC, ctx(), 1))
        assertEquals("darktable needs the extension: the original's is added", "x_0001.CR2", ImportNaming.fileName(pat.copy(filePattern = "x_\$(SEQUENCE)"), ctx(), 0))
        assertEquals("a pattern that gives nothing keeps the name", "IMG_0042.CR2", ImportNaming.fileName(pat.copy(filePattern = ""), ctx(), 0))
        assertEquals("no slash in a file name", "a_b.CR2", ImportNaming.fileName(pat.copy(filePattern = "a/b.CR2"), ctx(), 0))
    }

    @Test fun `the override date replaces today and is read as written`() {
        val p = ImportParams(overrideDate = true, overrideDateText = "2020-02-29 23:59:58")
        assertEquals(LocalDateTime.of(2020, 2, 29, 23, 59, 58), ImportNaming.today(p, t))
        assertEquals(t, ImportNaming.today(p.copy(overrideDate = false), t))
        assertEquals(LocalDateTime.of(2020, 2, 29, 0, 0), ImportNaming.parseDate("2020:02:29"))
        assertEquals(LocalDateTime.of(2020, 2, 29, 23, 59, 58), ImportNaming.parseDate("2020:02:29 23:59:58"))
        assertEquals(LocalDateTime.of(2020, 2, 29, 23, 59, 0), ImportNaming.parseDate("2020-02-29T23:59"))
        assertNull(ImportNaming.parseDate("2021-02-30"))
        assertNull(ImportNaming.parseDate("yesterday"))
        assertNotNull(p.copy(overrideDateText = "x").problem())
        assertNull(p.problem())
        assertNull("a bad date does not matter while the override is off", p.copy(overrideDate = false, overrideDateText = "x").problem())
        assertEquals("the override reaches the film roll name", "20200229_wedding",
            ImportNaming.rollFolder(ImportParams.DEFAULT_FILM_ROLL_PATTERN, ctx().copy(now = ImportNaming.today(p, t))))
    }

    @Test fun `tags are split at commas, and darktable's own tags are refused`() {
        assertEquals(listOf("a", "b|c", "d"), ImportParams(tags = " a, b|c ;a, d,, ").tagList())
        assertNull(ImportParams(applyMetadata = true, tags = "a").problem())
        assertNotNull(ImportParams(applyMetadata = true, tags = "darktable|format|raw").problem())
        assertNotNull(ImportParams(initialRating = 6).problem())
    }
}
