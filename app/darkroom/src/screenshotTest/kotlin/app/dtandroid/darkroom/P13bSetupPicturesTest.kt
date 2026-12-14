// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import app.dtandroid.darkroom.ui.DarkroomLayout
import app.dtandroid.darkroom.ui.LocalTutorialMotion
import app.dtandroid.darkroom.ui.SetupStep
import app.dtandroid.darkroom.ui.pictureProgress
import app.dtandroid.library.Sort
import app.dtandroid.library.SortKey
import app.dtandroid.library.SortLevel
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/*
 * Brief P13b-2: the setup's pictures are the real app drawn small. Every step in darktable, modern and sumi (dark, the
 * owner's theme last), motion off; each kind of picture at the start and at the result of its loop; motion off shows the
 * result frame. File names start with "a-p13b-" so they are among the first published.
 */

private val out = File(System.getProperty("dta.screenshots") ?: "build/outputs/screenshots").apply { mkdirs() }

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P13bSetupStepsTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    private fun pictures(): List<String> = compose.onAllNodes(hasContentDescription("picture ", substring = true), useUnmergedTree = true)
        .fetchSemanticsNodes().mapNotNull { n -> n.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull { it.startsWith("picture ") } }

    private fun everyStep(skin: Skin) {
        val dr = TestSetup.controller(tmp.root).first
        var ui by mutableStateOf(setupSample(skin))
        compose.setContent { DtTheme(DtTokens.load(skin)) { StillSetup(ui, darkroom = dr) } }
        for ((i, s) in SetupStep.list().withIndex()) {
            ui = ui.copy(step = s)
            compose.settleSetup(dr)
            compose.onNodeWithContentDescription("setup step ${s.key}").assertExists()
            // every step but the extras (sentences only) and the tone mapper (real photos, when the app carries them) has pictures
            if (s != SetupStep.EXTRAS && s != SetupStep.WORKFLOW) assertTrue("$skin ${s.key}: no picture", pictures().isNotEmpty())
            compose.onRoot().captureRoboImage(File(out, "a-p13b-setup-${skin.key}-${"%02d".format(i + 1)}-${s.key}.png").path)
        }
    }

    @Test fun darktable() = everyStep(Skin.DARKTABLE)
    @Test fun modern() = everyStep(Skin.MODERN)
    @Test fun sumi() = everyStep(Skin.SUMI)

    /** the layout step's pictures: one per choice, and "your darkroom" with its parts named */
    @Test fun layoutPicturesSumiAndSoft() {
        val dr = TestSetup.controller(tmp.root).first
        var skin by mutableStateOf(Skin.SUMI)
        var ui by mutableStateOf(setupSample(Skin.SUMI).copy(step = SetupStep.LAYOUT))
        compose.setContent { DtTheme(DtTokens.load(skin)) { StillSetup(ui, darkroom = dr) } }
        compose.settleSetup(dr)
        val panels = pictures()
        for (p in listOf("picture your darkroom", "picture groups tabs", "picture groups strip", "picture edit with modules", "picture edit with simplified sliders"))
            assertTrue("sumi: $p in $panels", p in panels)
        // the strip on the right: the side's pictures
        ui = ui.copy(l1 = L1Prefs(groupsPlacement = GroupsPlacement.STRIP, groupsSide = GroupsSide.RIGHT))
        compose.settleSetup(dr)
        assertTrue("picture groups right" in pictures())
        compose.onRoot().captureRoboImage(File(out, "a-p13b-setup-sumi-03-layout-strip-right.png").path)
        // simplified chosen: "your darkroom" shows the sliders
        ui = ui.copy(l1 = ui.l1.copy(simplified = true))
        compose.settleSetup(dr)
        compose.onRoot().captureRoboImage(File(out, "a-p13b-setup-sumi-03-layout-simplified.png").path)
        skin = Skin.SOFT
        ui = ui.copy(prefs = ui.prefs.copy(skin = Skin.SOFT), l1 = L1Prefs(modulesView = L1ModulesView.RAIL))
        compose.settleSetup(dr)
        val l1 = pictures()
        for (v in L1ModulesView.entries) assertTrue("soft: modules as ${v.key} in $l1", "picture modules as ${v.key}" in l1)
        compose.onRoot().captureRoboImage(File(out, "a-p13b-setup-soft-03-layout-rail.png").path)
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P13bPictureFramesTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    /** each kind of picture at the start of its loop and at its result: a double tap, a hold, a hold and drag, swipes, a file appearing */
    private fun frames(s: SetupStep) {
        val dr = TestSetup.controller(tmp.root).first
        var progress by mutableStateOf<Float?>(0f)
        compose.setContent { DtTheme(DtTokens.load(Skin.SUMI)) { StillSetup(setupSample(Skin.SUMI).copy(step = s), darkroom = dr, progress = progress) } }
        compose.settleSetup(dr)
        compose.onRoot().captureRoboImage(File(out, "a-p13b-frames-sumi-${s.key}-start.png").path)
        progress = 1f
        compose.settleSetup(dr)
        compose.onRoot().captureRoboImage(File(out, "a-p13b-frames-sumi-${s.key}-result.png").path)
    }

    @Test fun welcome() = frames(SetupStep.WELCOME)
    @Test fun photos() = frames(SetupStep.PHOTOS)
    @Test fun storage() = frames(SetupStep.STORAGE)
    @Test fun hold() = frames(SetupStep.HOLD)
    @Test fun swipes() = frames(SetupStep.SWIPES)

    /** "remove animations": a picture's progress is its result */
    @Test fun motionOffIsProgressOne() {
        var seen = -1f
        compose.setContent { CompositionLocalProvider(LocalTutorialMotion provides false) { seen = pictureProgress(null, true).value } }
        compose.waitForIdle()
        assertEquals(1f, seen)
    }

    /** "remove animations": the touch step looks exactly as at progress 1 (the result frame) */
    @Test fun motionOffShowsTheResultFrame() {
        val dr = TestSetup.controller(tmp.root).first
        var progress by mutableStateOf<Float?>(null)
        val skinTokens = DtTokens.load(Skin.SUMI)
        val ui = setupSample(Skin.SUMI).copy(step = SetupStep.HOLD)
        compose.setContent { DtTheme(skinTokens) { StillSetup(ui, darkroom = dr, progress = progress) } }
        compose.settleSetup(dr)
        val stillFile = File(tmp.root, "still.png"); val resultFile = File(tmp.root, "result.png")
        compose.onRoot().captureRoboImage(stillFile.path)
        progress = 1f
        compose.settleSetup(dr)
        compose.onRoot().captureRoboImage(resultFile.path)
        val still = android.graphics.BitmapFactory.decodeFile(stillFile.path)
        val result = android.graphics.BitmapFactory.decodeFile(resultFile.path)
        assertEquals(still.width, result.width)
        assertEquals(still.height, result.height)
        var differ = 0
        for (y in 0 until still.height step 2) for (x in 0 until still.width step 2) if (still.getPixel(x, y) != result.getPixel(x, y)) differ++
        assertEquals("motion off and the result frame differ in $differ pixels", 0, differ)
    }
}

