// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.dtandroid.darkroom.ui.SettingsActions
import app.dtandroid.darkroom.ui.SettingsCategory
import app.dtandroid.darkroom.ui.SettingsNav
import app.dtandroid.darkroom.ui.SettingsScreen
import app.dtandroid.darkroom.ui.SettingsUi
import app.dtandroid.darkroom.ui.UpdateUi
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Owner, 20 Dec 2026: too much text in the settings. A section's note is tucked behind an "i" by its title (or under
 * the card when it has no title); a tap shows it, another hides it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class SettingsNotesScreenshotTest {
    @get:Rule val compose = createComposeRule()
    private val outDir = File(System.getProperty("dta.screenshots") ?: "build/outputs/screenshots").apply { mkdirs() }
    private val ui = SettingsUi(appVersion = "dt-android-3afb20d50695", engineVersion = "5.7.0", allFilesAccess = true,
        cacheBytes = 1L shl 20, copiedBytes = 0L, update = UpdateUi(auto = false, build = "this build: 3afb20d50695", status = "up to date"))
    private val updateNote = "Builds come from the project's GitHub releases. The first time, Android asks you to allow installing apps."
    private val problemNote = "\"problem report\" shares the last crash and the app's log through Android's share sheet. Nothing is sent by itself."

    @Test fun notesAreTuckedBehindAnInfo() {
        val nav = SettingsNav(SettingsCategory.ABOUT)
        compose.setContent { DtTheme(DtTokens.load()) { SettingsScreen(ui, SettingsActions(), nav = nav) } }
        compose.waitForIdle()
        compose.onNodeWithText(updateNote).assertDoesNotExist()
        compose.onNodeWithText(problemNote).assertDoesNotExist()
        compose.onNodeWithText("this build: 3afb20d50695").assertDoesNotExist()
        compose.onNodeWithText("app updates").performScrollTo()
        compose.onRoot().captureRoboImage(File(outDir, "settings-notes-tucked.png").path)
        // a tap on the section's title shows its note; another hides it
        compose.onNodeWithContentDescription("app updates, show note").performClick()
        compose.onNodeWithText(updateNote).assertExists()
        // an untitled section: the "i" under the card
        compose.onNodeWithContentDescription("show note").performScrollTo().performClick()
        compose.onNodeWithText(problemNote).assertExists()
        compose.onNodeWithText("app updates").performScrollTo()
        compose.onRoot().captureRoboImage(File(outDir, "settings-notes-open.png").path)
        compose.onNodeWithContentDescription("app updates, hide note").performClick()
        compose.onNodeWithText(updateNote).assertDoesNotExist()
    }
}
