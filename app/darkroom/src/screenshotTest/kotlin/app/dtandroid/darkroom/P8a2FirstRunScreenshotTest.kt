// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import app.dtandroid.darkroom.ui.FirstRunActions
import app.dtandroid.darkroom.ui.FirstRunScreen
import app.dtandroid.darkroom.ui.FirstRunUi
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Brief P8a-2: the first run's four steps in the three skins, and its buttons. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P8a2FirstRunScreenshotTest {
    @get:Rule val compose = createComposeRule()
    private val outDir = File(System.getProperty("dta.screenshots") ?: "build/outputs/screenshots").apply { mkdirs() }
    private val ui = FirstRunUi(folders = listOf("/storage/emulated/0/DCIM/Camera"), allFilesAccess = true)

    private fun shot(tokens: DtTokens, name: String, ui: FirstRunUi, a: FirstRunActions = FirstRunActions()) {
        compose.setContent { DtTheme(tokens) { FirstRunScreen(ui, a) } }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "$name.png").path)
    }

    @Test fun step1Darktable() = shot(DtTokens.load(), "phone-darktable-p8a2-10-first-run-1", ui.copy(step = 0))
    @Test fun step2Darktable() = shot(DtTokens.load(), "phone-darktable-p8a2-10-first-run-2", ui.copy(step = 1))
    @Test fun step3Darktable() = shot(DtTokens.load(), "phone-darktable-p8a2-10-first-run-3", ui.copy(step = 2))
    @Test fun step4Darktable() = shot(DtTokens.load(), "phone-darktable-p8a2-10-first-run-4", ui.copy(step = 3))
    @Test fun step1Modern() = shot(DtTokens.load(Skin.MODERN), "phone-modern-p8a2-10-first-run-1", ui.copy(step = 0))
    @Test fun step2Modern() = shot(DtTokens.load(Skin.MODERN), "phone-modern-p8a2-10-first-run-2", ui.copy(step = 1))
    @Test fun step3Modern() = shot(DtTokens.load(Skin.MODERN), "phone-modern-p8a2-10-first-run-3", ui.copy(step = 2))
    @Test fun step4Modern() = shot(DtTokens.load(Skin.MODERN), "phone-modern-p8a2-10-first-run-4", ui.copy(step = 3))
    @Test fun step1L1() = shot(DtTokens.load(Skin.MODERN), "phone-l1-p8a2-10-first-run-1", ui.copy(step = 0))
    @Test fun step2L1() = shot(DtTokens.load(Skin.MODERN), "phone-l1-p8a2-10-first-run-2", ui.copy(step = 1))
    @Test fun step3L1() = shot(DtTokens.load(Skin.MODERN), "phone-l1-p8a2-10-first-run-3", ui.copy(step = 2))
    @Test fun step4L1() = shot(DtTokens.load(Skin.MODERN), "phone-l1-p8a2-10-first-run-4", ui.copy(step = 3))

    @Test fun withoutAllFilesAccess() = shot(DtTokens.load(), "phone-darktable-p8a2-10-first-run-2-no-access", FirstRunUi(step = 1))

    @Test fun buttons() {
        var step = -1; var done = 0; var skipped = 0; var skin: Skin? = null
        shot(DtTokens.load(), "phone-darktable-p8a2-10-first-run-buttons", ui.copy(step = 2),
            FirstRunActions(onStep = { step = it }, onDone = { done++ }, onSkip = { skipped++ }, onSkin = { skin = it }))
        compose.onNodeWithText("next").performClick(); assertEquals(3, step)
        compose.onNodeWithText("back").performClick(); assertEquals(1, step)
        compose.onNodeWithText("modern").performClick(); assertEquals(Skin.MODERN, skin)
        compose.onNodeWithText("skip").performClick(); assertEquals(1, skipped)
    }
}
