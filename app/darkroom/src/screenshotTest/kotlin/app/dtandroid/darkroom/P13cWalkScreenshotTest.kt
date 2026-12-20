// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import app.dtandroid.darkroom.ui.DarkroomLayout
import app.dtandroid.darkroom.ui.DarkroomScreen
import app.dtandroid.darkroom.ui.FirstStepsCard
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.LighttableUi
import app.dtandroid.darkroom.ui.LocalTutorialMotion
import app.dtandroid.darkroom.ui.TourHost
import app.dtandroid.darkroom.ui.TourSample
import app.dtandroid.darkroom.ui.TourState
import app.dtandroid.darkroom.ui.WalkClosing
import app.dtandroid.schema.Dt10n
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import app.dtandroid.ui.theme.Variant
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/*
 * Brief P13c-2: the walk after the setup over the real lighttable and darkroom (the darkroom on the stand-in engine):
 * each action stop in the darktable, modern and sumi themes (and simplified mode for the slider stop), that an action
 * stop has no "next" where it waits and leaves the screen usable, the sample photo's button, the closing card, the first
 * steps card with 0, 2 and 5 steps done, a light variant, and the Italian cut-off check on a narrow phone.
 */

/** The texts under [ancestor] that are cut off (ellipsized, or clipped at their last line). */
internal fun cutOffUnder(compose: androidx.compose.ui.test.junit4.ComposeContentTestRule, ancestor: String): List<String> =
    compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult) and hasAnyAncestor(hasContentDescription(ancestor)), useUnmergedTree = true)
        .fetchSemanticsNodes().mapNotNull { n ->
            val out = ArrayList<TextLayoutResult>()
            n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
            val r = out.firstOrNull() ?: return@mapNotNull null
            val text = n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text } ?: "?"
            val ellipsized = (0 until r.lineCount).any { r.isLineEllipsized(it) }
            val clipped = r.layoutInput.maxLines != Int.MAX_VALUE && r.lineCount >= r.layoutInput.maxLines && r.didOverflowHeight
            if (ellipsized || clipped) text else null
        }

// ---------------------------------------------------------------------------------------------- lighttable

abstract class P13cLighttableWalkBase : P8a2LighttableBase() {
    internal val probe by lazy { TourProbe(compose, outDir) }
    var fetched = 0

    /** One `setContent`: the lighttable under the walk (the tour's host with the walk's context and the sample photo). */
    protected fun show(skin: Skin, ui: LighttableUi, ctx: TourContext = TourContext(walk = true), actions: LighttableActions = LighttableActions(),
                       variant: Variant = Variant.DARK, sample: TourSample? = TourSample { fetched++ }): TourState {
        val state = TourState()
        compose.setContent {
            DtTheme(DtTokens.load(skin, variant)) { CompositionLocalProvider(LocalTutorialMotion provides false) {
                TourHost(state, TourView.LIGHTTABLE, true, ctx, onEnd = { v, m -> probe.ended = v to m }, sample = sample) {
                    LighttableScreen(ui, actions) { r, m -> Box(m.background(if (r.version > 0) DtTheme.colors.surround else DtTheme.colors.sliderTrack)) }
                }
            } }
        }
        compose.waitForIdle()
        return state
    }

    protected fun goTo(state: TourState, id: String) {
        var n = 0
        while (probe.stop() != id && n++ < 40) { compose.runOnIdle { state.next() }; compose.waitForIdle() }
        assertEquals(id, probe.stop())
        probe.checkPlacement(id)
    }

    protected fun empty() = base.copy(rows = emptyList(), inCollection = 0, info = null)

