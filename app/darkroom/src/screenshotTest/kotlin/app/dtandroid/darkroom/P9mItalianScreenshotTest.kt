// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import app.dtandroid.darkroom.ui.FolderLine
import app.dtandroid.darkroom.ui.ProcessingUi
import app.dtandroid.darkroom.ui.ServerLine
import app.dtandroid.darkroom.ui.SettingsActions
import app.dtandroid.darkroom.ui.SettingsGroup
import app.dtandroid.darkroom.ui.SettingsScreen
import app.dtandroid.darkroom.ui.SettingsUi
import app.dtandroid.schema.Control
import app.dtandroid.schema.Dt10n
import app.dtandroid.schema.SchemaLoader
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Brief P9m: the same screens in Italian (the phone's language set to it): the app's own text from `values-it`, darktable's
 * own text from its translation table. Screenshots are for looking at (Italian strings are longer); each test also lists the
 * texts that are cut off (more lines than the screen gives, or ellipsized) into `build/outputs/screenshots/it-overflow-*.txt`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "it-w390dp-h844dp-port-xhdpi")
class P9mItalianScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val outDir = File(System.getProperty("dta.screenshots") ?: "build/outputs/screenshots").apply { mkdirs() }

    // the schema in Italian is built here and nowhere else: the other tests' schema stays English
    @After fun english() { Dt10n.use("en"); app.dtandroid.darkroom.AppText.clear() }

    /** The texts on screen that do not fit (hasVisualOverflow), by name of the screen; written for the reviewer. */
    private fun overflow(name: String): List<String> {
        val nodes = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult)).fetchSemanticsNodes()
        val cut = nodes.mapNotNull { n ->
            val out = ArrayList<TextLayoutResult>()
            n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
            if (out.firstOrNull()?.hasVisualOverflow == true)
                n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text } ?: "?"
            else null
        }
        File(outDir, "it-overflow-$name.txt").writeText(cut.joinToString("\n", postfix = "\n"))
        return cut
    }

    private val ui = SettingsUi(
        prefs = AppPrefs(skin = Skin.DARKTABLE),
        processing = ProcessingUi(gpu = false, gpuNote = "no OpenCL library was found on this phone",
            memoryNow = "12 GB and more phone, processing memory normal: darktable resource level default"),
        folders = listOf(FolderLine("/storage/emulated/0/DCIM/Camera", 412), FolderLine("/storage/emulated/0/Pictures/raw", 87)),
        allFilesAccess = true,
        servers = listOf(ServerLine("http://192.0.2.10:8080", "192.0.2.10:8080", "this device: Phone · connected")),
        cacheBytes = 182_000_000L, copiedBytes = 96_000_000L,
        appVersion = "0.9.0", engineVersion = "5.7.0",
    )

    private fun settings(name: String, open: Set<SettingsGroup>) {
        compose.setContent { DtTheme(DtTokens.load()) { SettingsScreen(ui, SettingsActions(), initiallyOpen = open) } }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "$name.png").path)
        overflow(name)
    }

    @Test fun settingsInterfaceAndLibrary() {
        settings("phone-it-p9m-01-settings", setOf(SettingsGroup.INTERFACE, SettingsGroup.LIBRARY))
        compose.onNodeWithText("Impostazioni").assertExists()
        compose.onNodeWithText("Interfaccia").assertExists()
        compose.onNodeWithText("Lingua").assertExists()
        compose.onNodeWithText("Italiano").assertExists()
        compose.onNodeWithText("Cartelle").assertExists()
    }

    @Test fun settingsProcessingExportAbout() {
        settings("phone-it-p9m-02-settings-export-about", setOf(SettingsGroup.EXPORT, SettingsGroup.STORAGE, SettingsGroup.ABOUT))
        compose.onNodeWithText("Formato file").assertExists()
        compose.onNodeWithText("Segnala un problema").assertExists()
    }

    @Test fun darktablesOwnItalianInTheSchema() {
        Dt10n.use("it")
        val schema = SchemaLoader.fromResources()
        assertEquals("Esposizione", schema.modules.getValue("exposure").name)
        val labels = schema.modules.getValue("exposure").allControls().mapNotNull { it.label }.toList()
        assertTrue(labels.toString(), "Esposizione" in labels || labels.any { it.isNotEmpty() && it[0].isUpperCase() })
        // a slider of the module reads in Italian
        assertTrue(schema.modules.getValue("exposure").allControls().filterIsInstance<Control.Slider>().any { it.label?.first()?.isUpperCase() == true })
    }
}
