// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.RenderOptions
import app.dtandroid.schema.PickSelection
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonObject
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
 * Brief X6 (JVM): the viewing aids' maths and plumbing. Guides as gui/guides.c places them, the scopes' binning as
 * libs/scopes does it, the picker's numbers, the zoom chips, the choices kept in their file, and the engine's aids
 * (clipping, raw overexposed, focus peaking) reaching the render as the "display" option while the scopes read a
 * picture without them.
 */
class X6ViewAidsTest {
    @get:Rule val tmp = TemporaryFolder()

    private suspend fun waitFor(what: String, cond: () -> Boolean) =
        try { withTimeout(10_000) { while (!runCatching(cond).getOrDefault(false)) delay(5) } } catch (e: Exception) { throw AssertionError("timed out: $what") }

    private fun lines(p: ViewAidsPrefs, w: Float = 300f, h: Float = 200f) = Guides.strokes(p, 0f, 0f, w, h).filterIsInstance<GuideStroke.Line>()

    // ------------------------------------------------------------------ guides

    @Test fun thirdsCutThePictureIntoThirds() {
        val l = lines(ViewAidsPrefs(guide = GuideType.THIRDS))
        assertEquals(4, l.size)
        val xs = l.filter { it.x0 == it.x1 }.map { it.x0 }.sorted()
        val ys = l.filter { it.y0 == it.y1 }.map { it.y0 }.sorted()
        assertEquals(listOf(100f, 200f), xs.map { Math.round(it).toFloat() })
        assertEquals(listOf(67f, 133f), ys.map { Math.round(it).toFloat() })
    }

    @Test fun gridHasItsMainLinesAndSubdivisions() {
        val l = lines(ViewAidsPrefs(guide = GuideType.GRID, gridH = 3, gridV = 2, gridSub = 3))
        // subdivisions: (1 + 3) * (1 + 3) - 1 across the height, (1 + 2) * 4 - 1 across the width; main lines 3 and 2
        assertEquals(15, l.count { it.weight == 2 && it.y0 == it.y1 })
        assertEquals(11, l.count { it.weight == 2 && it.x0 == it.x1 })
        assertEquals(3, l.count { it.weight == 1 && it.y0 == it.y1 })
        assertEquals(2, l.count { it.weight == 1 && it.x0 == it.x1 })
        // no subdivisions, no lines: nothing
        assertTrue(lines(ViewAidsPrefs(guide = GuideType.GRID, gridH = 0, gridV = 0, gridSub = 0)).isEmpty())
    }

    @Test fun flipMirrorsOnlyTheGuidesThatSupportIt() {
        val plain = lines(ViewAidsPrefs(guide = GuideType.TRIANGLES))
        val flipped = lines(ViewAidsPrefs(guide = GuideType.TRIANGLES, flip = GuideFlip.HORIZONTAL))
        assertEquals(plain.size, flipped.size)
        for ((a, b) in plain.zip(flipped)) {
            assertEquals(300f - a.x0, b.x0, 1e-3f); assertEquals(a.y0, b.y0, 1e-3f)
        }
        // thirds has no flip: the same lines
        assertEquals(lines(ViewAidsPrefs(guide = GuideType.THIRDS)), lines(ViewAidsPrefs(guide = GuideType.THIRDS, flip = GuideFlip.BOTH)))
    }

    @Test fun everyGuideDrawsSomethingInsideThePicture() {
        for (g in GuideType.entries) {
            val all = Guides.strokes(ViewAidsPrefs(guide = g), 10f, 20f, 300f, 200f)
            assertTrue("$g draws", all.isNotEmpty())
            val inside = all.mapNotNull { s -> if (s is GuideStroke.Line) Guides.clip(s, 10f, 20f, 310f, 220f) else s }
            assertTrue("$g has strokes inside the picture", inside.isNotEmpty())
        }
        // golden spiral: eight arcs; perspective: sixteen lines from the centre
        assertEquals(8, Guides.strokes(ViewAidsPrefs(guide = GuideType.GOLDEN_SPIRAL), 0f, 0f, 300f, 200f).count { it is GuideStroke.Arc })
        assertEquals(16, lines(ViewAidsPrefs(guide = GuideType.PERSPECTIVE)).size)
    }

    @Test fun clipCutsLinesToTheRectangle() {
        val c = Guides.clip(GuideStroke.Line(-100f, 50f, 400f, 50f), 0f, 0f, 300f, 200f)!!
        assertEquals(0f, c.x0, 1e-3f); assertEquals(300f, c.x1, 1e-3f)
        assertNull(Guides.clip(GuideStroke.Line(-100f, -50f, 400f, -50f), 0f, 0f, 300f, 200f))
    }

