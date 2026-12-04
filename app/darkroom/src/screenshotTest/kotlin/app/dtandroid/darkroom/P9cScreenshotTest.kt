// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import app.dtandroid.darkroom.ui.DarkroomLayout
import app.dtandroid.darkroom.ui.graph.BandHost
import app.dtandroid.darkroom.ui.graph.CurveLayout
import app.dtandroid.darkroom.ui.graph.CurveNode
import app.dtandroid.darkroom.ui.graph.ToneEqMath
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Brief P9c: the tone equalizer's advanced tab with its mask histogram, the cursor on the photo and its line on the
 * graph, and the readout under the band labels (no text over text), in both skins, dark and light; the "auto-adjust"
 * wands beside the mask compensation sliders; saturation curve and colour zones with their histograms; tone curve in
 * the modern skin at the panel's width (stand-in engine, phone).
 */
abstract class P9cScreens : ScreenshotBase() {
    override val layout = DarkroomLayout.PHONE
    protected abstract val skin: Skin
    protected abstract val light: Boolean
    private val tokens get() = DtTokens.load(skin, light)
    private val tag get() = "phone-${skin.key}${if (light) "-light" else ""}-p9c"
    private val eq = InstanceKey("toneequal", 0)

    private fun waitUntil(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!runCatching(cond).getOrDefault(false) && System.currentTimeMillis() < end) {
            compose.mainClock.advanceTimeBy(200); compose.waitForIdle(); Thread.sleep(20)
        }
        assertTrue("timed out: $what\n" + runCatching { compose.onRoot().printToString(60).take(4000) }.getOrDefault(""), runCatching(cond).getOrDefault(false))
    }

    private fun scrollTo(target: SemanticsMatcher) {
        val n = compose.onAllNodes(hasScrollAction()).fetchSemanticsNodes().size
        for (i in 0 until n) {
            if (compose.onAllNodes(target).fetchSemanticsNodes().isNotEmpty()) break
            runCatching { compose.onAllNodes(hasScrollAction())[i].performScrollToNode(target) }
            compose.waitForIdle()
        }
        runCatching { compose.onNode(hasScrollAction() and hasAnyDescendant(target)).performScrollToNode(target) }
        compose.waitForIdle()
    }

    private fun has(desc: String, state: String) =
        compose.onAllNodes(hasContentDescription(desc, substring = true)).fetchSemanticsNodes().any { n ->
            runCatching { n.config[androidx.compose.ui.semantics.SemanticsProperties.StateDescription] }.getOrNull()?.contains(state) == true
        }

    @Test fun toneEqualizerHistogramAndCursor() {
        val c = show(tokens = tokens) {
            setEnabled(eq, true)
            curveSet(eq, ToneEqMath.writes(doubleArrayOf(0.0, 0.2, 0.5, 0.6, 0.3, -0.1, -0.4, -0.3, 0.0)))
            toggleExpanded(eq); chooseTab(eq, 0, 1)
        }
        c.goToModule(eq)
        settle(c)
        scrollTo(hasContentDescription("tone equalizer graph"))
        waitUntil("the mask histogram") { has("tone equalizer graph", "mask histogram") }
        // the finger rests on the photo: the exposure there on the photo and as a line on the graph
        c.toneEqHover(eq, 0.45f, 0.4f)
        waitUntil("the cursor") { has("tone equalizer graph", "cursor") }
        settle(c)
        assertEquals(eq, c.state.value.toneEqCursor?.key)
        capture("$tag-01-toneequal-histogram-cursor")
    }

    @Test fun toneEqualizerAutoAdjustWands() {
        if (light) return
        val c = show(tokens = tokens) { setEnabled(eq, true); toggleExpanded(eq); chooseTab(eq, 0, 1) }
        c.goToModule(eq)
        settle(c)
        val wand = "auto-adjust the average exposure"
        scrollTo(hasContentDescription(wand))
        settle(c)
        compose.onNodeWithContentDescription(wand).assertExists()
        compose.onNodeWithContentDescription("auto-adjust the contrast").assertExists()
        capture("$tag-02-toneequal-wands")
        val n = c.state.value.history.items.size
        compose.onNodeWithContentDescription(wand).performTouchInput { down(center); up() }
        waitUntil("one item") { c.state.value.history.items.size == n + 1 }
    }

    @Test fun saturationCurveHistogram() {
        if (light) return
        val k = InstanceKey("satcurvergb", 0)
        val c = show(tokens = tokens) {
            setEnabled(k, true)
            curveSet(k, CurveLayout.SATCURVE.writes(0, listOf(CurveNode(0.0, 0.5), CurveNode(0.3, 0.68), CurveNode(1.0, 0.55)), 0))
            toggleExpanded(k)
        }
        c.goToModule(k)
        settle(c)
        scrollTo(hasContentDescription("curve graph"))
        waitUntil("the saturation histogram") { has("curve graph", "histogram") }
        settle(c)
        capture("$tag-03-satcurve-histogram")
    }

    @Test fun colourZonesHistogram() {
        if (light) return
        val k = InstanceKey("colorzones", 0)
        val c = show(tokens = tokens) {
            setEnabled(k, true); toggleExpanded(k)
            chooseTab(k, BandHost.tabsId(app.dtandroid.darkroom.TestSetup.schema.modules.getValue("colorzones"))!!, 2)
        }
        c.goToModule(k)
        settle(c)
        scrollTo(hasContentDescription("band graph", substring = true))
        waitUntil("the colour zones histogram") { has("band graph", "histogram") }
        settle(c)
        capture("$tag-04-colorzones-histogram")
    }

    @Test fun toneCurveAtThePanelsWidth() {
        if (light) return
        val k = InstanceKey("tonecurve", 0)
        val c = show(tokens = tokens) {
            setEnabled(k, true)
            curveSet(k, CurveLayout.TONECURVE.writes(0, listOf(CurveNode(0.0, 0.0), CurveNode(0.25, 0.2), CurveNode(0.5, 0.55), CurveNode(1.0, 1.0)), 2))
            toggleExpanded(k)
        }
        c.goToModule(k)
        settle(c)
        scrollTo(hasContentDescription("curve graph"))
        settle(c)
        val g = compose.onNodeWithContentDescription("curve graph").fetchSemanticsNode().size
        val root = compose.onRoot().fetchSemanticsNode().size
        if (skin == Skin.MODERN) assertTrue("modern: the graph is the panel's width (${g.width} of ${root.width})", g.width > root.width * 0.85)
        capture("$tag-05-tonecurve-width")
        // a precise drag: the middle node moves by the gain's share of the finger's travel, one item (darktable
        // skin: there the whole graph is above the tab bar)
        if (skin != Skin.DARKTABLE) return
        val n = c.state.value.history.items.size
        val density = org.robolectric.RuntimeEnvironment.getApplication().resources.displayMetrics.density
        val inset = tokens.space.l.value * density
        fun at(fx: Double, fy: Double) = Offset((inset + fx * (g.width - 2 * inset)).toFloat(), (inset + (1 - fy) * (g.height - 2 * inset)).toFloat())
        compose.onNodeWithContentDescription("curve graph").performTouchInput { preciseDrag(at(0.5, 0.55), at(0.5, 0.65)) }
        waitUntil("node moved") { kotlin.math.abs(CurveLayout.TONECURVE.read(c.state.value.modules.first { it.key == k }.params, 0)[2].y - 0.65) < 0.03 }
        waitUntil("one item") { c.state.value.history.items.size == n + 1 }
    }
}

@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneP9cDarktableScreenshots : P9cScreens() { override val skin = Skin.DARKTABLE; override val light = false }

@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneP9cDarktableLightScreenshots : P9cScreens() { override val skin = Skin.DARKTABLE; override val light = true }

@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneP9cModernScreenshots : P9cScreens() { override val skin = Skin.MODERN; override val light = false }

@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneP9cModernLightScreenshots : P9cScreens() { override val skin = Skin.MODERN; override val light = true }
