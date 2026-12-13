// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Brief P8a-2: sort (three levels, every key, stable), filters (each kind, and/or), collection rules, narrowing, recent. */
class P8a2LighttableTest {
    private fun img(
        name: String, version: Int = 0, folder: String = "/p/a", rating: Int = 0, labels: Int = 0, date: String? = null,
        camera: String? = null, lens: String? = null, aperture: Double? = null, exposure: Double? = null, focal: Double? = null,
        iso: Int? = null, w: Int? = null, h: Int? = null, tags: List<String> = emptyList(), added: Long = 0, xmp: Long = 0,
        format: String = name.substringAfterLast('.').lowercase(), source: PhotoSourceKind = PhotoSourceKind.Folder,
    ) = LibraryImage(
        path = "$folder/$name", version = version, xmpPath = "$folder/$name.xmp", folder = folder, fileName = name, format = format,
        size = 1, fileMtime = 1, xmpMtime = xmp, dateTaken = date, camera = camera, lens = lens, focalLength = focal, aperture = aperture,
        exposureTime = exposure, iso = iso, width = w, height = h, rating = rating, colorLabels = labels, tags = tags, added = added,
        source = source,
    )

    private fun names(l: List<LibraryImage>) = l.map { it.fileName + if (it.version > 0) "#${it.version}" else "" }

    @Test
    fun everyKeyBothWaysWithEmptyValuesLast() {
        val a = img("a.cr2", rating = 1, labels = 0b100, date = "2024:01:02 10:00:00", camera = "Canon", lens = "50", aperture = 1.8,
            exposure = 0.01, focal = 50.0, iso = 100, w = 3, h = 2, tags = listOf("z"), added = 3, xmp = 30)
        val b = img("B.cr2", rating = 3, labels = 0b001, date = "2023:05:06 10:00:00", camera = "Fuji", lens = "23", aperture = 2.8,
            exposure = 0.5, focal = 23.0, iso = 400, w = 2, h = 3, tags = listOf("a"), added = 1, xmp = 10)
            // brief X3: the new keys' values
            .copy(id = 1, folder = "/p/x/r3", title = "alpha", description = "y", creator = "k", publisher = "q", rights = "r1", exportTime = 7, printTime = 4, position = 10)
        val c = img("c.cr2", rating = 2, added = 2, xmp = 20, labels = 0b010)   // no EXIF, no tags: last both ways for those keys
            .copy(id = 3, folder = "/p/y/r2", position = 20)
        val rows = listOf(c, b, a.copy(id = 2, folder = "/p/z/r1", title = "Zed", description = "x", creator = "m", publisher = "p", rights = "r2",
            exportTime = 5, printTime = 9, position = 30))
        val expect = mapOf(
            SortKey.FILENAME to listOf("a.cr2", "B.cr2", "c.cr2"),
            SortKey.CAPTURE_TIME to listOf("B.cr2", "a.cr2", "c.cr2"),
            SortKey.IMPORT_TIME to listOf("B.cr2", "c.cr2", "a.cr2"),
            SortKey.MODIFIED to listOf("B.cr2", "c.cr2", "a.cr2"),
            SortKey.RATING to listOf("a.cr2", "c.cr2", "B.cr2"),
            SortKey.COLOR_LABEL to listOf("B.cr2", "c.cr2", "a.cr2"),
            SortKey.CAMERA to listOf("a.cr2", "B.cr2", "c.cr2"),
            SortKey.LENS to listOf("B.cr2", "a.cr2", "c.cr2"),
            SortKey.APERTURE to listOf("a.cr2", "B.cr2", "c.cr2"),
            SortKey.EXPOSURE to listOf("a.cr2", "B.cr2", "c.cr2"),
            SortKey.FOCAL_LENGTH to listOf("B.cr2", "a.cr2", "c.cr2"),
            SortKey.ISO to listOf("a.cr2", "B.cr2", "c.cr2"),
            SortKey.ASPECT_RATIO to listOf("B.cr2", "a.cr2", "c.cr2"),
            SortKey.GROUP to listOf("B.cr2", "a.cr2", "c.cr2"),
            SortKey.TAG to listOf("B.cr2", "a.cr2", "c.cr2"),
            // brief X3
            SortKey.ID to listOf("B.cr2", "a.cr2", "c.cr2"),
            SortKey.PATH to listOf("B.cr2", "c.cr2", "a.cr2"),
            SortKey.FILM_ROLL to listOf("a.cr2", "c.cr2", "B.cr2"),
            SortKey.EXPORT_TIME to listOf("a.cr2", "B.cr2", "c.cr2"),
            SortKey.PRINT_TIME to listOf("B.cr2", "a.cr2", "c.cr2"),
            SortKey.TITLE to listOf("B.cr2", "a.cr2", "c.cr2"),
            SortKey.DESCRIPTION to listOf("a.cr2", "B.cr2", "c.cr2"),
            SortKey.CREATOR to listOf("B.cr2", "a.cr2", "c.cr2"),
            SortKey.PUBLISHER to listOf("a.cr2", "B.cr2", "c.cr2"),
            SortKey.RIGHTS to listOf("B.cr2", "a.cr2", "c.cr2"),
            SortKey.CUSTOM to listOf("B.cr2", "c.cr2", "a.cr2"),
        )
        // brief X3: version and shuffle do not fit this table (versions change the names; shuffle has no direction): X3SortTest
        assertEquals("every key is tested", SortKey.entries.toSet() - setOf(SortKey.VERSION, SortKey.SHUFFLE), expect.keys)
        val noValue = setOf(SortKey.CAPTURE_TIME, SortKey.CAMERA, SortKey.LENS, SortKey.APERTURE, SortKey.EXPOSURE, SortKey.FOCAL_LENGTH,
            SortKey.ISO, SortKey.ASPECT_RATIO, SortKey.TAG, SortKey.EXPORT_TIME, SortKey.PRINT_TIME, SortKey.TITLE, SortKey.DESCRIPTION,
            SortKey.CREATOR, SortKey.PUBLISHER, SortKey.RIGHTS)
        for ((k, up) in expect) {
            assertEquals("$k ascending", up, names(Sort(listOf(SortLevel(k))).apply(rows)))
            val down = names(Sort(listOf(SortLevel(k, descending = true))).apply(rows))
            if (k in noValue) assertEquals("$k descending, the photo without a value last", up.dropLast(1).reversed() + up.last(), down)
            else assertEquals("$k descending", up.reversed(), down)
        }
    }

