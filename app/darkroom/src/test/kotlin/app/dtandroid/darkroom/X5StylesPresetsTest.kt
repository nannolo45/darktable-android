// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.EnginePaths
import app.dtandroid.engine.api.PresetChanges
import app.dtandroid.engine.api.PresetMatch
import app.dtandroid.engine.api.PresetRange
import app.dtandroid.engine.api.StyleChanges
import app.dtandroid.engine.fake.FakeEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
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
 * Brief X5 through the darkroom on the stand-in engine: style edit (rename, description, items kept, module order;
 * favourites follow a rename), duplicate, refusals; export of styles and of a preset handed to the host's saver; the
 * edit preset fields stored and the presets list's "fits" following "only show this preset for matching images"; the
 * style preview on a photo that changes nothing; the edit preset dialog's choices; the new settings kept in the file.
 */
class X5StylesPresetsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val exposure = InstanceKey("exposure", 0)

    private class Saved : FileSaver {
        val files = ArrayList<Pair<String, ByteArray>>()
        override fun save(files: List<Pair<String, ByteArray>>) { this.files += files }
    }

    private fun controller(): DarkroomController {
        val dir = tmp.root
        val engine = InterfacePreview.engine(TestSetup.schemaText, FakeEngine.Timing.NONE)
        runBlocking { engine.init(EnginePaths(dir.path, dir.path, dir.path, dir.path, dir.path)) }
        val c = DarkroomController(engine, TestSetup.schema, TestSetup.builtins, TestSetup.layouts(dir),
            CoroutineScope(SupervisorJob() + Dispatchers.Default), previewMaxSize = 900)
        c.stylesPresets.settings = MemoryStyleSettings()
        c.stylesPresets.workDir = tmp.newFolder("work")
        runBlocking { c.start(InterfacePreview.series(File(dir, "series")), 0, filmstrip = false, thumbnails = false) }
        return c
    }

    private val DarkroomController.sp get() = stylesPresets.state.value

    private suspend fun DarkroomController.styleOfThreeItems(name: String) {
        val slider = TestSetup.schema.modules.getValue("exposure").allControls().filterIsInstance<app.dtandroid.schema.Control.Slider>().first { it.label == "exposure" }
        setSlider(exposure, slider.binding, 0.9, false, slider.id)
        stylesPresets.loadStyles()
        assertTrue(stylesPresets.createStyle(name, "first", null))
    }

    @Test fun editRenamesKeepsItemsAndFavouritesFollow() = runBlocking<Unit> {
        val c = controller()
        val sp = c.stylesPresets
        c.styleOfThreeItems("mine|look")
        val st = sp.style("mine|look")!!
        assertTrue("the test style needs two items or more", st.items.size >= 2)
        sp.toggleFavorite("mine|look")
        val keep = st.items.first().num
        assertTrue(sp.editStyle("mine|look", StyleChanges(name = "mine|renamed", description = "second", items = listOf(keep), moduleOrder = true)))
        assertNull(sp.style("mine|look"))
        val ed = sp.style("mine|renamed")!!
        assertEquals("second", ed.description)
        assertEquals(listOf(keep), ed.items.map { it.num })
        assertTrue(ed.hasModuleOrder)
        assertEquals(listOf("mine|renamed"), c.sp.prefs.favorites)
        assertEquals(SpPage.StyleDetail("mine|renamed"), c.sp.page)
        // refusals: no name, no item, an existing name, a duplicate under its own name
        assertFalse(sp.editStyle("mine|renamed", StyleChanges(name = " ")))
        assertFalse(sp.editStyle("mine|renamed", StyleChanges(items = emptyList())))
        assertTrue(sp.createStyle("other", "", null))
        assertFalse(sp.editStyle("mine|renamed", StyleChanges(name = "other")))
        assertEquals("style `other' already exists", c.sp.note)
        assertFalse(sp.editStyle("mine|renamed", StyleChanges(duplicate = true)))
        assertNotNull(sp.style("mine|renamed"))
    }

    @Test fun duplicateMakesANewStyleAndLeavesTheFirst() = runBlocking<Unit> {
        val c = controller()
        val sp = c.stylesPresets
        c.styleOfThreeItems("base")
        val n = sp.style("base")!!.items.size
        val first = sp.style("base")!!.items.first().num
        assertTrue(sp.editStyle("base", StyleChanges(name = "base (copy)", items = listOf(first), duplicate = true)))
        assertEquals(n, sp.style("base")!!.items.size)
        assertEquals(1, sp.style("base (copy)")!!.items.size)
        assertEquals("style named 'base (copy)' successfully created", c.sp.note)
    }

    @Test fun exportStylesAndPresetGoToTheSaver() = runBlocking<Unit> {
        val c = controller()
        val sp = c.stylesPresets
        val saved = Saved()
        sp.saver = saved
        c.styleOfThreeItems("pack|one")
        assertTrue(sp.createStyle("pack/two", "", null))
        val files = sp.exportStyles(listOf("pack|one", "pack/two", "missing"))
        assertEquals(listOf("pack_one.dtstyle", "pack_two.dtstyle"), files.map { it.first })
        assertEquals(files.map { it.first }, saved.files.map { it.first })
        val text = files[0].second.decodeToString()
        assertTrue(text.contains("<darktable_style version=\"1.0\">"))
        assertTrue(text.contains("<name>pack|one</name>"))
        assertTrue(c.sp.note!!.startsWith("2 styles exported"))
        assertTrue(c.sp.note!!.contains("missing"))
        assertTrue("the engine's files are not left behind", sp.workDir.listFiles()!!.isEmpty())
        // a preset
        sp.loadPresets(exposure)
        assertTrue(sp.storePreset(exposure, "x5 bright", "a test preset"))
        val p = sp.exportPreset("exposure", "x5 bright")
        assertEquals("x5 bright.dtpreset", p!!.first)
        assertTrue(p.second.decodeToString().contains("<darktable_preset"))
        assertEquals("x5 bright.dtpreset", saved.files.last().first)
    }

    @Test fun editPresetStoresConditionsAndTheListFollowsTheFilter() = runBlocking<Unit> {
        val c = controller()
        val sp = c.stylesPresets
        sp.loadPresets(exposure)
        assertTrue(sp.storePreset(exposure, "x5 auto", ""))
        val all = PresetFilterValues.match("%", "%", "%", "0", "", 0, PresetFilterValues.EXPOSURE.lastIndex, 0,
            PresetFilterValues.APERTURE.lastIndex, "0", "1000", listOf(true, true, true, true, true))
        assertTrue(sp.editPreset(exposure, "x5 auto", "x5 auto", PresetChanges(description = "edited", autoapply = true, filter = true, match = all)))
        var p = c.sp.presets.first { it.name == "x5 auto" }
        assertEquals("edited", p.description)
        assertTrue(p.autoapply && p.filter)
        assertEquals(true, p.fits)
        // another camera: hidden from the list ("fits" false); the filter off: shown again
        assertTrue(sp.editPreset(exposure, "x5 auto", "x5 auto", PresetChanges(match = all.copy(model = "Nikon%"))))
        p = c.sp.presets.first { it.name == "x5 auto" }
        assertEquals(false, p.fits)
        assertEquals("Nikon%", p.match.model)
        assertTrue(sp.editPreset(exposure, "x5 auto", "x5 renamed", PresetChanges(filter = false)))
        p = c.sp.presets.first { it.name == "x5 renamed" }
        assertEquals(true, p.fits)
        assertTrue(c.sp.presets.none { it.name == "x5 auto" })
        // desktop's dialog needs one of raw / non-raw and one of HDR / monochrome / color
        assertFalse(sp.editPreset(exposure, "x5 renamed", "x5 renamed", PresetChanges(match = all.copy(format = listOf("raw")))))
        assertEquals("choose raw or non-raw, and HDR, monochrome or color", c.sp.note)
        // a built-in preset is refused by the engine
        assertFalse(sp.editPreset(exposure, "_builtin_scene-referred default", "_builtin_scene-referred default", PresetChanges(autoapply = true)))
    }

    @Test fun previewOnTheOpenPhotoChangesNothing() = runBlocking<Unit> {
        val c = controller()
        val sp = c.stylesPresets
        c.styleOfThreeItems("look")
        val before = c.state.value.history
        val item = c.state.value.current!!
        sp.previewOn(item, "look")
        val pv = c.sp.preview!!
        assertEquals("look", pv.style)
        assertFalse(pv.busy)
        assertNotNull(pv.image)
        assertTrue(pv.image!!.width <= StylesPresets.PREVIEW_PX && pv.image!!.height <= StylesPresets.PREVIEW_PX)
        assertEquals("the preview leaves the edit as it was", before.items, c.state.value.history.items)
        sp.clearPreview()
        assertNull(c.sp.preview)
    }

    @Test fun presetDialogChoicesAsDesktop() {
        // desktop picks the first combobox entry not below the stored value; FLT_MAX (null) is "+"
        assertEquals(0, PresetFilterValues.exposureIndex(0.0))
        assertEquals(PresetFilterValues.EXPOSURE_LABELS.indexOf("1/250"), PresetFilterValues.exposureIndex(1 / 250.0))
        assertEquals(PresetFilterValues.EXPOSURE.lastIndex, PresetFilterValues.exposureIndex(null))
        assertEquals(PresetFilterValues.APERTURE_LABELS.indexOf("f/2.8"), PresetFilterValues.apertureIndex(2.5))
        assertEquals(PresetFilterValues.EXPOSURE.size, PresetFilterValues.EXPOSURE_LABELS.size)
        assertEquals(PresetFilterValues.APERTURE.size, PresetFilterValues.APERTURE_LABELS.size)
        // a preset without a format matches every format: all five buttons on
        assertEquals(List(5) { true }, PresetFilterValues.formatButtons(emptyList()))
        assertEquals(listOf(false, true, false, true, true), PresetFilterValues.formatButtons(listOf("raw", "monochrome", "color", "matrix")))
        val m = PresetFilterValues.match(" Canon% ", "", "", "100", "", 1, 0, 3, PresetFilterValues.APERTURE.lastIndex, "24", "5000",
            listOf(false, true, false, false, true))
        assertEquals(PresetMatch("Canon%", "%", "%", PresetRange(100.0, null), PresetRange(1 / 8000.0, 1 / 8000.0), PresetRange(1.2, null),
            PresetRange(24.0, 1000.0), listOf("raw", "color")), m)
        assertEquals("100", PresetFilterValues.number(100.0))
        assertEquals("2.5", PresetFilterValues.number(2.5))
    }

    @Test fun duplicateAndPreviewSettingsAreKept() {
        val f = File(tmp.root, "styles.json")
        val s = FileStyleSettings(f)
        assertFalse(s.load().duplicate)
        assertTrue(s.load().preview)
        s.save(StylePrefs(duplicate = true, preview = false))
        val back = FileStyleSettings(f).load()
        assertTrue(back.duplicate)
        assertFalse(back.preview)
    }
}
