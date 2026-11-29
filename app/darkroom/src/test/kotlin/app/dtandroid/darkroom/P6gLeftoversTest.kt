// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.paramAt
import app.dtandroid.engine.fake.FakeGraduatedLine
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
 * Brief P6g (JVM, stand-in engine): the new buttons and pickers call their engine actions (levels and basic adjustments
 * "auto", colour harmonizer "analyze", basic adjustments' area, spektrafilm's two pickers); color balance's patches are
 * kept per instance between picks, passed with the next pick and forgotten on reset; graduated density's line gesture
 * (which end or the line a finger takes, the line after the drag, set_line's arguments, one history item, the
 * parameters from desktop's maths); raw denoise's page by the image; the stand-in's combobox defaults (denoise
 * (profiled) in wavelets mode).
 */
class P6gLeftoversTest {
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

    @Test fun autoAndAnalyzeButtonsCallTheirActionsOneItemEach() = runBlocking {
        val (c, e) = hooked()
        for ((op, node, action) in listOf(Triple("levels", 5, "auto"), Triple("basicadj", 9, "auto"), Triple("colorharmonizer", 2, "analyze"))) {
            val key = InstanceKey(op, 0)
            assertNotNull("$op's button $node is an action button", c.schema.modules.getValue(op).actionButtons[node])
            c.setEnabled(key, true)
            waitFor("$op on") { c.state.value.modules.first { it.key == key }.enabled }
            c.toggleExpanded(key)
            val n0 = c.state.value.history.items.size
            c.pressActionButton(key, node)
            waitFor("$op $action") { e.actions.any { it.first == op && it.second == action } }
            waitFor("$op one item") { c.state.value.history.items.size == n0 + 1 }
            c.toggleExpanded(key)
        }
        assertEquals(0.0117, num(c, InstanceKey("levels", 0), "levels[0]")!!, 1e-9)
        assertEquals(0.25, num(c, InstanceKey("colorharmonizer", 0), "anchor_hue")!!, 1e-9)
        // basic adjustments' area tool is a picker that calls the same action with the area
        val ba = InstanceKey("basicadj", 0)
        c.toggleExpanded(ba)
        c.togglePicker(ba, 10)
        waitFor("auto area") { e.actions.any { it.first == "basicadj" && it.second == "auto" && it.third.containsKey("area") } }
        // spektrafilm's two pickers
        val sf = InstanceKey("spektrafilm", 0)
        c.toggleExpanded(sf)
        for ((node, which) in listOf(100 to "boost", 101 to "scale")) {
            assertNotNull(c.schema.modules.getValue("spektrafilm").pickers[node]?.action)
            c.togglePicker(sf, node)
            waitFor("spektrafilm $which") { e.actions.any { it.first == "spektrafilm" && it.second == "pick" && it.third["which"] == JsonPrimitive(which) } }
            c.togglePicker(sf, node)
        }
    }

    @Test fun colorBalancePatchesAreKeptPerInstanceAndForgottenOnReset() = runBlocking {
        val (c, e) = hooked()
        val cb = InstanceKey("colorbalance", 0)
        val m = c.schema.modules.getValue("colorbalance")
        assertEquals(9, m.pickers.size)
        assertTrue(m.pickers.values.all { it.action?.panelState == "patches" && it.area && !it.point })
        c.setEnabled(cb, true)
        c.toggleExpanded(cb)
        // the gain factor: the first pick has no patches to pass
        val n0 = c.state.value.history.items.size
        c.togglePicker(cb, 22)
        waitFor("gain factor") { e.actions.any { it.first == "colorbalance" && it.third["which"] == JsonPrimitive("gain_factor") } }
        assertNull("nothing kept yet", e.actions.first { it.third["which"] == JsonPrimitive("gain_factor") }.third["patches"])
        waitFor("patches kept") { c.state.value.panelState[cb to "patches"] != null }
        waitFor("one item") { c.state.value.history.items.size == n0 + 1 }
        val kept = c.state.value.panelState.getValue(cb to "patches") as JsonObject
        assertEquals(1, ((kept["luma_flags"] as JsonArray)[2] as JsonPrimitive).intOrNull)
        c.togglePicker(cb, 22)
        // neutralize colors: passes what the panel kept; the answer's patches replace it
        c.togglePicker(cb, 30)
        waitFor("neutralize") { e.actions.any { it.third["which"] == JsonPrimitive("neutralize_colors") } }
        val sent = e.actions.first { it.third["which"] == JsonPrimitive("neutralize_colors") }.third
        assertEquals("the kept patches go with the pick", kept, sent["patches"])
        waitFor("colour patches from the area") {
            ((c.state.value.panelState[cb to "patches"] as? JsonObject)?.get("color_flags") as? JsonArray)?.all { (it as JsonPrimitive).intOrNull == 2 } == true
        }
        c.togglePicker(cb, 30)
        // the module's reset forgets them (desktop's gui_reset)
        c.reset(cb)
        waitFor("forgotten") { c.state.value.panelState[cb to "patches"] == null }
    }

