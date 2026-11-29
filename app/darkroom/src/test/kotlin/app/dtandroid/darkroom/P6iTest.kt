// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.math.hypot

/**
 * Brief P6i (JVM, stand-in engine): liquify's gestures and their maths. The handle drags as desktop's mouse_moved (a
 * centre takes its handles and the neighbouring control points along; smooth and symmetrical nodes keep the other
 * control point opposite; feathering as a fraction of the radius, at most 1, in pixels of the picture); the pinch
 * scales the radius about the centre; the hit test (centres first, control points only of nodes that are not
 * autosmooth, feathering only on the selected node). Through the controller: the point tool's press and drag is one
 * add_point with the strength where the finger lifted (one history item) and leaves the node tool on; a handle dragged
 * is one move on the lift; a tap selects; a long press deletes; the line tool's taps and "finish" are one add_path; a
 * pinch on the selected node is one move of its radius.
 */
class P6iTest {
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

    private fun node(i: Int, kind: String, c: LiqP, prev: Int = -1, next: Int = -1, type: String = "autosmooth",
                     c1: LiqP? = null, c2: LiqP? = null) =
        LiqNode(i, kind, prev, next, type, "linear", c, c.first + 0.1 to c.second, c.first + 0.05 to c.second + 0.05, c1, c2)

    private fun near(a: LiqP, b: LiqP, tol: Double = 1e-9) {
        assertEquals(a.first, b.first, tol); assertEquals(a.second, b.second, tol)
    }

    // ------------------------------------------------------------------ the maths

    @Test fun centreDragTakesHandlesAndNeighbourControlPoints() {
        val ns = listOf(
            node(0, "move", 0.2 to 0.2, next = 1),
            node(1, "curve", 0.5 to 0.5, prev = 0, next = 2, c1 = 0.3 to 0.3, c2 = 0.4 to 0.45),
            node(2, "curve", 0.8 to 0.5, prev = 1, c1 = 0.6 to 0.55, c2 = 0.7 to 0.5),
        )
        val out = Liquify.dragged(ns, 1, "center", 0.55 to 0.45, 400.0, 300.0)
        near(0.55 to 0.45, out[1].center)
        near(0.65 to 0.45, out[1].radius)
        near(0.6 to 0.5, out[1].strength)
        // its own ctrl2 (curve) and the next curve's ctrl1 move with it
        near(0.45 to 0.4, out[1].ctrl2!!)
        near(0.65 to 0.5, out[2].ctrl1!!)
        // the node before is a move node: nothing to move there
        assertEquals(ns[0], out[0])
    }

    @Test fun controlPointsOfSmoothAndSymmetricalNodes() {
        val ns = listOf(
            node(0, "move", 0.1 to 0.5, next = 1),
            node(1, "curve", 0.5 to 0.5, prev = 0, next = 2, type = "symmetrical", c1 = 0.2 to 0.5, c2 = 0.4 to 0.5),
            node(2, "curve", 0.9 to 0.5, prev = 1, c1 = 0.6 to 0.5, c2 = 0.8 to 0.5),
        )
        // node 1 symmetrical: dragging its ctrl2 mirrors node 2's ctrl1 about node 1's centre
        val sym = Liquify.dragged(ns, 1, "ctrl2", 0.45 to 0.4, 400.0, 400.0)
        near(0.45 to 0.4, sym[1].ctrl2!!)
        near(0.55 to 0.6, sym[2].ctrl1!!, 1e-12)
        // smooth: the other control point keeps its length, opposite direction
        val sm = ns.mapIndexed { i, n -> if (i == 1) n.copy(nodeType = "smooth") else n }
        val out = Liquify.dragged(sm, 1, "ctrl2", 0.5 to 0.4, 400.0, 400.0)
        near(0.5 to 0.6, out[2].ctrl1!!, 1e-12)
        // ctrl1 of node 2 dragged: node 1 (smooth) turns its ctrl2 opposite
        val out2 = Liquify.dragged(sm, 2, "ctrl1", 0.5 to 0.7, 400.0, 400.0)
        near(0.5 to 0.4, out2[1].ctrl2!!, 1e-12)
    }

    @Test fun featheringIsAFractionOfTheRadiusInPixels() {
        // radius 0.1 of the width on a 400 x 200 picture: 40 pixels to the right
        val n = node(0, "move", 0.5 to 0.5)
        // 0.05 down = 10 pixels: a quarter
        val out = Liquify.dragged(listOf(n), 0, "hardness1", 0.5 to 0.55, 400.0, 200.0)
        assertEquals(0.25, out[0].control1, 1e-9)
        val beyond = Liquify.dragged(listOf(n), 0, "hardness2", 0.9 to 0.5, 400.0, 200.0)
        assertEquals(1.0, beyond[0].control2, 1e-12)
        near(0.525 to 0.5, Liquify.hardness(out[0], 1))
    }

