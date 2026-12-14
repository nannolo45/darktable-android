// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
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
 * Owner, 14 Dec 2026: settings › LUT files: a sync found more files to send than "ask before sending more than N files"
 * (a big folder just chosen): how many wait, "send them", and the number, typed.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class LutAskScreenshotTest {
    @get:Rule val compose = createComposeRule()
    private val outDir = File(System.getProperty("dta.screenshots") ?: "build/outputs/screenshots").apply { mkdirs() }
    private val files = (1..14).map { LutFile("big/look-$it.cube", 1_000_000, null) }

    @Test fun manyFilesWaitForTheOk() {
        var sent = 0
        var limit by mutableStateOf(10)
        compose.setContent {
            DtTheme(DtTokens.load()) {
                LutFilesScreen(LutFilesUi(files, 14_000_000, synced = true, askAbove = limit, waiting = files.map { it.path to it.size },
                    folder = "/storage/emulated/0/LUTs", folderDefault = false),
                    {}, { _, _ -> }, {}, {}, {}, onSendWaiting = { sent++ }, onAskAbove = { limit = it })
            }
        }
        compose.onNodeWithText("14 LUT files (14.0 MB) wait to go to LightPhotoLibrary").assertExists()
        compose.onRoot().captureRoboImage(File(outDir, "phone-darktable-lut-ask-01-waiting.png").path)
        compose.onNodeWithText("send them (14 files)").performClick()
        assertEquals(1, sent)
        compose.onNodeWithContentDescription("ask before sending more than this many files to LightPhotoLibrary").performTextReplacement("25")
        compose.waitForIdle()
        assertEquals(25, limit)
    }
}
