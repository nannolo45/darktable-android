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
import androidx.compose.ui.test.performScrollTo
import app.dtandroid.darkroom.ui.FolderLine
import app.dtandroid.darkroom.ui.SetupActions
import app.dtandroid.darkroom.ui.SetupGpu
import app.dtandroid.darkroom.ui.SetupScreen
import app.dtandroid.darkroom.ui.SetupStep
import app.dtandroid.darkroom.ui.SetupUi
import app.dtandroid.darkroom.ui.setupActionsOn
import app.dtandroid.engine.api.PixelWorkflow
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

/** brief P13c-1: a 12 GB phone with a GPU driver, 48 GB free (the "your phone" step's sample) */
internal val samplePhone = app.dtandroid.darkroom.speed.PhoneProfile(totalRam = 11_600_000_000L, cores = 8, abi = "arm64-v8a", soc = "SM8550",
    freeBytes = 48L shl 30, smallestWidthDp = 390, powerSave = false, gpuDriver = true)

/** The setup's state for the screenshots: two folders, access given, the values of a fresh install, a 12 GB phone. */
internal fun setupSample(skin: Skin = Skin.DARKTABLE) = SetupUi(
    prefs = AppPrefs(skin = skin),
    folders = listOf(FolderLine("/storage/emulated/0/DCIM/Camera", 1284), FolderLine("/storage/emulated/0/Pictures/raw", 1)),
    allFilesAccess = true,
    copyFolder = "/data/user/0/app.dtandroid/files/work",
    phone = samplePhone,
)

