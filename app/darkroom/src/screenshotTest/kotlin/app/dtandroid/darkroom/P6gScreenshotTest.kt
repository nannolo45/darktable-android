// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import app.dtandroid.darkroom.ui.DarkroomLayout
import app.dtandroid.darkroom.ui.graph.GraphViews
import app.dtandroid.engine.api.paramAt
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Brief P6g: graduated density's filter line on the photo (turned by 20 degrees) and colour harmonizer after "analyze",
 * in the three skins on the phone (stand-in engine). Touch: rgb curve's zoom back to the whole graph by two two-finger
 * taps (nothing written).
 */
abstract class P6gScreens : ScreenshotBase() {
    override val layout = DarkroomLayout.PHONE
    protected abstract val skin: Skin
    private val tokens get() = DtTokens.load(skin)

    private fun waitUntil(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!runCatching(cond).getOrDefault(false) && System.currentTimeMillis() < end) { compose.waitForIdle(); Thread.sleep(10) }
        assertTrue("timed out: $what", runCatching(cond).getOrDefault(false))
    }

    @Test fun shot01GraduatedLine() {
        val g = InstanceKey("graduatednd", 0)
        val c = show(tokens = tokens) {
            setEnabled(g, true); setParam(g, "density", JsonPrimitive(2.0)); setParam(g, "rotation", JsonPrimitive(20.0))
            toggleExpanded(g)
        }
        settle(c)
        waitUntil("the line on the photo") { c.gradLine.active(c.state.value) }
        settle(c)
        capture("phone-${skin.key}-p6g-01-graduated-line")
    }

    @Test fun shot02HarmonizerAnalyzed() {
        val h = InstanceKey("colorharmonizer", 0)
        val c = show(tokens = tokens) { setEnabled(h, true); toggleExpanded(h); pressActionButton(h, 2) }
        settle(c)
        waitUntil("analyzed") { (c.state.value.modules.first { it.key == h }.params["anchor_hue"] as? JsonPrimitive)?.doubleOrNull == 0.25 }
        c.goToModule(h)
        settle(c)
        capture("phone-${skin.key}-p6g-02-harmonizer-analyzed")
    }

    /** A point of the curve graph (fractions, y up) in the node's own pixels. */
    private fun at(fx: Double, fy: Double): Offset {
        val size = compose.onNodeWithContentDescription("curve graph").fetchSemanticsNode().size
        val density = org.robolectric.RuntimeEnvironment.getApplication().resources.displayMetrics.density
        val inset = tokens.space.l.value * density
        return Offset((inset + fx * (size.width - 2 * inset)).toFloat(), (inset + (1 - fy) * (size.height - 2 * inset)).toFloat())
    }

    @Test fun touchRgbCurveZoomReset() {
        if (skin != Skin.DARKTABLE) return
        GraphViews.zoom.clear()
        val rgb = InstanceKey("rgbcurve", 0)
        val c = show(tokens = tokens) { setEnabled(rgb, true); toggleExpanded(rgb) }
        settle(c)
        val items0 = c.state.value.history.items.size
        compose.onNodeWithContentDescription("curve graph").performTouchInput {
            down(0, at(0.45, 0.85)); down(1, at(0.55, 0.85))
            for (i in 1..8) { moveTo(0, at(0.45 - 0.03 * i, 0.85)); moveTo(1, at(0.55 + 0.03 * i, 0.85)) }
            up(0); up(1)
        }
        waitUntil("zoomed") { (GraphViews.zoom[rgb]?.zoom ?: 1.0) > 2.0 }
        // two two-finger taps: the zoom back to the whole graph
        compose.onNodeWithContentDescription("curve graph").performTouchInput {
            for (k in 0..1) {
                down(0, at(0.4, 0.8)); down(1, at(0.6, 0.8)); advanceEventTime(60); up(0); up(1); advanceEventTime(120)
            }
        }
        waitUntil("zoom reset") { GraphViews.zoom[rgb] == null }
        settle(c)
        assertEquals("zoom gestures write nothing", items0, c.state.value.history.items.size)
        assertEquals(2.0, (c.state.value.modules.first { it.key == rgb }.params.paramAt("curve_num_nodes[0]") as JsonPrimitive).doubleOrNull ?: 0.0, 0.0)
    }
}

@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneP6gDarktableScreenshots : P6gScreens() { override val skin = Skin.DARKTABLE }

@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneP6gModernScreenshots : P6gScreens() { override val skin = Skin.MODERN }

@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneP6gL1Screenshots : P6gScreens() { override val skin = Skin.L1 }
