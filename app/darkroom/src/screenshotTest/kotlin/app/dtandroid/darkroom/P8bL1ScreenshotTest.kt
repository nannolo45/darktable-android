// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import app.dtandroid.darkroom.ui.DarkroomLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Brief P8b: the l1 darkroom's divider (item 1) on the phone, upright, on the stand-in engine: each of the five
 * stops, a drag to "tools", a pull to "full photo" and the tap back, the double tap on the handle.
 */
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneP8bDividerScreenshots : PUI3aL1Screens() {
    override val layout = DarkroomLayout.PHONE

    private fun handleTop(): Float = compose.onNodeWithContentDescription("panel handle").fetchSemanticsNode().boundsInRoot.top

    private fun at(c: DarkroomController, stop: L1Stop) {
        compose.runOnIdle { c.l1.setStop(L1Model0.MODULES, stop) }
        settle(c)
    }

    @Test
    fun everyStop() {
        val c = show(tokens = l1, group = null) { goToModule(exposure) }
        var last = Float.MAX_VALUE
        for ((i, stop) in listOf(L1Stop.PHOTO, L1Stop.SPLIT, L1Stop.TOOLS, L1Stop.FULL_TOOLS).withIndex()) {
            at(c, stop)
            val top = handleTop()
            assertTrue("$stop: the handle is higher than at the stop before ($top, $last)", top < last)
            last = top
            compose.onNodeWithContentDescription("tool modules").assertExists()
            capture("phone-l1-p8b-0${i + 1}-${stop.key}")
        }
        // at "photo" the panel's content is gone; at the others the open module shows
        at(c, L1Stop.PHOTO)
        compose.onNodeWithContentDescription("Instances of exposure").assertDoesNotExist()
        at(c, L1Stop.SPLIT)
        compose.onNodeWithContentDescription("Instances of exposure").assertExists()
        // full photo: no handle, rows nor top bar; a tap on the photo returns to split
        at(c, L1Stop.FULL_PHOTO)
        assertEquals(L1Stop.SPLIT, c.l1.fullPhoto.value)
        compose.onNodeWithContentDescription("panel handle").assertDoesNotExist()
        compose.onNodeWithContentDescription("tool modules").assertDoesNotExist()
        compose.onNodeWithContentDescription("Back").assertDoesNotExist()
        capture("phone-l1-p8b-05-full_photo")
        compose.onNodeWithContentDescription("photo").performClick()
        compose.mainClock.advanceTimeBy(1000)
        compose.waitForIdle()
        assertNull(c.l1.fullPhoto.value)
        compose.onNodeWithContentDescription("panel handle").assertExists()
        assertEquals(L1Stop.SPLIT, c.l1.prefs.value.stopFor(L1Model0.MODULES))
    }

    @Test
    fun dragToToolsAndPullToFullPhoto() {
        val c = show(tokens = l1, group = null)
        assertEquals(L1Stop.SPLIT, c.l1.prefs.value.stop)
        val split = handleTop()
        // up by about 90 dp (xhdpi: 2 px per dp): nearest to "tools"
        compose.onNodeWithContentDescription("panel handle").performTouchInput {
            down(center)
            repeat(6) { moveBy(Offset(0f, -30f)) }
            up()
        }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertEquals(L1Stop.TOOLS, c.l1.prefs.value.stop)
        assertTrue(handleTop() < split)
        // a short move stays where it began
        compose.onNodeWithContentDescription("panel handle").performTouchInput {
            down(center)
            repeat(3) { moveBy(Offset(0f, 10f)) }
            up()
        }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertEquals(L1Stop.TOOLS, c.l1.prefs.value.stop)
        // pulled far below "photo": full photo, and back returns to tools
        compose.onNodeWithContentDescription("panel handle").performTouchInput {
            down(center)
            repeat(15) { moveBy(Offset(0f, 100f)) }
            up()
        }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertEquals(L1Stop.TOOLS, c.l1.fullPhoto.value)
        compose.onNodeWithContentDescription("panel handle").assertDoesNotExist()
        compose.runOnIdle { assertTrue(c.l1.back()) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("panel handle").assertExists()
        assertEquals(L1Stop.TOOLS, c.l1.prefs.value.stop)
    }

    @Test
    fun doubleTapTogglesSplitAndTools() {
        val c = show(tokens = l1, group = null)
        compose.onNodeWithContentDescription("panel handle").performTouchInput { doubleClick() }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertEquals(L1Stop.TOOLS, c.l1.prefs.value.stop)
        compose.onNodeWithContentDescription("panel handle").performTouchInput { doubleClick() }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertEquals(L1Stop.SPLIT, c.l1.prefs.value.stop)
    }
}

/** the stop keys of the l1 tabs as [app.dtandroid.darkroom.ui.l1.L1Model.stopKey] gives them */
private object L1Model0 {
    const val MODULES = "modules"
}
