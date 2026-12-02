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

/**
 * Brief P8f: collection rule modes (and / or / except), the new collection properties, collections saved before P8f,
 * the filter rules (rating range, labels, file type, text, ...), the raw classification and "ignore non-raw files".
 */
class P8fLighttableTest {
    @get:Rule val tmp = TemporaryFolder()
    private val db = JdbcSql()
    @After fun close() = db.close()

    private fun img(
        name: String, folder: String = "/p/a", rating: Int = 0, labels: Int = 0, date: String? = null, camera: String? = null,
        lens: String? = null, tags: List<String> = emptyList(), title: String? = null, edited: Boolean = false, version: Int = 0,
        iso: Int? = null, aperture: Double? = null, added: Long = 0,
    ) = LibraryImage(
        path = "$folder/$name", version = version, xmpPath = "$folder/$name.xmp", folder = folder, fileName = name,
        format = name.substringAfterLast('.').lowercase(), size = 1, fileMtime = 1, dateTaken = date, camera = camera, lens = lens,
        rating = rating, colorLabels = labels, tags = tags, title = title, edited = edited, iso = iso, aperture = aperture, added = added,
    )

    private val rows = listOf(
        img("1.cr2", folder = "/p/trip", camera = "Canon", rating = 3, labels = 0b1, date = "2024:05:18 10:00:00", tags = listOf("places|harbour"), edited = true, iso = 100),
        img("2.raf", folder = "/p/trip/day2", camera = "Fuji", rating = 1, date = "2024:06:01 09:00:00", title = "boats", iso = 400, aperture = 2.8),
        img("3.jpg", folder = "/p/other", camera = "Fuji", rating = -1, labels = 0b100, date = "2023:05:18 10:00:00"),
        img("4.cr2", folder = "/p/trips", camera = "Canon", rating = 5),
        img("4.cr2", folder = "/p/trips", camera = "Canon", rating = 2, version = 1),
    )

    private fun names(l: List<LibraryImage>) = l.map { it.fileName + if (it.version > 0) "#${it.version}" else "" }
    private fun shown(c: Collection) = names(rows.filter { c.matches(it) })
    private fun shown(f: Filters) = names(rows.filter { f.matches(it) })

    @Test
    fun ruleModesAndOrExcept() {
        val fuji = CollectionRule(CollectionKind.CAMERA, "Fuji")
        val trip = CollectionRule(CollectionKind.FOLDER, "/p/trip")
        assertEquals(listOf("2.raf"), shown(Collection(fuji, listOf(trip.copy(mode = RuleMode.AND)))))
        assertEquals(listOf("1.cr2", "2.raf", "3.jpg"), shown(Collection(fuji, listOf(trip.copy(mode = RuleMode.OR)))))
        assertEquals(listOf("3.jpg"), shown(Collection(fuji, listOf(trip.copy(mode = RuleMode.EXCEPT)))))
        // top down, as desktop: (Fuji or trip) except rejected
        val third = CollectionRule(CollectionKind.RATING, "-1", RuleMode.EXCEPT)
        assertEquals(listOf("1.cr2", "2.raf"), shown(Collection(fuji, listOf(trip.copy(mode = RuleMode.OR), third))))
        // the first rule's mode is not used
        assertEquals(shown(Collection(fuji)), shown(Collection(fuji.copy(mode = RuleMode.EXCEPT))))
        // up to 10 rules, as desktop
        Collection(trip, List(Collection.MAX_NARROW) { fuji })
        assertTrue(runCatching { Collection(trip, List(Collection.MAX_NARROW + 1) { fuji }) }.isFailure)
        assertEquals("camera Fuji · or folder trip · except rating -1", Collection(fuji, listOf(trip.copy(mode = RuleMode.OR), third)).describe())
    }