    @Test fun pinchScalesTheRadiusAboutTheCentre() {
        val n = node(0, "move", 0.4 to 0.3)
        near(0.6 to 0.3, Liquify.pinched(n, 2.0))
        near(0.45 to 0.3, Liquify.pinched(n, 0.5))
    }

    @Test fun hitTest() {
        val ns = listOf(
            node(0, "move", 0.2 to 0.2, next = 1),
            node(1, "curve", 0.5 to 0.5, prev = 0, c1 = 0.3 to 0.35, c2 = 0.45 to 0.45),
        )
        val r = 0.02
        assertEquals(1 to "center", Liquify.hit(ns, null, 0.505, 0.5, r, r, 400.0, 400.0))
        assertEquals(0 to "strength", Liquify.hit(ns, null, 0.25, 0.25, r, r, 400.0, 400.0))
        assertEquals(0 to "radius", Liquify.hit(ns, null, 0.3, 0.2, r, r, 400.0, 400.0))
        // autosmooth: no control point handles (desktop); a cusp node shows its ctrl2
        assertNull(Liquify.hit(ns, null, 0.45, 0.45 + 0.001, 0.005, 0.005, 400.0, 400.0))
        val cusp = ns.mapIndexed { i, n -> if (i == 1) n.copy(nodeType = "cusp") else n }
        assertEquals(1 to "ctrl2", Liquify.hit(cusp, null, 0.45, 0.451, 0.005, 0.005, 400.0, 400.0))
        // feathering handles only on the selected node: control1 0.5 of the radius (0.1 to the right)
        assertNull(Liquify.hit(ns, null, 0.25, 0.2, 0.005, 0.005, 400.0, 400.0))
        assertEquals(0 to "hardness1", Liquify.hit(ns, 0, 0.25, 0.2, 0.005, 0.005, 400.0, 400.0))
        // nothing near
        assertNull(Liquify.hit(ns, null, 0.9, 0.9, r, r, 400.0, 400.0))
    }

    // ------------------------------------------------------------------ the controller

    private fun open(c: DarkroomController): InstanceKey = runBlocking {
        val k = InstanceKey(LIQUIFY_OP, 0)
        waitFor("photo open") { c.state.value.modules.any { it.key == k } && !c.state.value.loading }
        c.toggleExpanded(k)
        c.liquify.setPictureSize(400, 300)
        c.liquify.sync(c.liquify.wanted(c.state.value))
        waitFor("liquify read") { c.liquify.state.value.key == k }
        k
    }

    private fun items(c: DarkroomController) = c.state.value.history.items.size

    @Test fun pointToolPressDragIsOneItemThenNodeTool() = runBlocking {
        val (c, e) = hooked()
        open(c)
        c.liquify.setTool(LiquifyTool.POINT)
        assertTrue(c.liquify.active(c.state.value))
        val n0 = items(c)
        assertTrue(c.liquify.touchDown(0.5, 0.5, 0.02, 0.02))
        c.liquify.touchMove(0.55, 0.52, 0.005)
        c.liquify.touchMove(0.6, 0.55, 0.005)
        c.liquify.touchUp(0.6, 0.55, moved = true)
        waitFor("one item") { items(c) == n0 + 1 }
        waitFor("the node") { c.liquify.state.value.nodes.size == 1 }
        val n = c.liquify.state.value.nodes[0]
        near(0.5 to 0.5, n.center)
        near(0.6 to 0.55, n.strength)
        assertEquals(LiquifyTool.NODE, c.liquify.state.value.tool)
        assertEquals("1 | 1", c.liquify.state.value.label)
        val a = e.actions.last { it.second == "add_point" }.third
        assertEquals(0.5, ((a["point"] as JsonArray)[0] as JsonPrimitive).doubleOrNull!!, 1e-12)
        // the next point's stamp keeps this strength (desktop's preferences): 0.1 x 0.05 of a 400 x 300 picture
        assertEquals(hypot(40.0, 15.0) / 300.0, c.liquify.stampStrength, 1e-9)
    }