    @Test fun overlayAmountsFollowContrast() {
        assertEquals(0.75, Guides.overlayAmount(true, 0.5), 1e-9)
        assertEquals(0.25, Guides.overlayAmount(false, 0.5), 1e-9)
        assertEquals(1.0, Guides.overlayAmount(true, 1.0), 1e-9)
        assertEquals(0.0, Guides.overlayAmount(false, 1.0), 1e-9)
    }

    // ------------------------------------------------------------------ scopes

    private fun picture(w: Int, h: Int, px: (Int, Int) -> Triple<Int, Int, Int>): ByteArray {
        val b = ByteArray(4 * w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val (r, g, bl) = px(x, y)
            val i = 4 * (y * w + x)
            b[i] = r.toByte(); b[i + 1] = g.toByte(); b[i + 2] = bl.toByte(); b[i + 3] = -1
        }
        return b
    }

    @Test fun histogramCountsEveryPixelOncePerChannel() {
        val img = picture(40, 30) { x, _ -> Triple(x * 6, 128, 255) }
        val hg = Scopes.histogram(img, 40, 30)
        for (k in 0 until 3) assertEquals(1200, (0 until 256).sumOf { hg.counts[k * 256 + it] })
        assertEquals(1200, hg.counts[256 + 128])
        assertEquals(1200, hg.counts[2 * 256 + 255])
        assertEquals(1200, hg.max)
        assertEquals(1.0, Scopes.barHeight(1200, 1200, true), 1e-9)
        assertEquals(Math.log1p(30.0) / Math.log1p(1200.0), Scopes.barHeight(30, 1200, true), 1e-9)
        assertEquals(0.025, Scopes.barHeight(30, 1200, false), 1e-9)
        // an area: only its pixels
        val part = Scopes.histogram(img, 40, 30, PickSelection(area = listOf(0.0, 0.0, 0.5, 0.5)))
        assertEquals(300, part.counts[256 + 128])
    }

    @Test fun waveformPlacesWhiteAtEightNinthsAndBinsColumns() {
        val w = 720; val h = 4
        val img = picture(w, h) { x, _ -> if (x < w / 2) Triple(0, 0, 0) else Triple(255, 255, 255) }
        val wf = Scopes.waveform(img, w, h, vertical = false)
        assertEquals(360, wf.bins) // at most 360 bins: two columns each
        assertEquals(160, wf.tones)
        assertEquals(8, wf.perBin)
        val white = Math.ceil(8.0 / 9.0 * 159).toInt()
        assertEquals(8, wf.counts[wf.tones * (0 * wf.bins + 359) + white])
        assertEquals(8, wf.counts[wf.tones * (1 * wf.bins + 0) + 0])
        assertEquals(1.0, Scopes.waveLevel(8, wf), 1e-9)
        assertEquals(0.0, Scopes.waveLevel(0, wf), 1e-9)
        // vertical: rows are the bins
        assertEquals(4, Scopes.waveform(img, w, h, vertical = true).bins)
    }

    @Test fun vectorscopePutsGreyAtTheCentreAndColoursOut() {
        for (t in VectorType.entries) {
            val grey = Scopes.vectorscope(picture(8, 8) { _, _ -> Triple(128, 128, 128) }, 8, 8, t, log = false)
            val mid = (grey.d - 1) / 2
            val hit = grey.counts.indices.first { grey.counts[it] > 0 }
            assertTrue("$t grey near the centre", Math.abs(hit % grey.d - mid) <= 1 && Math.abs(hit / grey.d - mid) <= 1)
            assertEquals(16, grey.counts.sum()) // every second pixel both ways
            val red = Scopes.vectorscope(picture(8, 8) { _, _ -> Triple(255, 0, 0) }, 8, 8, t, log = false)
            val k = red.counts.indices.first { red.counts[it] > 0 }
            val dx = k % red.d - mid; val dy = k / red.d - mid
            assertTrue("$t red far from the centre ($dx, $dy)", Math.hypot(dx.toDouble(), dy.toDouble()) > red.d / 8.0)
        }
        assertEquals(0.0, Scopes.radiusLog(0.0), 1e-9)
        assertEquals(1.0, Scopes.radiusLog(1.0), 1e-9)
        assertTrue(Scopes.radiusLog(0.1) > 0.1)
    }