    @Test
    fun newProperties() {
        fun c(k: CollectionKind, v: String) = shown(Collection(CollectionRule(k, v)))
        assertEquals(listOf("1.cr2"), c(CollectionKind.FILM_ROLL, "/p/trip"))     // the folder only, not below it
        assertEquals(listOf("4.cr2", "4.cr2#1"), c(CollectionKind.FILENAME, "4.CR2"))
        assertEquals(listOf("1.cr2", "4.cr2", "4.cr2#1"), c(CollectionKind.FILENAME, "%.cr2"))
        assertEquals(listOf("2.raf"), c(CollectionKind.TITLE, "boats"))
        assertEquals(listOf("2.raf"), c(CollectionKind.TITLE, ""))
        assertEquals(listOf("1.cr2"), c(CollectionKind.HISTORY, CollectionKind.HISTORY_ALTERED))
        assertEquals(listOf("4.cr2#1"), c(CollectionKind.GROUPING, CollectionKind.GROUP_DUPLICATE))
        assertEquals(listOf("2.raf"), c(CollectionKind.ISO, "400"))
        assertEquals(listOf("2.raf"), c(CollectionKind.APERTURE, "f/2.8"))
        assertEquals(listOf("f/2.8"), CollectionKind.APERTURE.valuesOf(rows[1]))
        val day = CollectionKind.dayOf(1_700_000_000_000)!!
        val imported = img("5.cr2", added = 1_700_000_000_000)
        assertTrue(CollectionRule(CollectionKind.IMPORT_DATE, day.take(7)).matches(imported))
        assertFalse(CollectionRule(CollectionKind.IMPORT_DATE, "1999").matches(imported))
        assertNull(CollectionKind.dayOf(0))
        // every property is in one of desktop's groups, keys are unique
        assertEquals(CollectionKind.entries.size, CollectionKind.entries.map { it.key }.toSet().size)
    }

    @Test
    fun collectionsSavedBeforeP8fStillLoad() {
        // P8a-2 stored [{"kind": .., "value": ..}] without a mode: every rule after the first narrowed down (and)
        val old = Collection.fromSaved(listOf(Triple("camera", "Fuji", null), Triple("folder", "/p/trip", null)))!!
        assertEquals(CollectionKind.CAMERA, old.rule.kind)
        assertEquals(RuleMode.AND, old.narrow.single().mode)
        assertEquals(listOf("2.raf"), shown(old))
        // unknown kinds are dropped, a known mode is read, nothing left: null
        val mixed = Collection.fromSaved(listOf(Triple("nope", "x", null), Triple("camera", "Fuji", null), Triple("rating", "-1", "except")))!!
        assertEquals(RuleMode.EXCEPT, mixed.narrow.single().mode)
        assertEquals(listOf("2.raf"), shown(mixed))
        assertNull(Collection.fromSaved(listOf(Triple(null, "x", "and"))))
        // more rules than desktop allows: the first ten
        assertEquals(Collection.MAX_NARROW, Collection.fromSaved(List(15) { Triple("camera", "Fuji", "or") })!!.narrow.size)
    }

    @Test
    fun dateTreeYearMonthDay() {
        val t = dateTree(listOf("2023:05:18" to 1, "2024:05:18" to 2, "2024:05:20" to 1, "2024:06:01" to 3, "bad" to 9))
        assertEquals(listOf("2023", "2024"), t.map { it.value })
        assertEquals(6, t[1].count)
        assertEquals(listOf("2024:05", "2024:06"), t[1].children.map { it.value })
        assertEquals(listOf("18", "20"), t[1].children[0].children.map { it.label })
        assertEquals(3, t[1].children[0].count)
    }

    @Test
    fun ratingRangeAndPresets() {
        assertEquals(RatingFilter.AllExceptRejected, RatingFilter.of(0, 5))
        assertEquals(RatingFilter.All, RatingFilter.of(5, -1))
        assertEquals(RatingFilter.AtLeast(2), RatingFilter.of(2, 5))
        assertEquals(RatingFilter.Range(2, 3), RatingFilter.of(3, 2))
        assertEquals("★2 – ★3", RatingFilter.Range(2, 3).label)
        assertEquals(listOf("4.cr2#1"), shown(Filters(listOf(FilterRule(FilterProp.RATING, min = 2, max = 2)))))
        assertEquals(listOf("3.jpg"), shown(Filters(RatingFilter.RejectedOnly)))
        // default: all except rejected, as desktop
        assertEquals(RatingFilter.AllExceptRejected, Filters().rating)
        assertEquals(Filters(), Filters(RatingFilter.AllExceptRejected))
        // a rule switched off lets everything through; no rating rule = all
        assertEquals(rows.size, shown(Filters(listOf(FilterRule(FilterProp.RATING, on = false, min = 5, max = 5)))).size)
        assertEquals(RatingFilter.All, Filters(emptyList()).rating)
        assertEquals(RatingFilter.AtLeast(4), Filters(emptyList()).withRating(RatingFilter.AtLeast(4)).rating)
    }

