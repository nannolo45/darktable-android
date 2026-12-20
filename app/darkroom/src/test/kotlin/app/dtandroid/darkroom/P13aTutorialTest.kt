// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.darkroom.ui.SetupActions
import app.dtandroid.darkroom.ui.SetupPart
import app.dtandroid.darkroom.ui.SetupStep
import app.dtandroid.darkroom.ui.SetupUi
import app.dtandroid.darkroom.ui.gestureSummary
import app.dtandroid.darkroom.ui.setupActionsOn
import app.dtandroid.engine.api.ExportFormat
import app.dtandroid.engine.api.PixelWorkflow
import app.dtandroid.ui.theme.Skin
import app.dtandroid.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Brief P13a-1 (2.12): the tutorial's store (when the setup and the tours are due), the setup's step list, and that each
 * of the setup's choices changes the setting the settings page changes.
 */
class P13aTutorialTest {
    private fun dir(): File = kotlin.io.path.createTempDirectory("p13a").toFile()
    private fun file(d: File = dir()) = File(d, "settings/tutorial.json")

    // ------------------------------------------------------------------ the store

    @Test
    fun aMissingFileMeansEverythingIsDueAndTheSetupComesFirst() {
        val t = TutorialStore(file()).state.value
        assertTrue(t.setupDue)
        // the tours wait for the setup
        assertFalse(t.lighttableTourDue)
        assertFalse(t.darkroomTourDue)
        assertTrue(TutorialStore(null).state.value.setupDue)
    }

    @Test
    fun finishWithTheTourKeepsBothToursDueAndIsReadBack() {
        val f = file()
        TutorialStore(f).finishSetup(tour = true)
        val t = TutorialStore(f).state.value
        assertEquals(TutorialMark.DONE, t[TutorialPart.SETUP])
        assertFalse(t.setupDue)
        assertTrue(t.lighttableTourDue)
        assertTrue(t.darkroomTourDue)
        val text = f.readText()
        assertTrue(text, text.contains("\"version\":1") && text.contains("\"setup\":\"done\"") && !text.contains("tour_"))
    }

    @Test
    fun finishWithoutTheTourSkipsBothTours() {
        val f = file()
        TutorialStore(f).finishSetup(tour = false)
        val t = TutorialStore(f).state.value
        assertEquals(TutorialMark.DONE, t[TutorialPart.SETUP])
        assertEquals(TutorialMark.SKIPPED, t[TutorialPart.TOUR_LIGHTTABLE])
        assertEquals(TutorialMark.SKIPPED, t[TutorialPart.TOUR_DARKROOM])
        assertFalse(t.lighttableTourDue || t.darkroomTourDue)
    }

    @Test
    fun skipSetupSkipsTheToursToo() {
        val f = file()
        TutorialStore(f).skipSetup()
        val t = TutorialStore(f).state.value
        assertEquals(TutorialPart.entries.associateWith { TutorialMark.SKIPPED }, t.marks)
        assertFalse(t.setupDue || t.lighttableTourDue || t.darkroomTourDue)
        assertTrue(f.readText().contains("\"tour_darkroom\":\"skipped\""))
    }

    @Test
    fun oneKeyIsClearedAndTheOthersStay() {
        val f = file()
        val s = TutorialStore(f)
        s.skipSetup()
        s.clear(TutorialPart.TOUR_DARKROOM)
        var t = TutorialStore(f).state.value
        assertTrue(t.darkroomTourDue)
        assertFalse(t.lighttableTourDue || t.setupDue)
        s.set(TutorialPart.TOUR_DARKROOM, TutorialMark.DONE)
        s.clear(TutorialPart.SETUP)
        t = TutorialStore(f).state.value
        assertTrue(t.setupDue)
        assertEquals(TutorialMark.DONE, t[TutorialPart.TOUR_DARKROOM])
        assertEquals(TutorialMark.SKIPPED, t[TutorialPart.TOUR_LIGHTTABLE])
    }

    @Test
    fun showMeAroundAfterTheToursWereDoneMakesThemDueAgain() {
        val s = TutorialStore(null)
        s.markAllDone()
        assertFalse(s.state.value.setupDue || s.state.value.lighttableTourDue || s.state.value.darkroomTourDue)
        s.clear(TutorialPart.SETUP)
        s.finishSetup(tour = true)
        assertTrue(s.state.value.lighttableTourDue && s.state.value.darkroomTourDue)
    }

