// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.DpRect
import app.dtandroid.darkroom.ui.BgJob
import app.dtandroid.darkroom.ui.LeftModule
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.LplLine
import app.dtandroid.darkroom.ui.LplState
import app.dtandroid.darkroom.ui.LplStrip
import app.dtandroid.darkroom.ui.key
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * P10h (owner's phone screenshot, 8 Dec 2026): the left panel tidied (one inset, one row style, a collection rule on one
 * row, the LightPhotoLibrary status as a headline and parts), the background jobs (strip under the header, list at the
 * bottom of the left panel, each with its stop), and a sideways swipe that selects at once while multi-select is on.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P10hScreenshotTest : P8a2LighttableBase() {
    private val lpl = LplLine("this phone is \"Phone\" · connected · automatic sync is off · 20 photos not synced", null, LplState.WAITING, notSynced = 20)
    private var stops = 0
    private val jobs get() = listOf(
        BgJob("exporting · photo 3 of 12", "2 finished · 17 %", 0.17f, { stops++ }),
        BgJob("scanning folders…"),
    )

    private var shown by mutableStateOf(base)
    private var skin by mutableStateOf(Skin.DARKTABLE)
    private var actions by mutableStateOf(LighttableActions())
    private var started = false

    /** one composition per test (a second setContent is refused): later calls change what it shows */
    private fun show(name: String, ui: app.dtandroid.darkroom.ui.LighttableUi, a: LighttableActions = LighttableActions(), skin: Skin = Skin.DARKTABLE) {
        shown = ui; this.skin = skin; actions = a
        if (!started) {
            started = true
            compose.setContent { DtTheme(DtTokens.load(this.skin)) { LighttableScreen(shown, actions) { _, m -> Box(m.background(DtTheme.colors.sliderTrack)) } } }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "$name.png").path)
    }

    @Test fun leftPanelTidy() {
        for (skin in Skin.entries) show("phone-p10h-01-left-panel-${skin.key}", base.copy(leftOpen = true, lpl = lpl, ignoreNonRaw = true,
            leftModules = setOf(LeftModule.IMPORT, LeftModule.LPL, LeftModule.COLLECTIONS)), skin = skin)
        for (t in listOf("add to library…", "copy & import…", "ignore non-raw files", "include subfolders", "parameters…")) compose.onNodeWithText(t).assertExists()
        // the status leads with the connection; "not synced yet" is not said twice while nothing is being sent
        compose.onNodeWithText("connected").assertExists()
        compose.onNodeWithText("20 photos not synced").assertExists()
        compose.onNodeWithText("20 edits not synced yet").assertDoesNotExist()
        // a rule is one row: its property and its value
        compose.onNodeWithContentDescription("rule 1 property folder").assertExists()
        compose.onNodeWithContentDescription("rule 1 value trip").assertExists()
        // owner (9 Dec): "add rule" is the + in the collections header, not a row between the rule and the folders
        compose.onNodeWithText("+ add rule").assertDoesNotExist()
        compose.onNodeWithContentDescription("add rule").performScrollTo().assertExists()
    }

    @Test fun jobsStripAndList() {
        var left = false
        show("phone-p10h-02-jobs-strip", base.copy(jobs = jobs, lpl = lpl, lplStrip = LplStrip("↓ 3 of 12 from LPL", 0.25f)),
            LighttableActions(onLeft = { left = it }))
        compose.onNodeWithText("exporting · photo 3 of 12 · + 2 more").assertExists()
        compose.onNodeWithContentDescription("LightPhotoLibrary activity").assertDoesNotExist()
        compose.onNodeWithContentDescription("background jobs").performClick()
        assertTrue("a tap on the strip opens the left panel", left)
        show("phone-p10h-03-jobs-list", base.copy(jobs = jobs, leftOpen = true, leftModules = setOf(LeftModule.COLLECTIONS)))
        compose.onNodeWithContentDescription("background jobs list").assertExists()
        compose.onNodeWithContentDescription("stop exporting · photo 3 of 12").performClick()
        assertEquals(1, stops)
        // nothing runs: no strip, no list
        show("phone-p10h-04-no-jobs", base.copy(leftOpen = true))
        compose.onNodeWithContentDescription("background jobs").assertDoesNotExist()
        compose.onNodeWithContentDescription("background jobs list").assertDoesNotExist()
    }

    private var ui by mutableStateOf(base)

    private fun grid() {
        compose.setContent {
            DtTheme(DtTokens.load()) {
                LighttableScreen(ui, LighttableActions(onSelect = { s, m -> ui = ui.copy(selection = s, multiSelect = m) })) { _, m ->
                    Box(m.background(DtTheme.colors.sliderTrack))
                }
            }
        }
        compose.waitForIdle()
    }

    private fun centre(r: DpRect, g: DpRect) = with(compose.density) {
        Offset(((r.left + r.right) / 2 - g.left).toPx(), ((r.top + r.bottom) / 2 - g.top).toPx())
    }

    /** a quick swipe (no hold) from photo [from] to photo [to] */
    private fun swipe(from: String, to: String) {
        val g = compose.onNodeWithContentDescription("lighttable grid").getBoundsInRoot()
        val a = centre(compose.onNodeWithContentDescription("photo $from").getBoundsInRoot(), g)
        val b = centre(compose.onNodeWithContentDescription("photo $to").getBoundsInRoot(), g)
        compose.onNodeWithContentDescription("lighttable grid").performTouchInput {
            down(a); for (i in 1..12) { advanceEventTime(16); moveTo(a + (b - a) * (i / 12f)) }; up()
        }
        compose.waitForIdle()
    }

    @Test fun swipeAddsInMultiSelect() {
        ui = base.copy(selection = setOf(rows[8].key), multiSelect = true)
        grid()
        // IMG_0001 .. IMG_0004 are the first row (4 columns): a sideways swipe adds them at once
        swipe("IMG_0001.CR2", "IMG_0004.CR2")
        assertEquals(setOf(rows[8].key, rows[0].key, rows[1].key, rows[2].key, rows[3].key), ui.selection)
        assertTrue(ui.multiSelect)
        compose.onRoot().captureRoboImage(File(outDir, "phone-p10h-05-swipe-adds.png").path)
    }

    @Test fun upAndDownStillScrollsInMultiSelect() {
        ui = base.copy(selection = setOf(rows[8].key), multiSelect = true)
        grid()
        swipe("IMG_0013.CR2", "IMG_0001.CR2")
        assertEquals(setOf(rows[8].key), ui.selection)
    }

    @Test fun sidewaysWithoutMultiSelectSelectsNothing() {
        ui = base
        grid()
        swipe("IMG_0001.CR2", "IMG_0004.CR2")
        assertEquals(emptySet<String>(), ui.selection)
    }
}
