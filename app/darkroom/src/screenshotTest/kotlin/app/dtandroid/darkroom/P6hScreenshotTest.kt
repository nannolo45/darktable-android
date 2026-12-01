// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.performScrollTo
import app.dtandroid.darkroom.ui.DarkroomLayout
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Brief P6h: retouch's wavelet decompose bar (5 scales, current scale 2, merge from 4), color calibration's colour
 * checker frame on the photo with its section, negadoctor's panel with its pickers, in the three skins on the phone
 * (stand-in engine).
 */
abstract class P6hScreens : ScreenshotBase() {
    override val layout = DarkroomLayout.PHONE
    protected abstract val skin: Skin
    private val tokens get() = DtTokens.load(skin)

    private fun waitUntil(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!runCatching(cond).getOrDefault(false) && System.currentTimeMillis() < end) { compose.waitForIdle(); Thread.sleep(10) }
        assertTrue("timed out: $what", runCatching(cond).getOrDefault(false))
    }

    @Test fun shot01RetouchWaveletBar() {
        val r = InstanceKey(RETOUCH_OP, 0)
        val c = show(tokens = tokens) {
            setEnabled(r, true)
            setParam(r, "num_scales", JsonPrimitive(5)); setParam(r, "curr_scale", JsonPrimitive(2)); setParam(r, "merge_from_scale", JsonPrimitive(4))
            toggleExpanded(r)
        }
        settle(c)
        waitUntil("retouch read") { c.retouch.state.value.st?.numScales == 5 }
        c.goToModule(r)
        settle(c)
        // the bar is below the tools: scrolled into view
        compose.onAllNodesWithContentDescription("wavelet scales")[0].performScrollTo()
        settle(c)
        capture("phone-${skin.key}-p6h-01-wavelet-bar")
    }

    @Test fun shot02ColorChecker() {
        val k = InstanceKey(CHANNELMIXERRGB_OP, 0)
        val c = show(tokens = tokens) { setEnabled(k, true); toggleExpanded(k) }
        settle(c)
        runBlocking { c.checker.setStarted(k, true) }
        waitUntil("the frame on the photo") { c.checker.active(c.state.value) && c.checker.state.value.patches.size == 24 }
        runBlocking { c.checker.calibrate() }
        waitUntil("report") { c.checker.state.value.report != null }
        settle(c)
        capture("phone-${skin.key}-p6h-02-color-checker")
    }

    @Test fun shot03Negadoctor() {
        val n = InstanceKey("negadoctor", 0)
        val c = show(tokens = tokens) { setEnabled(n, true); toggleExpanded(n) }
        settle(c)
        c.goToModule(n)
        settle(c)
        capture("phone-${skin.key}-p6h-03-negadoctor")
    }
}

@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneP6hDarktableScreenshots : P6hScreens() { override val skin = Skin.DARKTABLE }

@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneP6hModernScreenshots : P6hScreens() { override val skin = Skin.MODERN }

@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneP6hL1Screenshots : P6hScreens() { override val skin = Skin.MODERN }
