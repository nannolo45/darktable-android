// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import app.dtandroid.darkroom.ui.DarkroomLayout
import app.dtandroid.darkroom.ui.DarkroomScreen
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.LighttableUi
import app.dtandroid.darkroom.ui.LocalTutorialMotion
import app.dtandroid.darkroom.ui.TourHost
import app.dtandroid.darkroom.ui.TourState
import app.dtandroid.darkroom.ui.key
import app.dtandroid.darkroom.ui.resolve
import app.dtandroid.darkroom.ui.tourCardPlace
import app.dtandroid.schema.Dt10n
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/*
 * Brief P13a-2 (3.4): the guided tour over the real lighttable and darkroom (the darkroom on the stand-in engine):
 * every stop of each layout finds its element, the card never covers the highlighted element and stays on screen, the
 * overlay takes the touches under it, the card's text is not cut off in Italian on a narrow phone; screenshots of the
 * first and a layout-specific stop in each of the four themes, on a narrow phone and on a tablet.
 */

private fun l1Skin(skin: Skin) = skin == Skin.MODERN || skin == Skin.SOFT

/** What a test sees of the tour on screen, and the walk through its stops. */
internal class TourProbe(private val compose: ComposeContentTestRule, private val outDir: File) {
    var ended: Pair<TourView, TutorialMark>? = null

    private fun nodes(prefix: String) = compose.onAllNodes(hasContentDescription(prefix, substring = true), useUnmergedTree = true)
        .fetchSemanticsNodes().filter { n -> n.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it.startsWith(prefix) } == true }

    private fun description(prefix: String): String? =
        nodes(prefix).firstOrNull()?.config?.getOrNull(SemanticsProperties.ContentDescription)?.first { it.startsWith(prefix) }?.removePrefix(prefix)

    /** the id of the stop whose card shows; null: no card */
    fun stop(): String? = description("tour stop ")

    /** "n of N" as the card says it */
    fun count(): String? = description("tour count ")

    fun card(): Rect? = nodes("tour stop ").firstOrNull()?.boundsInRoot
    fun highlight(): Rect? = nodes("tour highlight ").firstOrNull()?.boundsInRoot
    fun highlighted(): String? = description("tour highlight ")

    /** the texts of the card that are cut off (ellipsized, or clipped at their last line) */
    fun cutOffOnCard(): List<String> {
        val texts = compose.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult) and hasAnyAncestor(hasContentDescription("tour stop ", substring = true)),
            useUnmergedTree = true,
        ).fetchSemanticsNodes()
        assertTrue("the card has texts", texts.size >= 4)
        return texts.mapNotNull { n ->
            val out = ArrayList<TextLayoutResult>()
            n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
            val r = out.firstOrNull() ?: return@mapNotNull null
            val text = n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text } ?: "?"
            val ellipsized = (0 until r.lineCount).any { r.isLineEllipsized(it) }
            val clipped = r.layoutInput.maxLines != Int.MAX_VALUE && r.lineCount >= r.layoutInput.maxLines && r.didOverflowHeight
            if (ellipsized || clipped) text else null
        }
    }

    /** The card is whole on screen and does not cover the element it explains. */
    fun checkPlacement(where: String) {
        val card = card() ?: error("$where: no card")
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue("$where: the card $card is inside the screen $root",
            card.left >= root.left && card.top >= root.top && card.right <= root.right && card.bottom <= root.bottom)
        highlight()?.let { h -> assertFalse("$where: the card $card covers its element $h", card.overlaps(h)) }
    }

    /**
     * Through the tour from the stop shown to its end with "next" ([TourState.next]); at each stop the card's place is
     * checked, [each] runs (a screenshot, the cut-off check). The ids of the stops shown, in order.
     */
    fun walk(state: TourState, settle: () -> Unit = { compose.waitForIdle() }, each: (Int, String) -> Unit = { _, _ -> }): List<String> {
        val seen = ArrayList<String>()
        settle()
        while (ended == null && seen.size < 40) {
            val id = stop() ?: error("no card after $seen")
            seen += id
            assertEquals("the card counts its stops", "${seen.size} of", count()?.substringBeforeLast(" "))
            lastCount = count()?.substringAfterLast(" ")
            checkPlacement(id)
            each(seen.size, id)
            compose.runOnIdle { state.next() }
            settle()
        }
        assertEquals("the last stop was the last counted", "${seen.size}", lastCount)
        return seen
    }

    /** N of the last "n of N" seen */
    private var lastCount: String? = null

    fun shot(name: String) = compose.onRoot().captureRoboImage(File(outDir, "$name.png").path)
}