    @Test
    fun anUnreadableFileOrAnUnknownValueMeansDue() {
        val f = file().apply { parentFile.mkdirs(); writeText("{ not json") }
        assertTrue(TutorialStore(f).state.value.setupDue)
        f.writeText("[1, 2]")
        assertTrue(TutorialStore(f).state.value.setupDue)
        f.writeText("""{"version": 1, "setup": "maybe", "tour_lighttable": 3, "tour_darkroom": "done"}""")
        val t = TutorialStore(f).state.value
        assertTrue(t.setupDue)
        assertNull(t[TutorialPart.TOUR_LIGHTTABLE])
        assertEquals(TutorialMark.DONE, t[TutorialPart.TOUR_DARKROOM])
    }

    @Test
    fun theOldMarkerFileIsIgnored() {
        val d = dir()
        File(d, "settings").mkdirs()
        File(d, "settings/first-run-done").writeText("done\n")
        assertTrue(TutorialStore(file(d)).state.value.setupDue)
    }

    // ------------------------------------------------------------------ the step list

    @Test
    fun tenNumberedStepsAndReadyWithAndWithoutTheAddOns() {
        // brief P13b-2: touch in two steps, holding a photo and the side panels with the swipes; brief P13c-1: "your phone" at 4
        val expected = listOf(SetupStep.WELCOME, SetupStep.THEME, SetupStep.LAYOUT, SetupStep.PHONE, SetupStep.PHOTOS, SetupStep.STORAGE, SetupStep.WORKFLOW,
            SetupStep.HOLD, SetupStep.SWIPES, SetupStep.EXTRAS, SetupStep.READY)
        for (lpl in listOf(true, false)) for (ai in listOf(true, false)) {
            val ui = SetupUi(lplIncluded = lpl, aiOffered = ai)
            // the build changes parts of steps 4 and 8, never the list
            assertEquals(expected, ui.steps)
            assertEquals(10, ui.count)
            assertEquals(setOfNotNull(SetupPart.LPL_SERVER.takeIf { lpl }, SetupPart.AI.takeIf { ai }), ui.parts)
        }
        assertEquals(1, SetupUi().number)
        assertEquals(4, SetupUi(step = SetupStep.PHONE).number)
        assertEquals(10, SetupUi(step = SetupStep.EXTRAS).number)
        assertEquals(8, SetupUi(step = SetupStep.HOLD).number)
        assertEquals(9, SetupUi(step = SetupStep.SWIPES).number)
        assertEquals(SetupStep.PHONE, SetupStep.next(expected, SetupStep.LAYOUT))
        assertEquals(SetupStep.PHOTOS, SetupStep.next(expected, SetupStep.PHONE))
        assertEquals(SetupStep.THEME, SetupStep.next(expected, SetupStep.WELCOME))
        assertEquals(SetupStep.READY, SetupStep.next(expected, SetupStep.READY))
        assertEquals(SetupStep.EXTRAS, SetupStep.previous(expected, SetupStep.READY))
        assertEquals(SetupStep.WELCOME, SetupStep.previous(expected, SetupStep.WELCOME))
    }

    // ------------------------------------------------------------------ each action changes its setting

    @Test
    fun eachChoiceChangesItsSettingAtOnce() {
        val settings = AppSettings(null)
        val l1 = L1Store()
        val tutorial = TutorialStore(null)
        var export = ExportSettings()
        var told: String? = null
        val a = setupActionsOn(settings, l1, tutorial, SetupActions(onExport = { export = it(export) }, onWorkflow = { told = it }))
        fun p() = settings.values.value

        a.includeSubfolders(false); assertFalse(p().includeSubfolders)
        a.rawOnly(true); assertTrue(p().ignoreNonRaw)
        a.createXmp(CreateXmp.NEVER); assertFalse(p().writeXmpNextToPhoto); assertEquals(CreateXmp.NEVER, p().desktop.createXmp)
        a.thumbnailCache(1024); assertEquals(1024, p().thumbnailCacheMb)
        a.skin(Skin.SOFT); assertEquals(Skin.SOFT, p().skin); assertEquals(Skin.SOFT, settings.skin.value)
        a.theme(ThemeMode.LIGHT); assertEquals(ThemeMode.LIGHT, p().theme)
        a.longPress(LongPressAction.PREVIEW); assertEquals(LongPressAction.PREVIEW, p().longPress)
        a.panelClose(PanelClose.EITHER); assertEquals(PanelClose.EITHER, p().gestures.close)

        a.groups(GroupsPlacement.STRIP); assertEquals(GroupsPlacement.STRIP, l1.prefs.value.groupsPlacement)
        a.modulesView(L1ModulesView.RAIL); assertEquals(L1ModulesView.RAIL, l1.prefs.value.modulesView)
        a.simplified(true); assertTrue(l1.prefs.value.simplified)
        a.simplified(false); assertFalse(l1.prefs.value.simplified)

        a.onWorkflow(PixelWorkflow.FILMIC)
        assertEquals(PixelWorkflow.FILMIC, p().workflow)
        assertEquals(PixelWorkflow.FILMIC, told) // the app tells darktable after the setting was stored

        a.exportFormat(ExportFormat.TIFF); assertEquals(ExportFormat.TIFF, export.format)
        a.exportSize(ExportSize.E2048); assertEquals(ExportSize.E2048, export.size)
        a.exportProfile(app.dtandroid.engine.api.ExportProfile.DISPLAYP3); assertEquals(app.dtandroid.engine.api.ExportProfile.DISPLAYP3, export.profile)

        // nothing of this finished the setup
        assertTrue(tutorial.state.value.setupDue)
        // the choices made before stay (one change does not undo another)
        assertFalse(p().includeSubfolders); assertTrue(p().ignoreNonRaw); assertEquals(Skin.SOFT, p().skin)
    }

