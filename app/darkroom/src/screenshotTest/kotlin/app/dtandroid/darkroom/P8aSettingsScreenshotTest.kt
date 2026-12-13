// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.dtandroid.darkroom.speed.ProcessingResources
import app.dtandroid.darkroom.ui.FolderLine
import app.dtandroid.darkroom.ui.ProcessingUi
import app.dtandroid.darkroom.ui.ServerLine
import app.dtandroid.darkroom.ui.SettingsActions
import app.dtandroid.darkroom.ui.SettingsGroup
import app.dtandroid.darkroom.ui.SettingsScreen
import app.dtandroid.darkroom.ui.SettingsUi
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import com.github.takahirom.roborazzi.captureRoboImage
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
 * Brief P8a: the settings page (one page, collapsible groups) in the three skins, and what its controls call. The
 * processing group carries brief P4b's GPU switch and processing memory (P4b's own processing screen left with P8a).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P8aSettingsScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val outDir = File(System.getProperty("dta.screenshots") ?: "build/outputs/screenshots").apply { mkdirs() }

    private val ui = SettingsUi(
        prefs = AppPrefs(skin = Skin.DARKTABLE),
        processing = ProcessingUi(gpu = false, gpuNote = "no OpenCL library was found on this phone",
            memoryNow = "12 GB and more phone, processing memory normal: darktable resource level default"),
        folders = listOf(FolderLine("/storage/emulated/0/DCIM/Camera", 412), FolderLine("/storage/emulated/0/Pictures/raw", 87)),
        allFilesAccess = true,
        servers = listOf(ServerLine("http://192.0.2.10:8080", "192.0.2.10:8080", "this device: Phone · connected")),
        cacheBytes = 182_000_000L, copiedBytes = 96_000_000L,
        appVersion = "0.8.0-p8a", engineVersion = "5.7.0",
    )

    private fun shot(tokens: DtTokens, name: String, ui: SettingsUi, open: Set<SettingsGroup>, actions: SettingsActions = SettingsActions()) {
        compose.setContent { DtTheme(tokens) { SettingsScreen(ui, actions, initiallyOpen = open) } }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "$name.png").path)
    }

    private val top = setOf(SettingsGroup.INTERFACE, SettingsGroup.LIBRARY)
    private val middle = setOf(SettingsGroup.PROCESSING, SettingsGroup.EXPORT)
    private val bottom = setOf(SettingsGroup.LPL, SettingsGroup.STORAGE, SettingsGroup.ABOUT, SettingsGroup.STYLES)

    @Test fun darktable() = shot(DtTokens.load(), "phone-darktable-p8a-01-settings", ui, top)
    @Test fun modern() = shot(panelsModernTokens(), "phone-modern-p8a-01-settings", ui.copy(prefs = AppPrefs(skin = Skin.MODERN)), top)
    @Test fun l1() = shot(DtTokens.load(Skin.MODERN), "phone-l1-p8a-01-settings", ui.copy(prefs = AppPrefs(skin = Skin.MODERN)), top)
    @Test fun processingAndExport() = shot(DtTokens.load(), "phone-darktable-p8a-02-settings-processing-export", ui, middle)
    @Test fun lplStorageAbout() = shot(DtTokens.load(), "phone-darktable-p8a-03-settings-lpl-storage-about", ui, bottom)

    @Test
    fun copyModeWithoutAllFilesAccess() = shot(DtTokens.load(), "phone-darktable-p8a-04-settings-copy-mode",
        ui.copy(allFilesAccess = false, folders = emptyList()), setOf(SettingsGroup.LIBRARY), SettingsActions(onAllFilesAccess = {}))

    @Test
    fun controlsCallTheirActions() {
        var prefs = AppPrefs()
        var gpu: Boolean? = null
        var memory: ProcessingResources.Choice? = null
        var export = ExportSettings()
        var layouts = 0; var problem = 0; var server: String? = null; var luts = 0
        val a = SettingsActions(
            onPrefs = { prefs = it(prefs) }, onGpu = { gpu = it }, onMemory = { memory = it }, onExport = { export = it(export) },
            onLayouts = { layouts++ }, onProblemReport = { problem++ }, onServer = { server = it }, onLuts = { luts++ },
        )
        compose.setContent { DtTheme(DtTokens.load()) { SettingsScreen(ui, a, initiallyOpen = SettingsGroup.entries.toSet()) } }
        compose.onNodeWithText("modern").performScrollTo().performClick()
        assertEquals(Skin.MODERN, prefs.skin)
        compose.onNodeWithText("manage module layouts…").performScrollTo().performClick()
        assertEquals(1, layouts)
        compose.onNodeWithText("create XMP files").performScrollTo().performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("never").onLast().performClick(); compose.waitForIdle()
        assertEquals(false, prefs.writeXmpNextToPhoto)
        compose.onNodeWithText("check folders for new photos when the app opens").performScrollTo().performClick()
        assertEquals(false, prefs.checkFoldersOnOpen)
        compose.onNodeWithText("this device: Phone · connected").performScrollTo().performClick()
        assertEquals("http://192.0.2.10:8080", server)
        compose.onNodeWithText("on").performScrollTo().performClick()
        assertEquals(true, gpu)
        compose.onNodeWithText("large").performScrollTo().performClick()
        assertEquals(ProcessingResources.Choice.MORE, memory)
        compose.onNodeWithText("file format").performScrollTo().performClick()
        compose.onNodeWithText("PNG").performClick()
        assertEquals(app.dtandroid.engine.api.ExportFormat.PNG, export.format)
        compose.onNodeWithText("LUT files…").performScrollTo().performClick()
        assertEquals(1, luts)
        compose.onNodeWithText("problem report").performScrollTo().performClick()
        assertEquals(1, problem)
        // a group closes and opens
        compose.onNodeWithContentDescription("group about open").performScrollTo().performClick()
        compose.onNodeWithContentDescription("group about closed").assertExists()
        assertTrue("nothing about speed measuring is left", compose.onAllNodes(androidx.compose.ui.test.hasText("measure speed")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun busyWhileTheGpuIsChecked() {
        shot(DtTokens.load(), "phone-darktable-p8a-05-settings-gpu-busy",
            ui.copy(processing = ProcessingUi(gpu = false, gpuBusy = "comparing the GPU's picture with the CPU's", memory = ProcessingResources.Choice.MORE, memoryPending = true)),
            setOf(SettingsGroup.PROCESSING))
        compose.onNodeWithContentDescription("gpu busy").assertExists()
        compose.onNodeWithContentDescription("memory pending").assertExists()
        compose.onNodeWithText("on").assertIsNotEnabled()
    }
}