/**
 * Brief P8a-2's first run, replaced by brief P13a's setup: every step in darktable-dark and modern-dark, step 3 (the
 * darkroom's layout) in all four themes, and its buttons: next and back through every step to "show me around",
 * "skip setup", and a choice on each kind of step reaching the settings.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P8a2FirstRunScreenshotTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val tmp = org.junit.rules.TemporaryFolder()
    private val outDir = File(System.getProperty("dta.screenshots") ?: "build/outputs/screenshots").apply { mkdirs() }

    /** brief P13b-2: with the pictures' darkroom on the stand-in engine, motion off */
    private fun shot(tokens: DtTokens, name: String, ui: SetupUi, a: SetupActions = SetupActions()) {
        val dr = TestSetup.controller(tmp.root).first
        compose.setContent { DtTheme(tokens) { StillSetup(ui, a, dr) } }
        compose.settleSetup(dr)
        compose.onRoot().captureRoboImage(File(outDir, "$name.png").path)
    }

    private fun step(skin: Skin, s: SetupStep) {
        val n = SetupStep.list().indexOf(s) + 1
        shot(DtTokens.load(skin), "phone-${skin.key}-p13a-setup-$n-${s.key}", setupSample(skin).copy(step = s))
        compose.onNodeWithContentDescription("setup step ${s.key}").assertExists()
        compose.onNodeWithContentDescription("setup later").assertExists()
    }

    @Test fun welcomeDarktable() = step(Skin.DARKTABLE, SetupStep.WELCOME)
    @Test fun photosDarktable() = step(Skin.DARKTABLE, SetupStep.PHOTOS)
    @Test fun storageDarktable() = step(Skin.DARKTABLE, SetupStep.STORAGE)
    @Test fun themeDarktable() = step(Skin.DARKTABLE, SetupStep.THEME)
    @Test fun layoutDarktable() = step(Skin.DARKTABLE, SetupStep.LAYOUT)
    @Test fun workflowDarktable() = step(Skin.DARKTABLE, SetupStep.WORKFLOW)
    @Test fun holdDarktable() = step(Skin.DARKTABLE, SetupStep.HOLD)
    @Test fun swipesDarktable() = step(Skin.DARKTABLE, SetupStep.SWIPES)
    @Test fun phoneDarktable() = step(Skin.DARKTABLE, SetupStep.PHONE)
    @Test fun extrasDarktable() = step(Skin.DARKTABLE, SetupStep.EXTRAS)
    @Test fun readyDarktable() = step(Skin.DARKTABLE, SetupStep.READY)
    @Test fun welcomeModern() = step(Skin.MODERN, SetupStep.WELCOME)
    @Test fun photosModern() = step(Skin.MODERN, SetupStep.PHOTOS)
    @Test fun storageModern() = step(Skin.MODERN, SetupStep.STORAGE)
    @Test fun themeModern() = step(Skin.MODERN, SetupStep.THEME)
    @Test fun layoutModern() = step(Skin.MODERN, SetupStep.LAYOUT)
    @Test fun workflowModern() = step(Skin.MODERN, SetupStep.WORKFLOW)
    @Test fun holdModern() = step(Skin.MODERN, SetupStep.HOLD)
    @Test fun swipesModern() = step(Skin.MODERN, SetupStep.SWIPES)
    @Test fun phoneModern() = step(Skin.MODERN, SetupStep.PHONE)
    @Test fun extrasModern() = step(Skin.MODERN, SetupStep.EXTRAS)
    @Test fun readyModern() = step(Skin.MODERN, SetupStep.READY)
    // step 3 differs by the theme's layout: the panels' module groups (darktable, sumi), the phone darkroom's views (modern, soft)
    @Test fun layoutSumi() = step(Skin.SUMI, SetupStep.LAYOUT)
    @Test fun layoutSoft() = step(Skin.SOFT, SetupStep.LAYOUT)
    // owner, 13 Dec 2026: the gestures step rewritten to say what it does (seen in sumi on the phone), and the colour space on "extras";
    // brief P13b-2: in two steps, each choice with its animated picture
    @Test fun holdSumi() {
        step(Skin.SUMI, SetupStep.HOLD)
        compose.onNodeWithText("holding a finger on a photo").assertExists()
        for (lp in LongPressAction.entries) compose.onNodeWithContentDescription("picture long press ${lp.key}", substring = true, useUnmergedTree = true).assertExists()
    }
    @Test fun swipesSumi() {
        step(Skin.SUMI, SetupStep.SWIPES)
        compose.onNodeWithText("opening a side panel").assertExists()
        compose.onNodeWithText("closing a side panel").performScrollTo().assertExists()
        compose.onNodeWithText("swipes that already work").performScrollTo().assertExists()
        // one picture per action a gesture does (the defaults: every action of the summary has one)
        for (line in app.dtandroid.darkroom.ui.gestureSummary(Gestures()).filter { it.gestures.isNotEmpty() })
            compose.onNodeWithContentDescription("picture gesture ${line.view.key} ${line.action.key}", useUnmergedTree = true).assertExists()
    }
    @Test fun extrasSumi() {
        step(Skin.SUMI, SetupStep.EXTRAS)
        compose.onNodeWithContentDescription("export colour profile").performScrollTo().assertExists()
    }

    @Test fun layoutFollowsTheTheme() {
        var ui by mutableStateOf(setupSample().copy(step = SetupStep.LAYOUT))
        var tokens by mutableStateOf(DtTokens.load(Skin.DARKTABLE))
        compose.setContent { DtTheme(tokens) { SetupScreen(ui, SetupActions()) } }
        for (skin in Skin.entries) {
            tokens = DtTokens.load(skin)
            ui = ui.copy(prefs = ui.prefs.copy(skin = skin))
            compose.waitForIdle()
            val phone = skin == Skin.MODERN || skin == Skin.SOFT
            assertEquals("$skin: module groups", !phone, compose.onAllNodesWithDescription("module groups tabs") == 1)
            assertEquals("$skin: modules as", phone, compose.onAllNodesWithDescription("modules as rail") == 1)
            // how you edit: in either layout
            compose.onNodeWithContentDescription("edit with simplified sliders").assertExists()
        }
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithDescription(d: String): Int =
        onAllNodes(androidx.compose.ui.test.hasContentDescription(d)).fetchSemanticsNodes().size

    @Test fun withoutAllFilesAccess() {
        shot(DtTokens.load(), "phone-darktable-p13a-setup-5-photos-no-access", SetupUi(step = SetupStep.PHOTOS))
        compose.onNodeWithText("allow all files access…").assertExists()
        compose.onNodeWithText("add folder…").assertExists()
        compose.onNodeWithText("I also use LightPhotoLibrary…").performScrollTo().assertExists()
    }

    @Test fun storageWithAChosenExportFolder() {
        val ui = setupSample().copy(step = SetupStep.STORAGE, prefs = AppPrefs(desktop = DesktopPrefs(createXmp = CreateXmp.NEVER)),
            export = ExportSettings(folder = "content://com.android.externalstorage.documents/tree/primary%3ADCIM%2FExports"))
        shot(DtTokens.load(), "phone-darktable-p13a-setup-6-storage-chosen", ui)
        compose.onNodeWithText("DCIM/Exports").assertExists()
        compose.onNodeWithText("inside the app only").assertExists()
        compose.onNodeWithText("use Pictures/darktable").assertExists()
    }

    @Test fun extrasWithoutAiAndWithTheGpuOn() {
        shot(DtTokens.load(), "phone-darktable-p13a-setup-10-extras-no-ai", setupSample().copy(step = SetupStep.EXTRAS, aiOffered = false, gpu = SetupGpu.ON))
        compose.onNodeWithText("enable AI features").assertDoesNotExist()
        // brief P13c-1: the GPU moved to "your phone"
        compose.onNodeWithText("GPU processing").assertDoesNotExist()
    }

    /** P13d (owner, 21 Dec 2026): the updater's "check when the app opens" on the extras page, and its line on the ready page */
    @Test fun extrasWithAppUpdates() {
        var auto: Boolean? = null
        shot(DtTokens.load(), "phone-darktable-p13d-setup-10-extras-updates", setupSample().copy(step = SetupStep.EXTRAS, updatesAuto = true),
            SetupActions(onUpdatesAuto = { auto = it }))
        compose.onNodeWithText("check when the app opens").performScrollTo().performClick()
        assertEquals(false, auto)
    }

    @Test fun readyShowsTheUpdatesChoice() {
        shot(DtTokens.load(), "phone-darktable-p13d-setup-ready-updates", setupSample().copy(step = SetupStep.READY, updatesAuto = false))
        compose.onNodeWithContentDescription("summary updates").performScrollTo().assertExists()
        compose.onNodeWithText("only when you check").assertExists()
    }

    @Test fun noUpdatesSectionWithoutAnUpdater() {
        shot(DtTokens.load(), "phone-darktable-p13d-setup-10-extras-no-updater", setupSample().copy(step = SetupStep.EXTRAS))
        compose.onNodeWithText("check when the app opens").assertDoesNotExist()
    }

    /** next through every step, back to the first, forward again, "show me around": only that writes the store */
    @Test fun walkNextAndBackThroughEveryStepThenFinish() {
        val tutorial = TutorialStore(null)
        var ui by mutableStateOf(setupSample())
        var finished: Boolean? = null
        val a = setupActionsOn(AppSettings(null), L1Store(), tutorial, SetupActions(onStep = { ui = ui.copy(step = it) }, onFinish = { finished = it }))
        compose.setContent { DtTheme(DtTokens.load()) { SetupScreen(ui, a) } }
        val steps = SetupStep.list()
        assertEquals(11, steps.size)
        compose.onNodeWithText("back").assertDoesNotExist() // the first step: system back leaves the app
        for (s in steps.drop(1)) {
            compose.onNodeWithText("next").performClick(); compose.waitForIdle()
            assertEquals(s, ui.step)
        }
        compose.onNodeWithText("next").assertDoesNotExist()
        compose.onNodeWithText("skip setup").assertDoesNotExist()
        for (s in steps.reversed().drop(1)) {
            compose.onNodeWithText("back").performClick(); compose.waitForIdle()
            assertEquals(s, ui.step)
        }
        compose.onNodeWithText("step 1 of 10").assertExists()
        assertTrue("nothing written half way", tutorial.state.value.setupDue)
        repeat(steps.size - 1) { compose.onNodeWithText("next").performClick(); compose.waitForIdle() }
        assertEquals(SetupStep.READY, ui.step)
        // a row of the summary goes back to its step
        compose.onNodeWithContentDescription("summary workflow").performScrollTo().performClick(); compose.waitForIdle()
        assertEquals(SetupStep.WORKFLOW, ui.step)
        compose.onNodeWithText("step 7 of 10").assertExists()
        repeat(4) { compose.onNodeWithText("next").performClick(); compose.waitForIdle() }
        compose.onRoot().captureRoboImage(File(outDir, "phone-darktable-p13a-setup-walk-ready.png").path)
        compose.onNodeWithText("show me around").performClick(); compose.waitForIdle()
        assertEquals(true, finished)
        assertEquals(TutorialMark.DONE, tutorial.state.value[TutorialPart.SETUP])
        assertTrue(tutorial.state.value.lighttableTourDue && tutorial.state.value.darkroomTourDue)
    }

    @Test fun skipTheTourOnTheLastStep() {
        val tutorial = TutorialStore(null)
        var finished: Boolean? = null
        val a = setupActionsOn(AppSettings(null), L1Store(), tutorial, SetupActions(onFinish = { finished = it }))
        compose.setContent { DtTheme(DtTokens.load()) { SetupScreen(setupSample().copy(step = SetupStep.READY), a) } }
        compose.onNodeWithText("skip the tour").performClick(); compose.waitForIdle()
        assertEquals(false, finished)
        assertEquals(TutorialMark.DONE, tutorial.state.value[TutorialPart.SETUP])
        assertEquals(TutorialMark.SKIPPED, tutorial.state.value[TutorialPart.TOUR_LIGHTTABLE])
        assertEquals(TutorialMark.SKIPPED, tutorial.state.value[TutorialPart.TOUR_DARKROOM])
    }

    @Test fun skipSetupFromAStepInTheMiddle() {
        val tutorial = TutorialStore(null)
        var skipped = 0
        val a = setupActionsOn(AppSettings(null), L1Store(), tutorial, SetupActions(onSkip = { skipped++ }))
        compose.setContent { DtTheme(DtTokens.load()) { SetupScreen(setupSample().copy(step = SetupStep.STORAGE), a) } }
        compose.onNodeWithText("skip setup").performClick(); compose.waitForIdle()
        assertEquals(1, skipped)
        assertEquals(TutorialPart.entries.associateWith { TutorialMark.SKIPPED }, tutorial.state.value.marks)
    }

    /** the old "buttons" test on the new steps: next, back, a theme, and choices of the other steps, each saved at once */
    @Test fun buttons() {
        val settings = AppSettings(null)
        val l1 = L1Store()
        var step: SetupStep? = null
        var told: String? = null
        var ui by mutableStateOf(setupSample().copy(step = SetupStep.THEME))
        val a = setupActionsOn(settings, l1, TutorialStore(null), SetupActions(onStep = { step = it }, onWorkflow = { told = it }))
        compose.setContent { DtTheme(DtTokens.load()) { SetupScreen(ui.copy(prefs = settings.values.value, l1 = l1.prefs.value), a) } }
        compose.onNodeWithText("next").performClick(); assertEquals(SetupStep.LAYOUT, step)
        compose.onNodeWithText("back").performClick(); assertEquals(SetupStep.WELCOME, step)
        compose.onNodeWithText("modern").performClick(); assertEquals(Skin.MODERN, settings.values.value.skin)
        compose.onNodeWithContentDescription("theme light").performScrollTo().performClick()
        assertEquals(app.dtandroid.ui.theme.ThemeMode.LIGHT, settings.values.value.theme)

        ui = ui.copy(step = SetupStep.LAYOUT); compose.waitForIdle()
        compose.onNodeWithContentDescription("module groups strip").performScrollTo().performClick()
        assertEquals(GroupsPlacement.STRIP, l1.prefs.value.groupsPlacement)
        compose.onNodeWithContentDescription("edit with simplified sliders").performScrollTo().performClick()
        assertTrue(l1.prefs.value.simplified)

        ui = ui.copy(step = SetupStep.WORKFLOW); compose.waitForIdle()
        compose.onNodeWithContentDescription("workflow ${PixelWorkflow.FILMIC}").performScrollTo().performClick()
        assertEquals(PixelWorkflow.FILMIC, settings.values.value.workflow)
        assertEquals(PixelWorkflow.FILMIC, told)

        ui = ui.copy(step = SetupStep.HOLD); compose.waitForIdle()
        compose.onNodeWithContentDescription("long press quick").performScrollTo().performClick()
        assertEquals(LongPressAction.QUICK, settings.values.value.longPress)
        ui = ui.copy(step = SetupStep.SWIPES); compose.waitForIdle()
        compose.onNodeWithContentDescription("panel close same").performScrollTo().performClick()
        assertEquals(PanelClose.SAME, settings.values.value.gestures.close)

        ui = ui.copy(step = SetupStep.PHOTOS); compose.waitForIdle()
        compose.onNodeWithText("raw files only").performScrollTo().performClick()
        assertTrue(settings.values.value.ignoreNonRaw)
        compose.onNodeWithText("include the folders below").performScrollTo().performClick()
        assertFalse(settings.values.value.includeSubfolders)

        ui = ui.copy(step = SetupStep.STORAGE); compose.waitForIdle()
        // desktop's "create XMP files": on import by default, as desktop; "never" keeps the edits inside the app
        compose.onNodeWithText("create XMP files").performScrollTo().performClick(); compose.waitForIdle()
        compose.onNodeWithText("never").performClick(); compose.waitForIdle()
        assertEquals(CreateXmp.NEVER, settings.values.value.desktop.createXmp)
        assertFalse(settings.values.value.writeXmpNextToPhoto)
        compose.onNodeWithText("thumbnails cache").performScrollTo().performClick(); compose.waitForIdle()
        compose.onNodeWithText("1 GB").performClick(); compose.waitForIdle()
        assertEquals(1024, settings.values.value.thumbnailCacheMb)
    }
}
