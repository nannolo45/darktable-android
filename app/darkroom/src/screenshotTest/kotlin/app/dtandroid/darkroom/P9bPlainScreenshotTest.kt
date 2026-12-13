// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.dtandroid.darkroom.ui.SetupActions
import app.dtandroid.darkroom.ui.SetupScreen
import app.dtandroid.darkroom.ui.SetupStep
import app.dtandroid.darkroom.ui.SetupUi
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.ServerLine
import app.dtandroid.darkroom.ui.SettingsActions
import app.dtandroid.darkroom.ui.SettingsGroup
import app.dtandroid.darkroom.ui.SettingsScreen
import app.dtandroid.darkroom.ui.SettingsUi
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Brief P9b: the plain build (darktable without the LightPhotoLibrary add-on) as its screens show it: settings without the
 * LightPhotoLibrary group and with one line in add-ons (even with a bridge setting and a server left from the lpl build),
 * the lighttable without the LightPhotoLibrary module and collection property, the first run without the server button.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P9bPlainScreenshotTest : P8a2LighttableBase() {
    private fun shot(name: String) {
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "$name.png").path)
    }

    @Test
    fun settingsWithoutLpl() {
        val ui = SettingsUi(
            prefs = AppPrefs(lplBridge = true), lplIncluded = false,
            servers = listOf(ServerLine("http://192.0.2.10:8080", "192.0.2.10:8080", "this device: Phone · connected")),
            appVersion = "0.9.0-plain", engineVersion = "5.7.0",
        )
        compose.setContent {
            DtTheme(DtTokens.load()) { SettingsScreen(ui, SettingsActions(), initiallyOpen = setOf(SettingsGroup.ADDONS, SettingsGroup.LPL)) }
        }
        compose.onNodeWithText("LightPhotoLibrary: not included in this build").performScrollTo().assertExists()
        compose.onNodeWithText("LightPhotoLibrary bridge").assertDoesNotExist()
        compose.onNodeWithText("LightPhotoLibrary").assertDoesNotExist() // the group's header
        shot("phone-darktable-p9b-01-plain-settings-addons")
    }

    @Test
    fun lighttableWithoutLpl() {
        val ui = base.copy(lplIncluded = false, lpl = null, lplWaiting = emptySet(), leftOpen = true)
        compose.setContent {
            DtTheme(DtTokens.load()) { LighttableScreen(ui, LighttableActions()) { _, m -> Box(m.background(DtTheme.colors.sliderTrack)) } }
        }
        compose.onNodeWithText("LightPhotoLibrary").assertDoesNotExist() // no module
        shot("phone-darktable-p9b-02-plain-lighttable-left")
        compose.onNodeWithContentDescription("add rule").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("LightPhotoLibrary").assertDoesNotExist() // no collection property
        shot("phone-darktable-p9b-03-plain-collection-properties")
    }

    @Test
    fun firstRunWithoutLpl() {
        compose.setContent {
            DtTheme(DtTokens.load()) { SetupScreen(SetupUi(step = SetupStep.PHOTOS, lplIncluded = false), SetupActions()) }
        }
        // brief P13a: the setup's photos step (where the photos are) without the server's section
        compose.onNodeWithText("where are your photos?").assertExists()
        compose.onNodeWithText("I also use LightPhotoLibrary…").assertDoesNotExist()
        compose.onNodeWithText("LightPhotoLibrary").assertDoesNotExist()
        shot("phone-darktable-p9b-04-plain-first-run")
    }
}