// ---------------------------------------------------------------------------------------------- lighttable

abstract class P13aLighttableTourBase : P8a2LighttableBase() {
    internal val probe by lazy { TourProbe(compose, outDir) }

    /** One `setContent`: the lighttable under the tour's host; [ui] is state, so a test changes it afterwards. */
    protected fun show(skin: Skin, ui: () -> LighttableUi, ctx: TourContext = TourContext(), actions: LighttableActions = LighttableActions(),
                       running: () -> Boolean = { true }, variant: app.dtandroid.ui.theme.Variant = app.dtandroid.ui.theme.Variant.DARK): TourState {
        val state = TourState()
        compose.setContent {
            // brief P13b-2: motion off, so each stop's cue shows its result frame (the finger at rest, the arrow)
            DtTheme(DtTokens.load(skin, variant)) { CompositionLocalProvider(LocalTutorialMotion provides false) {
                TourHost(state, if (running()) TourView.LIGHTTABLE else null, true, ctx, onEnd = { v, m -> probe.ended = v to m }) {
                    LighttableScreen(ui(), actions) { r, m -> Box(m.background(if (r.version > 0) DtTheme.colors.surround else DtTheme.colors.sliderTrack)) }
                }
            } }
        }
        compose.waitForIdle()
        return state
    }

