// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.dtandroid.darkroom.ui.AiActions
import app.dtandroid.darkroom.ui.AiBrowseUi
import app.dtandroid.darkroom.ui.AiModelLine
import app.dtandroid.darkroom.ui.AiModelStatus
import app.dtandroid.darkroom.ui.AiOfferedLine
import app.dtandroid.darkroom.ui.AiQuestion
import app.dtandroid.darkroom.ui.AiRepoLine
import app.dtandroid.darkroom.ui.AiUi
import app.dtandroid.darkroom.ui.SettingsActions
import app.dtandroid.darkroom.ui.SettingsGroup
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
 * Brief ai-tab-parity: settings › AI with desktop's preferences › AI rows: general (automatic update check, mobile
 * data, AI acceleration, ONNX Runtime library), the model list's status / version / source / default / enabled, the
 * buttons, "install models from repository", the repositories and a desktop question as a card. One setContent per
 * test.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class AiTabParityScreenshotTest {
    @get:Rule val compose = createComposeRule()
    private val outDir = File(System.getProperty("dta.screenshots") ?: "build/outputs/screenshots").apply { mkdirs() }

    private fun capture(name: String) {
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "$name.png").path)
    }

    private val models = listOf(
        AiModelLine("mask-object-sam21-small", "mask sam2.1 hiera small", "object mask", 169_639_526, "Apache-2.0", installed = true,
            status = AiModelStatus.UPDATE_AVAILABLE, version = "1.0", isDefault = true, enabled = true, taskKey = "mask"),
        AiModelLine("mask-object-segnext-b2hq", "mask segnext vitb-sax2 hq", "object mask", 422_711_159, "MIT", installed = true,
            status = AiModelStatus.DOWNLOADED, version = "1.0", enabled = false, taskKey = "mask"),
        AiModelLine("denoise-nind", "denoise nind", "denoise", 55_008_210, "GPL-3.0", installed = false,
            status = AiModelStatus.UPDATE_REQUIRED, version = "0.5", isDefault = true, taskKey = "denoise"),
        AiModelLine("my-denoise", "my denoise", "denoise", 0, "", installed = true, offered = false, version = "2.0",
            source = "imported from file", taskKey = "denoise"),
        AiModelLine("rawdenoise-nind", "raw denoise nind", "raw denoise", 57_700_134, "GPL-3.0", installed = false, progress = 0.3f,
            isDefault = true, taskKey = "rawdenoise"),
    )
    private val repos = listOf(AiRepoLine("darktable-org/darktable-ai", true), AiRepoLine("someone/models", false))

    @Test
    fun generalAndModels() {
        val ui = SettingsUi(ai = AiUi(enabled = true, models = models, repositories = repos, provider = "auto"))
        compose.setContent { DtTheme(DtTokens.load()) { SettingsScreen(ui, SettingsActions(), initiallyOpen = setOf(SettingsGroup.AI)) } }
        compose.onNodeWithText("automatically check for model updates").assertExists()
        compose.onNodeWithText("AI acceleration").assertExists()
        compose.onNodeWithText("bundled (CPU only)").assertExists()
        capture("phone-darktable-aitab-01-general")
        compose.onNodeWithContentDescription("model mask-object-sam21-small").performScrollTo()
        compose.onNodeWithText("update available", substring = true).assertExists()
        compose.onNodeWithText("update required", substring = true).assertExists()
        compose.onNodeWithText("source: imported from file").assertExists()
        capture("phone-darktable-aitab-02-models")
        compose.onNodeWithContentDescription("AI install from repository").performScrollTo()
        compose.onNodeWithText("check for updates").assertExists()
        compose.onNodeWithText("import from file…").assertExists()
        capture("phone-darktable-aitab-03-model-buttons")
    }

    @Test
    fun repositoryAndQuestion() {
        val browse = AiBrowseUi("darktable-org/darktable-ai", models = listOf(
            AiOfferedLine("denoise-nafnet", "denoise nafnet small", "1.0", "denoise", 108_413_592, "MIT", AiModelStatus.NOT_DOWNLOADED),
            AiOfferedLine("mask-object-sam21-tiny", "mask sam2.1 hiera tiny", "1.0", "object mask", 143_293_697, "Apache-2.0", AiModelStatus.DOWNLOADED),
        ))
        val q = AiQuestion("add", "add this repository?", "someone/models offers 3 models for this version of darktable\n\nit is not maintained or " +
            "reviewed by the darktable project, and a model installed from it replaces any installed model of the same name", "add")
        val ui = SettingsUi(ai = AiUi(enabled = true, models = models.take(1), repositories = repos, browse = browse, question = q))
        compose.setContent { DtTheme(DtTokens.load()) { SettingsScreen(ui, SettingsActions(), initiallyOpen = setOf(SettingsGroup.AI)) } }
        compose.onNodeWithContentDescription("AI question add").performScrollTo()
        capture("phone-darktable-aitab-04-question")
        compose.onNodeWithContentDescription("offered denoise-nafnet").performScrollTo()
        compose.onNodeWithText("nothing to install from here").assertDoesNotExist()
        capture("phone-darktable-aitab-05-install-from-repository")
        compose.onNodeWithContentDescription("repository someone/models").performScrollTo()
        compose.onNodeWithText("the official repository").assertExists()
        capture("phone-darktable-aitab-06-repositories")
    }

    @Test
    fun controlsCallTheirActions() {
        val calls = mutableListOf<String>()
        val a = AiActions(
            onModelEnabled = { id, on -> calls += "enabled $id $on" },
            onProvider = { calls += "provider $it" },
            onCheckUpdates = { calls += "check" },
            onAutoCheck = { calls += "auto $it" },
            onAnswer = { k, yes -> calls += "answer $k $yes" },
        )
        val q = AiQuestion("update", "check for updates", "1 model has an update available", "update now")
        val ui = SettingsUi(ai = AiUi(enabled = true, models = models, repositories = repos, question = q))
        compose.setContent { DtTheme(DtTokens.load()) { SettingsScreen(ui, SettingsActions(ai = a), initiallyOpen = setOf(SettingsGroup.AI)) } }
        compose.onNodeWithText("automatically check for model updates").performScrollTo().performClick()
        compose.onNodeWithContentDescription("AI acceleration").performScrollTo().performClick()
        compose.onNodeWithText("CPU").performClick()
        compose.onNodeWithText("later").performScrollTo().performClick()
        compose.onNodeWithContentDescription("enabled mask-object-segnext-b2hq").performScrollTo().performClick()
        compose.onNodeWithContentDescription("AI check for updates").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(listOf("auto false", "provider CPU", "answer update false", "enabled mask-object-segnext-b2hq true", "check"), calls)
    }
}
