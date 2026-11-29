// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.paramAt
import app.dtandroid.schema.Control
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.math.abs

/**
 * Brief P6h (JVM, stand-in engine): graduated density's new line (long press, then drag: desktop's right-button drag)
 * is one set_line with both ends where the finger was held and lifted; a long press that does not move writes nothing.
 * Item 2: the two-finger turn's maths (desktop's sign rules for ellipse and gradient, mirrored views); a mask's ellipse
 * turned while edited is written with "done" (one item); retouch's selected ellipse turned is one item; a circle ignores
 * the gesture. Item 3: the wavelet decompose bar's clamps and box colours as retouch.c; each change one item.
 */
class P6hTest {
    @get:Rule val tmp = TemporaryFolder()

    private class Hooked(val e: app.dtandroid.engine.api.DarktableEngine) : app.dtandroid.engine.api.DarktableEngine by e {
        val actions = java.util.Collections.synchronizedList(ArrayList<Triple<String, String, JsonObject>>())
        override suspend fun moduleAction(op: String, priority: Int, action: String, args: JsonObject): kotlinx.serialization.json.JsonElement {
            actions += Triple(op, action, args)
            return e.moduleAction(op, priority, action, args)
        }
    }

    private fun hooked(): Pair<DarkroomController, Hooked> {
        val dir = tmp.root
        val engine = Hooked(InterfacePreview.engine(TestSetup.schemaText, app.dtandroid.engine.fake.FakeEngine.Timing.NONE))
        runBlocking { engine.init(app.dtandroid.engine.api.EnginePaths(dir.path, dir.path, dir.path, dir.path, dir.path)) }
        val c = DarkroomController(engine, TestSetup.schema, TestSetup.builtins, TestSetup.layouts(dir),
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default), previewMaxSize = 600)
        c.setViewport(Viewport(400, 300))
        runBlocking { c.start(InterfacePreview.series(java.io.File(dir, "series")), 0, filmstrip = false, thumbnails = false) }
        return c to engine
    }

    private suspend fun waitFor(what: String, cond: () -> Boolean) =
        try { withTimeout(10_000) { while (!runCatching(cond).getOrDefault(false)) delay(5) } } catch (e: Exception) { throw AssertionError("timed out: $what") }

    private fun num(c: DarkroomController, key: InstanceKey, path: String) =
        (c.state.value.modules.first { it.key == key }.params.paramAt(path) as? JsonPrimitive)?.doubleOrNull

    private fun gradOpen(c: DarkroomController): InstanceKey = runBlocking {
        val g = InstanceKey(GRADUATEDND_OP, 0)
        c.setEnabled(g, true)
        c.toggleExpanded(g)
        c.gradLine.sync(c.gradLine.wanted(c.state.value))
        waitFor("line") { c.gradLine.state.value.line != null }
        g
    }

    @Test fun graduatedNewLineIsOneSetLineFromHeldToLifted() = runBlocking {
        val (c, e) = hooked()
        val g = gradOpen(c)
        val l = c.gradLine.state.value.line!!
        val n0 = c.state.value.history.items.size
        // a finger away from the line does not take it ...
        assertTrue(!c.gradLine.touchDown(0.3, 0.2, 0.03, 0.04))
        // ... held: a new line starts there, end b follows the finger
        assertTrue(c.gradLine.newLineStart(0.3, 0.2))
        assertEquals(2, c.gradLine.state.value.dragging)
        for (i in 1..5) c.gradLine.touchMove(0.3 + 0.08 * i, 0.2 + 0.1 * i)
        assertEquals(listOf(0.3, 0.2, 0.7, 0.7), c.gradLine.state.value.live!!.map { Math.round(it * 1e6) / 1e6 })
        c.gradLine.touchUp()
        waitFor("set_line") { e.actions.any { it.second == "set_line" } }
        waitFor("one item") { c.state.value.history.items.size == n0 + 1 }
        val sent = e.actions.last { it.second == "set_line" }.third
        assertEquals(JsonPrimitive(false), sent["whole"])
        val line = (sent["line"] as JsonArray).map { (it as JsonPrimitive).doubleOrNull!! }
        assertEquals(listOf(0.3, 0.2, 0.7, 0.7), line.map { Math.round(it * 1e6) / 1e6 })
        val rot = num(c, g, "rotation")!!
        assertTrue("a falling line turns clockwise: rotation $rot", rot < -1.0)
        waitFor("line follows") { c.gradLine.state.value.dragging == 0 && c.gradLine.state.value.line != l }
    }

    @Test fun graduatedLongPressWithoutMoveWritesNothing() = runBlocking {
        val (c, e) = hooked()
        gradOpen(c)
        val n0 = c.state.value.history.items.size
        assertTrue(c.gradLine.newLineStart(0.4, 0.4))
        c.gradLine.touchUp()
        delay(200)
        assertTrue(e.actions.none { it.second == "set_line" })
        assertEquals(n0, c.state.value.history.items.size)
        assertEquals(0, c.gradLine.state.value.dragging)
    }

    @Test fun rotationMathsAsDesktop() {
        // fingers' line from flat to pointing down-right on the screen (y down): +30 degrees
        val a0 = ShapeRotate.angle(0.0, 0.0, 10.0, 0.0)
        val a1 = ShapeRotate.angle(0.0, 0.0, 10.0, 10.0 * Math.tan(Math.toRadians(30.0)))
        assertEquals(30.0, ShapeRotate.delta(a0, a1), 1e-9)
        // ellipse.c: rotation += dv; gradient.c: rotation -= dv; both the other way when mirrored
        assertEquals(40.0, ShapeRotate.rotated("ellipse", 10.0, 30.0, false), 1e-9)
        assertEquals(-20.0, ShapeRotate.rotated("ellipse", 10.0, 30.0, true), 1e-9)
        assertEquals(-20.0, ShapeRotate.rotated("gradient", 10.0, 30.0, false), 1e-9)
        assertEquals(40.0, ShapeRotate.rotated("gradient", 10.0, 30.0, true), 1e-9)
        assertEquals(10.0, ShapeRotate.rotated("circle", 10.0, 30.0, false), 1e-9)
        // across the -180/180 seam: the shortest turn, kept in the sliders' range
        assertEquals(20.0, ShapeRotate.delta(170.0, -170.0), 1e-9)
        assertEquals(-170.0, ShapeRotate.rotated("ellipse", 170.0, 20.0, false), 1e-9)
        assertEquals(180.0, ShapeRotate.wrap(-180.0), 1e-9)
        // the axes taken back unchanged: not mirrored; x flipped (a mirror): mirrored; a quarter turn: not mirrored
        assertTrue(!ShapeRotate.mirrored(0.5 to 0.5, 0.6 to 0.5, 0.5 to 0.6, 100, 100))
        assertTrue(ShapeRotate.mirrored(0.5 to 0.5, 0.4 to 0.5, 0.5 to 0.6, 100, 100))
        assertTrue(!ShapeRotate.mirrored(0.5 to 0.5, 0.5 to 0.6, 0.4 to 0.5, 100, 100))
        // the live outline turns about its centre on the screen: a point right of it turned 90 degrees on a 2:1 picture
        val p = ShapeRotate.turnPoints(listOf(0.6 to 0.5), 0.5 to 0.5, 90.0, 200.0, 100.0)[0]
        assertEquals(0.5, p.first, 1e-9)
        assertEquals(0.7, p.second, 1e-9)
    }

    @Test fun maskEllipseTurnedIsWrittenOnLiftAsOneItem() = runBlocking {
        val (c, _) = hooked()
        val exposure = InstanceKey("exposure", 0)
        c.setView(BottomView.MASKS)
        c.masks.select(exposure)
        waitFor("exposure's mask read") { c.masks.state.value.module?.key == exposure }
        c.masks.startDraw(ShapeType.CIRCLE)
        assertTrue("a circle does not turn", !c.masks.spinnable() && !c.masks.spinBegin())
        c.masks.cancelDraw()
        c.masks.startDraw(ShapeType.ELLIPSE)
        c.masks.touchDown(0.4, 0.5); c.masks.touchUp()
        c.masks.finishDraw()
        val id = c.masks.state.value.selected!!
        val n0 = c.state.value.history.items.size
        val r0 = (c.masks.state.value.forms.first { it.id == id }.geometry["rotation"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
        c.masks.startEdit(id)
        assertTrue(c.masks.spinnable())
        assertTrue(c.masks.spinBegin())
        c.masks.spinTo(10.0); c.masks.spinTo(25.0)
        assertEquals("nothing written while the fingers turn", n0, c.state.value.history.items.size)
        c.masks.spinEnd()
        assertEquals(ShapeRotate.wrap(r0 + 25.0), c.masks.state.value.draw!!.rotation, 1e-9)
        // brief P6i item 3.2: written when the fingers lift, one item, the edit still open
        waitFor("one item on the lift") { c.state.value.history.items.size == n0 + 1 }
        waitFor("the form turned") {
            ((c.masks.state.value.forms.first { it.id == id }.geometry["rotation"] as? JsonPrimitive)?.doubleOrNull ?: 0.0)
                .let { kotlin.math.abs(it - ShapeRotate.wrap(r0 + 25.0)) < 1e-6 }
        }
        assertTrue("the edit stays open", c.masks.state.value.draw?.editing == id)
        // leaving the edit keeps the turn
        c.masks.cancelDraw()
        val r1 = (c.masks.state.value.forms.first { it.id == id }.geometry["rotation"] as JsonPrimitive).doubleOrNull!!
        assertEquals(ShapeRotate.wrap(r0 + 25.0), r1, 1e-6)
        assertEquals(n0 + 1, c.state.value.history.items.size)
    }

    @Test fun retouchEllipseTurnedIsOneItemCircleIgnores() = runBlocking {
        val (c, _) = hooked()
        val rk = InstanceKey(RETOUCH_OP, 0)
        waitFor("photo open") { c.state.value.modules.any { it.key == rk } && !c.state.value.loading }
        c.toggleExpanded(rk)
        c.retouch.open(rk)
        waitFor("retouch read") { c.retouch.state.value.st != null }
        val t = 0.01
        // a circle: no rotation, the gesture is not taken
        c.retouch.setTool(RetouchTool.CIRCLE)
        assertTrue(c.retouch.touchDown(0.3, 0.3, t, t)); c.retouch.touchUp(0.3, 0.3, t, t)
        waitFor("circle") { c.retouch.state.value.st!!.shapes.size == 1 && c.retouch.state.value.selected != null }
        assertTrue(!c.retouch.spinnable() && !c.retouch.spinBegin())
        // an ellipse
        c.retouch.setTool(RetouchTool.ELLIPSE)
        assertTrue(c.retouch.touchDown(0.6, 0.6, t, t)); c.retouch.touchUp(0.6, 0.6, t, t)
        waitFor("ellipse") { c.retouch.state.value.st!!.shapes.size == 2 && c.retouch.state.value.selectedShape?.type == "ellipse" }
        val id = c.retouch.state.value.selected!!
        val r0 = (c.retouch.state.value.selectedShape!!.geometry["rotation"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
        val n0 = c.state.value.history.items.size
        assertTrue(c.retouch.spinBegin())
        c.retouch.spinTo(-15.0); c.retouch.spinTo(-40.0)
        assertEquals(-40.0, c.retouch.state.value.spin!!.screen, 1e-9)
        c.retouch.spinEnd()
        waitFor("one item") { c.state.value.history.items.size == n0 + 1 && c.retouch.state.value.spin == null }
        waitFor("rotation read back") {
            (c.retouch.state.value.st!!.shapes.first { it.id == id }.geometry["rotation"] as? JsonPrimitive)?.doubleOrNull?.let { abs(it - ShapeRotate.wrap(r0 - 40.0)) < 1e-6 } == true
        }
        assertEquals(n0 + 1, c.state.value.history.items.size)
    }

    @Test fun waveletBarAsDesktop() {
        val b = WaveletBar(0, 0, 0)
        // rt_num_scales_update: clamped to 0 .. 15
        assertEquals(15, b.with(num = 40).num)
        assertEquals(0, b.with(num = -1).num)
        // rt_merge_from_scale_update: 0 .. num; a lower number of scales pulls merge from down
        val m = WaveletBar(6, 2, 4)
        assertEquals(6, m.with(merge = 9).merge)
        assertEquals(WaveletBar(3, 2, 3), m.with(num = 3))
        // rt_curr_scale_update: 0 .. 16 (the residual box after 15 scales)
        assertEquals(16, m.with(curr = 99).curr)
        // rt_wdbar_draw's colours: 0 the image, 1..num active, merge..num merged, num+1 residual, the rest inactive
        assertEquals(WaveletBar.Box.ORIGINAL, m.box(0))
        assertEquals(WaveletBar.Box.ACTIVE, m.box(3))
        assertEquals(WaveletBar.Box.MERGE, m.box(4))
        assertEquals(WaveletBar.Box.MERGE, m.box(6))
        assertEquals(WaveletBar.Box.RESIDUAL, m.box(7))
        assertEquals(WaveletBar.Box.INACTIVE, m.box(8))
        assertEquals(17, WaveletBar.BOXES)
    }

    @Test fun waveletBarChangesAreOneItemEach() = runBlocking {
        val (c, _) = hooked()
        val rk = InstanceKey(RETOUCH_OP, 0)
        waitFor("photo open") { c.state.value.modules.any { it.key == rk } && !c.state.value.loading }
        c.toggleExpanded(rk)
        c.retouch.open(rk)
        waitFor("retouch read") { c.retouch.state.value.st != null }
        val n0 = c.state.value.history.items.size
        c.retouch.setScales(num = 5)
        waitFor("scales") { c.retouch.state.value.st!!.numScales == 5 }
        assertEquals(n0 + 1, c.state.value.history.items.size)
        c.retouch.setScales(merge = 3)
        waitFor("merge from") { c.retouch.state.value.st!!.mergeFromScale == 3 }
        c.retouch.setScales(curr = 2)
        waitFor("current") { c.retouch.state.value.st!!.currScale == 2 }
        assertEquals(n0 + 3, c.state.value.history.items.size)
        // the same value again: nothing written
        c.retouch.setScales(curr = 2)
        delay(100)
        assertEquals(n0 + 3, c.state.value.history.items.size)
        // fewer scales than merge from: both in one item
        c.retouch.setScales(num = 2)
        waitFor("merge follows") { c.retouch.state.value.st!!.numScales == 2 && c.retouch.state.value.st!!.mergeFromScale == 2 }
        assertEquals(n0 + 4, c.state.value.history.items.size)
    }

    @Test fun checkerCornerMathsAsDesktop() {
        val b = listOf(0.2, 0.25, 0.8, 0.25, 0.8, 0.75, 0.2, 0.75)
        // the corner within the touch box, the nearest when two are; none elsewhere (desktop: 15 px of the preview)
        assertEquals(0, ColorChecker.corner(b, 0.21, 0.26, 0.03, 0.04))
        assertEquals(2, ColorChecker.corner(b, 0.79, 0.76, 0.03, 0.04))
        assertEquals(-1, ColorChecker.corner(b, 0.5, 0.5, 0.03, 0.04))
        val tight = listOf(0.5, 0.5, 0.52, 0.5, 0.52, 0.52, 0.5, 0.52)
        assertEquals(1, ColorChecker.corner(tight, 0.519, 0.501, 0.05, 0.05))
        // _update_bounding_box on the active node only
        assertEquals(listOf(0.2, 0.25, 0.8, 0.25, 0.85, 0.7, 0.2, 0.75), ColorChecker.moved(b, 2, 0.05, -0.05).map { Math.round(it * 1e9) / 1e9 })
        // desktop's report without its markup
        assertEquals("Profile quality report: good\noutput ΔE: \tavg. 1.20", ColorChecker.plain("\n<b>Profile quality report: good</b>\noutput ΔE: \tavg. 1.20"))
    }
}
