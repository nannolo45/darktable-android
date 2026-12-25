// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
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
import app.dtandroid.darkroom.ui.UpdateActions
import app.dtandroid.darkroom.ui.UpdateBanner
import app.dtandroid.darkroom.ui.UpdateUi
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

/** Owner, 20 Dec 2026: settings › about › app updates, and the banner a newer GitHub build shows over the lighttable. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class AppUpdateScreenshotTest {
    @get:Rule val compose = createComposeRule()
    private val outDir = File(System.getProperty("dta.screenshots") ?: "build/outputs/screenshots").apply { mkdirs() }
    private val calls = mutableListOf<String>()
    private val actions = SettingsActions(update = UpdateActions(onAuto = { calls += "auto $it" }, onCheck = { calls += "check" },
        onInstall = { calls += "install" }, onOverlay = { calls += "overlay" }))

    @Test fun updateSectionOffersTheNewBuild() {
        // owner, 25 Dec 2026: one button ("download and install" while a build is offered), details under its ⓘ
        val ui = SettingsUi(appVersion = "dt-android-a0bf132e5ea5", engineVersion = "5.7.0", allFilesAccess = true,
            update = UpdateUi(auto = true, build = "this build: a0bf132e5ea5", status = "new build of 2026-12-25 (64 MB)",
                canInstall = true, overlay = false, detail = "Shared banner: a cross to hide it",
                news = listOf("Now on darktable 5.8", "Export to AVIF, JPEG XL and OpenEXR", "and 3 more")))
        compose.setContent { DtTheme(DtTokens.load()) { SettingsScreen(ui, actions, nav = SettingsNav(SettingsCategory.ABOUT)) } }
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("check now").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("• Now on darktable 5.8").fetchSemanticsNodes().size)
        compose.onNodeWithContentDescription("show update details").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("• Now on darktable 5.8").assertExists()
        compose.onNodeWithText("Shared banner: a cross to hide it").assertExists()
        compose.onNodeWithText("show over other apps").performScrollTo()
        compose.onRoot().captureRoboImage(File(outDir, "phone-darktable-update-01-settings-offer.png").path)
        compose.onNodeWithText("check when the app opens").performClick()
        compose.onNodeWithText("download and install").performClick()
        compose.onNodeWithText("show over other apps").performClick()
        assertEquals(listOf("auto false", "install", "overlay"), calls)
    }

    @Test fun busyButtonSaysWhatItDoes() {
        val ui = SettingsUi(appVersion = "dt-android-a0bf132e5ea5", engineVersion = "5.7.0", allFilesAccess = true,
            update = UpdateUi(build = "this build: a0bf132e5ea5", busy = true, canInstall = true, busyLabel = "downloading… 40%"))
        compose.setContent { DtTheme(DtTokens.load()) { SettingsScreen(ui, actions, nav = SettingsNav(SettingsCategory.ABOUT)) } }
        compose.waitForIdle()
        compose.onNodeWithText("downloading… 40%").assertExists()
        assertEquals(0, compose.onAllNodesWithText("download and install").fetchSemanticsNodes().size)
        compose.onRoot().captureRoboImage(File(outDir, "phone-darktable-update-04-settings-downloading.png").path)
    }

    @Test fun upToDateHasNoInstallRow() {
        val ui = SettingsUi(appVersion = "dt-android-a0bf132e5ea5", engineVersion = "5.7.0", allFilesAccess = true,
            update = UpdateUi(auto = false, build = "this build: a0bf132e5ea5", status = "up to date"))
        compose.setContent { DtTheme(DtTokens.load()) { SettingsScreen(ui, actions, nav = SettingsNav(SettingsCategory.ABOUT)) } }
        compose.waitForIdle()
        compose.onNodeWithText("up to date").performScrollTo()
        compose.onRoot().captureRoboImage(File(outDir, "phone-darktable-update-02-settings-up-to-date.png").path)
        assertEquals(0, compose.onAllNodesWithText("download and install").fetchSemanticsNodes().size)
        compose.onNodeWithText("check now").performClick()
        assertEquals(listOf("check"), calls)
        // no overlay value: the row is not shown
        assertEquals(0, compose.onAllNodesWithText("show over other apps").fetchSemanticsNodes().size)
    }

    @Test fun banner() {
        compose.setContent {
            DtTheme(DtTokens.load()) {
                Column { UpdateBanner("a new dt-android build is ready (2026-12-20)", { calls += "install" }, { calls += "later" },
                    news = listOf("Now on darktable 5.8", "The app reopens after an update")) }
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "phone-darktable-update-03-banner.png").path)
        compose.onNodeWithText("• Now on darktable 5.8").assertExists()
        compose.onNodeWithText("install").performClick()
        compose.onNodeWithText("later").performClick()
        assertEquals(listOf("install", "later"), calls)
    }
}
