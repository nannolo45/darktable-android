// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import app.dtandroid.darkroom.ui.SettingsActions
import app.dtandroid.darkroom.ui.SettingsCategory
import app.dtandroid.darkroom.ui.SettingsNav
import app.dtandroid.darkroom.ui.SettingsScreen
import app.dtandroid.darkroom.ui.SettingsUi
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Brief P13a 2.10: settings › about › tutorial (first on the page): the setup again and each tour again; the search
 * finds the three rows by "onboarding"; "show the first run again" is gone from settings › library.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P13aSettingsTutorialTest {
    @get:Rule val compose = createComposeRule()
    private val outDir = File(System.getProperty("dta.screenshots") ?: "build/outputs/screenshots").apply { mkdirs() }
    private var setup = 0
    private var lighttable = 0
    private var darkroom = 0
    private val actions = SettingsActions(onSetupAgain = { setup++ }, onLighttableTour = { lighttable++ }, onDarkroomTour = { darkroom++ })
    private val ui = SettingsUi(appVersion = "0.9.0", engineVersion = "5.7.0", allFilesAccess = true, cacheBytes = 1L shl 20, copiedBytes = 0L)

    @Test fun tutorialSectionOnTheAboutPage() {
        val nav = SettingsNav(SettingsCategory.ABOUT)
        compose.setContent { DtTheme(DtTokens.load()) { SettingsScreen(ui, actions, nav = nav) } }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "phone-darktable-p13a-settings-about-tutorial.png").path)
        compose.onNodeWithText("tutorial").assertExists()
        compose.onNodeWithText("run the setup again").performClick()
        compose.onNodeWithText("show the lighttable tour").performClick()
        compose.onNodeWithText("show the darkroom tour").performClick()
        compose.onNodeWithText("It starts the next time the darkroom is open with a photo.").assertExists()
        assertEquals(listOf(1, 1, 1), listOf(setup, lighttable, darkroom))
    }

    @Test fun searchFindsTheThreeRowsAndLibraryHasNoFirstRunRow() {
        val nav = SettingsNav()
        nav.query = "onboarding"
        compose.setContent { DtTheme(DtTokens.load()) { SettingsScreen(ui, actions, nav = nav) } }
        compose.waitForIdle()
        compose.onNodeWithText("run the setup again").assertExists()
        compose.onNodeWithText("show the lighttable tour").assertExists()
        compose.onNodeWithText("show the darkroom tour").assertExists()
        compose.onRoot().captureRoboImage(File(outDir, "phone-darktable-p13a-settings-search-tutorial.png").path)
        // a result opens the page at the section
        compose.onNodeWithText("show the darkroom tour").performClick()
        compose.waitForIdle()
        assertEquals(SettingsCategory.ABOUT, nav.page)
        assertEquals("tutorial", nav.highlight)
        nav.jump(SettingsCategory.LIBRARY, null)
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("show the first run again").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("tutorial").fetchSemanticsNodes().size)
    }

    @Test fun withoutTheActionsTheSectionIsNotShown() {
        val nav = SettingsNav(SettingsCategory.ABOUT)
        compose.setContent { DtTheme(DtTokens.load()) { SettingsScreen(ui, SettingsActions(), nav = nav) } }
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("run the setup again").fetchSemanticsNodes().size)
        compose.onNodeWithText("problem report").assertExists()
    }
}