    /** the card waits: "your turn" and no "next" */
    protected fun waits() {
        compose.onNodeWithContentDescription("tour waits").assertExists()
        assertEquals(0, compose.onAllNodes(hasText("next") or hasText("finish")).fetchSemanticsNodes().size)
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P13cLighttableWalkTest : P13cLighttableWalkBase() {
    private fun openStop(skin: Skin) {
        val state = show(skin, base)
        goTo(state, WalkStops.OPEN)
        waits()
        assertEquals(TourAnchor.LT_PHOTO, probe.highlighted())
        probe.shot("a-p13c2-phone-${skin.key}-p13c-walk-lt-open")
    }

    @Test fun openAPhotoDarktable() = openStop(Skin.DARKTABLE)
    @Test fun openAPhotoModern() = openStop(Skin.MODERN)
    @Test fun openAPhotoSumi() = openStop(Skin.SUMI)

    @Test fun theWalkIsTheTourThenOpeningAPhoto() {
        val state = show(Skin.DARKTABLE, base)
        // "next" moves a waiting stop on too (as the app's back key and the tests do); the person has no "next" there
        val got = probe.walk(state)
        assertEquals(tourStops(TourView.LIGHTTABLE, TourContext()).map { it.id } + WalkStops.OPEN, got)
        assertEquals(TourView.LIGHTTABLE to TutorialMark.DONE, probe.ended)
    }

    @Test fun anActionStopLeavesThePhotosUsable() {
        var taps = 0
        val state = show(Skin.DARKTABLE, base, actions = LighttableActions(onSelect = { _, _ -> taps++ }, onTap = { taps++ }))
        // a normal stop takes the touch
        compose.onNodeWithContentDescription("photo IMG_0013.CR2").performClick()
        compose.mainClock.advanceTimeBy(1000); compose.waitForIdle()
        assertEquals(0, taps)
        goTo(state, WalkStops.OPEN)
        // the action stop does not: the photo under it answers
        compose.onNodeWithContentDescription("photo IMG_0013.CR2").performClick()
        compose.mainClock.advanceTimeBy(1000); compose.waitForIdle()
        assertTrue("the photo was tapped through the walk's action stop", taps > 0)
        assertEquals(WalkStops.OPEN, probe.stop())
        // the darkroom opened: the walk's lighttable part is done
        compose.runOnIdle { assertTrue(state.report(TourEvent.DARKROOM_OPENED)) }
        compose.waitForIdle()
        assertEquals(TourView.LIGHTTABLE to TutorialMark.DONE, probe.ended)
    }

    private fun addStop(skin: Skin, variant: Variant = Variant.DARK) {
        show(skin, empty(), TourContext(walk = true, hasPhotos = false), variant = variant)
        assertEquals(WalkStops.ADD, probe.stop())
        probe.checkPlacement("add")
        waits()
        assertEquals(TourAnchor.LT_LEFT, probe.highlighted())
        compose.onNodeWithText("try it with a sample photo").assertExists()
        probe.shot("a-p13c2-phone-${skin.key}${if (variant == Variant.DARK) "" else "-" + variant.name.lowercase()}-p13c-walk-lt-add")
    }

    @Test fun noPhotosDarktable() {
        addStop(Skin.DARKTABLE)
        compose.onNodeWithContentDescription("try it with a sample photo").performClick()
        compose.waitForIdle()
        assertEquals(1, fetched)
    }

    @Test fun noPhotosModern() = addStop(Skin.MODERN)
    @Test fun noPhotosSumi() = addStop(Skin.SUMI)
    @Test fun noPhotosSumiLight() = addStop(Skin.SUMI, Variant.LIGHT)

    @Test fun theSamplePhotoWhileItIsFetchedAndWhenItFailed() {
        show(Skin.DARKTABLE, empty(), TourContext(walk = true, hasPhotos = false), sample = TourSample(busy = "fetching the sample photo… 40 %") { fetched++ })
        compose.onNodeWithText("fetching the sample photo… 40 %").assertExists()
        compose.onNodeWithContentDescription("try it with a sample photo").performClick()
        compose.waitForIdle()
        assertEquals("no second fetch while one runs", 0, fetched)
        probe.shot("a-p13c2-phone-darktable-p13c-walk-lt-add-fetching")
    }

    @Test fun theSamplePhotoFailed() {
        show(Skin.MODERN, empty(), TourContext(walk = true, hasPhotos = false),
            sample = TourSample(error = "The sample photo could not be fetched: no network") { fetched++ })
        compose.onNodeWithText("The sample photo could not be fetched: no network").assertExists()
        probe.shot("a-p13c2-phone-modern-p13c-walk-lt-add-failed")
    }
}

// ---------------------------------------------------------------------------------------------- darkroom

abstract class P13cDarkroomWalkBase : ScreenshotBase() {
    protected val shots = File(System.getProperty("dta.screenshots") ?: "build/outputs/screenshots").apply { mkdirs() }
    internal val probe by lazy { TourProbe(compose, shots) }
    protected lateinit var controller: DarkroomController
    protected lateinit var context: TourContext

    /** One `setContent`: the darkroom on the stand-in engine under the walk, after [setup] chose the layout. */
    protected fun walk(skin: Skin, variant: Variant = Variant.DARK, setup: DarkroomController.() -> Unit = {}): TourState {
        val (c, _) = TestSetup.controller(tmp.root, 0, false)
        c.selectGroup(GroupTab.Group(c.state.value.layout.groups.indexOfFirst { "exposure" in it.modules }.also { assertTrue("no group holds exposure", it >= 0) }))
        c.setup()
        controller = c
        val p = c.l1.prefs.value
        context = TourContext(l1Layout = skin == Skin.MODERN || skin == Skin.SOFT, groups = p.groupsPlacement, modulesView = p.modulesView,
            simplified = p.simplified, bar = p.bar, walk = true)
        val state = TourState()
        compose.setContent {
            DtTheme(DtTokens.load(skin, variant)) { CompositionLocalProvider(LocalTutorialMotion provides false) {
                TourHost(state, TourView.DARKROOM, true, context, onEnd = { v, m -> probe.ended = v to m }) {
                    DarkroomScreen(c, onBack = {}, onDone = {}, layout = layout)
                }
            } }
        }
        settle(c)
        return state
    }

    protected fun goTo(state: TourState, id: String) {
        var n = 0
        while (probe.stop() != id && n++ < 40) { compose.runOnIdle { state.next() }; settle(controller) }
        assertEquals(id, probe.stop())
        probe.checkPlacement(id)
    }

    /** the four action stops of the darkroom, each shot, with the element each points at */
    protected fun actionStops(skin: Skin, name: String, state: TourState): Map<String, String?> {
        val seen = LinkedHashMap<String, String?>()
        for (id in listOf(WalkStops.TRY, WalkStops.UNDO, WalkStops.EXPORT, WalkStops.BACK)) {
            goTo(state, id)
            seen[id] = probe.highlighted()
            // the element to use is in view, not a sliver at the edge of its list
            if (id == WalkStops.TRY) probe.highlight()?.let { h ->
                assertTrue("$skin: exposure is brought into view ($h)", h.height >= with(compose.density) { 32.dp.toPx() })
            }
            probe.shot("a-p13c2-phone-${skin.key}-p13c-walk-$name-${id.substringAfter('.').replace('.', '-')}")
        }
        return seen
    }
}

@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class P13cDarkroomWalkTest : P13cDarkroomWalkBase() {
    override val layout = DarkroomLayout.PHONE

    @Test fun panelsDarktable() {
        val state = walk(Skin.DARKTABLE)
        val seen = actionStops(Skin.DARKTABLE, "dr", state)
        // exposure; undo by the two-finger tap on the photo (the default gesture); export in the photo menu; the switch
        assertEquals(listOf(TourAnchor.DR_EXPOSURE, TourAnchor.DR_PHOTO, TourAnchor.DR_MENU, TourAnchor.DR_LEAVE), seen.values.toList())
    }

    @Test fun panelsSumi() {
        val state = walk(Skin.SUMI) { l1.update { it.copy(groupsPlacement = GroupsPlacement.STRIP) } }
        val seen = actionStops(Skin.SUMI, "dr-strip", state)
        assertEquals(TourAnchor.DR_MENU, seen[WalkStops.EXPORT])
    }

    @Test fun phoneDarkroomModern() {
        val state = walk(Skin.MODERN)
        val seen = actionStops(Skin.MODERN, "dr", state)
        assertEquals(listOf(TourAnchor.DR_EXPOSURE, TourAnchor.DR_UNDO, TourAnchor.DR_EXPORT, TourAnchor.DR_LEAVE), seen.values.toList())
    }

    @Test fun simplifiedSliderDarktable() {
        val state = walk(Skin.DARKTABLE) { chooseSimplified() }
        goTo(state, WalkStops.TRY)
        assertEquals(TourAnchor.DR_EXPOSURE, probe.highlighted())
        compose.onNodeWithText("Drag the exposure slider: the photo gets brighter or darker.").assertExists()
        probe.shot("a-p13c2-phone-darktable-p13c-walk-dr-simplified-try")
    }

    @Test fun simplifiedSliderModern() {
        val state = walk(Skin.MODERN) { chooseSimplified() }
        goTo(state, WalkStops.TRY)
        assertEquals(TourAnchor.DR_EXPOSURE, probe.highlighted())
        probe.shot("a-p13c2-phone-modern-p13c-walk-dr-simplified-try")
    }

    @Test fun simplifiedSliderSumi() {
        val state = walk(Skin.SUMI) { chooseSimplified() }
        goTo(state, WalkStops.TRY)
        assertEquals(TourAnchor.DR_EXPOSURE, probe.highlighted())
        probe.shot("a-p13c2-phone-sumi-p13c-walk-dr-simplified-try")
    }

    @Test fun exportStopLightVariant() {
        val state = walk(Skin.DARKTABLE, Variant.LIGHT)
        goTo(state, WalkStops.EXPORT)
        probe.shot("a-p13c2-phone-darktable-light-p13c-walk-dr-export")
    }

    @Test fun theWalkWaitsForTheEditAndLeavesTheModulesUsable() {
        val state = walk(Skin.DARKTABLE)
        goTo(state, WalkStops.TRY)
        // no "next" while it waits for an edit
        compose.onNodeWithContentDescription("tour waits").assertExists()
        assertEquals(0, compose.onAllNodes(hasText("next")).fetchSemanticsNodes().size)
        val before = controller.state.value.expanded
        compose.onAllNodes(hasContentDescription("exposure"))[0].performClick()
        settle(controller)
        assertNotEquals("the module opened through the walk's action stop", before, controller.state.value.expanded)
        assertEquals(WalkStops.TRY, probe.stop())
        compose.runOnIdle { assertFalse(state.report(TourEvent.UNDONE)); assertTrue(state.report(TourEvent.EDITED)) }
        settle(controller)
        assertEquals(WalkStops.UNDO, probe.stop())
        // undo may be passed with "next"
        compose.onNodeWithText("next").assertExists()
        compose.runOnIdle { assertTrue(state.report(TourEvent.UNDONE)) }
        settle(controller)
        assertEquals(WalkStops.EXPORT, probe.stop())
        compose.onNodeWithText("next").performClick()
        settle(controller)
        assertEquals(WalkStops.BACK, probe.stop())
        compose.runOnIdle { assertTrue(state.report(TourEvent.LIGHTTABLE_SHOWN)) }
        settle(controller)
        assertEquals(TourView.DARKROOM to TutorialMark.DONE, probe.ended)
        assertNull(probe.stop())
    }
}

/** A narrow phone, in Italian: every stop's card of the walk checked for cut-off text. */
@Config(sdk = [35], qualifiers = "it-w360dp-h740dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class P13cDarkroomWalkItalianTest : P13cDarkroomWalkBase() {
    override val layout = DarkroomLayout.PHONE

    @After fun english() { Dt10n.use("en"); AppText.clear() }

    private fun flow(skin: Skin, name: String, setup: DarkroomController.() -> Unit = {}) {
        Dt10n.use("it")
        val state = walk(skin, setup = setup)
        val cut = ArrayList<String>()
        val got = probe.walk(state, { settle(controller) }) { n, id ->
            if (id in WalkStops.waits) probe.shot("a-p13c2-phone-it-${skin.key}-p13c-walk-$name-${"%02d".format(n)}-${id.substringAfter('.').replace('.', '-')}")
            cut += probe.cutOffOnCard().map { "$id: $it" }
        }
        File(shots, "it-overflow-p13c-walk-$name-${skin.key}.txt").writeText(cut.joinToString("\n", postfix = "\n"))
        assertTrue("the walk's stops were shown: $got", got.containsAll(listOf(WalkStops.TRY, WalkStops.UNDO, WalkStops.EXPORT, WalkStops.BACK)))
        assertTrue("cut-off text on the walk's card in Italian: $cut", cut.isEmpty())
    }

    @Test fun panels() = flow(Skin.DARKTABLE, "dr")
    @Test fun phoneDarkroom() = flow(Skin.MODERN, "dr")
    @Test fun simplifiedSumi() = flow(Skin.SUMI, "dr-simplified") { chooseSimplified() }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "it-w360dp-h740dp-port-xhdpi")
class P13cLighttableWalkItalianTest : P13cLighttableWalkBase() {
    @After fun english() { Dt10n.use("en"); AppText.clear() }

    @Test fun noPhotosAndOpenInItalian() {
        Dt10n.use("it")
        val state = show(Skin.SUMI, empty(), TourContext(walk = true, hasPhotos = false))
        assertEquals(WalkStops.ADD, probe.stop())
        val cut = probe.cutOffOnCard()
        probe.shot("a-p13c2-phone-it-sumi-p13c-walk-lt-add")
        compose.onNodeWithText("prova con una foto di esempio").assertExists()
        assertTrue("cut-off text in Italian: $cut", cut.isEmpty())
        goTo(state, WalkStops.OPEN)
        assertTrue(probe.cutOffOnCard().isEmpty())
        probe.shot("a-p13c2-phone-it-sumi-p13c-walk-lt-open")
    }
}

// ---------------------------------------------------------------------------------------------- the closing card and the first steps

abstract class P13cCardsBase : P8a2LighttableBase() {
    protected fun shot(name: String) = compose.onRoot().captureRoboImage(File(outDir, "$name.png").path)

    /** One `setContent`: the lighttable with the first steps card under its header, and the closing card over it if [closing]. */
    protected fun show(skin: Skin, done: Set<FirstStep>, closing: Boolean = false, variant: Variant = Variant.DARK, onHide: () -> Unit = {}, onDone: () -> Unit = {}) {
        compose.setContent {
            DtTheme(DtTokens.load(skin, variant)) {
                Box(Modifier.fillMaxSize()) {
                    LighttableScreen(base, LighttableActions(), banner = { FirstStepsCard(done, DtTheme.l1.layout, onHide) }) { r, m ->
                        Box(m.background(if (r.version > 0) DtTheme.colors.surround else DtTheme.colors.sliderTrack))
                    }
                    if (closing) WalkClosing(onDone)
                }
            }
        }
        compose.waitForIdle()
    }

    protected fun ticked(): List<String> = FirstStep.entries.filter { s ->
        compose.onNodeWithContentDescription("first step ${s.key}").fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription) == "done"
    }.map { it.key }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P13cCardsTest : P13cCardsBase() {
    @Test fun firstStepsNoneDoneDarktable() {
        show(Skin.DARKTABLE, emptySet())
        compose.onNodeWithText("first steps · 0 of 5").assertExists()
        compose.onNodeWithText("darkroom › ⋮ › show original").assertExists()
        assertEquals(emptyList<String>(), ticked())
        shot("a-p13c2-phone-darktable-p13c-first-steps-0")
    }

    @Test fun firstStepsTwoDoneModern() {
        show(Skin.MODERN, setOf(FirstStep.OPEN, FirstStep.EDIT))
        compose.onNodeWithText("first steps · 2 of 5").assertExists()
        // the phone darkroom's own buttons
        compose.onNodeWithText("darkroom › the compare button at the top").assertExists()
        assertEquals(listOf("open", "edit"), ticked())
        shot("a-p13c2-phone-modern-p13c-first-steps-2")
    }

    @Test fun firstStepsAllDoneSumi() {
        show(Skin.SUMI, FirstStep.entries.toSet())
        compose.onNodeWithText("first steps · 5 of 5").assertExists()
        assertEquals(FirstStep.entries.map { it.key }, ticked())
        shot("a-p13c2-phone-sumi-p13c-first-steps-5")
    }

    @Test fun firstStepsLightAndHide() {
        var hidden = 0
        show(Skin.DARKTABLE, setOf(FirstStep.EXPORT, FirstStep.STYLE), variant = Variant.LIGHT, onHide = { hidden++ })
        shot("a-p13c2-phone-darktable-light-p13c-first-steps-2")
        compose.onNodeWithText("hide").performClick()
        assertEquals(1, hidden)
    }

    @Test fun firstStepsFold() {
        show(Skin.SUMI, setOf(FirstStep.OPEN))
        compose.onNodeWithContentDescription("fold the first steps").performClick()
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodes(hasContentDescription("first step open")).fetchSemanticsNodes().size)
        compose.onNodeWithText("first steps · 1 of 5").assertExists()
        shot("a-p13c2-phone-sumi-p13c-first-steps-folded")
    }

    private fun closing(skin: Skin) {
        var done = 0
        show(skin, emptySet(), closing = true, onDone = { done++ })
        compose.onNodeWithText("you’re set").assertExists()
        compose.onNodeWithText("settings › storage & about › tutorial runs the setup again or shows a single tour.").assertExists()
        shot("a-p13c2-phone-${skin.key}-p13c-walk-closing")
        // the screen under it takes no touch; its button ends the walk
        compose.onNodeWithText("finish").performClick()
        assertEquals(1, done)
    }

    @Test fun closingDarktable() = closing(Skin.DARKTABLE)
    @Test fun closingModern() = closing(Skin.MODERN)
    @Test fun closingSumi() = closing(Skin.SUMI)
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "it-w360dp-h740dp-port-xhdpi")
class P13cCardsItalianTest : P13cCardsBase() {
    @After fun english() { Dt10n.use("en"); AppText.clear() }

    @Test fun firstStepsAndClosingInItalian() {
        Dt10n.use("it")
        show(Skin.MODERN, setOf(FirstStep.OPEN, FirstStep.EDIT), closing = true)
        compose.onNodeWithText("primi passi · 2 di 5").assertExists()
        compose.onNodeWithText("sei pronto").assertExists()
        val cut = cutOffUnder(compose, "first steps card") + cutOffUnder(compose, "walk closing card")
        shot("a-p13c2-phone-it-modern-p13c-walk-closing")
        assertTrue("cut-off text in Italian: $cut", cut.isEmpty())
    }
}
