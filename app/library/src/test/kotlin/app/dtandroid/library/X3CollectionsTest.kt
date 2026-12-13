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
import java.time.LocalDateTime

/**
 * Brief X3: desktop's rule text (ranges, comparisons, dates, text patterns), the new collection properties, the new filter
 * rules, the new sort keys (version, shuffle, custom sort and its drag and drop), and the sidecar and index fields under them.
 */
class X3CollectionsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val db = JdbcSql()
    @After fun close() = db.close()

    private fun img(name: String, id: Long = 0, version: Int = 0) = LibraryImage(
        id = id, path = "/p/$name", version = version, xmpPath = "/p/$name.xmp", folder = "/p", fileName = name, format = "cr2", size = 1, fileMtime = 1,
    )

    private fun names(l: List<LibraryImage>) = l.map { it.fileName + if (it.version > 0) "#${it.version}" else "" }

    // ------------------------------------------------------------------ rule text

    @Test fun numberQueryAsDesktop() {
        assertEquals(NumberQuery.Between(100.0, 400.0), NumberQuery.parse("[100;400]"))
        assertEquals(NumberQuery.Between(100.0, 400.0), NumberQuery.parse(" [ 400 ; 100 ] "))
        assertEquals(NumberQuery.Compare(">=", 2.8), NumberQuery.parse(">=2.8"))
        assertEquals(NumberQuery.Compare("<>", 50.0), NumberQuery.parse("<> 50"))
        assertEquals(NumberQuery.Compare("<", 1.0 / 250), NumberQuery.parse("<1/250"))
        assertEquals(NumberQuery.Exact(2.0), NumberQuery.parse("2\""))
        assertEquals(NumberQuery.Exact(2.8), NumberQuery.parse("f/2.8"))
        assertEquals(NumberQuery.Exact(50.0), NumberQuery.parse("50 mm"))
        assertEquals(NumberQuery.Exact(-0.7), NumberQuery.parse("-0.70 EV"))
        assertEquals(NumberQuery.Between(1.0 / 1000, 1.0 / 60), NumberQuery.parse("[1/1000;1/60]"))
        assertNull(NumberQuery.parse("abc"))
        assertNull(NumberQuery.parse("[1;]"))
        assertEquals("[2.8;8.0]", NumberQuery.rangeText(2.8, 8.0) { NumberRules.text(CollectionKind.APERTURE, it) })
        assertEquals("400", NumberQuery.rangeText(400.0, 400.0) { NumberRules.text(CollectionKind.ISO, it) })
    }

    @Test fun numberRulesRoundAsDesktop() {
        val ap = CollectionKind.APERTURE
        assertTrue(NumberRules.matches(ap, NumberQuery.parse("2.8")!!, 2.83))
        assertTrue(NumberRules.matches(ap, NumberQuery.parse("[2.8;8]")!!, 7.96))
        assertFalse(NumberRules.matches(ap, NumberQuery.parse("[2.8;8]")!!, 9.0))
        // focal length: one value compares whole mm
        assertTrue(NumberRules.matches(CollectionKind.FOCAL_LENGTH, NumberQuery.parse("50")!!, 50.7))
        // exposure: 1/250 as the value list writes it
        assertTrue(NumberRules.matches(CollectionKind.EXPOSURE, NumberQuery.parse("1/250")!!, 0.004))
        assertTrue(NumberRules.matches(CollectionKind.EXPOSURE, NumberQuery.parse("1/320")!!, 1.0 / 320))
        assertTrue(NumberRules.matches(CollectionKind.EXPOSURE, NumberQuery.parse("2\"")!!, 2.0))
        assertTrue(NumberRules.matches(CollectionKind.EXPOSURE, NumberQuery.parse(">=1/60")!!, 0.5))
        assertTrue(NumberRules.matches(CollectionKind.EXPOSURE_BIAS, NumberQuery.parse("-0.7")!!, -0.6999))
        assertTrue(NumberRules.matches(CollectionKind.ASPECT_RATIO, NumberQuery.parse("1.5")!!, 1.4999))
        assertEquals("1/250", NumberRules.text(CollectionKind.EXPOSURE, 0.004))
        assertEquals("2.5\"", NumberRules.text(CollectionKind.EXPOSURE, 2.5))
        assertEquals("-0.70", NumberRules.text(CollectionKind.EXPOSURE_BIAS, -0.7))
        assertEquals("1.50", NumberRules.text(CollectionKind.ASPECT_RATIO, 1.5))
    }

    @Test fun dateQueryAsDesktop() {
        val now = LocalDateTime.of(2026, 12, 13, 12, 0, 0)
        fun m(q: String, s: String) = DateQuery.parse(q, now)!!.matches(s)
        assertEquals("2024:02:29 23:59:59", DateQuery.upper("2024:02"))
        assertEquals("2024:01:01 00:00:00", DateQuery.lower("2024"))
        assertTrue(m("2024:05", "2024:05:18 10:00:00"))
        assertFalse(m("2024:05", "2024:06:01 00:00:00"))
        assertTrue(m("[2024:01;2024:06]", "2024:06:30 23:00:00"))
        assertFalse(m("[2024:01;2024:06]", "2024:07:01 00:00:00"))
        assertTrue(m(">=2024:03", "2024:03:01 00:00:00"))
        assertFalse(m(">2024:03", "2024:03:31 10:00:00"))
        assertTrue(m("<2024", "2023:12:31 23:59:59"))
        assertTrue(m("<=2024:03:01", "2024:03:01 23:00:00"))
        assertTrue(m("<>2024", "2025:01:01 00:00:00"))
        assertFalse(m("<>2024", "2024:05:01 00:00:00"))
        // the last 7 days, and a span after a start
        assertTrue(m("[-0000:00:07;now]", "2026:12:07 12:00:00"))
        assertFalse(m("[-0000:00:07;now]", "2026:12:06 11:59:59"))
        assertTrue(m("[2026:01:01;+0000:01]", "2026:01:31 00:00:00"))
        assertFalse(m("[2026:01:01;+0000:01]", "2026:02:01 00:00:01"))
        // EXIF and ISO separators
        assertTrue(m("2024:05:18", "2024-05-18T10:00:00"))
        assertNull(DateQuery.parse("yesterday", now))
    }

    @Test fun textPatternsAsDesktop() {
        assertEquals(listOf("\"a,b\"", "c"), TextPattern.split("\"a,b\",c"))
        assertTrue(TextPattern.matches("fuji", listOf("FUJIFILM X-T3")))
        assertTrue(TextPattern.matches("canon,fuji", listOf("Fujifilm")))
        assertFalse(TextPattern.matches("\"Fuji\"", listOf("Fujifilm")))
        assertTrue(TextPattern.matches("\"Fuji%\"", listOf("Fujifilm")))
        assertTrue(TextPattern.matches("unnamed", emptyList()))
        assertFalse(TextPattern.matches("unnamed", listOf("x")))
        assertEquals("\"a, b\"", TextPattern.exact("a, b"))
        assertEquals("ab", TextPattern.exact("ab"))
    }

    // ------------------------------------------------------------------ the new properties

    private val p1 = img("1.cr2", id = 1).copy(latitude = 45.1, longitude = 9.2, creator = "Ann", publisher = "Pub", rights = "CC BY", notes = "keep",
        versionName = "bw", whiteBalance = "Auto", flash = "Fired", exposureProgram = "Aperture priority", meteringMode = "Spot", exposureBias = -0.7,
        width = 6000, height = 4000, modules = listOf("exposure", "colorbalancergb"), historyState = CollectionKind.HISTORY_ALTERED, moduleOrder = 4,
        exportTime = ms(2025, 3, 2), aperture = 2.8, iso = 400, exposureTime = 0.004, focalLength = 35.0, edited = true)
    private val p2 = img("2.cr2", id = 2).copy(whiteBalance = "Manual", meteringMode = "Average", exposureBias = 0.3, width = 4000, height = 6000,
        historyState = CollectionKind.HISTORY_AUTO, moduleOrder = 0, printTime = ms(2024, 8, 1), aperture = 8.0, iso = 1600, exposureTime = 1.0 / 60, focalLength = 85.0)
    private val p3 = img("3.cr2", id = 3)
    private val all = listOf(p1, p2, p3)

    private fun ms(y: Int, m: Int, d: Int) = LocalDateTime.of(y, m, d, 12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun shown(k: CollectionKind, v: String) = names(all.filter { CollectionRule(k, v).matches(it) })

    @Test fun everyNewProperty() {
        assertEquals(listOf("1.cr2"), shown(CollectionKind.GEOTAGGING, "tagged"))
        assertEquals(listOf("2.cr2", "3.cr2"), shown(CollectionKind.GEOTAGGING, "not tagged"))
        assertEquals(listOf("1.cr2"), shown(CollectionKind.CREATOR, "ann"))
        assertEquals(listOf("1.cr2"), shown(CollectionKind.PUBLISHER, "Pub"))
        assertEquals(listOf("1.cr2"), shown(CollectionKind.RIGHTS, "CC%"))
        assertEquals(listOf("1.cr2"), shown(CollectionKind.NOTES, ""))
        assertEquals(listOf("2.cr2", "3.cr2"), shown(CollectionKind.VERSION_NAME, "unnamed"))
        assertEquals(listOf("2.cr2"), shown(CollectionKind.WHITE_BALANCE, "manual"))
        assertEquals(listOf("1.cr2"), shown(CollectionKind.FLASH, "Fired"))
        assertEquals(listOf("1.cr2"), shown(CollectionKind.EXPOSURE_PROGRAM, "aperture"))
        assertEquals(listOf("1.cr2", "2.cr2"), shown(CollectionKind.METERING_MODE, "spot,average"))
        assertEquals(listOf("1.cr2"), shown(CollectionKind.EXPOSURE_BIAS, "<0"))
        assertEquals(listOf("1.cr2", "2.cr2"), shown(CollectionKind.EXPOSURE_BIAS, "[-1;1]"))
        assertEquals(listOf("1.cr2"), shown(CollectionKind.ASPECT_RATIO, ">1"))
        assertEquals(listOf("2.cr2"), shown(CollectionKind.ASPECT_RATIO, "0.67"))
        assertEquals(listOf("2.cr2", "3.cr2"), shown(CollectionKind.IMAGE_ID, "[2;3]"))
        assertEquals(listOf("1.cr2"), shown(CollectionKind.MODULE, "colorbalancergb"))
        assertEquals(listOf("1.cr2"), shown(CollectionKind.MODULE, "color%"))
        assertEquals(listOf("1.cr2"), shown(CollectionKind.MODULE_ORDER, "v5.0 RAW"))
        assertEquals(listOf("2.cr2"), shown(CollectionKind.MODULE_ORDER, "$0"))
        assertEquals(listOf("3.cr2"), shown(CollectionKind.MODULE_ORDER, "none"))
        assertEquals(listOf("1.cr2"), shown(CollectionKind.HISTORY, "altered"))
        assertEquals(listOf("2.cr2"), shown(CollectionKind.HISTORY, "auto applied"))
        assertEquals(listOf("2.cr2"), shown(CollectionKind.HISTORY, "\$AUTO_APPLIED"))
        assertEquals(listOf("3.cr2"), shown(CollectionKind.HISTORY, "basic"))
        assertEquals(listOf("1.cr2"), shown(CollectionKind.EXPORT_TIME, "2025:03"))
        assertEquals(listOf("2.cr2"), shown(CollectionKind.PRINT_TIME, "[2024:01;2024:12]"))
        assertEquals(listOf("1.cr2", "2.cr2"), shown(CollectionKind.ISO, "[100;1600]"))
        assertEquals(listOf("2.cr2"), shown(CollectionKind.ISO, ">400"))
        assertEquals(listOf("1.cr2"), shown(CollectionKind.APERTURE, "f/2.8"))
        assertEquals(listOf("2.cr2"), shown(CollectionKind.EXPOSURE, "1/60"))
        assertEquals(listOf("1.cr2", "2.cr2"), shown(CollectionKind.FOCAL_LENGTH, "[24;85]"))
        // the value list's own text matches its photo again (every property, every photo)
        for (k in CollectionKind.entries) for (p in all) for (v in k.valuesOf(p))
            assertTrue("$k '$v' matches ${p.fileName}", CollectionRule(k, if (k.isText) TextPattern.exact(v) else v).matches(p))
        // a date range on the capture date
        val d = img("d.cr2").copy(dateTaken = "2024:05:18 10:00:00")
        assertTrue(CollectionRule(CollectionKind.DATE_TAKEN, "[2024:05:01;2024:05:31]").matches(d))
        assertTrue(CollectionRule(CollectionKind.DATE_TAKEN, "2024:05").matches(d))
        assertFalse(CollectionRule(CollectionKind.DATE_TAKEN, "2024:06").matches(d))
    }

    @Test fun savedCollectionsKeepTheirKeys() {
        // keys are stored: the old ones did not change, the new ones are distinct
        assertEquals(CollectionKind.entries.size, CollectionKind.entries.map { it.key }.toSet().size)
        assertEquals(SortKey.entries.size, SortKey.entries.map { it.key }.toSet().size)
        assertEquals(FilterProp.entries.size, FilterProp.entries.map { it.key }.toSet().size)
        for ((k, key) in listOf(CollectionKind.FOLDER to "folder", CollectionKind.DATE_TAKEN to "date", CollectionKind.HISTORY to "history",
            CollectionKind.ISO to "iso")) assertEquals(key, k.key)
    }

    @Test fun newFilterRules() {
        fun pass(r: FilterRule) = names(all.filter { r.matches(it) })
        assertEquals(listOf("1.cr2", "2.cr2"), pass(FilterRule(FilterProp.APERTURE, value = "[2.8;8.0]")))
        assertEquals(listOf("1.cr2"), pass(FilterRule(FilterProp.EXPOSURE, value = "[1/1000;1/125]")))
        assertEquals(listOf("2.cr2"), pass(FilterRule(FilterProp.FOCAL_LENGTH, value = "[50;200]")))
        assertEquals(listOf("2.cr2"), pass(FilterRule(FilterProp.EXPOSURE_BIAS, value = "[0;1]")))
        // ISO: one value (saved before X3) and a range
        assertEquals(listOf("1.cr2"), pass(FilterRule(FilterProp.ISO, value = "400")))
        assertEquals(listOf("1.cr2", "2.cr2"), pass(FilterRule(FilterProp.ISO, value = "[400;1600]")))
        assertEquals(listOf("2.cr2"), pass(FilterRule(FilterProp.HISTORY, value = CollectionKind.HISTORY_AUTO)))
        assertEquals(listOf("1.cr2"), pass(FilterRule(FilterProp.MODULE, value = "exposure")))
        assertEquals(listOf("1.cr2"), pass(FilterRule(FilterProp.MODULE_ORDER, value = "v5.0 RAW")))
        assertEquals(listOf("1.cr2", "2.cr2", "3.cr2"), pass(FilterRule(FilterProp.GROUPING, value = CollectionKind.GROUP_ORIGINAL)))
        // off or empty: every photo
        assertEquals(3, pass(FilterRule(FilterProp.APERTURE, on = false, value = "[1;2]")).size)
        assertEquals(3, pass(FilterRule(FilterProp.APERTURE)).size)
        for (p in FilterProp.entries) assertTrue("$p has a property or its own matcher", p.kind != null || p in
            setOf(FilterProp.RATING, FilterProp.COLOR_LABEL, FilterProp.FILE_TYPE, FilterProp.TEXT))
    }

    // ------------------------------------------------------------------ sort

    @Test fun versionShuffleAndCustomSort() {
        val rows = listOf(img("a.cr2", 1, 2), img("a.cr2", 2, 0), img("b.cr2", 3, 1))
        assertEquals(listOf("a.cr2", "b.cr2#1", "a.cr2#2"), names(Sort(listOf(SortLevel(SortKey.VERSION))).apply(rows)))
        assertEquals(listOf("a.cr2#2", "b.cr2#1", "a.cr2"), names(Sort(listOf(SortLevel(SortKey.VERSION, true))).apply(rows)))
        // shuffle: the same seed gives the same order whatever the input order; another seed another one (for 20 photos)
        val many = (1..20).map { img("$it.cr2", it.toLong()) }
        val s1 = Sort(listOf(SortLevel(SortKey.SHUFFLE)), seed = 1)
        assertEquals(names(s1.apply(many)), names(s1.apply(many.reversed())))
        assertNotEquals(names(s1.apply(many)), names(s1.copy(seed = 2).apply(many)))
        assertNotEquals(names(many), names(s1.apply(many)))
        // desktop: nothing after shuffle counts
        assertEquals(names(s1.apply(many)), names(s1.copy(levels = listOf(SortLevel(SortKey.SHUFFLE), SortLevel(SortKey.FILENAME))).apply(many)))
        // custom sort: a never moved photo stands at its id
        val c = Sort(listOf(SortLevel(SortKey.CUSTOM)))
        assertTrue(c.isCustom)
        assertEquals(listOf("1.cr2", "2.cr2", "3.cr2"), names(c.apply(many.take(3).reversed())))
    }

    @Test fun dragAndDropInCustomSort() {
        val rows = (1..5).map { img("$it.cr2", it.toLong()) }
        val key: (LibraryImage) -> String = { it.fileName }
        val c = Sort(listOf(SortLevel(SortKey.CUSTOM)))
        fun move(list: List<LibraryImage>, moving: Set<String>, before: String?): List<LibraryImage> {
            val pos = Sort.moveBefore(list, moving, before, key)
            return c.apply(list.map { r -> pos[r.id]?.let { r.copy(position = it) } ?: r })
        }
        // 5 before 2
        val a = move(rows, setOf("5.cr2"), "2.cr2")
        assertEquals(listOf("1.cr2", "5.cr2", "2.cr2", "3.cr2", "4.cr2"), names(a))
        // two photos (in their shown order) to the end
        val b = move(a, setOf("2.cr2", "1.cr2"), null)
        assertEquals(listOf("5.cr2", "3.cr2", "4.cr2", "1.cr2", "2.cr2"), names(b))
        // dropped on a photo: before it when dragged backwards, after it when dragged forwards
        val keys = listOf("a", "b", "c", "d")
        assertEquals("b", Sort.dropBefore(keys, setOf("d"), "b"))
        assertEquals("d", Sort.dropBefore(keys, setOf("a"), "c"))
        assertNull(Sort.dropBefore(keys, setOf("a"), "d"))
        assertNull(Sort.dropBefore(keys, setOf("a", "d"), "c"))
        assertEquals("c", Sort.dropBefore(keys, setOf("c"), "c"))
        // onto itself: nothing
        assertTrue(Sort.moveBefore(b, setOf("3.cr2"), "3.cr2", key).isEmpty())
        // a photo outside the shown list keeps its place between them: 3 stays between 1 and 4 when only 1, 4, 5 are shown and move
        val shown = listOf(rows[0], rows[3], rows[4])
        val pos = Sort.moveBefore(shown, setOf("5.cr2"), "1.cr2", key)
        val after = c.apply(rows.map { r -> pos[r.id]?.let { r.copy(position = it) } ?: r })
        assertEquals(listOf("5.cr2", "2.cr2", "3.cr2", "1.cr2", "4.cr2"), names(after))
    }

    // ------------------------------------------------------------------ sidecar, EXIF words, index

    @Test fun sidecarFields() {
        val xmp = """<?xml version="1.0"?>
<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
 <rdf:Description xmlns:darktable="http://darktable.sf.net/" xmlns:exif="http://ns.adobe.com/exif/1.0/" xmlns:dc="http://purl.org/dc/elements/1.1/"
   darktable:xmp_version="6" darktable:history_end="3" darktable:iop_order_version="4"
   darktable:history_basic_hash="aa" darktable:history_auto_hash="bb" darktable:history_current_hash="bb"
   darktable:export_timestamp="63868608000000000" darktable:print_timestamp="0" darktable:version_name="bw"
   exif:GPSLatitude="45,30.6N" exif:GPSLongitude="9,12.0W">
  <dc:creator><rdf:Seq><rdf:li>Ann</rdf:li></rdf:Seq></dc:creator>
  <darktable:history><rdf:Seq>
   <rdf:li darktable:num="0" darktable:operation="exposure" darktable:enabled="1"/>
   <rdf:li darktable:num="1" darktable:operation="vignette" darktable:enabled="0"/>
   <rdf:li darktable:num="2"><darktable:operation>sharpen</darktable:operation><darktable:enabled>1</darktable:enabled></rdf:li>
  </rdf:Seq></darktable:history>
 </rdf:Description></rdf:RDF></x:xmpmeta>"""
        val x = XmpReader.read(xmp.toByteArray())!!
        assertEquals(listOf("exposure", "sharpen"), x.modules)
        assertEquals(CollectionKind.HISTORY_AUTO, x.historyState)
        assertEquals(4, x.moduleOrder)
        assertEquals("bw", x.versionName)
        assertEquals("Ann", x.creator)
        assertEquals(45.51, x.latitude!!, 1e-9)
        assertEquals(-9.2, x.longitude!!, 1e-9)
        // 63868608000 s after 0001-01-01 is 2024-12-01 00:00 UTC
        assertEquals(java.time.Instant.parse("2024-12-01T00:00:00Z").toEpochMilli(), x.exportTime)
        assertEquals(0L, x.printTime)
        assertEquals(1_700_000_000_000L, DtTimestamps.toMs(1_700_000_000L, 5))
        // no hashes (written before darktable 3.0): altered when edited
        assertEquals(CollectionKind.HISTORY_ALTERED, XmpInfo(historyItems = 2).historyState)
        assertEquals(CollectionKind.HISTORY_BASIC, XmpInfo().historyState)
        assertEquals(CollectionKind.HISTORY_BASIC, XmpInfo(historyItems = 2, basicHash = "a", currentHash = "a").historyState)
    }

    @Test fun exifWordsAsExiv2() {
        assertNull(ExifWords.flash(0))
        assertEquals("Fired", ExifWords.flash(1))
        assertEquals("No, compulsory", ExifWords.flash(0x10))
        assertEquals("(99)", ExifWords.flash(99))
        assertEquals("Aperture priority", ExifWords.exposureProgram(3))
        assertNull(ExifWords.exposureProgram(0))
        assertEquals("Center weighted average", ExifWords.meteringMode(2))
        assertEquals("Manual", ExifWords.whiteBalance(1))
        assertEquals(listOf("custom", "legacy", "v3.0 RAW", "v3.0 JPEG", "v5.0 RAW", "v5.0 JPEG"), ModuleOrders.NAMES)
    }

    @Test fun indexKeepsTheNewFieldsAndPositions() {
        val index = LibraryIndex(db)
        index.put(p1.copy(id = 0))
        val back = index.all().single()
        val expect = p1.copy(id = back.id, xmpMtime = back.xmpMtime, added = back.added)
        assertEquals(expect, back)
        index.setPositions(mapOf(back.id to 77L))
        assertEquals(77L, index.all().single().position)
        // put (a scan) never resets the position
        index.put(back.copy(rating = 3))
        assertEquals(77L, index.all().single().position)
        assertEquals(back.id shl 32, back.sortPosition)
    }

    @Test fun indexBeforeX3IsReadAgainOnce() {
        // an index made by P9d (no X3 columns)
        db.exec("""CREATE TABLE images (id INTEGER PRIMARY KEY AUTOINCREMENT, path TEXT NOT NULL, version INTEGER NOT NULL, xmp_path TEXT NOT NULL,
            folder TEXT NOT NULL, file_name TEXT NOT NULL, format TEXT NOT NULL, size INTEGER NOT NULL, file_mtime INTEGER NOT NULL, xmp_mtime INTEGER NOT NULL,
            date_taken TEXT, camera TEXT, lens TEXT, focal_length REAL, aperture REAL, exposure_time REAL, iso INTEGER, width INTEGER, height INTEGER,
            rating INTEGER NOT NULL DEFAULT 0, color_labels INTEGER NOT NULL DEFAULT 0, tags TEXT NOT NULL DEFAULT '', title TEXT, description TEXT,
            edited INTEGER NOT NULL DEFAULT 0, source TEXT NOT NULL, added INTEGER NOT NULL, exif_read INTEGER NOT NULL DEFAULT 0, nas_folder TEXT,
            UNIQUE(path, version))""")
        val dir = tmp.newFolder("photos")
        val f = File(dir, "a.cr2").apply { writeBytes(ByteArray(10)) }
        db.exec("INSERT INTO images (path, version, xmp_path, folder, file_name, format, size, file_mtime, xmp_mtime, camera, source, added, exif_read) " +
            "VALUES (?, 0, ?, ?, 'a.cr2', 'cr2', 10, ?, 0, 'From engine', 'folder', 5, 1)", listOf(f.path, f.path + ".xmp", dir.path, f.lastModified()))
        val index = LibraryIndex(db)
        index.addFolder(dir.path)
        val row = index.all().single()
        assertFalse("read again", row.exifRead)
        // the reader cannot read the file: what the engine filled in stays; flash comes from a reader that can
        val r = LibraryScanner(index, { null }).scan(dir, PhotoSourceKind.Folder)
        assertEquals(1, r.updated)
        assertEquals("From engine", index.all().single().camera)
        File(dir, "b.cr2").writeBytes(ByteArray(3))
        LibraryScanner(index, { ExifData(camera = "X", flash = 1, meteringMode = 3, exposureBias = -1.0, latitude = 1.0, longitude = 2.0) })
            .scan(dir, PhotoSourceKind.Folder)
        val b = index.all().first { it.fileName == "b.cr2" }
        assertEquals("Fired", b.flash)
        assertEquals("Spot", b.meteringMode)
        assertEquals(-1.0, b.exposureBias!!, 0.0)
        assertEquals(CollectionKind.GEO_TAGGED, CollectionKind.GEOTAGGING.valuesOf(b).single())
        assertEquals(CollectionKind.HISTORY_BASIC, b.historyState)
    }
}
