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
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.performSemanticsAction
import app.dtandroid.darkroom.ui.LeftModule
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.library.ImportParams
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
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
 * Brief P9l item 4: the import module stays short (two buttons, "ignore non-raw files", "include subfolders", a
 * "parameters…" row) and the row opens a sheet with the initial rating, apply metadata and the naming rules of copy & import.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P9lScreenshotTest : P8a2LighttableBase() {
    private var ui by mutableStateOf(base)
    private var last: ImportParams? = null

    private fun setUp(params: ImportParams = ImportParams()) {
        ui = base.copy(leftOpen = true, leftModules = setOf(LeftModule.IMPORT), importParams = params)
        compose.setContent {
            DtTheme(DtTokens.load()) {
                LighttableScreen(ui, LighttableActions(onImportParams = { last = it; ui = ui.copy(importParams = it) })) { _, m -> Box(m.background(DtTheme.colors.sliderTrack)) }
            }
        }
        compose.waitForIdle()
    }

    /** a tap by the node's click action: the sheet's lower rows may lie below the screen's edge until scrolled */
    private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick)

    private fun shot(name: String) { compose.waitForIdle(); compose.onRoot().captureRoboImage(File(outDir, "$name.png").path) }

    @Test fun theImportModuleStaysShort() {
        setUp()
        for (t in listOf("add to library…", "copy & import…", "ignore non-raw files", "include subfolders", "parameters…")) compose.onNodeWithText(t).assertExists()
        // the parameters are not in the module itself
        compose.onNodeWithText("initial rating").assertDoesNotExist()
        compose.onNodeWithText("film roll name").assertDoesNotExist()
        shot("phone-p9l-01-import-module")
    }

    @Test fun theParametersSheetHoldsRatingMetadataAndNaming() {
        setUp()
        compose.onNodeWithText("parameters…").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("import parameters").assertExists()
        compose.onNodeWithText("initial rating").assertExists()
        compose.onNodeWithText("apply metadata").assertExists()
        compose.onNodeWithText("film roll name").assertExists()
        compose.onNodeWithText("keep original filename").assertExists()
        // brief X8b: keep original filename is off by default (desktop's session/use_filename): the pattern's field shows
        compose.onNodeWithText("file naming pattern").assertExists()
        shot("phone-p9l-02-parameters-sheet")
    }

    @Test fun theRatingButtonsAndTheSwitchesChangeTheParameters() {
        setUp()
        compose.onNodeWithText("parameters…").performClick()
        compose.onNodeWithContentDescription("initial rating 4").performClick()
        assertEquals(4, last!!.initialRating)
        compose.onNodeWithContentDescription("initial rating 0").performClick()
        assertEquals(0, last!!.initialRating)
        // apply metadata off: its fields are hidden; on: shown
        compose.onNodeWithText("creator").assertDoesNotExist()
        compose.onNodeWithText("apply metadata").tap()
        assertTrue(last!!.applyMetadata)
        for (f in listOf("title", "description", "creator", "publisher", "rights", "tags")) compose.onNodeWithText(f).assertExists()
        shot("phone-p9l-03-apply-metadata")
        // brief X8b: off by default, as desktop's session/use_filename: the naming pattern shows until it is turned on
        compose.onNodeWithText("file naming pattern").assertExists()
        compose.onNodeWithText("keep original filename").tap()
        assertEquals(true, last!!.keepOriginalName)
        compose.onNodeWithText("file naming pattern").assertDoesNotExist()
        compose.onNodeWithText("keep original filename").tap()
        assertEquals(false, last!!.keepOriginalName)
        compose.onNodeWithText("file naming pattern").assertExists()
        compose.onNodeWithText("override today's date").tap()
        assertTrue(last!!.overrideDate)
        compose.onNodeWithText("date and time").assertExists()
        shot("phone-p9l-04-naming-rules")
    }

    @Test fun aBadValueIsExplainedInTheSheet() {
        setUp(ImportParams(overrideDate = true, overrideDateText = "tomorrow", filmRollPattern = "\$(GPS.LATITUDE)_\$(YEAR)"))
        compose.onNodeWithText("parameters…").performClick()
        compose.onNodeWithText("the date is not usable: write it as 2026-12-06 14:30:00").assertExists()
        compose.onNodeWithText("Not known here, left empty: \$(GPS.LATITUDE)").assertExists()
    }
}
