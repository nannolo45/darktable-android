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
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Brief P9g item 2: the first tap that selects a photo shows the action bar at once ("n selected", ✕, rating & tags,
 * delete…, open, more); a tap on another photo moves the selection; ✕ (in the bar, not in the header) clears it; a tap on
 * the selected photo still opens it, and "open" in the bar does too. Both skins.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P9gSelectionBarTest : P8a2LighttableBase() {
    private var ui by mutableStateOf(base)
    private var opened: String? = null

    private fun setUp(skin: Skin) {
        ui = base.copy(selection = emptySet(), multiSelect = false, rightModules = emptySet())
        opened = null
        compose.setContent {
            DtTheme(DtTokens.load(skin)) {
                LighttableScreen(ui, LighttableActions(onSelect = { s, m -> ui = ui.copy(selection = s, multiSelect = m) }, onOpen = { opened = it.key })) { _, m ->
                    Box(m.background(DtTheme.colors.sliderTrack))
                }
            }
        }
        compose.waitForIdle()
    }

    private fun shot(name: String) { compose.waitForIdle(); compose.onRoot().captureRoboImage(File(outDir, "$name.png").path) }
    // a single tap is told from a double tap after the double-tap wait (as P8a2LighttableScreenshotTest)
    private fun tap(name: String) {
        compose.onNodeWithContentDescription("photo $name", substring = true).performClick()
        compose.mainClock.advanceTimeBy(DOUBLE_TAP_WAIT_MS); compose.waitForIdle()
    }

    private fun firstTapShowsTheBar(skin: Skin) {
        setUp(skin)
        compose.onNodeWithContentDescription("lighttable bottom bar").assertExists()
        tap("IMG_0003.CR2")
        assertEquals(setOf(rows[2].key), ui.selection); assertEquals(false, ui.multiSelect)
        // at once, after one tap: the bar with the count, ✕ and the actions; the header is unchanged
        compose.onNodeWithContentDescription("selection action bar").assertExists()
        compose.onNodeWithContentDescription("lighttable bottom bar").assertDoesNotExist()
        compose.onNodeWithText("1 selected").assertExists()
        compose.onNodeWithText("rating & tags").assertExists()
        compose.onNodeWithText("delete…").assertExists()
        compose.onNodeWithText("open").assertExists()
        compose.onNodeWithText("more").assertExists()
        compose.onNodeWithText("lighttable").assertExists()
        assertNull(opened)
        shot("phone-p9g-${skin.key}-01-first-tap")
        // another photo: the selection moves, the bar stays
        tap("IMG_0005.CR2")
        assertEquals(setOf(rows[4].key), ui.selection)
        compose.onNodeWithContentDescription("selection action bar").assertExists()
        assertNull(opened)
        // brief P11h: the selected photo tapped again is deselected (nothing opens); a tap selects it again
        tap("IMG_0005.CR2")
        assertEquals(emptySet<String>(), ui.selection)
        assertNull(opened)
        tap("IMG_0005.CR2")
        assertEquals(setOf(rows[4].key), ui.selection)
        // "open" in the bar opens the selected photo
        opened = null
        compose.onNodeWithText("open").performClick(); compose.waitForIdle()
        assertEquals(rows[4].key, opened)
        // ✕ in the bar clears: the tab bar is back
        compose.onNodeWithContentDescription("done").performClick(); compose.waitForIdle()
        assertEquals(emptySet<String>(), ui.selection)
        compose.onNodeWithContentDescription("lighttable bottom bar").assertExists()
        compose.onNodeWithContentDescription("selection action bar").assertDoesNotExist()
        shot("phone-p9g-${skin.key}-02-cleared")
    }

    @Test fun firstTapShowsTheBarDarktableSkin() = firstTapShowsTheBar(Skin.DARKTABLE)
    @Test fun firstTapShowsTheBarModernSkin() = firstTapShowsTheBar(Skin.MODERN)

    @Test fun selectMoreFromTheBarsMenuEntersMultiSelectKeepingThePhoto() {
        setUp(Skin.DARKTABLE)
        tap("IMG_0003.CR2")
        compose.onNodeWithContentDescription("more actions on the selection").performClick(); compose.waitForIdle()
        compose.onNodeWithText("select more").performClick(); compose.waitForIdle()
        assertEquals(setOf(rows[2].key), ui.selection); assertEquals(true, ui.multiSelect)
        tap("IMG_0005.CR2")
        assertEquals(setOf(rows[2].key, rows[4].key), ui.selection)
        compose.onNodeWithText("2 selected").assertExists()
        shot("phone-p9g-darktable-03-multi")
    }
}
