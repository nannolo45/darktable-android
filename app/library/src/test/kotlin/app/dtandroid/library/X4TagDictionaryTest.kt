// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Brief X4: the tag dictionary (src/libs/tagging.c, src/common/tags.c): the list and tree with counts, darktable's path
 * order, search over paths and synonyms, rename (change path) and delete (tag / node), the tag file format of
 * dt_tag_import / dt_tag_export and its round trip, and the dictionary's storage in the library index.
 */
class X4TagDictionaryTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun img(i: Int, vararg tags: String) = LibraryImage(path = "/p/IMG_$i.CR2", xmpPath = "/p/IMG_$i.CR2.xmp", folder = "/p",
        fileName = "IMG_$i.CR2", format = "cr2", size = 1, fileMtime = 1, tags = tags.toList())

    private val photos = listOf(
        img(1, "places|Europe|harbour", "colour test"),
        img(2, "places|Europe|harbour", "places|Europe"),
        img(3, "places|Asia"),
        img(4),
    )

    @Test fun `the dictionary joins the photos' tags with the kept ones and counts photos`() {
        val d = TagDictionary.build(photos, mapOf("subjects|boats" to TagProps(private = true), "colour test" to TagProps(category = true)))
        assertEquals(listOf("colour test", "places|Asia", "places|Europe", "places|Europe|harbour", "subjects|boats"), d.map { it.path })
        assertEquals(listOf(1, 1, 1, 2, 0), d.map { it.count })
        assertTrue(d.first { it.path == "subjects|boats" }.props.private)
        assertTrue(d.first { it.path == "colour test" }.props.category)
        // darktable's own tags only when given (show darktable tags), marked as such
        val withDt = TagDictionary.build(photos, emptyMap(), mapOf("darktable|format|cr2" to 3, "nope" to 1))
        assertEquals(listOf("darktable|format|cr2"), withDt.filter { it.darktable }.map { it.path })
        assertFalse(withDt.any { it.path == "nope" })
    }

    @Test fun `the sidecar reader gives darktable's own tags apart for "darktable tags"`() {
        val x = XmpReader.read(javaClass.getResourceAsStream("/xmp/desktop-5x-metadata.xmp")!!.readBytes())!!
        assertEquals(listOf("darktable|format|cr2", "darktable|changed"), x.darktableTags)
        assertFalse(x.tags.any { TagDictionary.isDarktable(it) })
    }

    @Test fun `path order puts sub-tags right after their parent as darktable does`() {
        // plain string order would put "a b" (space, 0x20) between "a" and "a|b"; darktable's '|' -> '\1' does not
        val names = listOf("a b", "a|b", "a", "a|b|c", "B", "a|a")
        assertEquals(listOf("B", "a", "a|a", "a|b", "a|b|c", "a b"), names.sortedWith(TagDictionary.pathOrder))
    }

    @Test fun `sort by count and search over paths and synonyms`() {
        val d = TagDictionary.build(photos, mapOf("subjects|boats" to TagProps(synonyms = listOf("ship", "vessel"))))
        assertEquals("places|Europe|harbour", TagDictionary.sortByCount(d).first().path)
        assertEquals(listOf("subjects|boats"), TagDictionary.filter(d, "SHIP").map { it.path })
        assertEquals(listOf("places|Europe", "places|Europe|harbour"), TagDictionary.filter(d, "europe").map { it.path })
        assertEquals(listOf("places|Europe|harbour"), TagDictionary.filter(d, "harb europe").map { it.path })
        assertEquals(d, TagDictionary.filter(d, "  "))
    }

    @Test fun `tree nodes hold the tag of their path and the photos below them`() {
        val tree = TagDictionary.tree(TagDictionary.build(photos, emptyMap()))
        assertEquals(listOf("colour test", "places"), tree.map { it.name })
        val places = tree[1]
        assertNull(places.tag) // only a step to deeper tags
        assertEquals(4, places.total) // Asia 1 + Europe 1 + harbour 2
        assertEquals(listOf("Asia", "Europe"), places.children.map { it.name })
        val europe = places.children[1]
        assertEquals("places|Europe", europe.path)
        assertEquals(1, europe.tag!!.count)
        assertEquals(3, europe.total)
        assertEquals(listOf("harbour"), europe.children.map { it.name })
        // by count: Europe (3) before Asia (1); places (4) before colour test (1)
        val byCount = TagDictionary.tree(TagDictionary.build(photos, emptyMap()), byCount = true)
        assertEquals(listOf("places", "colour test"), byCount.map { it.name })
        assertEquals(listOf("Europe", "Asia"), byCount[0].children.map { it.name })
    }

    @Test fun `rename moves the tag and its sub-tags and refuses a name that exists`() {
        val tags = listOf("places|Europe|harbour", "places|Europe", "places|Asia", "colour test")
        assertEquals(listOf("where|Europe|harbour", "where|Europe", "where|Asia", "colour test"), TagDictionary.renamed(tags, "places", "where"))
        // "places|Europ" is not a parent of "places|Europe"
        assertEquals(tags, TagDictionary.renamed(tags, "places|Europ", "x"))
        // two tags that become one are merged
        assertEquals(listOf("places|Asia", "colour test"), TagDictionary.renamed(listOf("places|Europe", "places|Asia", "colour test"), "places|Europe", "places|Asia"))
        val names = tags
        assertEquals(TagDictionary.Problem.EXISTS, TagDictionary.renameProblem(names, "places|Asia", "colour test"))
        assertEquals(TagDictionary.Problem.EXISTS, TagDictionary.renameProblem(names, "places|Europe|harbour", "places|Asia"))
        assertEquals(TagDictionary.Problem.EMPTY, TagDictionary.renameProblem(names, "places", "a||b"))
        assertEquals(TagDictionary.Problem.EMPTY, TagDictionary.renameProblem(names, "places", "  "))
        assertEquals(TagDictionary.Problem.DARKTABLE, TagDictionary.renameProblem(names, "places", "darktable|places"))
        assertEquals(TagDictionary.Problem.SAME, TagDictionary.renameProblem(names, "places", " places "))
        assertNull(TagDictionary.renameProblem(names, "places", "where | on earth"))
        assertEquals(mapOf("places|Europe|harbour" to "x|harbour", "places|Europe" to "x"), TagDictionary.renames(names, "places|Europe", "x"))
    }

    @Test fun `delete tag keeps the sub-tags, delete node removes them, counts the photos`() {
        val tags = listOf("places|Europe|harbour", "places|Europe", "places|Asia")
        assertEquals(listOf("places|Europe|harbour", "places|Asia"), TagDictionary.deleted(tags, "places|Europe", withSub = false))
        assertEquals(listOf("places|Asia"), TagDictionary.deleted(tags, "places|Europe", withSub = true))
        assertEquals(1, TagDictionary.photosWith(photos, "places|Europe", withSub = false).size)
        assertEquals(2, TagDictionary.photosWith(photos, "places|Europe", withSub = true).size)
        assertEquals(3, TagDictionary.photosWith(photos, "places", withSub = true).size)
        assertEquals(TagDictionary.Problem.DARKTABLE, TagDictionary.newProblem("darktable|x"))
        assertNull(TagDictionary.newProblem("a|b"))
    }

    // ------------------------------------------------------------------ tag files

    /** what dt_tag_export writes for this dictionary, worked out by hand from common/tags.c */
    private val dict = linkedMapOf(
        "places|Europe|harbour" to TagProps(synonyms = listOf("port", "dock")),
        "places" to TagProps(category = true),
        "places|Europe" to TagProps(),
        "subjects|boats" to TagProps(private = true),
        "colour test" to TagProps(),
        "darktable|format|cr2" to TagProps(),
    )
    private val file = "colour test\n" +
        "[places]\n" +
        "\tEurope\n" +
        "\t\tharbour\n" +
        "\t\t\t{port}\n" +
        "\t\t\t{dock}\n" +
        "subjects\n" +
        "\tboats\n"

    @Test fun `export writes darktable's format`() {
        assertEquals(file, TagFile.export(dict))
    }

    @Test fun `import reads darktable's format`() {
        val into = LinkedHashMap<String, TagProps>()
        val n = TagFile.import(file, into)
        // every line that is not a synonym is a tag: colour test, places, places|Europe, places|Europe|harbour, subjects, subjects|boats
        assertEquals(6, n)
        assertEquals(setOf("colour test", "places", "places|Europe", "places|Europe|harbour", "subjects", "subjects|boats"), into.keys)
        assertTrue(into["places"]!!.category)
        assertEquals(listOf("port", "dock"), into["places|Europe|harbour"]!!.synonyms)
        assertFalse(into["subjects|boats"]!!.private) // private is not in the format
    }

    @Test fun `export then import gives the same tags, categories and synonyms back`() {
        val into = LinkedHashMap<String, TagProps>()
        TagFile.import(TagFile.export(dict), into)
        val user = dict.filterKeys { !TagDictionary.isDarktable(it) }
        for ((k, p) in user) {
            assertEquals(k, p.category, into[k]!!.category)
            assertEquals(k, p.synonyms, into[k]!!.synonyms)
        }
        // the only addition: "subjects", a step of the file, is a tag after the import (as on desktop)
        assertEquals(user.keys + "subjects", into.keys)
        // and a second round changes nothing
        assertEquals(TagFile.export(into), TagFile.export(LinkedHashMap(into).also { TagFile.import(TagFile.export(into), it) }))
    }

    @Test fun `import keeps existing properties, replaces synonyms, reads Lightroom's other forms`() {
        val into = linkedMapOf("a|b" to TagProps(private = true, synonyms = listOf("old")), "c" to TagProps(private = true))
        val text = "a\r\n" +
            "    b\r\n" +            // spaces count as levels too
            "\t\t{new one}\r\n" +
            "[c],\n" +               // trailing commas and semicolons are cut
            "~skipped\n" +           // a step that is not a tag…
            "\tunder\n" +            // …but its children are
            "\n" +                   // blank lines are skipped
            "darktable\n\tnope\n"    // darktable's own tags are not imported
        val n = TagFile.import(text, into)
        assertEquals(listOf("new one"), into["a|b"]!!.synonyms)
        assertTrue(into["a|b"]!!.private) // a plain line leaves the flags as they were
        assertEquals(TagProps(category = true, private = false), into["c"]) // a category line sets the flags (dt_tag_set_flags)
        assertTrue("skipped|under" in into)
        assertFalse("skipped" in into)
        assertFalse(into.keys.any { TagDictionary.isDarktable(it) })
        assertEquals(4, n) // a, a|b, c, skipped|under
    }

    @Test fun `the index keeps the dictionary and its properties`() {
        val index = LibraryIndex(JdbcSql())
        index.addTags(listOf("a", "b|c"))
        index.setTagProps("b|c", TagProps(category = true, private = true, synonyms = listOf("x", "y")))
        index.addTags(listOf("b|c")) // kept as it is
        assertEquals(mapOf("a" to TagProps(), "b|c" to TagProps(true, true, listOf("x", "y"))), index.tagDictionary())
        index.replaceTagDictionary(mapOf("z" to TagProps(private = true)))
        assertEquals(mapOf("z" to TagProps(private = true)), index.tagDictionary())
        index.removeTags(listOf("z"))
        assertTrue(index.tagDictionary().isEmpty())
        index.setSetting("x4.tree", "1")
        assertEquals("1", index.setting("x4.tree"))
        index.setSetting("x4.tree", null)
        assertNull(index.setting("x4.tree"))
    }
}
