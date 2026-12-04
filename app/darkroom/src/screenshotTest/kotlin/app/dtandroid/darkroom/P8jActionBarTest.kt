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
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.key
import app.dtandroid.darkroom.ui.RightModule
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
 * Brief P8j item 4: in multi-select the header has only ✕ and "n selected"; while photos are selected the tab bar is
 * replaced by the action bar (rating & tags, delete…, open with exactly one photo, more); "more" holds select all /
 * none / invert and actions on selection…; "select none" leaves multi-select and the tab bar returns.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P8jActionBarTest : P8a2LighttableBase() {
    private var ui by mutableStateOf(base)
    private var opened: String? = null
    private var right: Boolean? = null
    private var module: RightModule? = null

    private fun setUp(selection: Set<String>) {
        ui = base.copy(selection = selection, multiSelect = true, rightModules = emptySet())
        compose.setContent {
            DtTheme(DtTokens.load()) {
                LighttableScreen(ui, LighttableActions(
                    onSelect = { s, m -> ui = ui.copy(selection = s, multiSelect = m) },
                    onOpen = { opened = it.key }, onRight = { right = it }, onRightModule = { module = it },
                )) { _, m -> Box(m.background(DtTheme.colors.sliderTrack)) }
            }
        }
        compose.waitForIdle()
    }

    private fun shot(name: String) { compose.waitForIdle(); compose.onRoot().captureRoboImage(File(outDir, "$name.png").path) }

    @Test fun severalSelected() {
        setUp(setOf(rows[0].key, rows[2].key, rows[3].key))
        compose.onNodeWithText("3 selected").assertExists()
        compose.onNodeWithContentDescription("done").assertExists()
        compose.onNodeWithText("all").assertDoesNotExist()
        compose.onNodeWithContentDescription("selection action bar").assertExists()
        compose.onNodeWithContentDescription("lighttable bottom bar").assertDoesNotExist()
        compose.onNodeWithText("rating & tags").assertExists()
        compose.onNodeWithText("delete…").assertExists()
        compose.onNodeWithText("open").assertDoesNotExist()
        shot("phone-p8j-02-action-bar")
        compose.onNodeWithContentDescription("more actions on the selection").performClick()
        shot("phone-p8j-03-more-sheet")
        compose.onNodeWithText("select all").performClick()
        compose.waitForIdle()
        assertEquals(rows.map { it.key }.toSet(), ui.selection)
        compose.onNodeWithContentDescription("more actions on the selection").performClick()
        compose.onNodeWithText("select none").performClick()
        compose.waitForIdle()
        assertEquals(emptySet<String>(), ui.selection)
        assertEquals(false, ui.multiSelect)
        compose.onNodeWithContentDescription("lighttable bottom bar").assertExists()
        compose.onNodeWithContentDescription("selection action bar").assertDoesNotExist()
        shot("phone-p8j-04-after-select-none")
    }

    @Test fun oneSelectedOffersOpenAndTheQuickSheet() {
        setUp(setOf(rows[4].key))
        compose.onNodeWithText("1 selected").assertExists()
        compose.onNodeWithText("open").performClick()
        compose.waitForIdle()
        assertEquals(rows[4].key, opened)
        ui = ui.copy(selection = setOf(rows[4].key), multiSelect = true)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("rating and tags of the selection").performClick()
        compose.onNodeWithContentDescription("quick rating").assertExists()
        shot("phone-p8j-05-rating-and-tags")
    }

    @Test fun moreOpensActionsOnSelection() {
        setUp(setOf(rows[0].key, rows[1].key))
        compose.onNodeWithContentDescription("more actions on the selection").performClick()
        compose.onNodeWithText("actions on selection…").performClick()
        compose.waitForIdle()
        assertEquals(true, right); assertEquals(RightModule.ACTIONS, module)
    }

    @Test fun takingOutTheLastPhotoLeavesMultiSelect() {
        setUp(setOf(rows[0].key))
        compose.onNodeWithContentDescription("photo IMG_0001.CR2", substring = true).performClick()
        compose.waitForIdle()
        assertEquals(false, ui.multiSelect)
        compose.onNodeWithContentDescription("lighttable bottom bar").assertExists()
    }
}
