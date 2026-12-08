// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import app.dtandroid.darkroom.ui.LeftModule
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.LighttableUi
import app.dtandroid.darkroom.ui.LplLine
import app.dtandroid.darkroom.ui.LplState
import app.dtandroid.darkroom.ui.RightModule
import app.dtandroid.darkroom.ui.key
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * P10i (owner, 8 Dec 2026: the panels have no visual structure): both panels in every skin and mode, with the module
 * header bands, the gaps between modules, setting rows, button grids and the help behind each header's ⓘ.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P10iScreenshotTest : P8a2LighttableBase() {
    private val lpl = LplLine("this phone is \"Phone\" · LightPhotoLibrary is not reachable right now · retrying · automatic sync is off · 21 photos not synced",
        null, LplState.PROBLEM, notSynced = 21)
    private var shown by mutableStateOf(base)
    private var tokens by mutableStateOf(DtTokens.load())
    private var actions by mutableStateOf(LighttableActions())
    private var started = false

    private fun show(name: String, ui: LighttableUi, t: DtTokens = DtTokens.load(), a: LighttableActions = LighttableActions()) {
        shown = ui; tokens = t; actions = a
        if (!started) {
            started = true
            compose.setContent { DtTheme(tokens) { LighttableScreen(shown, actions) { _, m -> Box(m.background(DtTheme.colors.sliderTrack)) } } }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "$name.png").path)
    }

    private val left get() = base.copy(leftOpen = true, lpl = lpl, ignoreNonRaw = true,
        leftModules = setOf(LeftModule.IMPORT, LeftModule.LPL, LeftModule.COLLECTIONS))
    private val right get() = base.copy(rightOpen = true, selection = setOf(rows[0].key, rows[1].key),
        rightModules = setOf(RightModule.ACTIONS, RightModule.HISTORY, RightModule.METADATA))

    @Test fun panelsInEverySkinAndMode() {
        for (skin in Skin.entries) for (light in listOf(false, true)) {
            val mode = if (light) "light" else "dark"
            show("phone-p10i-01-left-${skin.key}-$mode", left, DtTokens.load(skin, light))
            show("phone-p10i-02-right-${skin.key}-$mode", right, DtTokens.load(skin, light))
        }
    }

    @Test fun helpIsBehindTheHeadersInfo() {
        show("phone-p10i-03-help-off", right)
        compose.onNodeWithText("remove: from the library only", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("help actions on selection").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("remove: from the library only", substring = true).assertExists()
        compose.onRoot().captureRoboImage(File(outDir, "phone-p10i-04-help-on.png").path)
        // the import module's explanation too, not in the panel until asked
        show("phone-p10i-05-left-help", left)
        compose.onNodeWithText("add: reads the files", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("help import").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("add: reads the files", substring = true).assertExists()
    }

    @Test fun pasteModeIsASettingRow() {
        var toggled = 0
        show("phone-p10i-06-paste-mode", right, a = LighttableActions(onPasteMode = { toggled++ }))
        compose.onNodeWithContentDescription("paste mode").performClick()
        assertEquals(1, toggled)
    }
}
