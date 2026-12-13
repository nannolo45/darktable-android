// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import app.dtandroid.darkroom.ui.PresetsManagerActions
import app.dtandroid.darkroom.ui.PresetsManagerScreen
import app.dtandroid.darkroom.ui.SettingsActions
import app.dtandroid.darkroom.ui.SettingsCategory
import app.dtandroid.darkroom.ui.SettingsNav
import app.dtandroid.darkroom.ui.SettingsScreen
import app.dtandroid.darkroom.ui.SettingsUi
import app.dtandroid.engine.api.Preset
import app.dtandroid.engine.api.PresetMatch
import app.dtandroid.engine.api.PresetRange
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Brief X8b: desktop's choices the phone had fixed or merged, on the settings pages with desktop's labels and defaults
 * (look: font size; editing: modules, OpenCL, the five info line positions, presets…; library: XMP crawler, utility
 * modules, thumbnail cache; about: welcome screen), and the presets page. One setContent per test.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class X8bPreferencesRecheckScreenshotTest {
    @get:Rule val compose = createComposeRule()
    private val shots = File(System.getProperty("dta.screenshots") ?: "build/outputs/screenshots").apply { mkdirs() }
    private var prefs by mutableStateOf(AppPrefs())
    private val calls = ArrayList<String>()

    private fun settings(page: SettingsCategory, ui: SettingsUi = SettingsUi(prefs = prefs, allFilesAccess = true),
                         actions: SettingsActions = SettingsActions(onPrefs = { prefs = it(prefs) })) {
        val nav = SettingsNav(page)
        compose.setContent {
            DtTheme(DtTokens.load(Skin.DARKTABLE)) { SettingsScreen(ui.copy(prefs = prefs), actions, nav = nav) }
        }
        compose.waitForIdle()
    }

    private fun shot(name: String) { compose.waitForIdle(); compose.onRoot().captureRoboImage(File(shots, "$name.png").path) }
    private fun SemanticsNodeInteraction.scrollAndClick() { runCatching { performScrollTo() }; performClick(); compose.waitForIdle() }
    private fun text(t: String) = compose.onNodeWithText(t)
    private fun none(t: String) = compose.onAllNodesWithText(t).fetchSemanticsNodes().isEmpty()

    @Test fun lookPageFontSizeAsDesktop() {
        settings(SettingsCategory.LOOK)
        text("use system font size").performScrollTo()
        shot("phone-x8b-01-look-font")
        // on by default: the points are greyed out and cannot be typed
        text("font size in points").scrollAndClick()
        assertTrue("no entry while the system's size is used", none("set"))
        text("use system font size").scrollAndClick()
        assertFalse(prefs.desktop.useSystemFont)
        text("font size in points").scrollAndClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("14.2")
        compose.onAllNodesWithText("set").onLast().performClick(); compose.waitForIdle()
        assertEquals(14.2f, prefs.desktop.fontSize, 1e-4f)
        text("14.2").assertExists()
    }

    @Test fun editingPageModulesOpenclAndPresets() {
        settings(SettingsCategory.EDITING, actions = SettingsActions(onPrefs = { prefs = it(prefs) }, onPresets = { calls += "presets" }))
        text("expand a single processing module at a time").performScrollTo()
        shot("phone-x8b-02-editing-modules")
        text("only collapse modules in current group").scrollAndClick()
        assertFalse(prefs.desktop.singleModuleGroupOnly)
        text("expand a single processing module at a time").scrollAndClick()
        text("expand the module when it is activated, and collapse it when disabled").scrollAndClick()
        text("scroll processing modules to the top when expanded").scrollAndClick()
        text("show loading screen between images").scrollAndClick()
        val d = prefs.desktop
        assertTrue(!d.singleModule && d.activateExpand && !d.scrollToModule && !d.loadingScreen)
        // OpenCL: desktop's three profiles, then fast mode; both go to darktable
        text("OpenCL scheduling profile").scrollAndClick()
        for (p in listOf("default", "multiple GPUs", "very fast GPU")) assertFalse(p, none(p))
        compose.onAllNodesWithText("very fast GPU").onLast().performClick(); compose.waitForIdle()
        text("OpenCL fast mode").scrollAndClick()
        val conf = prefs.desktop.engineConf().toMap()
        assertEquals("very fast GPU", conf["opencl_scheduling_profile"])
        assertEquals("true", conf["opencl_fast"])
        text("OpenCL scheduling profile").performScrollTo()
        shot("phone-x8b-03-editing-opencl")
        text("presets…").scrollAndClick()
        assertEquals(listOf("presets"), calls)
    }

    @Test fun infoLineHasDesktopsFivePositions() {
        settings(SettingsCategory.EDITING)
        text("position of the image information line").scrollAndClick()
        for (p in listOf("top left", "top right", "top center", "bottom", "hidden")) assertFalse(p, none(p))
        shot("phone-x8b-04-info-positions")
        compose.onAllNodesWithText("top center").onLast().performClick(); compose.waitForIdle()
        assertEquals(InfoLinePosition.TOP_CENTER, prefs.desktop.infoPosition)
    }

    @Test fun libraryPageCrawlerUtilityModulesAndThumbnails() {
        settings(SettingsCategory.LIBRARY)
        text("look for updated XMP files on startup").scrollAndClick()
        text("expand a single utility module at a time").scrollAndClick()
        text("scroll utility modules to the top when expanded").scrollAndClick()
        text("enable disk backend for thumbnail cache").scrollAndClick()
        text("enable disk backend for full preview cache").scrollAndClick()
        val d = prefs.desktop
        assertTrue(d.runCrawlerOnStart && d.utilitySingle && d.utilityScroll && !d.diskBackend && d.diskBackendFull)
        text("enable disk backend for full preview cache").performScrollTo()
        shot("phone-x8b-05-library-thumbnails")
    }

    @Test fun aboutPageWelcomeScreen() {
        var welcome = false
        settings(SettingsCategory.ABOUT, ui = SettingsUi(prefs = prefs, showWelcome = false),
            actions = SettingsActions(onShowWelcome = { welcome = it }, onSetupAgain = {}))
        text("show welcome screen on next run").scrollAndClick()
        assertTrue(welcome)
        shot("phone-x8b-06-about-welcome")
    }

    @Test fun fontPointsScaleTheText() {
        var seen = 0f
        compose.setContent {
            DtTheme(DtTokens.load(Skin.DARKTABLE), fontScale = FontPoints.scale(false, 18f, 1f)) {
                seen = androidx.compose.ui.platform.LocalDensity.current.fontScale
            }
        }
        compose.waitForIdle()
        assertEquals("18 points are 1.5 times the theme's 12", 1.5f, seen, 1e-6f)
    }

    private fun preset(name: String, builtin: Boolean = false, auto: Boolean = false, match: PresetMatch = PresetMatch()) =
        Preset(name, "", builtin, 1, true, true, auto, false, match, null, null, null)

    @Test fun presetsPageListsSearchesAndEdits() {
        val canon = PresetMatch(maker = "Canon", iso = PresetRange(100.0, 800.0))
        val entries = listOf(
            PresetsManager.Entry("colorbalancergb", "color balance rgb", preset("basic colorfulness", builtin = true)),
            PresetsManager.Entry("exposure", "exposure", preset("bright")),
            PresetsManager.Entry("exposure", "exposure", preset("canon base", auto = true, match = canon)),
        )
        var st by mutableStateOf(PresetsManager.State(entries = entries))
        val a = PresetsManagerActions(onEdit = { e -> calls += "edit ${e?.preset?.name}"; st = st.copy(editing = e) },
            onImport = { calls += "import" }, onExportAll = { calls += "export" })
        compose.setContent { DtTheme(DtTokens.load(Skin.DARKTABLE)) { PresetsManagerScreen(st, a) } }
        compose.waitForIdle()
        shot("phone-x8b-07-presets-page")
        text("color balance rgb").assertExists()
        text("built-in").assertExists()
        text("maker Canon · ISO 100 – 800 · auto").assertExists()
        // a built-in preset cannot be changed
        compose.onNodeWithContentDescription("preset colorbalancergb basic colorfulness").performClick(); compose.waitForIdle()
        assertTrue(calls.isEmpty())
        text("import…").performClick(); text("export…").performClick(); compose.waitForIdle()
        assertEquals(listOf("import", "export"), calls)
        compose.onNodeWithContentDescription("search presets").performTextReplacement("bright")
        compose.waitForIdle()
        assertTrue(none("canon base"))
        compose.onNodeWithContentDescription("preset exposure bright").performClick(); compose.waitForIdle()
        assertEquals("edit bright", calls.last())
        shot("phone-x8b-08-presets-edit")
    }
}