    @Test
    fun threeLevelsAndStability() {
        val rows = listOf(
            img("1.cr2", rating = 2, camera = "B", iso = 200), img("2.cr2", rating = 3, camera = "A", iso = 100),
            img("3.cr2", rating = 2, camera = "A", iso = 400), img("4.cr2", rating = 2, camera = "A", iso = 100),
            img("5.cr2", rating = 2, camera = "A", iso = 100),
        )
        val s = Sort(listOf(SortLevel(SortKey.RATING, true), SortLevel(SortKey.CAMERA), SortLevel(SortKey.ISO, true)))
        // 4 and 5 tie on all three levels: they keep the index's order
        assertEquals(listOf("2.cr2", "3.cr2", "4.cr2", "5.cr2", "1.cr2"), names(s.apply(rows)))
        assertEquals(listOf("2.cr2", "3.cr2", "5.cr2", "4.cr2", "1.cr2"), names(s.apply(listOf(rows[0], rows[1], rows[2], rows[4], rows[3]))))
        assertEquals("rating ↓, camera ↑, ISO ↓", s.describe())
        val tooMany = runCatching { Sort(List(4) { SortLevel(SortKey.ISO) }) }
        assertTrue(tooMany.isFailure)
    }

    @Test
    fun groupDuplicatesKeepsVersionsUnderTheirOriginal() {
        val rows = listOf(img("a.cr2", rating = 1), img("a.cr2", version = 1, rating = 5), img("b.cr2", rating = 3), img("a.cr2", version = 2, rating = 0))
        val byRating = Sort(listOf(SortLevel(SortKey.RATING, true)))
        assertEquals(listOf("a.cr2#1", "b.cr2", "a.cr2", "a.cr2#2"), names(byRating.apply(rows)))
        // grouped: the group takes the place of its first member in the sort, versions in order
        assertEquals(listOf("a.cr2", "a.cr2#1", "a.cr2#2", "b.cr2"), names(byRating.copy(groupDuplicates = true).apply(rows)))
    }

    @Test
    fun ratingFilters() {
        val rows = (-1..5).map { img("r$it.cr2", rating = it) }
        fun f(r: RatingFilter) = rows.filter { Filters(rating = r).matches(it) }.map { it.rating }
        assertEquals((-1..5).toList(), f(RatingFilter.All))
        assertEquals((0..5).toList(), f(RatingFilter.AllExceptRejected))
        assertEquals(listOf(-1), f(RatingFilter.RejectedOnly))
        assertEquals(listOf(0), f(RatingFilter.UnstarredOnly))
        assertEquals(listOf(2, 3, 4, 5), f(RatingFilter.AtLeast(2)))
        assertEquals(listOf(5), f(RatingFilter.AtLeast(5)))
        assertEquals(9, RatingFilter.CHOICES.size)
        assertEquals("★★+", RatingFilter.AtLeast(2).label)
    }

    @Test
    fun labelFiltersAnyAndAll() {
        val red = img("red.cr2", labels = 0b00001); val redGreen = img("rg.cr2", labels = 0b00101); val none = img("none.cr2")
        val rows = listOf(red, redGreen, none)
        val any = Filters(rating = RatingFilter.All).toggleLabel(0).toggleLabel(2)
        assertEquals(listOf("red.cr2", "rg.cr2"), names(rows.filter { any.matches(it) }))
        assertEquals(listOf("rg.cr2"), names(rows.filter { Filters(rating = RatingFilter.All, labels = 0b00101, allLabels = true).matches(it) }))
        assertEquals(rows, rows.filter { Filters(rating = RatingFilter.All).matches(it) })
        assertEquals(0, any.toggleLabel(0).toggleLabel(2).labels)
    }

