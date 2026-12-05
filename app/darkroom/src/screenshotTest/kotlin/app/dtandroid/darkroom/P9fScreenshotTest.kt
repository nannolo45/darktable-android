// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.key
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Brief P9f: the "select" tab shows "1 selected" in the accent after a single tap and enters multi-select keeping the photo;
 * "info" in the long-press sheet and in the selection's menu opens the image information sheet (LPL photos: place / NAS folder).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P9fScreenshotTest : P8a2LighttableBase() {
    private var ui by mutableStateOf(base)

    private fun setUp(tokens: DtTokens = DtTokens.load(), selection: Set<String> = emptySet(), longPress: app.dtandroid.darkroom.LongPressAction = app.dtandroid.darkroom.LongPressAction.SELECT) {
        ui = base.copy(longPress = longPress, selection = selection, multiSelect = false, rightModules = emptySet())
        compose.setContent {
            DtTheme(tokens) {
                LighttableScreen(ui, LighttableActions(onSelect = { s, m -> ui = ui.copy(selection = s, multiSelect = m) })) { _, m -> Box(m.background(DtTheme.colors.sliderTrack)) }
            }
        }
        compose.waitForIdle()
    }

    private fun shot(name: String) { compose.waitForIdle(); compose.onRoot().captureRoboImage(File(outDir, "$name.png").path) }

    @Test fun aSinglyTappedPhotoShowsInTheSelectTabAndEntersMultiSelect() {
        setUp(selection = setOf(rows[2].key))
        compose.onNodeWithText("1 selected").assertExists()
        compose.onNodeWithContentDescription("1 selected, select more").assertExists()
        shot("phone-p9f-01-one-selected-tab")
        compose.onNodeWithContentDescription("1 selected, select more").performClick()
        compose.waitForIdle()
        assertEquals(setOf(rows[2].key), ui.selection); assertEquals(true, ui.multiSelect)
        compose.onNodeWithContentDescription("selection action bar").assertExists()
        shot("phone-p9f-02-multi-keeps-photo")
    }

    @Test fun noSelectionKeepsTheSelectTab() {
        setUp()
        compose.onNodeWithText("select").assertExists()
        compose.onNodeWithContentDescription("select photos").assertExists()
    }

    @Test fun infoFromTheLongPressSheet() {
        setUp(longPress = app.dtandroid.darkroom.LongPressAction.QUICK)
        compose.onNodeWithContentDescription("photo IMG_0003.CR2").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("info").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("image information").assertExists()
        compose.onNodeWithText("full path").assertExists()
        compose.onNodeWithText("filmroll").assertExists()
        shot("phone-p9f-03-info-sheet")
    }

    @Test fun infoFromTheSelectionMenuForAnLplPhoto() {
        setUp(selection = setOf(rows.last().key))
        compose.onNodeWithContentDescription("1 selected, select more").performClick()
        compose.onNodeWithContentDescription("more actions on the selection").performClick()
        compose.onNodeWithText("image information").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("LPL place / NAS folder").assertExists()
        shot("phone-p9f-04-info-lpl")
    }
}
