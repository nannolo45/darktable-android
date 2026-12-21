// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.SettingsActions
import app.dtandroid.darkroom.ui.SettingsCategory
import app.dtandroid.darkroom.ui.SettingsNav
import app.dtandroid.darkroom.ui.SettingsScreen
import app.dtandroid.darkroom.ui.SettingsUi
import app.dtandroid.darkroom.ui.FolderLine
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Brief P11c: a drawer follows the finger (let go early it slides back, past a quarter of its width it opens); every
 * settings page in section cards with one row style, nothing cut off; settings › gestures grouped by where you swipe.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P11cScreenshotTest : P8a2LighttableBase() {
    private fun capture(name: String) { compose.waitForIdle(); compose.onRoot().captureRoboImage(File(outDir, "$name.png").path) }

    @Test fun drawerFollowsTheFinger() {
        val left = mutableStateOf(false)
        val a = LighttableActions(onLeft = { left.value = it })
        compose.setContent {
            DtTheme(DtTokens.load()) {
                LighttableScreen(base.copy(leftOpen = left.value), a) { _, m -> Box(m.background(DtTheme.colors.sliderTrack)) }
            }
        }
        compose.waitForIdle()
        val before = compose.onAllNodesWithContentDescription("close panel").fetchSemanticsNodes().size
        assertEquals(0, before)
        // a short swipe right across the bottom bar: the panel shows under the finger, and slides back when let go
        compose.onNodeWithContentDescription("lighttable bottom bar").performTouchInput {
            down(Offset(width * 0.2f, height * 0.5f))
            for (i in 1..20) moveBy(Offset(width * 0.006f, 0f), 40)
        }
        compose.waitForIdle()
        assertEquals("the panel is on screen while the finger moves", 1, compose.onAllNodesWithContentDescription("close panel").fetchSemanticsNodes().size)
        assertFalse(left.value)
        capture("phone-p11c-01-drawer-follows-finger")
        compose.onNodeWithContentDescription("lighttable bottom bar").performTouchInput { up() }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertFalse("let go early, the panel goes back", left.value)
        // a longer one opens it
        compose.onNodeWithContentDescription("lighttable bottom bar").performTouchInput {
            down(Offset(width * 0.1f, height * 0.5f))
            for (i in 1..10) moveBy(Offset(width * 0.06f, 0f), 16)
            up()
        }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertTrue(left.value)
        capture("phone-p11c-02-drawer-open")
    }

    private val ui = SettingsUi(
        prefs = AppPrefs(),
        folders = listOf(FolderLine("/storage/emulated/0/DCIM/Camera", 412)),
        allFilesAccess = true,
        cacheBytes = 182_000_000L, copiedBytes = 96_000_000L, appVersion = "0.9.0", engineVersion = "5.7.0",
    )

    private fun page(cat: SettingsCategory?, name: String) {
        val nav = SettingsNav(cat)
        compose.setContent { DtTheme(DtTokens.load()) { SettingsScreen(ui, SettingsActions(onAddFolder = {}, onRescan = {}, onRemoveFolder = {}), nav = nav) } }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "$name.png").path)
        compose.assertNoCutOff(outDir, name)
    }

    @Test fun home() = page(null, "phone-p11c-03-settings-home")

    @Test fun gesturesGroupedByPlace() {
        page(SettingsCategory.TOUCH, "phone-p11c-04-settings-gestures")
        // owner, 21 Dec 2026: one list, no tabs: each section named by its view and place, every one folds
        compose.onNodeWithText("lighttable · top bar").performScrollTo().assertExists()
        compose.onNodeWithText("lighttable · over the photos").performScrollTo().assertExists()
        compose.onNodeWithContentDescription("gestures tab darkroom").assertDoesNotExist()
        compose.onNodeWithContentDescription("gesture preview", substring = true).assertExists()
        compose.onNodeWithText("darkroom · on the photo").performScrollTo().assertExists()
        capture("phone-p11d-01-settings-gestures-darkroom")
        // a tap on a section's title folds it
        compose.onNodeWithContentDescription("lighttable · top bar, open").performScrollTo().performClick()
        compose.onNodeWithContentDescription("lighttable · top bar, closed").assertExists()
        compose.onNodeWithText("closing panels").performScrollTo().assertExists()
        compose.onNodeWithText("reset gestures to defaults").performScrollTo().assertExists()
        capture("phone-p11d-02-settings-gestures-closing")
        compose.assertNoCutOff(outDir, "phone-p11d-02-settings-gestures-closing")
    }

    /** owner, 21 Dec 2026: in the app a page opens with its first section open and the others folded; a tap opens one */
    @Test fun sectionsFoldInTheApp() {
        val nav = SettingsNav(SettingsCategory.LIBRARY, collapseSections = true)
        compose.setContent { DtTheme(DtTokens.load()) { SettingsScreen(ui, SettingsActions(onAddFolder = {}, onRescan = {}, onRemoveFolder = {}), nav = nav) } }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("security, closed").performScrollTo().assertExists()
        compose.onNodeWithText("create XMP files").assertDoesNotExist()
        capture("phone-fold-01-settings-library-folded")
        compose.onNodeWithContentDescription("XMP sidecar files, closed").performScrollTo().performClick()
        compose.onNodeWithText("create XMP files").performScrollTo().assertExists()
        compose.assertNoCutOff(outDir, "phone-fold-01-settings-library-folded")
    }

    @Test fun lookPage() = page(SettingsCategory.LOOK, "phone-p11c-06-settings-look")

    @Test fun libraryPage() {
        page(SettingsCategory.LIBRARY, "phone-p11c-07-settings-library")
        compose.onNodeWithText("create XMP files").performScrollTo().performClick()
    }

    @Test fun aboutPage() = page(SettingsCategory.ABOUT, "phone-p11c-08-settings-about")
}