/** Brief P13b-2: the tours' cues on the real screens: tap, double tap, hold and drag, swipe (both layouts), drag. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P13bLighttableCueTest : P13aLighttableTourBase() {
    private fun cue(): Rect? = compose.onAllNodes(hasContentDescription("tour cue ", substring = true), useUnmergedTree = true)
        .fetchSemanticsNodes().firstOrNull()?.boundsInRoot

    /** the cue shows, beside the element's centre, and the card does not cover the centre either */
    private fun check(where: String) {
        val c = cue() ?: error("$where: no cue")
        val h = probe.highlight() ?: error("$where: no highlight")
        assertFalse("$where: the cue $c hides the centre of $h", c.contains(h.center))
        assertFalse("$where: the card hides the centre of $h", probe.card()!!.contains(h.center))
    }

    private fun at(skin: Skin, id: String, name: String, ui: () -> app.dtandroid.darkroom.ui.LighttableUi = { base }, ctx: TourContext = TourContext()) {
        val state = show(skin, ui, ctx)
        var n = 0
        while (probe.stop() != id && n++ < 10) { compose.runOnIdle { state.next() }; compose.waitForIdle() }
        assertEquals(id, probe.stop())
        check("$skin $id")
        probe.shot("a-p13b-cue-${skin.key}-$name")
    }

    @Test fun tapDarktable() = at(Skin.DARKTABLE, "lt.views", "tap-views")
    @Test fun doubleTapDarktable() = at(Skin.DARKTABLE, "lt.photos", "double-tap-photo")
    @Test fun holdAndDragCustomSort() = at(Skin.DARKTABLE, "lt.photos", "hold-drag-photo",
        { base.copy(sort = Sort(listOf(SortLevel(SortKey.CUSTOM)))) }, TourContext(customSort = true))
    @Test fun swipeDarktable() = at(Skin.DARKTABLE, "lt.left", "swipe-left-panel")
    @Test fun swipeModern() = at(Skin.MODERN, "lt.left", "swipe-left-panel")
    @Test fun swipeSumiRightPanel() = at(Skin.SUMI, "lt.right", "swipe-right-panel")
    @Test fun twoFingerSwipe() = at(Skin.SUMI, "lt.left", "two-finger-swipe",
        ctx = TourContext(gestures = Gestures().set(NavView.LIGHTTABLE, NavGesture.EDGE_LEFT, NavAction.NONE).set(NavView.LIGHTTABLE, NavGesture.TOP_RIGHT, NavAction.NONE)
            .set(NavView.LIGHTTABLE, NavGesture.BOTTOM_RIGHT, NavAction.NONE).set(NavView.LIGHTTABLE, NavGesture.TWO_DOWN, NavAction.LEFT_PANEL)))
}

@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class P13bDarkroomCueTest : P13aDarkroomTourBase() {
    override val layout = DarkroomLayout.PHONE

    private fun at(skin: Skin, id: String, name: String) {
        val state = tour(skin)
        goTo(state, id)
        val c = compose.onAllNodes(hasContentDescription("tour cue ", substring = true), useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()?.boundsInRoot
            ?: error("$id: no cue")
        val h = probe.highlight() ?: error("$id: no highlight")
        assertFalse("$id: the cue $c hides the centre of $h", c.contains(h.center))
        probe.shot("a-p13b-cue-${skin.key}-$name")
    }

    @Test fun dragSplitDarktable() = at(Skin.DARKTABLE, "dr.split", "drag-split")
    @Test fun dragHandleModern() = at(Skin.MODERN, "dr.handle", "drag-handle")
    @Test fun swipePhotoSumi() = at(Skin.SUMI, "dr.photo", "swipe-photo")
    @Test fun holdDragModuleSumi() = at(Skin.SUMI, "dr.module", "hold-drag-module")
}
