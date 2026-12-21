// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.SettingsActions
import app.dtandroid.darkroom.ui.SettingsCategory
import app.dtandroid.darkroom.ui.SettingsNav
import app.dtandroid.darkroom.ui.SettingsScreen
import app.dtandroid.darkroom.ui.SettingsUi
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Brief P11b: swipes across the lighttable's bars and on an open drawer; the settings' home page of categories. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P11bScreenshotTest : P8a2LighttableBase() {
    private fun capture(name: String) { compose.waitForIdle(); compose.onRoot().captureRoboImage(File(outDir, "$name.png").path) }

    @Test fun bottomBarSwipeOpensAndTheOppositeSwipeCloses() {
        val left = mutableStateOf(false)
        val right = mutableStateOf(false)
        val a = LighttableActions(onLeft = { left.value = it }, onRight = { right.value = it })
        compose.setContent {
            DtTheme(DtTokens.load()) {
                LighttableScreen(base.copy(leftOpen = left.value, rightOpen = right.value), a) { _, m -> Box(m.background(DtTheme.colors.sliderTrack)) }
            }
        }
        // right across the bottom bar: the left panel (the default)
        compose.onNodeWithContentDescription("lighttable bottom bar").performTouchInput {
            swipe(Offset(width * 0.2f, height * 0.5f), Offset(width * 0.8f, height * 0.5f), 300)
        }
        compose.waitForIdle()
        assertEquals(true, left.value)
        capture("phone-p11b-01-bottom-swipe-left-panel")
        // left on the open panel: closed (the opposite swipe, the default)
        compose.onNodeWithContentDescription("close panel").performTouchInput {
            swipe(Offset(width * 0.8f, height * 0.5f), Offset(width * 0.2f, height * 0.5f), 300)
        }
        compose.waitForIdle()
        assertFalse(left.value)
        // left across the bottom bar: the right panel
        compose.onNodeWithContentDescription("lighttable bottom bar").performTouchInput {
            swipe(Offset(width * 0.8f, height * 0.5f), Offset(width * 0.2f, height * 0.5f), 300)
        }
        compose.waitForIdle()
        assertEquals(true, right.value)
    }

    @Test fun settingsHomeAndAPage() {
        val nav = SettingsNav()
        compose.setContent { DtTheme(DtTokens.load()) { SettingsScreen(SettingsUi(prefs = AppPrefs()), SettingsActions(), nav = nav) } }
        compose.onNodeWithContentDescription("settings touch").assertExists()
        compose.onNodeWithContentDescription("settings ai").assertDoesNotExist() // AI not offered here
        capture("phone-p11b-02-settings-home")
        compose.onNodeWithContentDescription("settings touch").performClick()
        compose.waitForIdle()
        assertEquals(SettingsCategory.TOUCH, nav.page)
        compose.onNodeWithText("long press on a photo", substring = true).performScrollTo().assertExists()
        capture("phone-p11b-03-settings-gestures")
        // owner, 21 Dec 2026: closing panels is its own block of the one list, folded until opened
        compose.onNodeWithContentDescription("gestures closing closed").performScrollTo().performClick()
        compose.onAllNodesWithText("close a panel with").onFirst().performScrollTo().assertExists()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        assertNull(nav.page)
        compose.onNodeWithContentDescription("settings look").assertExists()
    }
}
