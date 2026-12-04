// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.darkroom.ui.graph.BandAxis
import app.dtandroid.darkroom.ui.graph.BandHistogram
import app.dtandroid.darkroom.ui.graph.GraphHistograms
import app.dtandroid.darkroom.ui.graph.MaskHistogram
import app.dtandroid.darkroom.ui.graph.PreciseDrag
import app.dtandroid.darkroom.ui.toneEqCursorText
import app.dtandroid.engine.api.EnginePaths
import app.dtandroid.engine.api.paramAt
import app.dtandroid.engine.fake.FakeEngine
import app.dtandroid.engine.fake.FakeGraphHistograms
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.abs

/**
 * Brief P9c (JVM): precise dragging's gain mapping; the tone equalizer's mask histogram as the graph reads it (bin
 * heights, desktop's warnings, the cursor's place on the axis); colour zones' histogram channel; on the stand-in engine:
 * the mask histogram is read for a module that is on and not for one that is off, the cursor on the photo reads the
 * exposure and writes nothing, the "auto-adjust" quads are one history item each, the drag on the photo has the gain.
 */
class P9cGraphsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val eq = InstanceKey("toneequal", 0)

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
    private fun num(c: DarkroomController, path: String) =
        (c.state.value.modules.first { it.key == eq }.params.paramAt(path) as? JsonPrimitive)?.doubleOrNull

    private suspend fun waitFor(what: String, ms: Long = 10_000, cond: () -> Boolean) =
        try { withTimeout(ms) { while (!runCatching(cond).getOrDefault(false)) delay(5) } } catch (e: Exception) {
            throw AssertionError("timed out: $what")
        }

    // ------------------------------------------------------------------ precise dragging

    @Test fun preciseDragMovesAFractionOfTheFingersTravelFromWhereItCrossedTheSlop() {
        assertEquals(0.4, PreciseDrag.GAIN, 0.0)
        // the node does not move at the anchor (no jump when the slop is crossed)
        assertEquals(0.3, PreciseDrag.position(0.3, 100.0, 100.0), 0.0)
        // 100 px of travel: 40 px of node travel, either way
        assertEquals(40.0, PreciseDrag.scaled(100.0, 200.0), 1e-12)
        assertEquals(-40.0, PreciseDrag.scaled(200.0, 100.0), 1e-12)
        assertEquals(0.3 + 0.4 * 0.25, PreciseDrag.position(0.3, 0.5, 0.75), 1e-12)
        // linear: two half strokes are one stroke
        val a = PreciseDrag.position(PreciseDrag.position(0.1, 0.0, 0.2), 0.2, 0.4)
        assertEquals(PreciseDrag.position(0.1, 0.0, 0.4), a, 1e-12)
        // another gain
        assertEquals(0.5, PreciseDrag.position(0.0, 0.0, 1.0, gain = 0.5), 0.0)
        // the dead zone: within the slop nothing counts as a move
        assertFalse(PreciseDrag.pastSlop(3f, 4f, 5f))
        assertTrue(PreciseDrag.pastSlop(3f, 4.1f, 5f))
        // the finger's jitter of about 1 mm (6.3 dp) moves a node by about 2.5 dp
        assertEquals(2.52, PreciseDrag.scaled(0.0, 6.3), 1e-9)
    }

    // ------------------------------------------------------------------ the graph's histograms

    @Test fun maskHistogramReadsDesktopsHeightsAndWarnings() {
        val lum = DoubleArray(1000) { i -> Math.pow(2.0, -7.5 + 7.0 * i / 999) } // -7.5 .. -0.5 EV, evenly in EV
        val st = FakeGraphHistograms.stats(lum)
        assertEquals(1000, st.histogram.sum())
        // the 5 % and 95 % points of an even spread over -7.5 .. -0.5 EV
        assertEquals(-7.15, st.firstDecile, 0.1)
        assertEquals(-0.85, st.lastDecile, 0.1)
        val h = MaskHistogram.parse(FakeGraphHistograms.maskHistogram(lum))!!
        assertEquals(256, h.counts.size)
        assertEquals(0.96, (0 until 256).maxOf { h.height(it) }, 1e-9) // desktop: count / max * 0.96
        assertFalse(h.overHighlights)
        assertFalse(h.overShadows)
        // all bright: past the last node; all dark: past the first
        assertTrue(MaskHistogram.parse(FakeGraphHistograms.maskHistogram(DoubleArray(100) { 0.99 }))!!.overHighlights)
        assertTrue(MaskHistogram.parse(FakeGraphHistograms.maskHistogram(DoubleArray(100) { Math.pow(2.0, -9.0) }))!!.overShadows)
        assertNull(MaskHistogram.parse(null))
        assertNull(MaskHistogram.parse(buildJsonObject { put("counts", JsonArray(emptyList())) }))
    }

    @Test fun theCursorStandsOnTheExposureAxisAndIsMarkedOutside() {
        assertEquals(0.5 to false, GraphHistograms.cursorAt(-4.0))
        assertEquals(0.0 to false, GraphHistograms.cursorAt(-8.0))
        assertEquals(1.0 to true, GraphHistograms.cursorAt(0.7))
        assertEquals(0.0 to true, GraphHistograms.cursorAt(-9.2))
        assertEquals(4, GraphHistograms.nearestBand(-4.3))
        assertEquals(8, GraphHistograms.nearestBand(1.0))
        assertEquals(0, GraphHistograms.nearestBand(-12.0))
        assertEquals("-4.3 EV", toneEqCursorText(-4.26))
        assertEquals("+0.5 EV", toneEqCursorText(0.5))
        assertEquals("… EV", toneEqCursorText(null))
    }

    @Test fun colourZonesDrawsTheChannelOfItsAxisInLogScale() {
        val o = FakeGraphHistograms.lchHistogram(ByteArray(4 * 4) { if (it % 4 == 3) -1 else (it * 40).toByte() }, 4)
        assertEquals(0, BandHistogram.channelOf(BandAxis.LIGHTNESS))
        assertEquals(1, BandHistogram.channelOf(BandAxis.CHROMA))
        assertEquals(2, BandHistogram.channelOf(BandAxis.HUE))
        assertNull(BandHistogram.channelOf(BandAxis.FREQUENCY))
        val hs = BandHistogram.heights(o, BandAxis.HUE)!!
        assertEquals(256, hs.size)
        assertEquals(1f, hs.max(), 1e-6f)
        assertEquals(GraphHistograms.channel(o, 2)!!.size, 256)
        // saturation curve's one list
        val s = FakeGraphHistograms.saturationHistogram(ByteArray(8) { 50 }, 2)
        assertEquals(2L, GraphHistograms.channel(s)!!.sum())
    }

    // ------------------------------------------------------------------ on the stand-in engine

    @Test fun theMaskHistogramIsReadOnlyWhileTheModuleIsOn() = runBlocking {
        val c = controller()
        c.setEnabled(eq, false)
        assertNull("off: no histogram", c.moduleHistogramNow(eq, "mask_histogram"))
        c.setEnabled(eq, true)
        val n = items(c)
        val h = MaskHistogram.parse(c.moduleHistogramNow(eq, "mask_histogram"))
        assertNotNull(h)
        assertEquals(256, h!!.counts.size)
        assertEquals("reading writes nothing", n, items(c))
    }

    @Test fun theCursorOnThePhotoReadsTheExposureAndWritesNothing() = runBlocking {
        val c = controller()
        c.setEnabled(eq, true)
        c.toggleExpanded(eq)
        val n = items(c)
        c.toneEqHover(eq, 0.5f, 0.5f)
        waitFor("the exposure under the finger") { c.state.value.toneEqCursor?.ev != null }
        val q = c.state.value.toneEqCursor!!
        assertEquals(eq, q.key)
        assertEquals(0.5f, q.px, 0f)
        assertTrue("an exposure: ${q.ev}", q.ev!!.isFinite())
        assertEquals("the cursor writes nothing", n, items(c))
        c.toneEqCursorClear()
        assertNull(c.state.value.toneEqCursor)
    }

    @Test fun theAutoAdjustQuadsAreOneItemEach() = runBlocking {
        val c = controller()
        val m = TestSetup.schema.modules.getValue("toneequal")
        val exp = m.actionButtons.getValue(14)
        val con = m.actionButtons.getValue(15)
        assertTrue(exp.quad && con.quad)
        assertEquals("auto", exp.choices[0].action)
        assertEquals("exposure", (exp.choices[0].args["which"] as JsonPrimitive).content)
        assertEquals("contrast", (con.choices[0].args["which"] as JsonPrimitive).content)
        // off: the wand switches the module on and does nothing else (desktop)
        c.setEnabled(eq, false)
        val n0 = items(c)
        val e0 = num(c, "exposure_boost")
        c.pressActionButton(eq, 14)
        waitFor("switched on, one item") { items(c) == n0 + 1 && c.state.value.modules.first { it.key == eq }.enabled }
        assertEquals(e0, num(c, "exposure_boost"))
        // on: the exposure, then the contrast compensation, one item each
        c.pressActionButton(eq, 14)
        waitFor("exposure written") { items(c) == n0 + 2 }
        assertTrue("exposure boost changed", abs((num(c, "exposure_boost") ?: 0.0) - (e0 ?: 0.0)) > 1e-6)
        c.pressActionButton(eq, 15)
        waitFor("contrast written") { items(c) == n0 + 3 }
    }

    @Test fun theDragOnThePhotoHasTheGain() = runBlocking {
        val c = controller()
        c.toggleExpanded(eq)
        c.toneEqStart(eq, 0.5f, 0.5f)
        waitFor("the drag has its exposure") { c.toneEqDragging }
        // a tenth of the photo's height up: 0.4 EV at full gain, 0.16 EV with the gain
        c.toneEqMove(-0.1)
        c.toneEqEnd()
        waitFor("a band went up") { (0..8).any { (num(c, app.dtandroid.darkroom.ui.graph.ToneEqMath.BANDS[it]) ?: 0.0) > 0.05 } }
        val top = (0..8).maxOf { num(c, app.dtandroid.darkroom.ui.graph.ToneEqMath.BANDS[it]) ?: 0.0 }
        assertTrue("the highest band rose by about 0.16 EV, not 0.4: $top", top in 0.08..0.25)
        assertNotNull("the drag's start set the cursor", c.state.value.toneEqCursor?.ev)
    }
}
