// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Brief X2: desktop's metadata copy / paste / clear (src/libs/image.c `_execute_metadata`), grouping and the copy / move
 * plan of the lighttable's "actions on selection".
 */
class X2SelectionActionsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val src = PhotoMeta(rating = 4, labels = 0b00101, tags = listOf("a|b", "c"),
        fields = mapOf("title" to "sea", "creator" to "me", "notes" to ""), geo = Geo(45.0, 9.0, 120.0))
    private val target = PhotoMeta(rating = 1, labels = 0b10010, tags = listOf("c", "d"),
        fields = mapOf("title" to "old", "description" to "kept?", "rights" to "x"), geo = null)

    @Test fun `merge adds labels and tags and sets only the source's non-empty fields`() {
        val c = MetadataCopy.paste(src, target, MetaWhat(), MetaMode.MERGE)
        assertEquals(4, c.rating)
        assertEquals(0b10111, c.labels)
        assertEquals(listOf("c", "d", "a|b"), c.tags)
        assertEquals(mapOf("title" to "sea", "creator" to "me"), c.fields)
        assertTrue(c.setGeo); assertEquals(Geo(45.0, 9.0, 120.0), c.geo)
    }

    @Test fun `overwrite replaces labels and tags and clears the visible fields the source has not`() {
        val c = MetadataCopy.paste(src, target, MetaWhat(), MetaMode.OVERWRITE)
        assertEquals(0b00101, c.labels)
        assertEquals(listOf("a|b", "c"), c.tags)
        assertEquals("sea", c.fields["title"])
        assertTrue(c.fields.containsKey("description")); assertNull(c.fields["description"])
        assertEquals(MetadataCopy.FIELDS.toSet(), c.fields.keys)
    }

    @Test fun `overwrite keeps hidden fields`() {
        val visible = MetadataCopy.FIELDS.toSet() - "rights" - "creator"
        val c = MetadataCopy.paste(src, target, MetaWhat(), MetaMode.OVERWRITE, visible)
        assertFalse("rights" in c.fields)
        // a hidden field the source has is still copied (desktop's set_list_id sets what the source holds)
        assertEquals("me", c.fields["creator"])
    }

    @Test fun `only what is chosen changes`() {
        val c = MetadataCopy.paste(src, target, MetaWhat(ratings = false, colors = false, tags = true, geo = false, metadata = false), MetaMode.MERGE)
        assertNull(c.rating); assertNull(c.labels); assertFalse(c.setGeo); assertTrue(c.fields.isEmpty())
        assertEquals(listOf("c", "d", "a|b"), c.tags)
        assertTrue(MetadataCopy.paste(src, target, MetaWhat(false, false, false, false, false), MetaMode.MERGE).isEmpty)
    }

    @Test fun `a source without geo tags clears the target's`() {
        val c = MetadataCopy.paste(src.copy(geo = null), target.copy(geo = Geo(1.0, 2.0)), MetaWhat(), MetaMode.MERGE)
        assertTrue(c.setGeo); assertNull(c.geo)
    }

    @Test fun `clear empties what is chosen`() {
        val c = MetadataCopy.clear(MetaWhat(), MetadataCopy.FIELDS.toSet() - "notes")
        assertEquals(0, c.rating); assertEquals(0, c.labels); assertEquals(emptyList<String>(), c.tags)
        assertTrue(c.setGeo); assertNull(c.geo)
        assertFalse("notes" in c.fields)
        assertTrue(c.fields.values.all { it == null })
    }

    @Test fun `grouping takes the first photo's leader and ungrouping hands a group on`() {
        var g = Grouping.group(listOf("/a", "/b", "/c"), emptyMap())
        assertEquals(mapOf("/b" to "/a", "/c" to "/a"), g)
        assertEquals(listOf("/a", "/b", "/c"), Grouping.members("/c", g))
        // a photo of another group brings its group along
        g = Grouping.group(listOf("/x", "/y"), g)
        g = Grouping.group(listOf("/y", "/b"), g)
        assertEquals("/x", Grouping.leaderOf("/a", g))
        assertEquals(5, Grouping.members("/x", g).size)
        // the leader leaves: the first member that stays leads
        g = Grouping.ungroup(listOf("/x"), g)
        assertEquals(listOf("/a", "/b", "/c", "/y"), Grouping.members("/a", g))
        assertEquals("/x", Grouping.leaderOf("/x", g))
        g = Grouping.ungroup(listOf("/b", "/c", "/y"), g)
        assertTrue(g.isEmpty())
    }

    @Test fun `the index keeps the groups`() {
        val db = JdbcSql("jdbc:sqlite:${File(tmp.root, "library.db").path}")
        val index = LibraryIndex(db)
        index.setGroups(mapOf("/b" to "/a", "/c" to "/a", "/a" to "/a"))
        assertEquals(mapOf("/b" to "/a", "/c" to "/a"), index.groups())
        assertEquals("/a", index.groupOf("/b"))
        index.setGroups(Grouping.ungroup(listOf("/a"), index.groups()))
        assertEquals(mapOf("/c" to "/b"), index.groups())
        db.close()
    }

    private fun row(path: String, version: Int, xmp: String, source: PhotoSourceKind = PhotoSourceKind.Folder) = LibraryImage(
        path = path, version = version, xmpPath = xmp, folder = File(path).parent, fileName = File(path).name, format = "cr2",
        size = 1, fileMtime = 1, source = source)

    @Test fun `copy takes the file and every version's sidecar, never over a file that is there`() {
        val from = File(tmp.root, "from").apply { mkdirs() }
        val to = File(tmp.root, "to").apply { mkdirs() }
        val raw = File(from, "IMG_1.CR2").apply { writeText("raw") }
        File(from, "IMG_1.CR2.xmp").writeText("x0")
        File(from, "IMG_1_01.CR2.xmp").writeText("x1")
        val rows = listOf(row(raw.path, 0, "${from.path}/IMG_1.CR2.xmp"), row(raw.path, 1, "${from.path}/IMG_1_01.CR2.xmp"))
        val plan = FileTransfer.plan(rows, to, to, move = false).single()
        assertNull(plan.problem)
        assertEquals(listOf("IMG_1.CR2", "IMG_1.CR2.xmp", "IMG_1_01.CR2.xmp"), plan.steps.map { it.to.name })
        File(to, "IMG_1_01.CR2.xmp").writeText("there")
        assertEquals(FileTransfer.Problem.EXISTS, FileTransfer.plan(rows, to, to, move = false).single().problem)
        assertEquals(FileTransfer.Problem.SAME_FOLDER, FileTransfer.plan(rows, from, from, move = false).single().problem)
        // LightPhotoLibrary's photos are copied, not moved
        val lpl = rows.map { it.copy(source = PhotoSourceKind.Lpl("nas")) }
        assertEquals(FileTransfer.Problem.NOT_MOVABLE, FileTransfer.plan(lpl, File(tmp.root, "else"), File(tmp.root, "else"), move = true).single().problem)
    }

    @Test fun `metadata modes read back by key`() {
        assertEquals(MetaMode.OVERWRITE, MetaMode.of("overwrite"))
        assertEquals(MetaMode.MERGE, MetaMode.of(null))
    }
}
