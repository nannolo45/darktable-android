// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.darkroom.ui.DarkroomLayout
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Brief P6i: liquify with a point, a line and a curve on the photo, the node tool on and the curve's middle node
 * selected (its feathering handles shown, a cusp: its control point too), in the three skins on the phone (stand-in
 * engine: the nodes and handles are the app's drawing; the warp itself is the engine's).
 */
abstract class P6iScreens : ScreenshotBase() {
    override val layout = DarkroomLayout.PHONE
    protected abstract val skin: Skin
    private val tokens get() = DtTokens.load(skin)

    private fun waitUntil(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!runCatching(cond).getOrDefault(false) && System.currentTimeMillis() < end) { compose.waitForIdle(); Thread.sleep(10) }
        assertTrue("timed out: $what", runCatching(cond).getOrDefault(false))
    }

    @Test fun shot01PointLineCurve() {
        val k = InstanceKey(LIQUIFY_OP, 0)
        val c = show(tokens = tokens) { toggleExpanded(k) }
        settle(c)
        waitUntil("liquify read") { c.liquify.state.value.key == k }
        val lq = c.liquify
        lq.setTool(LiquifyTool.POINT)
        lq.touchDown(0.5, 0.45, 0.02, 0.02); lq.touchMove(0.6, 0.4, 0.005); lq.touchUp(0.6, 0.4, moved = true)
        waitUntil("the point") { lq.state.value.nodes.size == 1 && lq.state.value.tool == LiquifyTool.NODE }
        lq.setTool(LiquifyTool.LINE)
        for (p in listOf(0.15 to 0.2, 0.3 to 0.3, 0.4 to 0.2)) { lq.touchDown(p.first, p.second, 0.02, 0.02); lq.touchUp(p.first, p.second, moved = false) }
        runBlocking { lq.finishPath() }
        waitUntil("the line") { lq.state.value.nodes.size == 4 }
        lq.setTool(LiquifyTool.CURVE)
        for (p in listOf(0.2 to 0.75, 0.5 to 0.65, 0.8 to 0.8)) { lq.touchDown(p.first, p.second, 0.02, 0.02); lq.touchUp(p.first, p.second, moved = false) }
        runBlocking { lq.finishPath() }
        waitUntil("the curve") { lq.state.value.nodes.size == 7 && lq.state.value.tool == LiquifyTool.NODE }
        runBlocking { lq.setNodeType(5, "cusp") }
        lq.select(5)
        settle(c)
        capture("phone-${skin.key}-p6i-01-liquify")
    }
}

@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneP6iDarktableScreenshots : P6iScreens() { override val skin = Skin.DARKTABLE }

@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneP6iModernScreenshots : P6iScreens() { override val skin = Skin.MODERN }

@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneP6iL1Screenshots : P6iScreens() { override val skin = Skin.MODERN }