    protected fun walk(state: TourState, name: String? = null): List<String> = probe.walk(state) { n, id ->
        if (name != null) probe.shot("$name-$n-${id.substringAfter('.')}")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P13aLighttableTourTest : P13aLighttableTourBase() {
    private fun ids(ctx: TourContext) = tourStops(TourView.LIGHTTABLE, ctx).map { it.id }

    @Test fun everyStopFindsItsElementDarktable() {
        val state = show(Skin.DARKTABLE, { base })
        // nothing is selected: the bottom bar's stop has its element, the selection bar's is a card without a highlight
        assertEquals(ids(TourContext()), walk(state, "phone-darktable-p13a-tour-lt"))
        assertEquals(TourView.LIGHTTABLE to TutorialMark.DONE, probe.ended)
        assertNull("the tour is gone", probe.stop())
    }

    @Test fun everyStopFindsItsElementModern() {
        val state = show(Skin.MODERN, { base })
        assertEquals(ids(TourContext()), walk(state, "phone-modern-p13a-tour-lt"))
    }

    @Test fun firstStopSumi() { show(Skin.SUMI, { base }); assertEquals("lt.views", probe.stop()); probe.checkPlacement("sumi"); probe.shot("phone-sumi-p13a-tour-lt-1-views") }
    @Test fun firstStopSoft() { show(Skin.SOFT, { base }); assertEquals("lt.views", probe.stop()); probe.checkPlacement("soft"); probe.shot("phone-soft-p13a-tour-lt-1-views") }

    @Test fun theSelectionStopHasNoHighlightWhileNothingIsSelected() {
        val state = show(Skin.DARKTABLE, { base })
        val seen = HashMap<String, String?>()
        probe.walk(state) { _, id -> seen[id] = probe.highlighted() }
        assertNull(seen["lt.selection"])
        assertEquals(TourAnchor.LT_BAR, seen["lt.bar"])
        assertEquals(TourAnchor.LT_PHOTO, seen["lt.photos"])
        assertEquals(TourAnchor.LT_LEFT, seen["lt.left"])
        assertEquals(TourAnchor.LT_SETTINGS, seen["lt.settings"])
    }

    @Test fun withASelectionTheSelectionBarIsHighlightedAndTheBottomBarsStopIsLeftOut() {
        val state = show(Skin.DARKTABLE, { base.copy(selection = setOf(rows[0].key, rows[3].key)) })
        val seen = HashMap<String, String?>()
        val got = probe.walk(state) { n, id ->
            seen[id] = probe.highlighted()
            if (id == "lt.selection") probe.shot("phone-darktable-p13a-tour-lt-selection-bar")
        }
        // the bottom bar is replaced by the selection bar: its stop has nothing to point at and is left out
        assertEquals(ids(TourContext()) - "lt.bar", got)
        assertEquals(TourAnchor.LT_SELECTION, seen["lt.selection"])
    }

    @Test fun withoutPhotosTheTourPointsAtImport() {
        val ctx = TourContext(hasPhotos = false)
        val state = show(Skin.DARKTABLE, { base.copy(rows = emptyList(), inCollection = 0, info = null) }, ctx)
        val got = walk(state, "phone-darktable-p13a-tour-lt-empty")
        assertEquals(listOf("lt.views", "lt.empty", "lt.left", "lt.right", "lt.settings"), got)
    }

    @Test fun aListShowsThePhotosStopToo() {
        val state = show(Skin.DARKTABLE, { base.copy(listView = true) })
        assertEquals(ids(TourContext()), walk(state))
    }

    @Test fun theOverlayTakesTheTouchesUnderTheTour() {
        var selects = 0
        var taps = 0
        var running by mutableStateOf(true)
        val actions = LighttableActions(onSelect = { _, _ -> selects++ }, onTap = { taps++ }, onLeft = { selects += 100 }, onSettings = { selects += 100 })
        val state = show(Skin.DARKTABLE, { base }, actions = actions, running = { running })
        assertEquals("lt.views", probe.stop())
        // a photo low in the grid, away from the card
        val photo = compose.onNodeWithContentDescription("photo IMG_0013.CR2").fetchSemanticsNode().boundsInRoot
        assertFalse(probe.card()!!.overlaps(photo))
        compose.onRoot().performTouchInput { click(photo.center) }
        compose.onNodeWithContentDescription("photo IMG_0013.CR2").performClick()
        compose.onNodeWithContentDescription("left panel").performClick()
        compose.onNodeWithContentDescription("settings").performClick()
        compose.mainClock.advanceTimeBy(1000)
        compose.waitForIdle()
        assertEquals("nothing under the tour was tapped", 0, selects + taps)
        assertEquals("lt.views", probe.stop())
        // "skip the tour" ends it: the same tap now selects the photo
        compose.onNodeWithText("skip the tour").performClick()
        compose.waitForIdle()
        assertEquals(TourView.LIGHTTABLE to TutorialMark.SKIPPED, probe.ended)
        running = false
        compose.waitForIdle()
        assertFalse(state.running)
        assertNull(probe.stop())
        compose.onRoot().performTouchInput { click(photo.center) }
        compose.mainClock.advanceTimeBy(1000)
        compose.waitForIdle()
        assertEquals(1, selects)
        assertEquals(1, taps)
    }

    @Test fun theCardsButtonsAndTheBackKey() {
        val state = show(Skin.DARKTABLE, { base })
        // the first stop has no "back"
        assertEquals("1 of 7", probe.count())
        assertEquals(0, compose.onAllNodes(androidx.compose.ui.test.hasText("back")).fetchSemanticsNodes().size)
        compose.onNodeWithText("next").performClick()
        compose.waitForIdle()
        assertEquals("lt.photos", probe.stop())
        assertEquals("2 of 7", probe.count())
        compose.onNodeWithText("back").performClick()
        compose.waitForIdle()
        assertEquals("lt.views", probe.stop())
        // the system's back key: one stop back; on the first stop the tour is skipped
        compose.runOnIdle { state.next(); state.next() }
        compose.waitForIdle()
        assertEquals("lt.left", probe.stop())
        compose.runOnIdle { assertTrue(state.back()) }
        compose.waitForIdle()
        assertEquals("lt.photos", probe.stop())
        compose.runOnIdle { assertTrue(state.back()); assertTrue(state.back()) }
        compose.waitForIdle()
        assertEquals(TourView.LIGHTTABLE to TutorialMark.SKIPPED, probe.ended)
        // no tour: back is not the tour's
        compose.runOnIdle { assertFalse(state.back()) }
    }

    @Test fun theLastStopFinishes() {
        val state = show(Skin.DARKTABLE, { base })
        compose.runOnIdle { repeat(6) { state.next() } }
        compose.waitForIdle()
        assertEquals("lt.settings", probe.stop())
        assertEquals("7 of 7", probe.count())
        compose.onNodeWithText("finish").performClick()
        compose.waitForIdle()
        assertEquals(TourView.LIGHTTABLE to TutorialMark.DONE, probe.ended)
    }

    @Test fun theGestureSentenceIsTheGestureAsSet() {
        val g = Gestures().set(NavView.LIGHTTABLE, NavGesture.EDGE_LEFT, NavAction.NONE).set(NavView.LIGHTTABLE, NavGesture.TOP_RIGHT, NavAction.NONE)
            .set(NavView.LIGHTTABLE, NavGesture.BOTTOM_RIGHT, NavAction.NONE).set(NavView.LIGHTTABLE, NavGesture.TWO_DOWN, NavAction.LEFT_PANEL)
        val state = show(Skin.DARKTABLE, { base }, TourContext(gestures = g, longPress = LongPressAction.QUICK))
        compose.runOnIdle { state.next() }
        compose.waitForIdle()
        compose.onNodeWithText("A long press: quick sheet.").assertExists()
        compose.runOnIdle { state.next() }
        compose.waitForIdle()
        compose.onNodeWithText("This button opens it, or: two-finger swipe down.").assertExists()
        compose.runOnIdle { state.next() }
        compose.waitForIdle()
        compose.onNodeWithText("This button opens it, or: swipe left over the photos.").assertExists()
    }

    @Test fun everyTextOfEveryStopIsAString() {
        val r = RuntimeEnvironment.getApplication().resources
        AppText.use(r)
        val contexts = buildList {
            for (l1 in listOf(false, true)) for (s in listOf(false, true)) for (g in GroupsPlacement.entries) for (v in L1ModulesView.entries) for (t in listOf(false, true))
                add(TourContext(l1Layout = l1, simplified = s, groups = g, modulesView = v, tablet = t))
            add(TourContext(hasPhotos = false)); add(TourContext(lplBridge = true)); add(TourContext(customSort = true))
        }.let { c -> c + c.map { it.copy(walk = true) } } // brief P13c-2: the walk's stops too
        for (ctx in contexts) for (view in TourView.entries) for (stop in tourStops(view, ctx)) {
            assertTrue(r.getString(stop.title).isNotBlank())
            for (line in stop.body(ctx).lines) {
                val text = line.resolve(r)
                assertTrue("${stop.id}: $text", text.isNotBlank() && '%' !in text && "?" != text)
            }
        }
        AppText.clear()
    }

    @Test fun whereTheCardGoes() {
        val area = IntSize(1000, 2000)
        val card = IntSize(600, 400)
        // no element: the middle
        assertEquals(IntOffset(200, 800), tourCardPlace(area, card, null, 30, 10))
        // below when it fits, centred on the element but inside the margin
        assertEquals(IntOffset(30, 210), tourCardPlace(area, card, Rect(0f, 100f, 100f, 200f), 30, 10))
        // no room below: above
        assertEquals(IntOffset(370, 1390), tourCardPlace(area, card, Rect(900f, 1800f, 1000f, 2000f), 30, 10))
        // a tall element at the left: to its right
        assertEquals(IntOffset(310, 800), tourCardPlace(area, card, Rect(0f, 0f, 300f, 2000f), 30, 10))
        // a tall element at the right: to its left
        assertEquals(IntOffset(90, 800), tourCardPlace(area, card, Rect(700f, 0f, 1000f, 2000f), 30, 10))
        // the element fills the screen: the bottom edge (the only case that overlaps)
        assertEquals(IntOffset(200, 1570), tourCardPlace(area, card, Rect(0f, 0f, 1000f, 2000f), 30, 10))
    }
}

/** A narrow phone, in Italian: every stop's card checked for cut-off text. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "it-w360dp-h740dp-port-xhdpi")
class P13aLighttableTourItalianTest : P13aLighttableTourBase() {
    @After fun english() { Dt10n.use("en"); AppText.clear() }

    private fun flow(skin: Skin, ui: LighttableUi, ctx: TourContext, name: String): List<String> {
        Dt10n.use("it")
        val state = show(skin, { ui }, ctx)
        val cut = ArrayList<String>()
        val got = probe.walk(state) { n, id ->
                probe.shot("phone-it-${skin.key}-p13a-tour-$name-$n-${id.substringAfter('.')}")
            cut += probe.cutOffOnCard().map { "$id: $it" }
        }
        File(outDir, "it-overflow-p13a-tour-$name-${skin.key}.txt").writeText(cut.joinToString("\n", postfix = "\n"))
        assertTrue("cut-off text on the tour's card in Italian: $cut", cut.isEmpty())
        return got
    }

    @Test fun lighttableDarktable() {
        val got = flow(Skin.DARKTABLE, base, TourContext(lplBridge = true), "lt")
        assertEquals(7, got.size)
        // in Italian
        assertEquals(TourView.LIGHTTABLE to TutorialMark.DONE, probe.ended)
    }

    @Test fun lighttableModernWithoutPhotos() {
        val got = flow(Skin.MODERN, base.copy(rows = emptyList(), inCollection = 0, info = null), TourContext(hasPhotos = false), "lt-empty")
        assertEquals(5, got.size)
    }

    @Test fun theCardIsInItalian() {
        Dt10n.use("it")
        show(Skin.DARKTABLE, { base })
        compose.onNodeWithText("due viste").assertExists()
        compose.onNodeWithText("salta il giro").assertExists()
        compose.onNodeWithText("1 di 7").assertExists()
    }
}

/** The wide lighttable (a tablet): the panels are pinned, their stops point at the panels themselves. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-mdpi")
class P13aLighttableTourWideTest : P13aLighttableTourBase() {
    @Test fun wide() {
        val state = show(Skin.DARKTABLE, { base })
        val got = walk(state, "tablet-darktable-p13a-tour-lt")
        assertEquals(tourStops(TourView.LIGHTTABLE, TourContext(tablet = true)).map { it.id }, got)
    }

    @Test fun thePinnedPanelsAreTheElements() {
        val state = show(Skin.MODERN, { base })
        compose.runOnIdle { state.next(); state.next() }
        compose.waitForIdle()
        assertEquals("lt.left", probe.stop())
        val h = probe.highlight()!!
        assertTrue("the left panel, not a button: $h", h.height > h.width)
        compose.onNodeWithText("On a wide screen it stays open beside the photos.").assertExists()
        probe.checkPlacement("wide left")
    }
}

// ---------------------------------------------------------------------------------------------- darkroom

abstract class P13aDarkroomTourBase : ScreenshotBase() {
    private val shots = File(System.getProperty("dta.screenshots") ?: "build/outputs/screenshots").apply { mkdirs() }
    internal val probe by lazy { TourProbe(compose, shots) }
    protected lateinit var controller: DarkroomController
    protected lateinit var context: TourContext

    /** One `setContent`: the darkroom on the stand-in engine under the tour's host, after [setup] chose the layout. */
    protected fun tour(skin: Skin, gestures: Gestures = Gestures(), variant: app.dtandroid.ui.theme.Variant = app.dtandroid.ui.theme.Variant.DARK,
                       setup: DarkroomController.() -> Unit = {}): TourState {
        val (c, _) = TestSetup.controller(tmp.root, 0, false)
        // a group that has modules (the one with exposure), so the "a module" stop has its element
        c.selectGroup(GroupTab.Group(c.state.value.layout.groups.indexOfFirst { "exposure" in it.modules }.also { assertTrue("no group holds exposure", it >= 0) }))
        c.setup()
        controller = c
        val p = c.l1.prefs.value
        context = TourContext(l1Layout = l1Skin(skin), groups = p.groupsPlacement, modulesView = p.modulesView, simplified = p.simplified, bar = p.bar, gestures = gestures)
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

    /** the stops this layout's tour has for the photo shown: every stop of the context; "search" only where the layout has its line */
    protected fun expected(tablet: Boolean = false): List<String> =
        tourStops(TourView.DARKROOM, context.copy(tablet = tablet)).map { it.id }.filter { it != "dr.search" || controller.state.value.layout.showSearch }

    protected fun walk(state: TourState, name: String? = null, each: (String) -> Unit = {}): List<String> = probe.walk(state, { settle(controller) }) { n, id ->
        if (name != null) probe.shot("$name-${"%02d".format(n)}-${id.substringAfter('.')}")
        each(id)
    }

    /** on to the stop [id] (by "next") */
    protected fun goTo(state: TourState, id: String) {
        var n = 0
        while (probe.stop() != id && n++ < 40) { compose.runOnIdle { state.next() }; settle(controller) }
        assertEquals(id, probe.stop())
        probe.checkPlacement(id)
    }
}

@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class P13aDarkroomTourTest : P13aDarkroomTourBase() {
    override val layout = DarkroomLayout.PHONE

    // every stop of each layout finds its element (3.4): the panels with tabs and with the strip, the phone darkroom as
    // list, grid and rail, and simplified mode in either
    @Test fun panelsTabs() {
        val state = tour(Skin.DARKTABLE)
        assertEquals(expected(), walk(state, "phone-darktable-p13a-tour-dr"))
        assertEquals(TourView.DARKROOM to TutorialMark.DONE, probe.ended)
    }

    @Test fun panelsStrip() {
        val state = tour(Skin.SUMI) { l1.update { it.copy(groupsPlacement = GroupsPlacement.STRIP) } }
        assertEquals(expected(), walk(state, "phone-sumi-p13a-tour-dr-strip"))
    }

    @Test fun panelsSimplified() {
        val state = tour(Skin.DARKTABLE) { chooseSimplified() }
        assertTrue(context.simplified)
        assertEquals(expected(), walk(state, "phone-darktable-p13a-tour-dr-simplified"))
    }

    @Test fun phoneDarkroomList() {
        val state = tour(Skin.MODERN)
        assertEquals(expected(), walk(state, "phone-modern-p13a-tour-dr"))
    }

    @Test fun phoneDarkroomGrid() {
        val state = tour(Skin.SOFT) { l1.update { it.copy(modulesView = L1ModulesView.GRID) } }
        assertEquals(expected(), walk(state, "phone-soft-p13a-tour-dr-grid"))
    }

    @Test fun phoneDarkroomRail() {
        val state = tour(Skin.MODERN) { l1.update { it.copy(modulesView = L1ModulesView.RAIL) } }
        assertEquals(expected(), walk(state, "phone-modern-p13a-tour-dr-rail"))
    }

    @Test fun phoneDarkroomSimplified() {
        val state = tour(Skin.MODERN) { chooseSimplified() }
        assertEquals(expected(), walk(state, "phone-modern-p13a-tour-dr-simplified"))
    }

    // the first and a layout-specific stop in the two themes the walks above do not start with
    @Test fun firstAndGroupsSumi() {
        val state = tour(Skin.SUMI)
        assertEquals("dr.photo", probe.stop())
        probe.shot("phone-sumi-p13a-tour-dr-first")
        goTo(state, "dr.groups")
        probe.shot("phone-sumi-p13a-tour-dr-groups")
    }

    @Test fun firstAndBarSoft() {
        val state = tour(Skin.SOFT)
        assertEquals("dr.photo", probe.stop())
        probe.shot("phone-soft-p13a-tour-dr-first")
        goTo(state, "dr.bar")
        probe.shot("phone-soft-p13a-tour-dr-bar")
        compose.onNodeWithText("Its tabs now: styles, modules, masks, history. “more” has everything else.").assertExists()
    }

    @Test fun theOverlayTakesTheTouchesInTheDarkroom() {
        val state = tour(Skin.DARKTABLE)
        val before = controller.state.value
        compose.onNodeWithContentDescription("more").performClick()
        compose.onAllNodes(hasContentDescription("exposure"))[0].performClick()
        settle(controller)
        assertNull("the photo menu did not open under the tour", controller.state.value.overlay)
        assertEquals("no module was opened under the tour", before.expanded, controller.state.value.expanded)
        assertEquals(before.view, controller.state.value.view)
        assertTrue(state.running)
    }

    @Test fun theGestureSentencesAreTheGesturesAsSet() {
        var none = Gestures()
        for (g in NavGesture.of(NavView.DARKROOM)) none = none.set(NavView.DARKROOM, g, NavAction.NONE)
        val state = tour(Skin.DARKTABLE, gestures = none.set(NavView.DARKROOM, NavGesture.TWO_UP, NavAction.UNDO))
        compose.onNodeWithText("The photo's name opens the filmstrip, for other photos; two-finger swipe up: undo.").assertExists()
        goTo(state, "dr.leave")
        compose.onNodeWithText("Tap “lighttable” to leave the darkroom.").assertExists()
    }
}

/** A narrow phone, in Italian: every stop's card of both layouts checked for cut-off text. */
@Config(sdk = [35], qualifiers = "it-w360dp-h740dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class P13aDarkroomTourItalianTest : P13aDarkroomTourBase() {
    override val layout = DarkroomLayout.PHONE

    @After fun english() { Dt10n.use("en"); AppText.clear() }

    private fun flow(skin: Skin, name: String, setup: DarkroomController.() -> Unit = {}) {
        Dt10n.use("it")
        val state = tour(skin, setup = setup)
        val cut = ArrayList<String>()
        val got = walk(state, "phone-it-${skin.key}-p13a-tour-$name") { id -> cut += probe.cutOffOnCard().map { "$id: $it" } }
        File(System.getProperty("dta.screenshots") ?: "build/outputs/screenshots", "it-overflow-p13a-tour-$name-${skin.key}.txt").writeText(cut.joinToString("\n", postfix = "\n"))
        assertEquals(expected(), got)
        assertTrue("cut-off text on the tour's card in Italian: $cut", cut.isEmpty())
    }

    @Test fun panels() = flow(Skin.DARKTABLE, "dr")
    @Test fun panelsSimplified() = flow(Skin.SUMI, "dr-simplified") { chooseSimplified() }
    @Test fun phoneDarkroom() = flow(Skin.MODERN, "dr")
    @Test fun phoneDarkroomSimplified() = flow(Skin.SOFT, "dr-simplified") { chooseSimplified() }
    @Test fun phoneDarkroomRail() = flow(Skin.SOFT, "dr-rail") { l1.update { it.copy(modulesView = L1ModulesView.RAIL) } }
}

/** The tablet layout: history and masks at the left, the modules at the right; the same in every theme. */
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class P13aDarkroomTourTabletTest : P13aDarkroomTourBase() {
    override val layout = DarkroomLayout.TABLET

    @Test fun tabletDarktable() {
        val state = tour(Skin.DARKTABLE)
        assertEquals(expected(tablet = true), walk(state, "tablet-darktable-p13a-tour-dr"))
    }

    @Test fun tabletModernIsTheSameLayout() {
        val state = tour(Skin.MODERN)
        val got = walk(state, "tablet-modern-p13a-tour-dr")
        assertEquals(expected(tablet = true), got)
        assertFalse("dr.bar" in got)
    }

    @Test fun tabletSimplified() {
        val state = tour(Skin.DARKTABLE) { chooseSimplified() }
        assertEquals(expected(tablet = true), walk(state, "tablet-darktable-p13a-tour-dr-simplified"))
    }
}