    @Test fun graduatedLineHitAndDragAreDesktops() {
        val l = listOf(0.1, 0.5, 0.9, 0.5)
        assertEquals("near end a", 1, GraduatedLine.hit(l, 0.11, 0.51, 0.03, 0.04))
        assertEquals("near end b", 2, GraduatedLine.hit(l, 0.88, 0.48, 0.03, 0.04))
        assertEquals("on the line", 3, GraduatedLine.hit(l, 0.5, 0.52, 0.03, 0.04))
        assertEquals("away from it", 0, GraduatedLine.hit(l, 0.5, 0.6, 0.03, 0.04))
        assertEquals(listOf(0.2, 0.3, 0.9, 0.5), GraduatedLine.dragged(l, 1, 0.1 to 0.5, 0.2 to 0.3))
        assertEquals(listOf(0.1, 0.5, 0.8, 0.7), GraduatedLine.dragged(l, 2, 0.9 to 0.5, 0.8 to 0.7))
        val whole = GraduatedLine.dragged(l, 3, 0.5 to 0.5, 0.55 to 0.4)
        for ((a, b) in whole.zip(listOf(0.15, 0.4, 0.95, 0.4))) assertEquals(b, a, 1e-12)
        val args = GraduatedLine.setLineArgs(whole, 3)
        assertEquals(JsonPrimitive(true), args["whole"])
        assertEquals(4, (args["line"] as JsonArray).size)
    }

    @Test fun graduatedLineMathsAsDesktop() {
        val w = 600.0; val h = 400.0
        // the default line: offset 50, rotation 0: 10 % to 90 % of the width at half the height
        assertEquals(listOf(0.1, 0.5, 0.9, 0.5), FakeGraduatedLine.pointsFromGrad(0.0, 50.0, w, h))
        // a horizontal line moved up to 30 % of the height: offset 30, rotation 0
        val (r1, o1) = FakeGraduatedLine.gradFromPoints(0.1, 0.3, 0.9, 0.3, w, h)
        assertEquals(0.0, r1, 0.01)
        assertEquals(30.0, o1, 0.01)
        // turned (b lower than a): a negative rotation; drawn again, its ends lie on the same line
        val (r2, o2) = FakeGraduatedLine.gradFromPoints(0.2, 0.2, 0.8, 0.6, w, h)
        assertTrue("rotation $r2", r2 < -10.0)
        val p = FakeGraduatedLine.pointsFromGrad(r2, o2, w, h)
        for (k in 0..1) {
            val x = p[2 * k]; val y = p[2 * k + 1]
            val d = abs((0.8 - 0.2) * (0.2 - y) - (0.2 - x) * (0.6 - 0.2)) / Math.hypot(0.6, 0.4)
            assertTrue("drawn end $k off the line by $d", d < 1e-3)
        }
    }

    @Test fun graduatedLineDragIsOneHistoryItem() = runBlocking {
        val (c, e) = hooked()
        val g = InstanceKey(GRADUATEDND_OP, 0)
        c.setEnabled(g, true)
        c.toggleExpanded(g)
        c.gradLine.sync(c.gradLine.wanted(c.state.value))
        waitFor("line") { c.gradLine.state.value.line != null }
        assertTrue(c.gradLine.active(c.state.value))
        val l = c.gradLine.state.value.line!!
        val n0 = c.state.value.history.items.size
        // end b dragged down
        assertTrue(c.gradLine.touchDown(l[2], l[3], 0.03, 0.04))
        for (i in 1..5) c.gradLine.touchMove(l[2], l[3] + 0.04 * i)
        c.gradLine.touchUp()
        waitFor("set_line") { e.actions.any { it.second == "set_line" } }
        waitFor("one item") { c.state.value.history.items.size == n0 + 1 }
        val sent = e.actions.last { it.second == "set_line" }.third
        assertEquals(JsonPrimitive(false), sent["whole"])
        val rot = num(c, g, "rotation")!!
        assertTrue("turned: rotation $rot", rot < -1.0)
        waitFor("line follows") { c.gradLine.state.value.dragging == 0 && c.gradLine.state.value.line != l }
        // a finger away from the line: not taken, nothing written
        assertTrue(!c.gradLine.touchDown(0.5, 0.95, 0.03, 0.04))
        assertEquals(n0 + 1, c.state.value.history.items.size)
    }

    @Test fun rawDenoiseShowsOnePageByTheImage() {
        val m = TestSetup.schema.modules.getValue("rawdenoise")
        val rp = m.rawPages.getValue(0)
        assertEquals(3, rp.page(isRaw = true))
        assertEquals(1, rp.page(isRaw = false))
        assertTrue((m.control(1) as Control.Page).children.any { it is Control.Label })
    }

    @Test fun standInStartsDenoiseInWavelets() = runBlocking {
        val (c, _) = TestSetup.controller(tmp.root)
        val d = c.state.value.modules.first { it.key.op == "denoiseprofile" }
        assertEquals(JsonPrimitive("MODE_WAVELETS"), d.params["mode"])
    }
}
