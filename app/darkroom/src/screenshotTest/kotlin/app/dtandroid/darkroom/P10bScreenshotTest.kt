// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import app.dtandroid.darkroom.ui.AiJobLine
import app.dtandroid.darkroom.ui.AiModelLine
import app.dtandroid.darkroom.ui.AiUi
import app.dtandroid.darkroom.ui.NeuralRestoreUi
import app.dtandroid.darkroom.ui.ObjectMaskOverlay
import app.dtandroid.darkroom.ui.ObjectToolActions
import app.dtandroid.darkroom.ui.RightModule
import app.dtandroid.darkroom.ui.SettingsActions
import app.dtandroid.darkroom.ui.SettingsGroup
import app.dtandroid.darkroom.ui.SettingsScreen
import app.dtandroid.darkroom.ui.SettingsUi
import app.dtandroid.darkroom.ui.key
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
 * Brief P10b: settings › AI (models: installed, downloading, not installed, upscale not offered), the lighttable's
 * neural restore module with the AI jobs, and the object tool over a photo (a mask, taps, its bar).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P10bScreenshotTest : P8a2LighttableBase() {
    private fun capture(name: String) {
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "$name.png").path)
    }

    private val models = listOf(
        AiModelLine("mask-object-sam21-small", "SAM 2.1 small", "object mask", 169_639_526, "Apache-2.0 (training data SA-1B: research licence, see the model card)", installed = true),
        AiModelLine("rawdenoise-nind", "RawNIND", "raw denoise", 57_700_134, "GPL-3.0", installed = false, progress = 0.45f),
        AiModelLine("denoise-nind", "NIND UNet", "denoise", 55_008_210, "GPL-3.0", installed = false),
        AiModelLine("upscale-realplksr", "RealPLKSR", "upscale", 54_935_127, "MIT", installed = false, offered = false,
            note = "not offered on phones: about 7 minutes per megapixel on a Snapdragon 865 class phone (P10b), upscale is not built"),
    )

    @Test
    fun settingsAi() {
        val ui = SettingsUi(ai = AiUi(enabled = true, models = models), appVersion = "0.10.0", engineVersion = "5.7.0")
        compose.setContent { DtTheme(DtTokens.load()) { SettingsScreen(ui, SettingsActions(), initiallyOpen = setOf(SettingsGroup.AI)) } }
        compose.onNodeWithText("enable AI features").performScrollTo().assertExists()
        compose.onNodeWithText("downloading 45 %", substring = true).assertExists()
        capture("phone-darktable-p10b-01-settings-ai")
        compose.onNodeWithContentDescription("model upscale-realplksr").performScrollTo()
        capture("phone-darktable-p10b-02-settings-ai-models")
    }

    @Test
    fun settingsAiOff() {
        val ui = SettingsUi(ai = AiUi(enabled = false, models = models))
        compose.setContent { DtTheme(DtTokens.load()) { SettingsScreen(ui, SettingsActions(), initiallyOpen = setOf(SettingsGroup.AI)) } }
        compose.onNodeWithText("download over mobile data").assertDoesNotExist()
        capture("phone-darktable-p10b-03-settings-ai-off")
    }

    @Test
    fun neuralRestoreAndJobs() {
        val ui = base.copy(
            rightOpen = true, selection = setOf(rows[0].key, rows[1].key), rightModules = setOf(RightModule.NEURAL),
            neural = NeuralRestoreUi(rawDenoise = true, denoise = true, denoiseEstimate = "about 8 min for 20 MP"),
            aiJobs = listOf(
                AiJobLine(1, "raw denoise · IMG_0001.CR2", "running", "denoising", 0.4f),
                AiJobLine(2, "raw denoise · IMG_0002.CR2", "waiting"),
                AiJobLine(3, "denoise · IMG_0003.CR2", "done", "written: IMG_0003_denoise.tif", 1f),
            ),
        )
        shot(DtTokens.load(), "phone-darktable-p10b-04-lighttable-neural-restore", ui)
        compose.onNodeWithText("raw denoise").assertExists()
    }

    @Test
    fun objectTool() {
        // a mask of an ellipse in the middle, as the bridge writes it (8-bit PGM)
        val w = 300
        val h = 200
        val f = File.createTempFile("object", ".pgm")
        val px = ByteArray(w * h) { i ->
            val x = (i % w - w / 2.0) / (w * 0.25)
            val y = (i / w - h / 2.0) / (h * 0.3)
            if (x * x + y * y < 1.0) 255.toByte() else 0
        }
        f.writeBytes("P5\n$w $h\n255\n".toByteArray() + px)
        val tool = ObjectTool(InstanceKey("exposure", 0), phase = "ready", maskFile = f.path, maskVersion = 1, coverage = 0.235,
            points = listOf(ObjectPoint(0.5, 0.5, true), ObjectPoint(0.62, 0.48, true), ObjectPoint(0.3, 0.3, false)))
        compose.setContent {
            DtTheme(DtTokens.load()) {
                Box(Modifier.fillMaxSize().background(DtTheme.colors.photoBackground)) {
                    Box(Modifier.fillMaxSize().background(DtTheme.colors.sliderTrack))
                    ObjectMaskOverlay(tool, 1.2f, 0.5f, 0.5f, w, h, ObjectToolActions())
                }
            }
        }
        compose.onNodeWithContentDescription("object tool bar").assertExists()
        capture("phone-darktable-p10b-05-object-tool")
        compose.setContent {
            DtTheme(DtTokens.load()) {
                Box(Modifier.fillMaxSize().background(DtTheme.colors.photoBackground)) {
                    ObjectMaskOverlay(ObjectTool(InstanceKey("exposure", 0), phase = "analysing", progress = 0.3f, step = "analysing the photo"),
                        1.2f, 0.5f, 0.5f, w, h, ObjectToolActions())
                }
            }
        }
        capture("phone-darktable-p10b-06-object-tool-analysing")
    }
}
