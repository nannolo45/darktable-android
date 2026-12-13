// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.engine.api

import app.dtandroid.engine.fake.FakeEngine
import app.dtandroid.engine.fake.FakeModuleCatalog
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Brief X5 on the stand-in engine: preset edit (auto-apply, filter, match), style edit, duplicate and export. */
class FakeX5Test {
    @get:Rule
    val tmp = TemporaryFolder()

    private val catalog by lazy { FakeModuleCatalog.fromSchemaJson(TestSchema.text) }

    private fun engine() = FakeEngine(catalog, FakeEngine.Timing.NONE).also {
        runBlocking { it.init(EnginePaths("a", "b", "c", "d", "e")) }
    }

    private fun refused(code: EngineError, block: suspend () -> Unit) = runBlocking {
        try { block(); fail("not refused") } catch (x: EngineException) { assertEquals(code, x.error) }
    }

    @Test
    fun presetEditStoresTheFieldsAndFiltersTheList() = runBlocking<Unit> {
        val e = engine()
        e.open(File(tmp.root, "x.RAF").path)
        e.paramSet("exposure", 0, "exposure", JsonPrimitive(1.25))
        e.presetStore("exposure", 0, "bright")
        e.presetUpdate("exposure", "bright", PresetChanges(description = "d", autoapply = true, filter = true,
            match = PresetMatch(model = "Other%", iso = PresetRange(100.0, 800.0), format = listOf("raw"))))
        val p = e.presets("exposure").first { it.name == "bright" }
        assertEquals("d", p.description)
        assertTrue(p.autoapply); assertTrue(p.filter)
        assertEquals("Other%", p.match.model)
        assertEquals("%", p.match.lens)
        assertEquals(listOf("raw"), p.match.format)
        assertEquals(false, p.matches)
        assertEquals(false, p.fits)
        e.presetUpdate("exposure", "bright", PresetChanges(match = PresetMatch(model = "")))
        val q = e.presets("exposure").first { it.name == "bright" }
        assertEquals(true, q.matches); assertEquals(true, q.fits)
        refused(EngineError.NOT_FOUND) { e.presetUpdate("exposure", "none", PresetChanges(autoapply = true)) }
        refused(EngineError.ARG) { e.presetUpdate("exposure", "bright", PresetChanges(match = PresetMatch(format = listOf("film")))) }
        refused(EngineError.ARG) { e.presetUpdate("exposure", "bright", PresetChanges(match = PresetMatch(iso = PresetRange(800.0, 100.0)))) }
    }

    @Test
    fun autoApplyPresetJoinsTheDefaultEditOfAMatchingPhoto() = runBlocking<Unit> {
        val e = engine()
        e.open(File(tmp.root, "a.RAF").path)
        val plain = e.history().items.size
        e.paramSet("exposure", 0, "exposure", JsonPrimitive(1.25))
        e.presetStore("exposure", 0, "auto")
        e.presetUpdate("exposure", "auto", PresetChanges(autoapply = true))
        e.close()
        e.open(File(tmp.root, "b.RAF").path)
        assertEquals(plain + 1, e.history().items.size)
        assertEquals("exposure", e.history().items.last().op)
        e.close()
        e.presetUpdate("exposure", "auto", PresetChanges(match = PresetMatch(model = "Nikon%")))
        e.open(File(tmp.root, "c.RAF").path)
        assertEquals(plain, e.history().items.size)
    }

    @Test
    fun styleEditDuplicateAndExport() = runBlocking<Unit> {
        val e = engine()
        e.open(File(tmp.root, "x.RAF").path)
        e.paramSet("exposure", 0, "exposure", JsonPrimitive(1.25))
        e.styleCreate("one", "first")
        val nums = e.styles().single().items.map { it.num }
        assertTrue(nums.size > 1)
        e.styleUpdate("one", StyleChanges(name = "two", description = "second", items = nums.take(1), moduleOrder = false))
        val two = e.styles().single()
        assertEquals("two", two.name); assertEquals("second", two.description)
        assertEquals(1, two.items.size); assertFalse(two.hasModuleOrder)
        e.styleUpdate("two", StyleChanges(name = "three", duplicate = true))
        assertEquals(setOf("two", "three"), e.styles().map { it.name }.toSet())
        refused(EngineError.ARG) { e.styleUpdate("two", StyleChanges(duplicate = true)) }
        refused(EngineError.ARG) { e.styleUpdate("two", StyleChanges(name = "three")) }
        refused(EngineError.ARG) { e.styleUpdate("two", StyleChanges(items = emptyList())) }
        refused(EngineError.NOT_FOUND) { e.styleUpdate("none", StyleChanges(name = "x")) }

        val dir = tmp.newFolder("out")
        val r = e.stylesExport(listOf("two", "three", "none"), dir.path)
        assertEquals(listOf("two", "three"), r.written.map { it.first })
        assertEquals(listOf("none" to "not_found"), r.refused)
        assertTrue(File(dir, "two.dtstyle").readText().contains("<name>two</name>"))
        val again = e.stylesExport(listOf("two"), dir.path, overwrite = false)
        assertEquals(listOf("two" to "exists"), again.refused)
        assertEquals(r, StyleExport.fromJson(r.toJson()))
    }
}