    @Test fun harmonySectorsDoNotOverlap() {
        val s = Harmony.ANALOGOUS.sectors(0.0, HarmonyWidth.LARGE.halfTurns)
        assertEquals(3, s.size)
        for (i in 1 until s.size) assertTrue("sector $i starts after ${i - 1} ends", s[i].first >= s[i - 1].second - 1e-12)
        val rotated = Harmony.COMPLEMENTARY.sectors(90.0, 0.0)
        assertEquals(0.25, rotated[0].first, 1e-12)
        assertEquals(0.75, rotated[1].first, 1e-12)
    }

    @Test fun scopeImagesHaveTheirSizes() {
        val img = picture(64, 48) { x, y -> Triple(x * 4, y * 5, 100) }
        val pal = Scopes.Palette(0, 0xff0000 or (0xff shl 24), (0xff shl 24) or (0xff shl 8), (0xff shl 24) or 0xff)
        fun size(m: ScopeMode, vertical: Boolean = false) = Scopes.image(ViewAidsPrefs(scopeMode = m, waveVertical = vertical), img, 64, 48, 100, 50, pal)!!.let { it.w to it.h }
        assertEquals(100 to 50, size(ScopeMode.HISTOGRAM))
        assertEquals(64 to 160, size(ScopeMode.WAVEFORM))
        assertEquals(160 to 48, size(ScopeMode.WAVEFORM, true))
        assertEquals(3 * 64 to 160, size(ScopeMode.PARADE))
        assertEquals(128 to 128, size(ScopeMode.VECTORSCOPE))
        assertNull(Scopes.image(ViewAidsPrefs(), ByteArray(0), 0, 0, 10, 10, pal))
        assertEquals(ScopeMode.WAVEFORM, ScopeMode.HISTOGRAM.next())
        assertEquals(ScopeMode.HISTOGRAM, ScopeMode.VECTORSCOPE.next())
    }

    // ------------------------------------------------------------------ the picker, the zoom chips, the file

    @Test fun pickerStatisticsAndText() {
        val img = picture(10, 10) { x, _ -> if (x < 5) Triple(0, 0, 0) else Triple(255, 255, 255) }
        val s = Scopes.sample(img, 10, 10, PickSelection(area = listOf(0.0, 0.0, 1.0, 1.0)))!!
        assertEquals(0.5, s.mean[0], 1e-9); assertEquals(0.0, s.min[1], 1e-9); assertEquals(1.0, s.max[2], 1e-9)
        val pt = Scopes.sample(img, 10, 10, PickSelection(point = listOf(0.95, 0.5)))!!
        assertEquals(1.0, pt.mean[0], 1e-9)
        assertNull(Scopes.sample(img, 10, 10, PickSelection(point = listOf(1.5, 0.5))))
        val white = doubleArrayOf(1.0, 1.0, 1.0)
        assertEquals("255 255 255", ViewColor.text(PickerMode.RGB, white))
        assertTrue(ViewColor.text(PickerMode.LAB, white).startsWith("100.0"))
        assertEquals("", ViewColor.text(PickerMode.NONE, white))
        assertTrue(ViewColor.text(PickerMode.HEX, white).lowercase().contains("ffffff"))
    }

    @Test fun zoomChips() {
        // a 6000 x 4000 photo in a 1000 x 1000 view: fit 1/6 of its pixels
        assertEquals(1f, ViewZoom.factor(ZoomPreset.FIT, 1000, 1000, 6000, 4000, 4f), 1e-4f)
        assertEquals(1.5f, ViewZoom.factor(ZoomPreset.FILL, 1000, 1000, 6000, 4000, 4f), 1e-4f)
        assertEquals(6f, ViewZoom.factor(ZoomPreset.P100, 1000, 1000, 6000, 4000, 4f), 1e-4f)
        assertEquals(3f, ViewZoom.factor(ZoomPreset.P50, 1000, 1000, 6000, 4000, 4f), 1e-4f)
        assertEquals(12f, ViewZoom.factor(ZoomPreset.P200, 1000, 1000, 6000, 4000, 4f), 1e-4f)
        // a small photo: 50 % is less than fit, so fit
        assertEquals(1f, ViewZoom.factor(ZoomPreset.P50, 1000, 1000, 800, 600, 4f), 1e-4f)
    }

