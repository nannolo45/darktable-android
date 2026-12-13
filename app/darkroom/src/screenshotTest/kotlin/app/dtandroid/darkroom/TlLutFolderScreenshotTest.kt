// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.dtandroid.darkroom.ui.LutFilesScreen
import app.dtandroid.darkroom.ui.LutFilesUi
import app.dtandroid.sidecars.LutFile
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
 * Owner, 13 Dec 2026: settings › LUT files › LUT 3D root folder: the app's folder (default) with "choose folder…"; a
 * chosen folder with "back to the default"; a picked folder refused for lack of "all files access", with the app's
 * folder and "copy LUT files in…".
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class TlLutFolderScreenshotTest {
    @get:Rule val compose = createComposeRule()
    private val outDir = File(System.getProperty("dta.screenshots") ?: "build/outputs/screenshots").apply { mkdirs() }
    private val files = listOf(LutFile("film/warm.cube", 1_200_000, null))

    private var chose = 0; private var back = 0; private var access = 0; private var add = 0

    private fun show(ui: LutFilesUi) = compose.setContent {
        DtTheme(DtTokens.load()) {
            LutFilesScreen(ui, {}, { _, _ -> }, { add++ }, {}, {}, onChooseFolder = { chose++ }, onDefaultFolder = { back++ }, onAllFilesAccess = { access++ })
        }
    }

    @Test fun theAppFolderByDefault() {
        show(LutFilesUi(files, 1_200_000, folder = "/data/user/0/app.dtandroid/files/lpl/luts"))
        compose.onNodeWithText("choose folder…").performScrollTo()
        compose.onRoot().captureRoboImage(File(outDir, "phone-darktable-tl-lut-folder-01-default.png").path)
        compose.onNodeWithText("choose folder…").performClick()
        assertEquals(1, chose)
        compose.onNodeWithText("back to the default").assertDoesNotExist()
    }

    @Test fun aChosenFolder() {
        show(LutFilesUi(files, 1_200_000, folder = "/storage/emulated/0/LUTs", folderDefault = false))
        compose.onNodeWithContentDescription("LUT folder /storage/emulated/0/LUTs").performScrollTo()
        compose.onRoot().captureRoboImage(File(outDir, "phone-darktable-tl-lut-folder-02-chosen.png").path)
        compose.onNodeWithText("back to the default").performScrollTo().performClick()
        assertEquals(1, back)
    }

    @Test fun refusedForLackOfAllFilesAccess() {
        show(LutFilesUi(files, 1_200_000, folder = "/data/user/0/app.dtandroid/files/lpl/luts", folderProblem = LutRootProblem.NEEDS_ACCESS))
        compose.onNodeWithText("copy LUT files in…").performScrollTo()
        compose.onRoot().captureRoboImage(File(outDir, "phone-darktable-tl-lut-folder-03-needs-access.png").path)
        compose.onNodeWithContentDescription("LUT folder problem needs_access").assertExists()
        compose.onNodeWithText("allow all files access").performScrollTo().performClick()
        compose.onNodeWithText("copy LUT files in…").performScrollTo().performClick()
        assertEquals(1, access)
        assertEquals(1, add)
    }
}
