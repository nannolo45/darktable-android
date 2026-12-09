// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import app.dtandroid.darkroom.ui.SettingsActions
import app.dtandroid.darkroom.ui.SettingsCategory
import app.dtandroid.darkroom.ui.SettingsNav
import app.dtandroid.darkroom.ui.SettingsScreen
import app.dtandroid.darkroom.ui.SettingsUi
import app.dtandroid.engine.api.PixelWorkflow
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
 * Brief P11e: a search over every setting on the settings' home page (a result opens its page at its section, outlined;
 * a gesture opens its tab), and darktable's "auto-apply pixel workflow defaults" under darkroom & processing.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P11eScreenshotTest {
    @get:Rule val compose = androidx.compose.ui.test.junit4.createComposeRule()
    private val outDir = File(System.getProperty("dta.screenshots") ?: "build/outputs/screenshots").apply { mkdirs() }
    private fun capture(name: String) { compose.waitForIdle(); compose.onRoot().captureRoboImage(File(outDir, "$name.png").path) }

    @Test fun searchFindsTheToneMapperAndJumps() {
        val nav = SettingsNav()
        var workflow: String? = null
        compose.setContent {
            DtTheme(DtTokens.load()) { SettingsScreen(SettingsUi(prefs = AppPrefs()), SettingsActions(onWorkflow = { workflow = it }), nav = nav) }
        }
        compose.onNodeWithContentDescription("search settings").performTextInput("tone mapper")
        compose.waitForIdle()
        capture("phone-p11e-01-settings-search")
        compose.onNodeWithText("auto-apply pixel workflow defaults").performClick()
        compose.waitForIdle()
        assertEquals(SettingsCategory.EDITING, nav.page)
        assertEquals("new edits", nav.highlight)
        capture("phone-p11e-02-settings-search-jump")
        compose.onNodeWithText(PixelWorkflow.SIGMOID).performScrollTo().performClick()
        compose.onNodeWithText(PixelWorkflow.FILMIC).performClick()
        assertEquals(PixelWorkflow.FILMIC, workflow)
    }

    @Test fun aGestureResultOpensItsTab() {
        val nav = SettingsNav()
        compose.setContent { DtTheme(DtTokens.load()) { SettingsScreen(SettingsUi(prefs = AppPrefs()), SettingsActions(), nav = nav) } }
        compose.onNodeWithContentDescription("search settings").performTextInput("two-finger tap")
        compose.waitForIdle()
        compose.onNodeWithText("darkroom · two-finger tap").performClick()
        compose.waitForIdle()
        assertEquals(SettingsCategory.TOUCH, nav.page)
        assertEquals(1, nav.gestureTab) // the darkroom's tab
        compose.onNodeWithText("on the photo").performScrollTo()
        capture("phone-p11e-03-settings-search-gesture")
    }

    @Test fun nothingFound() {
        val nav = SettingsNav()
        compose.setContent { DtTheme(DtTokens.load()) { SettingsScreen(SettingsUi(prefs = AppPrefs()), SettingsActions(), nav = nav) } }
        compose.onNodeWithContentDescription("search settings").performTextInput("zzzz")
        compose.onNodeWithText("no setting matches").assertExists()
    }
}