    @Test fun choicesRoundTripAndBadValuesFallBack() {
        val p = ViewAidsPrefs(rawOn = true, rawMode = RawMode.SOLID, rawColor = RawColor.BLUE, rawThreshold = 0.5, clipOn = true,
            clipMode = ClipMode.LUMINANCE, clipScheme = ClipScheme.PURPLE_GREEN, clipLower = -5.0, clipUpper = 90.0, guidesOn = true,
            guide = GuideType.GOLDEN_SPIRAL, flip = GuideFlip.BOTH, overlayColor = OverlayColor.CYAN, contrast = 0.2, scopeOn = true,
            scopeMode = ScopeMode.VECTORSCOPE, vectorType = VectorType.RYB, harmony = Harmony.TRIAD, harmonyWidth = HarmonyWidth.NARROW,
            harmonyRotation = 40, scopeX = 0.3, scopeY = 0.7, focusPeaking = true, assessment = true, pickerMode = PickerMode.LCH,
            pickerStat = PickerStat.MAX, showSamples = false)
        assertEquals(p, ViewAidsPrefs.fromJson(p.toJson()))
        assertEquals(ViewAidsPrefs(), ViewAidsPrefs.fromJson("""{"raw_threshold": 9, "guide": "nonsense", "contrast": -1}"""))
        assertEquals(ViewAidsPrefs(), ViewAidsPrefs.fromJson("not json"))
        // defaults are desktop's and switch nothing on (the picked-colour readout stays off)
        val d = ViewAidsPrefs()
        assertNull(d.display())
        assertFalse(d.scopeOn || d.guidesOn || d.assessment || d.clipOn || d.rawOn)
    }

    @Test fun displayOptionCarriesDesktopsSettings() {
        val o = RenderOptions(display = ViewAidsPrefs(clipOn = true, rawOn = true, focusPeaking = true).display())
        val j = o.toJson()["display"]!!.jsonObject
        val clip = j["clipping"]!!.jsonObject
        assertEquals("\"gamut\"", clip["mode"].toString())
        assertEquals("\"red_blue\"", clip["scheme"].toString())
        assertEquals(-12.69, clip["lower"].toString().toDouble(), 1e-9)
        assertEquals(99.99, clip["upper"].toString().toDouble(), 1e-9)
        assertEquals("\"cfa\"", j["raw_overexposed"]!!.jsonObject["mode"].toString())
        assertEquals("true", j["focus_peaking"].toString())
        assertTrue(RenderOptions(display = ViewAidsPrefs().display()).isNone)
    }

    @Test fun storeKeepsItsChoicesInItsFile() {
        val f = File(tmp.root, "settings/view-aids.json")
        val a = ViewAidsStore().apply { file = f }
        a.update { it.copy(guidesOn = true, guide = GuideType.DIAGONAL) }
        val b = ViewAidsStore().apply { file = f }
        assertTrue(b.prefs.value.guidesOn)
        assertEquals(GuideType.DIAGONAL, b.prefs.value.guide)
    }

    // ------------------------------------------------------------------ the controller

    @Test fun clippingReachesThePreviewAndTheScopesReadAPictureWithout() = runBlocking {
        val (c, _) = TestSetup.controller(tmp.root)
        waitFor("preview") { c.state.value.preview != null }
        val plain = c.state.value.preview!!.image
        c.updateViewAids { it.copy(clipOn = true, clipMode = ClipMode.ANY_RGB, clipUpper = 1.0, scopeOn = true) }
        waitFor("a preview with clipping marks") { c.state.value.preview!!.image.rgba.contentEquals(plain.rgba).not() }
        waitFor("a clean preview") { c.cleanPreview.value != null }
        val clean = c.cleanPreview.value!!
        assertTrue("the scopes' picture has no marks", clean.rgba.contentEquals(plain.rgba))
        // off again: the preview as before
        c.updateViewAids { it.copy(clipOn = false) }
        waitFor("marks gone") { c.state.value.preview!!.image.rgba.contentEquals(plain.rgba) }
        assertNotNull(c.cleanPreview.value)
    }

    @Test fun theGesturesOpenTheSheetAndToggleTheScope() = runBlocking {
        val (c, _) = TestSetup.controller(tmp.root)
        waitFor("preview") { c.state.value.preview != null }
        assertEquals("view_aids", NavAction.VIEW_AIDS.key)
        c.gestures = Gestures().set(NavView.DARKROOM, NavGesture.TWO_DOWN, NavAction.SCOPE).set(NavView.DARKROOM, NavGesture.TWO_UP, NavAction.VIEW_AIDS)
        assertFalse(c.viewAids.prefs.value.scopeOn)
        assertTrue(c.navGesture(NavGesture.TWO_DOWN))
        assertTrue("the scope is on", c.viewAids.prefs.value.scopeOn)
        assertTrue(c.navGesture(NavGesture.TWO_UP))
        assertEquals(Overlay.ViewAids, c.state.value.overlay)
    }
}