    @Test
    fun aChoiceIsWrittenToTheSettingsFileTheMomentItIsMade() {
        val f = File(dir(), "settings/app.json")
        val a = setupActionsOn(AppSettings(f), L1Store(), TutorialStore(null))
        a.onWorkflow(PixelWorkflow.AGX)
        a.longPress(LongPressAction.QUICK)
        val again = AppSettings(f).values.value
        assertEquals(PixelWorkflow.AGX, again.workflow)
        assertEquals(LongPressAction.QUICK, again.longPress)
    }

    @Test
    fun skipAndFinishWriteTheStoreBeforeTheAppIsTold() {
        var seen: Tutorial? = null
        val t1 = TutorialStore(null)
        setupActionsOn(AppSettings(null), L1Store(), t1, SetupActions(onSkip = { seen = t1.state.value })).onSkip()
        assertEquals(TutorialMark.SKIPPED, seen!![TutorialPart.SETUP])
        assertEquals(TutorialMark.SKIPPED, seen!![TutorialPart.TOUR_LIGHTTABLE])

        val t2 = TutorialStore(null)
        var tour: Boolean? = null
        setupActionsOn(AppSettings(null), L1Store(), t2, SetupActions(onFinish = { tour = it; seen = t2.state.value })).onFinish(true)
        assertEquals(true, tour)
        assertEquals(TutorialMark.DONE, seen!![TutorialPart.SETUP])
        assertTrue(seen!!.lighttableTourDue)

        val t3 = TutorialStore(null)
        setupActionsOn(AppSettings(null), L1Store(), t3).onFinish(false)
        assertEquals(TutorialMark.SKIPPED, t3.state.value[TutorialPart.TOUR_DARKROOM])
        assertFalse(t3.state.value.setupDue)
    }

    // ------------------------------------------------------------------ "your gestures now"

    @Test
    fun theGestureListFollowsTheSettings() {
        fun of(g: Gestures, v: NavView, a: NavAction) = gestureSummary(g).single { it.view == v && it.action == a }.gestures
        val d = Gestures()
        assertEquals(listOf(NavGesture.EDGE_LEFT, NavGesture.TOP_RIGHT, NavGesture.BOTTOM_RIGHT), of(d, NavView.LIGHTTABLE, NavAction.LEFT_PANEL))
        assertEquals(listOf(NavGesture.TWO_LEFT), of(d, NavView.LIGHTTABLE, NavAction.SWITCH_VIEW))
        assertEquals(listOf(NavGesture.SWIPE_LEFT), of(d, NavView.DARKROOM, NavAction.NEXT_PHOTO))
        assertEquals(listOf(NavGesture.TOP_RIGHT, NavGesture.TWO_RIGHT), of(d, NavView.DARKROOM, NavAction.SWITCH_VIEW))
        assertEquals(listOf(NavGesture.TWO_TAP), of(d, NavView.DARKROOM, NavAction.UNDO))
        assertEquals(7, gestureSummary(d).size)

        // undo moved to another gesture; the darkroom's swipe set to nothing: the list says so
        val g = d.set(NavView.DARKROOM, NavGesture.TWO_TAP, NavAction.NONE).set(NavView.DARKROOM, NavGesture.TWO_DOWN, NavAction.UNDO)
            .set(NavView.DARKROOM, NavGesture.SWIPE_LEFT, NavAction.NONE)
        assertEquals(listOf(NavGesture.TWO_DOWN), of(g, NavView.DARKROOM, NavAction.UNDO))
        assertEquals(emptyList<NavGesture>(), of(g, NavView.DARKROOM, NavAction.NEXT_PHOTO))
    }
}