    @Test
    fun collectionRulesAndNarrowing() {
        val rows = listOf(
            img("1.cr2", folder = "/p/trip", date = "2024:05:18 10:00:00", camera = "Canon", lens = "50", tags = listOf("places|Europe|harbour"), rating = 3, labels = 1),
            img("2.raf", folder = "/p/trip/day2", date = "2024:06:01 09:00:00", camera = "Fuji", lens = "23", tags = listOf("places|Europe"), rating = 1),
            img("3.raf", folder = "/p/other", date = "2023:05:18 10:00:00", camera = "Fuji", rating = -1, labels = 0b10000,
                source = PhotoSourceKind.Lpl("srv")),
            img("4.cr2", folder = "/p/trips", camera = "Canon"),
        )
        fun c(k: CollectionKind, v: String, vararg n: CollectionRule) = names(rows.filter { Collection(CollectionRule(k, v), n.toList()).matches(it) })
        assertEquals(listOf("1.cr2", "2.raf"), c(CollectionKind.FOLDER, "/p/trip"))
        assertEquals(listOf("1.cr2", "2.raf", "3.raf", "4.cr2"), c(CollectionKind.FOLDER, ""))
        assertEquals(listOf("1.cr2", "2.raf"), c(CollectionKind.DATE_TAKEN, "2024"))
        assertEquals(listOf("1.cr2"), c(CollectionKind.DATE_TAKEN, "2024:05"))
        assertEquals(listOf("1.cr2"), c(CollectionKind.DATE_TAKEN, "2024:05:18"))
        assertEquals(listOf("2.raf", "3.raf"), c(CollectionKind.CAMERA, "Fuji"))
        assertEquals(listOf("2.raf"), c(CollectionKind.LENS, "23"))
        assertEquals(listOf("1.cr2", "2.raf"), c(CollectionKind.TAG, "places|Europe"))
        assertEquals(listOf("1.cr2"), c(CollectionKind.TAG, "places|Europe|harbour"))
        assertEquals(emptyList<String>(), c(CollectionKind.TAG, "places|Eur"))
        assertEquals(listOf("3.raf"), c(CollectionKind.RATING, "-1"))
        assertEquals(listOf("3.raf"), c(CollectionKind.COLOR_LABEL, "4"))
        assertEquals(listOf("2.raf", "3.raf"), c(CollectionKind.FORMAT, "RAF"))
        assertEquals(listOf("3.raf"), c(CollectionKind.LPL, CollectionRule.LPL_ANY))
        assertEquals(listOf("3.raf"), c(CollectionKind.LPL, "srv"))
        assertEquals(emptyList<String>(), c(CollectionKind.LPL, "other"))
        // narrowing: and
        assertEquals(listOf("2.raf"), c(CollectionKind.CAMERA, "Fuji", CollectionRule(CollectionKind.FOLDER, "/p/trip")))
        assertEquals(emptyList<String>(), c(CollectionKind.CAMERA, "Fuji", CollectionRule(CollectionKind.FOLDER, "/p/trip"), CollectionRule(CollectionKind.RATING, "3")))
        // brief P8f item 2: up to ten rules, as desktop (P8a-2 allowed three)
        assertTrue(runCatching { Collection(CollectionRule(CollectionKind.FOLDER), List(Collection.MAX_NARROW + 1) { CollectionRule(CollectionKind.CAMERA) }) }.isFailure)
        // the whole pipeline: collection, filters, sort
        val shown = lighttableRows(rows, Collection(CollectionRule(CollectionKind.FOLDER, "")), Filters(RatingFilter.AtLeast(1)), Sort(listOf(SortLevel(SortKey.RATING, true))))
        assertEquals(listOf("1.cr2", "2.raf"), names(shown))
    }

    @Test
    fun recentCollectionsAndFolderTree() {
        val r = RecentCollections(max = 3)
        val s = Sort()
        fun rc(v: String) = RecentCollection(Collection(CollectionRule(CollectionKind.FOLDER, v)), s)
        r.use(rc("/a")); r.use(rc("/b")); r.use(rc("/c")); r.use(rc("/a")); r.use(rc("/d"))
        assertEquals(listOf("/d", "/a", "/c"), r.items.map { it.collection.rule.value })
        assertFalse(r.items.any { it.collection.rule.value == "/b" })

        val rows = listOf(img("1.cr2", folder = "/r/x"), img("2.cr2", folder = "/r/x/y"), img("2.cr2", version = 1, folder = "/r/x/y"), img("3.cr2", folder = "/r/z"))
        val t = folderTree(rows, listOf("/r"))
        assertEquals(1, t.size)
        assertEquals(3, t[0].count)
        assertEquals(listOf("x", "z"), t[0].children.map { it.name })
        assertEquals(2, t[0].children[0].count)
        assertEquals(listOf("y"), t[0].children[0].children.map { it.name })
    }
}
