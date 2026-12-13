// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.EnginePaths
import app.dtandroid.engine.fake.FakeEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.double
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.abs

/**
 * Brief X7 (JVM): raster masks from another instance, reverse order, fulcrum and mask lock on the stand-in engine;
 * the colour correction and monochrome pads' arithmetic; the vignette handles' arithmetic (vignette.c).
 */
class X7MasksModulesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val exposure = InstanceKey("exposure", 0)
    private val cbrgb = InstanceKey("colorbalancergb", 0)

    private fun controller(): DarkroomController {
        val dir = tmp.root
        val engine = InterfacePreview.engine(TestSetup.schemaText, FakeEngine.Timing.NONE)
        runBlocking { engine.init(EnginePaths(dir.path, dir.path, dir.path, dir.path, dir.path)) }
        val c = DarkroomController(engine, TestSetup.schema, TestSetup.builtins, TestSetup.layouts(dir),
            CoroutineScope(SupervisorJob() + Dispatchers.Default), previewMaxSize = 600)
        c.setViewport(Viewport(400, 300))
        runBlocking { c.start(InterfacePreview.series(File(dir, "series")), 0, filmstrip = false, thumbnails = false) }
        return c
    }

    private fun items(c: DarkroomController) = c.state.value.history.items.size

    @Test fun rasterMaskFromAnotherInstance() = runBlocking {
        val c = controller()
        c.setView(BottomView.MASKS)
        // no other mask on: nothing offered
        c.masks.select(exposure)
        assertTrue(c.masks.state.value.module!!.rasterSources.isEmpty())
        c.masks.setMode(MaskMode.DRAWN)
        c.masks.select(cbrgb)
        c.masks.setMode(MaskMode.DRAWN)
        val fromCb = c.masks.state.value.module!!.rasterSources.firstOrNull { it.op == "exposure" }
        assertNotNull("colour balance rgb is offered exposure's mask", fromCb)
        c.masks.select(exposure)
        val fromEx = c.masks.state.value.module!!.rasterSources.firstOrNull { it.op == "colorbalancergb" }
        assertNotNull("exposure is offered colour balance rgb's mask", fromEx)
        // only the one earlier in the pipe can be used
        assertTrue("exactly one of the two is usable", fromCb!!.usable != fromEx!!.usable)
        val (user, src) = if (fromCb.usable) cbrgb to fromCb else exposure to fromEx
        c.masks.select(user)
        val n0 = items(c)
        val members0 = c.masks.state.value.module!!.members.size
        c.masks.addRaster(src)
        assertEquals("one history item", n0 + 1, items(c))
        val m = c.masks.state.value.module!!
        assertEquals(members0 + 1, m.members.size)
        val raster = c.masks.state.value.forms.first { it.type == "raster" }
        assertEquals(src.op, (raster.geometry["source"] as kotlinx.serialization.json.JsonPrimitive).content)
        assertTrue(Masks.shapeLabel(raster).startsWith("raster mask"))
        // a source after the module is refused and changes nothing
        val later = if (fromCb.usable) fromEx else fromCb
        c.masks.select(if (user == cbrgb) exposure else cbrgb)
        val n1 = items(c)
        c.masks.addRaster(later)
        assertEquals(n1, items(c))
        assertTrue(c.masks.state.value.module!!.members.isEmpty())
        // undo takes the element away
        c.masks.select(user)
        c.undo()
        assertEquals(members0, c.masks.state.value.module!!.members.size)
    }

    @Test fun fulcrumReverseAndLockAsDesktop() = runBlocking {
        val c = controller()
        c.setView(BottomView.MASKS)
        c.masks.select(exposure)
        c.masks.setMode(MaskMode.UNIFORM)
        assertFalse("normal takes no fulcrum", c.masks.state.value.module!!.fulcrumUsed)
        c.masks.setBlendMode("multiply")
        assertTrue("multiply in scene-referred RGB takes the fulcrum", c.masks.state.value.module!!.fulcrumUsed)
        val n0 = items(c)
        c.masks.setFulcrum(1.5)
        assertEquals(1.5, c.masks.state.value.module!!.fulcrum, 1e-6)
        assertEquals(n0 + 1, items(c))
        c.masks.setFulcrum(40.0)
        assertEquals(Masks.FULCRUM_MAX, c.masks.state.value.module!!.fulcrum, 1e-6)
        c.masks.setBlendMode("normal")
        assertFalse(c.masks.state.value.module!!.fulcrumUsed)
        assertEquals("a mode without the fulcrum sets it back to 0 EV", 0.0, c.masks.state.value.module!!.fulcrum, 1e-9)
        c.masks.setReverse(true)
        assertTrue(c.masks.state.value.module!!.reverse)
        c.masks.setLocked(true)
        assertTrue(c.masks.state.value.module!!.locked)
        c.undo()
        assertFalse(c.masks.state.value.module!!.locked)
    }

    @Test fun colourCorrectionPadArithmetic() {
        // the pad spans -40..40 both ways (colorcorrection.c DT_COLORCORRECTION_MAX)
        assertEquals(-40.0, ColorPads.ccValue(0.0), 1e-9)
        assertEquals(0.0, ColorPads.ccValue(0.5), 1e-9)
        assertEquals(40.0, ColorPads.ccValue(1.0), 1e-9)
        assertEquals(40.0, ColorPads.ccValue(3.0), 1e-9)
        for (v in listOf(-40.0, -12.5, 0.0, 33.0)) assertEquals(v, ColorPads.ccValue(ColorPads.ccFraction(v)), 1e-9)
        val s = ColorPads.Split(loa = -20.0, lob = -20.0, hia = 20.0, hib = 20.0, saturation = 1.0)
        assertEquals(1, ColorPads.nearest(s, ColorPads.ccFraction(-20.0), ColorPads.ccFraction(-19.0), 0.1))
        assertEquals(2, ColorPads.nearest(s, ColorPads.ccFraction(21.0), ColorPads.ccFraction(20.0), 0.1))
        assertEquals(0, ColorPads.nearest(s, 0.5, 0.5, 0.1))
        assertEquals(setOf("loa", "lob"), ColorPads.ccWrites(1, 0.25, 0.75).keys)
        assertEquals(-20.0, ColorPads.ccWrites(1, 0.25, 0.75).getValue("loa").double, 1e-6)
        assertEquals(20.0, ColorPads.ccWrites(2, 0.25, 0.75).getValue("hib").double, 1e-6)
        assertTrue(ColorPads.ccWrites(0, 0.3, 0.3).isEmpty())
        assertEquals(5, ColorPads.ccReset(0, ColorPads.CC_DEFAULTS).size)
        // the grid's corners: grey lightness, opposite a and b
        val lo = ColorPads.ccCell(0, 0, 1.0)
        val hi = ColorPads.ccCell(ColorPads.CELLS - 1, ColorPads.CELLS - 1, 1.0)
        assertEquals(ColorPads.GREY_L, lo[0], 1e-9)
        assertEquals(-lo[1], hi[1], 1e-9)
    }

    @Test fun monochromeFilterArithmetic() {
        assertEquals(-128.0, ColorPads.monoValue(0.0), 1e-9)
        assertEquals(128.0, ColorPads.monoValue(1.0), 1e-9)
        assertEquals(0.75, ColorPads.monoFraction(64.0), 1e-9)
        // monochrome.c _color_filter: 1 at the filter's centre, smaller away from it, wider with a bigger size
        assertEquals(1.0, ColorPads.colorFilter(10.0, 10.0, 10.0, 10.0, 2.0), 1e-12)
        val near = ColorPads.colorFilter(30.0, 10.0, 10.0, 10.0, 2.0)
        val far = ColorPads.colorFilter(80.0, 10.0, 10.0, 10.0, 2.0)
        assertTrue(near > far)
        assertTrue(ColorPads.colorFilter(80.0, 10.0, 10.0, 10.0, 3.0) > far)
        assertEquals(ColorPads.MONO_SIZE_MAX, ColorPads.monoSize(2.0, 10.0), 1e-9)
        assertEquals(ColorPads.MONO_SIZE_MIN, ColorPads.monoSize(2.0, 0.01), 1e-9)
        assertEquals(ColorPads.MONO_SIZE_DEFAULT, ColorPads.monoReset().getValue("size").double, 1e-9)
    }

    @Test fun vignetteHandlesFollowVignetteC() {
        val p = VignetteParams(scale = 80.0, falloff = 50.0, cx = 0.0, cy = 0.0, autoratio = true, whratio = 1.0)
        val wd = 600.0; val ht = 400.0
        val s = VignetteMath.shape(p, wd, ht)
        assertEquals(300.0, s.cx, 1e-9)
        assertEquals(200.0, s.cy, 1e-9)
        assertEquals(240.0, s.w, 1e-9) // 80 % of half the width
        assertEquals(240.0 + 150.0, s.fx, 1e-9)
        // the handles desktop draws, and nothing elsewhere
        assertEquals(VignetteMath.GRAB_CENTER, VignetteMath.grab(s, 302.0, 199.0, 5.0))
        assertEquals(VignetteMath.GRAB_WIDTH, VignetteMath.grab(s, s.cx + s.w, s.cy, 5.0))
        assertEquals(VignetteMath.GRAB_HEIGHT, VignetteMath.grab(s, s.cx, s.cy - s.h, 5.0))
        assertEquals(VignetteMath.GRAB_FALLOFF_X, VignetteMath.grab(s, s.cx + s.fx, s.cy, 5.0))
        assertEquals(0, VignetteMath.grab(s, 10.0, 10.0, 5.0))
        // moving the centre: center = finger * 2 - 1, the shape follows the finger
        val moved = VignetteMath.move(p, VignetteMath.GRAB_CENTER, 0.75, 0.25, wd, ht)
        assertEquals(0.5, moved.cx, 1e-9)
        assertEquals(-0.5, moved.cy, 1e-9)
        val s2 = VignetteMath.shape(moved, wd, ht)
        assertEquals(450.0, s2.cx, 1e-9)
        assertEquals(100.0, s2.cy, 1e-9)
        assertEquals(setOf("center.x", "center.y"), VignetteMath.writes(p, moved).keys)
        // the fall-off handle pulled out: a larger fall-off, nothing else
        val f = VignetteMath.move(p, VignetteMath.GRAB_FALLOFF_X, (s.cx + s.fx + 30.0) / wd, 0.5, wd, ht)
        assertTrue(f.falloff > p.falloff)
        assertEquals(setOf("falloff_scale"), VignetteMath.writes(p, f).keys)
        assertTrue(abs(f.scale - p.scale) < 1e-12)
    }

    private fun iccBytes(): ByteArray = ByteArray(200).also { b -> "acsp".forEachIndexed { i, ch -> b[36 + i] = ch.code.toByte() } }

    @Test fun iccFileNamesAndHeaders() {
        assertEquals("my printer.icc", IccProfiles.fileName("Download/my printer.icc"))
        assertEquals("A.ICM", IccProfiles.fileName("A.ICM"))
        assertEquals(null, IccProfiles.fileName("photo.jpg"))
        assertEquals(null, IccProfiles.fileName(".icc"))
        assertTrue(IccProfiles.isIcc(iccBytes()))
        assertFalse(IccProfiles.isIcc(ByteArray(200)))
        assertFalse(IccProfiles.isIcc(iccBytes().copyOf(100)))
    }

    @Test fun iccImportReachesTheExportProfileList() = runBlocking {
        val c = controller()
        val out = InstanceKey("colorout", 0)
        val before = c.state.value.actionLists[out to 1]?.let { (it as kotlinx.serialization.json.JsonArray).size } ?: 0
        val n0 = items(c)
        c.icc.import(listOf("printer.icc" to iccBytes(), "notes.txt" to ByteArray(10), "fake.icc" to ByteArray(300)), "out")
        val ui = c.icc.ui.value
        assertTrue("the file is listed as loaded", ui.files.any { it.kind == "output" && it.file == "printer.icc" && it.loaded })
        assertFalse("a non-ICC file is not copied", ui.files.any { it.file == "notes.txt" || it.file == "fake.icc" })
        assertTrue(ui.note!!.contains("notes.txt"))
        assertTrue(File(ui.folderOut!!, "printer.icc").isFile)
        val after = (c.state.value.actionLists[out to 1] as kotlinx.serialization.json.JsonArray)
        assertEquals("the export profile list has the new file", before + 1, after.size)
        assertEquals("adding a profile is no history step", n0, items(c))
        // choosing it writes type and filename
        val idx = after.indexOfFirst { (it as kotlinx.serialization.json.JsonObject)["type"].toString().contains("DT_COLORSPACE_FILE") }
        c.chooseActionList(out, 1, idx)
        assertEquals(n0 + 1, items(c))
    }
}
