// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.darkroom.simple.SimpleSliders
import app.dtandroid.engine.api.EnginePaths
import app.dtandroid.engine.api.RenderedImage
import app.dtandroid.engine.api.DarktableEngine
import app.dtandroid.engine.fake.FakeEngine
import app.dtandroid.schema.Binding
import app.dtandroid.schema.Control
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Owner, 25 Dec 2026: "I used crop module and set it to 3:2, then I opened another photo, used crop again, but it was set
 * to freehand". What desktop keeps between photos is kept here too ([PanelMemory]), and a slider's last value reaches its
 * own photo however quickly the photo or the slider is changed.
 */
class PanelMemoryTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val crop = InstanceKey("crop", 0)
    private val exposure = InstanceKey("exposure", 0)
    private val spec by lazy { TestSetup.schema.modules.getValue("crop").aspect!! }
    private val slider by lazy {
        TestSetup.schema.modules.getValue("exposure").allControls().filterIsInstance<Control.Slider>().first { it.label == "exposure" }
    }

    /** The stand-in engine with previews as slow as a phone's, so a value waits while a step of the drag renders. */
    private class Slow(private val e: DarktableEngine) : DarktableEngine by e {
        @Volatile var ms = 0L
        override suspend fun renderPreview(maxSize: Int): RenderedImage { delay(ms); return e.renderPreview(maxSize) }
    }

    private fun controller(memory: File? = null, slow: Long = 0): DarkroomController {
        val dir = tmp.root
        val engine = Slow(InterfacePreview.engine(TestSetup.schemaText, FakeEngine.Timing.NONE))
        runBlocking { engine.init(EnginePaths(dir.path, dir.path, dir.path, dir.path, dir.path)) }
        val c = DarkroomController(engine, TestSetup.schema, TestSetup.builtins, TestSetup.layouts(dir),
            CoroutineScope(SupervisorJob() + Dispatchers.Default), previewMaxSize = 900)
        memory?.let { c.panelMemory.file = it }
        c.setViewport(Viewport(400, 300))
        runBlocking { c.start(InterfacePreview.series(File(dir, "series")), 0, filmstrip = false, thumbnails = false) }
        engine.ms = slow
        return c
    }

    private suspend fun waitFor(what: String, cond: () -> Boolean) =
        try { withTimeout(10_000) { while (!cond()) delay(5) } } catch (e: Exception) { throw AssertionError("timed out: $what") }

    private fun DarkroomController.param(key: InstanceKey, path: String) =
        (state.value.modules.first { it.key == key }.params[path] as JsonPrimitive).content.toDouble()

    private fun entry(label: String) = spec.entries.indexOfFirst { it.label.startsWith(label) }
    private suspend fun openCrop(c: DarkroomController) {
        if (c.state.value.expanded != crop) c.toggleExpanded(crop)
        waitFor("crop tool") { c.state.value.cropTool?.picture != null }
    }
    private fun ratio(c: DarkroomController) = c.state.value.cropTool!!.let { it.ratioD to it.ratioN }

    @Test fun theNextPhotosCropStartsWithTheLastAspect() = runBlocking<Unit> {
        val c = controller()
        openCrop(c)
        assertEquals("nothing chosen yet: freehand", 0 to 0, ratio(c))
        c.chooseAspect(crop, entry("3:2"))
        c.openPhoto(1)
        waitFor("crop's panel is open on the next photo too") { c.state.value.cropTool?.picture != null }
        assertEquals(3 to 2, ratio(c))
        assertEquals("the list shows it", 3 to 2, c.cropRatioShown(c.state.value, crop, -1, -1))
        // looking changes nothing: no history item, crop stays off
        c.toggleExpanded(crop)
        waitFor("closed") { c.state.value.cropTool == null }
        assertFalse(c.state.value.modules.first { it.key == crop }.enabled)
        // a frame drawn is written with the aspect
        openCrop(c)
        val g = c.state.value.cropTool!!.clip
        c.cropDragStart(c.cropHit(g.right - 0.01f, g.bottom - 0.01f, 0.05f, 0.05f), g.right - 0.01f, g.bottom - 0.01f)
        c.cropDragMove(g.right - 0.06f, g.bottom - 0.06f); c.cropDragMove(g.right - 0.11f, g.bottom - 0.11f)
        c.cropDragEnd()
        c.toggleExpanded(crop)
        waitFor("written") { c.state.value.cropTool == null && c.state.value.modules.first { it.key == crop }.enabled }
        assertEquals(3.0, c.param(crop, "ratio_d"), 0.0)
        assertEquals(2.0, c.param(crop, "ratio_n"), 0.0)
    }

    @Test fun aPhotoCroppedFreehandStaysFreehandAndResetForgetsTheAspect() = runBlocking<Unit> {
        val c = controller()
        // a frame with no aspect, as the app wrote it before
        c.setSlider(crop, Binding.Param("cx"), 0.1, false)
        c.chooseAspect(crop, entry("3:2")) // the last aspect chosen, here on the same photo
        c.setParams(crop, mapOf("ratio_d" to JsonPrimitive(-1), "ratio_n" to JsonPrimitive(-1)))
        openCrop(c)
        assertEquals(0 to 0, ratio(c))
        c.reset(crop)
        assertEquals("crop.c gui_reset", 0 to 0, c.panelMemory.aspect("crop", -1, -1))
    }

    @Test fun thePanelIsAsItWasLeftOnTheNextPhotoAndAfterARestart() = runBlocking<Unit> {
        val file = File(tmp.root, "settings/panel-memory.json")
        val c = controller(file)
        assertNull(c.state.value.expanded)
        // not the group a first start shows: a tap on the selected group's tab shows all modules instead
        assertEquals(GroupTab.Group(1), c.state.value.group)
        c.selectGroup(GroupTab.Group(2))
        assertEquals(GroupTab.Group(2), c.state.value.group)
        c.toggleExpanded(exposure)
        c.chooseTab(exposure, 3, 1)
        c.panelMemory.set(PanelMemory.section("exposure", 7), true)
        c.masks.also { c.panelMemory.setShape(ShapeType.CIRCLE, "size", 0.2) }
        c.openPhoto(1)
        assertEquals(exposure, c.state.value.expanded)
        assertEquals(GroupTab.Group(2), c.state.value.group)
        c.closePhoto()
        // the app started again
        val d = controller(file)
        assertEquals(exposure, d.state.value.expanded)
        assertEquals(GroupTab.Group(2), d.state.value.group)
        assertEquals(1, d.tabPage(d.state.value, exposure, 3))
        assertEquals(true, d.panelMemory.flag(PanelMemory.section("exposure", 7)))
        assertEquals(0.2, d.panelMemory.shape(DrawTool.start(ShapeType.CIRCLE, exposure)).size, 0.0)
        assertEquals("another kind of shape has its own", 0.05, d.panelMemory.shape(DrawTool.start(ShapeType.ELLIPSE, exposure)).size, 0.0)
        // a panel closed stays closed
        d.toggleExpanded(exposure)
        d.openPhoto(1)
        assertNull(d.state.value.expanded)
    }

    @Test fun aSlidersLastValueStaysOnItsPhotoWhenThePhotoChangesAtOnce() = runBlocking<Unit> {
        val c = controller(slow = 200)
        c.openPhoto(1)
        val before = c.param(exposure, "exposure")
        c.openPhoto(0)
        c.drag(exposure, slider.id, slider.binding, 0.5, false)
        delay(60) // its step renders
        c.drag(exposure, slider.id, slider.binding, 1.25, false)
        c.endDrag(exposure, slider.id, slider.binding, false)
        c.openPhoto(1)
        delay(500)
        assertEquals("nothing lands on the next photo", before, c.param(exposure, "exposure"), 1e-6)
        assertTrue(c.liveValues.value.isEmpty())
        c.openPhoto(0)
        assertEquals("the value was saved with its photo", 1.25, c.param(exposure, "exposure"), 1e-6)
    }

    @Test fun aSecondSliderAtOnceDoesNotTakeTheFirstOnesValue() = runBlocking<Unit> {
        val c = controller(slow = 200)
        val a = SimpleSliders.byKey("exposure")
        val b = SimpleSliders.byKey("texture")
        c.simpleDrag(a, 0.5)
        delay(60)
        c.simpleDrag(a, 1.5); c.simpleEndDrag(a)
        c.simpleDrag(b, 40.0); c.simpleEndDrag(b)
        waitFor("both written") { c.liveValues.value.isEmpty() }
        assertEquals(1.5, a.read(c.simpleInput(c.state.value)).value, 1e-4)
        assertEquals(40.0, b.read(c.simpleInput(c.state.value)).value, 1e-4)
    }
}