    @Test fun handleDragIsOneMoveOnTheLiftTapSelectsLongPressDeletes() = runBlocking {
        val (c, e) = hooked()
        open(c)
        c.liquify.setTool(LiquifyTool.POINT)
        c.liquify.touchDown(0.4, 0.4, 0.02, 0.02); c.liquify.touchUp(0.4, 0.4, moved = false)
        waitFor("a point") { c.liquify.state.value.nodes.size == 1 && c.liquify.state.value.tool == LiquifyTool.NODE }
        val st = c.liquify.state.value.nodes[0].strength
        val n0 = items(c)
        // the strength handle dragged
        assertTrue(c.liquify.touchDown(st.first, st.second, 0.02, 0.02))
        assertEquals("strength", c.liquify.state.value.drag!!.handle)
        c.liquify.touchMove(0.45, 0.6, 0.005)
        // while the finger moves the photo shows the handle there, nothing is written
        near(0.45 to 0.6, c.liquify.shown()[0].strength)
        assertEquals(n0, items(c))
        c.liquify.touchUp(0.45, 0.6, moved = true)
        waitFor("one move") { items(c) == n0 + 1 }
        waitFor("read back") { c.liquify.state.value.drag == null }
        near(0.45 to 0.6, c.liquify.state.value.nodes[0].strength)
        assertEquals("strength", (e.actions.last { it.second == "move" }.third["handle"] as JsonPrimitive).content)
        // a tap on the centre selects (nothing written)
        c.liquify.select(null)
        assertTrue(c.liquify.touchDown(0.4, 0.4, 0.02, 0.02))
        assertTrue(c.liquify.holdsCentre())
        c.liquify.touchUp(0.4, 0.4, moved = false)
        assertEquals(0, c.liquify.state.value.selected)
        assertEquals(n0 + 1, items(c))
        // a pinch on the selected node: its radius doubled, one item
        assertTrue(c.liquify.pinchBegin())
        c.liquify.pinchTo(2.0)
        val r0 = c.liquify.state.value.nodes[0].radius
        c.liquify.pinchEnd()
        waitFor("one radius move") { items(c) == n0 + 2 && c.liquify.state.value.pinch == null }
        val r1 = c.liquify.state.value.nodes[0].radius
        assertEquals(2 * (r0.first - 0.4), r1.first - 0.4, 1e-9)
        // a long press on the centre deletes the node
        assertTrue(c.liquify.touchDown(0.4, 0.4, 0.02, 0.02))
        c.liquify.longPress()
        waitFor("deleted") { c.liquify.state.value.nodes.isEmpty() && items(c) == n0 + 3 }
        assertEquals("0 | 0", c.liquify.state.value.label)
    }

    @Test fun lineToolTapsAndFinishAreOnePath() = runBlocking {
        val (c, e) = hooked()
        open(c)
        c.liquify.setTool(LiquifyTool.LINE)
        val n0 = items(c)
        for (p in listOf(0.2 to 0.3, 0.4 to 0.35, 0.6 to 0.3)) {
            assertTrue(c.liquify.touchDown(p.first, p.second, 0.02, 0.02))
            c.liquify.touchUp(p.first, p.second, moved = false)
        }
        // a drag does not place a node
        c.liquify.touchDown(0.7, 0.7, 0.02, 0.02); c.liquify.touchMove(0.8, 0.8, 0.005); c.liquify.touchUp(0.8, 0.8, moved = true)
        assertEquals(3, c.liquify.state.value.path.size)
        assertEquals(n0, items(c))
        c.liquify.finishPath()
        waitFor("one item") { items(c) == n0 + 1 }
        assertEquals(3, c.liquify.state.value.nodes.size)
        assertEquals(listOf("move", "line", "line"), c.liquify.state.value.nodes.map { it.kind })
        assertEquals("line", (e.actions.last { it.second == "add_path" }.third["kind"] as JsonPrimitive).content)
        assertTrue(c.liquify.state.value.path.isEmpty())
        // the panel's buttons: segment to curve, warp type, delete the path; one item each
        c.liquify.toggleSegment(1)
        waitFor("curve") { c.liquify.state.value.nodes[1].kind == "curve" && items(c) == n0 + 2 }
        c.liquify.setWarpType(0, "radial_grow")
        waitFor("grow") { c.liquify.state.value.nodes[0].warpType == "radial_grow" && items(c) == n0 + 3 }
        c.liquify.addNodeBefore(2)
        waitFor("four nodes") { c.liquify.state.value.nodes.size == 4 && items(c) == n0 + 4 }
        c.liquify.delete(0, path = true)
        waitFor("no nodes") { c.liquify.state.value.nodes.isEmpty() && items(c) == n0 + 5 }
        // undo brings the path back
        c.undo()
        c.liquify.sync(c.liquify.wanted(c.state.value))
        assertEquals(4, c.liquify.state.value.nodes.size)
    }
}