    @Test
    fun otherFilterRules() {
        fun f(vararg r: FilterRule) = shown(Filters(listOf(FilterRule(FilterProp.RATING)) + r))
        assertEquals(listOf("1.cr2", "3.jpg"), f(FilterRule(FilterProp.COLOR_LABEL, labels = 0b101)))
        assertEquals(emptyList<String>(), f(FilterRule(FilterProp.COLOR_LABEL, labels = 0b101, allLabels = true)))
        assertEquals(listOf("3.jpg"), f(FilterRule(FilterProp.FILE_TYPE, value = FilterRule.FILE_NON_RAW)))
        assertEquals(listOf("1.cr2", "2.raf", "4.cr2", "4.cr2#1"), f(FilterRule(FilterProp.FILE_TYPE, value = FilterRule.FILE_RAW)))
        assertEquals(listOf("2.raf"), f(FilterRule(FilterProp.FILE_TYPE, value = "RAF")))
        assertEquals(listOf("1.cr2"), f(FilterRule(FilterProp.TEXT, value = "HARBOUR")))
        assertEquals(listOf("2.raf"), f(FilterRule(FilterProp.TEXT, value = "boats fuji")))
        assertEquals(listOf("1.cr2", "2.raf"), f(FilterRule(FilterProp.DATE_TAKEN, value = "2024")))
        assertEquals(listOf("2.raf", "3.jpg"), f(FilterRule(FilterProp.CAMERA, value = "Fuji")))
        assertEquals(listOf("1.cr2"), f(FilterRule(FilterProp.TAG, value = "places")))
        assertEquals(listOf("2.raf"), f(FilterRule(FilterProp.ISO, value = "400")))
        // the label toggle of P8d still works on the label rule (added when missing)
        val t = Filters().toggleLabel(0).toggleLabel(2)
        assertEquals(0b101, t.labels)
        assertEquals(0b100, t.toggleLabel(0).labels)
        assertEquals(Filters.MAX_RULES, (1..20).fold(Filters()) { a, _ -> a.add(FilterRule(FilterProp.TEXT)) }.rules.size)
    }

    @Test
    fun rawClassification() {
        for (e in listOf("CR2", "cr3", "nef", "IMG_1.RAF", "x.dng", "arw", "orf", "rw2", "pef", "srw", "x3f", "iiq")) assertTrue(e, RawFormats.isRaw(e))
        for (e in listOf("jpg", "IMG_1.JPEG", "png", "tif", "tiff", "webp", "avif", "heic", "heif", "jxl", "exr", "pfm", "hdr", "j2k", "jp2", "txt", "xmp"))
            assertFalse(e, RawFormats.isRaw(e))
        // every import format is either raw or one of the non-raw list
        assertTrue(RawFormats.NON_RAW.all { it in LibraryScanner.IMAGE_EXTENSIONS })
    }

    @Test
    fun ignoreNonRawKeepsWhatIsInTheLibrary() {
        val index = LibraryIndex(db)
        var rawOnly = false
        val scanner = LibraryScanner(index, { null }, rawOnly = { rawOnly })
        val root = tmp.newFolder("photos")
        fun photo(n: String) = File(root, n).apply { writeBytes(ByteArray(8) { 1 }) }
        photo("a.CR2"); photo("b.jpg")
        index.addFolder(root.path)
        assertEquals(2, scanner.scanAll().added)
        // setting on: the JPEG already in the library stays; a new one is not added; a new raw is
        rawOnly = true
        photo("c.png"); photo("d.NEF")
        val r = scanner.scanAll()
        assertEquals(1, r.added)
        assertEquals(0, r.removed)
        assertEquals(listOf("a.CR2", "b.jpg", "d.NEF"), index.all().map { it.fileName }.sorted())
        // setting off again: the PNG comes in
        rawOnly = false
        assertEquals(1, scanner.scanAll().added)
        assertEquals(4, index.count())
    }
}
