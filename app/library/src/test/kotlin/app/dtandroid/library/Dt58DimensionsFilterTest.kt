// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * darktable 5.8 release notes: "Added a new collection filter for the original image dimensions" (filters/misc.c,
 * collection.c DT_COLLECTION_PROP_DIMENSIONS): `6000x4000` whole, `6000x` a width, `x4000` a height, values by ",".
 */
class Dt58DimensionsFilterTest {
    private fun img(name: String, w: Int?, h: Int?) = LibraryImage(
        path = "/p/$name", xmpPath = "/p/$name.xmp", folder = "/p", fileName = name, format = "cr2", size = 1, fileMtime = 1,
        width = w, height = h,
    )
    private val a = img("a.cr2", 6000, 4000)
    private val b = img("b.cr2", 4000, 6000)
    private val c = img("c.cr2", 5184, 3456)
    private val u = img("u.jpg", null, null)
    private val all = listOf(a, b, c, u)
    private fun pass(v: String) = all.filter { FilterRule(FilterProp.DIMENSIONS, value = v).matches(it) }.map { it.fileName }

    @Test fun valuesAndPatterns() {
        assertEquals(listOf("6000x4000"), CollectionKind.DIMENSIONS.valuesOf(a))
        assertEquals(emptyList<String>(), CollectionKind.DIMENSIONS.valuesOf(u))
        assertEquals(listOf("a.cr2"), pass("6000x4000"))
        assertEquals(listOf("a.cr2"), pass("6000x"))
        assertEquals(listOf("a.cr2", "b.cr2"), pass("6000"))
        assertEquals(listOf("b.cr2"), pass("x6000"))
        assertEquals(listOf("a.cr2", "c.cr2"), pass("6000x4000, 5184x3456"))
        assertEquals(listOf("a.cr2", "b.cr2", "c.cr2", "u.jpg"), pass(""))
        assertEquals(listOf("c.cr2"), pass("51%x34"))
    }

    @Test fun aFilterNotACollectionsModuleRule() {
        assertFalse(CollectionKind.DIMENSIONS.inCollectionsModule)
        assertTrue(CollectionKind.CAMERA.inCollectionsModule)
        assertEquals(CollectionKind.DIMENSIONS, FilterProp.DIMENSIONS.kind)
    }
}
