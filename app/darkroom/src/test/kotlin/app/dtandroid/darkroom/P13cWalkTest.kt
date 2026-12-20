// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.darkroom.speed.TestRaw
import app.dtandroid.darkroom.ui.TourState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Brief P13c-2: the walk after the setup without a screen: its stops per layout and their order, the action stops'
 * events, the cue and the sentence of every walk stop agreeing, the tutorial store's new keys (unknown keys kept), the
 * events read from the darkroom's state, and the sample photo's checks.
 */
class P13cWalkTest {
    private fun ids(view: TourView, ctx: TourContext) = tourStops(view, ctx).map { it.id }
    private fun stop(view: TourView, ctx: TourContext, id: String) = tourStops(view, ctx).first { it.id == id }
    private val tail = listOf(WalkStops.TRY, WalkStops.UNDO, WalkStops.EXPORT, WalkStops.BACK)

    // ------------------------------------------------------------------ the walk's stops

    @Test fun withoutTheWalkNoStopWaits() {
        for (l1 in listOf(false, true)) for (t in listOf(false, true)) for (p in listOf(false, true)) for (v in TourView.entries) {
            val stops = tourStops(v, TourContext(l1Layout = l1, tablet = t, hasPhotos = p))
            assertTrue(stops.none { it.action })
            assertTrue(stops.none { it.id in WalkStops.waits })
        }
    }

    @Test fun theLighttableWalkEndsWithOpeningAPhoto() {
        val ctx = TourContext(walk = true)
        assertEquals(ids(TourView.LIGHTTABLE, ctx.copy(walk = false)) + WalkStops.OPEN, ids(TourView.LIGHTTABLE, ctx))
        val open = stop(TourView.LIGHTTABLE, ctx, WalkStops.OPEN)
        assertEquals(TourEvent.DARKROOM_OPENED, open.waitFor)
        assertFalse("no next: it waits for the darkroom", open.optional)
        assertEquals(TourAnchor.LT_PHOTO, open.anchor)
        assertEquals(CueKind.DOUBLE_TAP, open.cue(ctx)?.kind)
        assertEquals(listOf(R.string.walk_open_1, R.string.walk_open_2), open.body(ctx).lines.map { it.res })
    }

    @Test fun withoutPhotosTheWalkStartsAtTheWayToAddSome() {
        val ctx = TourContext(walk = true, hasPhotos = false)
        assertEquals(listOf(WalkStops.ADD, "lt.views", "lt.left", "lt.right", "lt.settings", WalkStops.OPEN), ids(TourView.LIGHTTABLE, ctx))
        val add = stop(TourView.LIGHTTABLE, ctx, WalkStops.ADD)
        assertEquals(TourEvent.PHOTOS_PRESENT, add.waitFor)
        assertEquals(TourAnchor.LT_LEFT, add.anchor)
        // its sentence names no gesture: the cue taps the left panel's button
        assertEquals(TourCue(CueKind.TAP), add.cue(ctx))
        assertNull(add.cue(ctx.copy(tablet = true)))
        // once photos show, the walk is the tour with photos
        assertEquals(ids(TourView.LIGHTTABLE, TourContext(walk = true)), ids(TourView.LIGHTTABLE, ctx.copy(hasPhotos = true)))
        assertEquals("lt.views", WalkStops.after[WalkStops.ADD])
    }

    @Test fun theDarkroomWalkPerLayout() {
        for (l1 in listOf(false, true)) for (s in listOf(false, true)) for (t in listOf(false, true)) for (v in L1ModulesView.entries) {
            val ctx = TourContext(l1Layout = l1, simplified = s, tablet = t, modulesView = v, walk = true)
            val tour = ids(TourView.DARKROOM, ctx.copy(walk = false))
            // the tour, without its own "leave" and export stops (the walk's do it), then the four action stops
            assertEquals("$ctx", tour.filter { it != "dr.leave" && it != "dr.export" } + tail, ids(TourView.DARKROOM, ctx))
            val export = stop(TourView.DARKROOM, ctx, WalkStops.EXPORT)
            assertEquals("export in every layout: $ctx", if (l1 && !t) TourAnchor.DR_EXPORT else TourAnchor.DR_MENU, export.anchor)
            assertEquals(if (l1 && !t) R.string.walk_export_button else R.string.walk_export_menu, export.body(ctx).lines[0].res)
            val tryIt = stop(TourView.DARKROOM, ctx, WalkStops.TRY)
            assertEquals(TourAnchor.DR_EXPOSURE, tryIt.anchor)
            assertEquals(if (s) R.string.walk_try_simple else R.string.walk_try_modules, tryIt.body(ctx).lines[0].res)
            assertEquals(if (s) CueKind.DRAG else CueKind.TAP, tryIt.cue(ctx)?.kind)
            assertEquals(TourAnchor.DR_LEAVE, stop(TourView.DARKROOM, ctx, WalkStops.BACK).anchor)
            val undo = stop(TourView.DARKROOM, ctx, WalkStops.UNDO)
            assertEquals(if (l1 || t) TourAnchor.DR_UNDO else TourAnchor.DR_PHOTO, undo.anchor)
        }
    }

    @Test fun whatEachActionStopWaitsFor() {
        val ctx = TourContext(walk = true)
        val dr = tourStops(TourView.DARKROOM, ctx).associateBy { it.id }
        assertEquals(TourEvent.EDITED, dr.getValue(WalkStops.TRY).waitFor)
        assertEquals(TourEvent.UNDONE, dr.getValue(WalkStops.UNDO).waitFor)
        assertEquals(TourEvent.EXPORTED, dr.getValue(WalkStops.EXPORT).waitFor)
        assertEquals(TourEvent.LIGHTTABLE_SHOWN, dr.getValue(WalkStops.BACK).waitFor)
        // undo and export may be passed with "next"; moving a slider and going back may not
        assertEquals(listOf(false, true, true, false), tail.map { dr.getValue(it).optional })
        // the stops after each, for a tour that is not running
        assertEquals(listOf(WalkStops.UNDO, WalkStops.EXPORT, WalkStops.BACK, null), tail.map { WalkStops.after[it] })
        assertNull(WalkStops.after[WalkStops.OPEN])
    }

    @Test fun undoNamesTheGestureAsSetInThePanels() {
        // default: a two-finger tap undoes; the stop points at the photo and its cue is that tap
        val ctx = TourContext(walk = true)
        val undo = stop(TourView.DARKROOM, ctx, WalkStops.UNDO)
        assertEquals(R.string.walk_undo_gesture, undo.body(ctx).lines[0].res)
        assertEquals(NavGesture.TWO_TAP, undo.cue(ctx)?.gesture)
        // no gesture: the history tab's button
        var none = Gestures()
        for (g in NavGesture.of(NavView.DARKROOM)) none = none.set(NavView.DARKROOM, g, NavAction.NONE)
        val c2 = ctx.copy(gestures = none)
        val u2 = stop(TourView.DARKROOM, c2, WalkStops.UNDO)
        assertEquals(TourAnchor.DR_TABS, u2.anchor)
        assertEquals(R.string.walk_undo_history, u2.body(c2).lines[0].res)
        assertEquals(CueKind.TAP, u2.cue(c2)?.kind)
        // the back stop names the gesture set for leaving, or the switch
        assertEquals(R.string.tour_dr_leave_switch, stop(TourView.DARKROOM, c2, WalkStops.BACK).body(c2).lines[0].res)
    }

    @Test fun everyWalkStopsCueIsTheGestureItsSentenceNames() {
        val sets = listOf(Gestures(), Gestures().set(NavView.DARKROOM, NavGesture.TWO_TAP, NavAction.NONE).set(NavView.DARKROOM, NavGesture.TWO_UP, NavAction.UNDO),
            NavView.entries.fold(Gestures()) { g, v -> NavGesture.of(v).fold(g) { h, x -> h.set(v, x, NavAction.NONE) } })
        var checked = 0
        for (g in sets) for (l1 in listOf(false, true)) for (s in listOf(false, true)) for (t in listOf(false, true)) for (p in listOf(false, true)) {
            val ctx = TourContext(l1Layout = l1, simplified = s, tablet = t, gestures = g, hasPhotos = p, walk = true)
            for (view in TourView.entries) for (st in tourStops(view, ctx).filter { it.action }) {
                val cue = st.cue(ctx) ?: continue
                val named = st.body(ctx).gestures
                if (named.isNotEmpty()) { assertEquals("${st.id} $ctx", named.first().cue(), cue); checked++ }
                else assertNull("${st.id} $ctx shows a gesture its sentence does not name", cue.gesture)
            }
        }
        assertTrue(checked > 5)
    }

    // ------------------------------------------------------------------ waiting stops advance on their event

    private fun running(view: TourView, ctx: TourContext): Pair<TourState, List<TourStop>> {
        val stops = tourStops(view, ctx)
        val s = TourState()
        s.start(view)
        s.showing(0, stops, keepAt = false)
        return s to stops
    }

    /** as the overlay does: the stop asked for by its id, else the index */
    private fun TourState.settle(stops: List<TourStop>) {
        val i = at?.let { id -> stops.indexOfFirst { it.id == id }.takeIf { it >= 0 } } ?: index.coerceIn(0, stops.lastIndex)
        showing(i, stops, keepAt = false)
    }

    @Test fun anActionStopAdvancesOnlyOnItsEvent() {
        val ctx = TourContext(walk = true)
        val (s, stops) = running(TourView.DARKROOM, ctx)
        var ended: Pair<TourView, TutorialMark>? = null
        s.onEnd = { v, m -> ended = v to m }
        // a stop that does not wait takes no event
        assertFalse(s.report(TourEvent.EDITED))
        while (s.at != WalkStops.TRY) { s.next(); s.settle(stops) }
        assertFalse(s.report(TourEvent.UNDONE))
        assertEquals(WalkStops.TRY, s.at)
        assertTrue(s.report(TourEvent.EDITED)); s.settle(stops)
        assertEquals(WalkStops.UNDO, s.at)
        assertTrue(s.report(TourEvent.UNDONE)); s.settle(stops)
        assertEquals(WalkStops.EXPORT, s.at)
        // "next" passes the optional export stop
        s.next(); s.settle(stops)
        assertEquals(WalkStops.BACK, s.at)
        assertNull(ended)
        assertTrue(s.report(TourEvent.LIGHTTABLE_SHOWN))
        assertEquals(TourView.DARKROOM to TutorialMark.DONE, ended)
        assertFalse(s.running)
    }

    @Test fun photosArrivingKeepThePersonWhereTheyAre() {
        val empty = tourStops(TourView.LIGHTTABLE, TourContext(walk = true, hasPhotos = false))
        val s = TourState()
        s.start(TourView.LIGHTTABLE)
        s.showing(0, empty, keepAt = false)
        assertEquals(WalkStops.ADD, s.at)
        // the event first, then the list with photos
        assertTrue(s.report(TourEvent.PHOTOS_PRESENT))
        val full = tourStops(TourView.LIGHTTABLE, TourContext(walk = true))
        s.settle(full)
        assertEquals("lt.views", s.at)
        assertEquals(0, s.index)
        // the list first, then the event: the stop that went is followed by the first stop, and the event finds nothing
        val t = TourState()
        t.start(TourView.LIGHTTABLE)
        t.showing(0, empty, keepAt = false)
        t.settle(full)
        assertEquals("lt.views", t.at)
        assertFalse(t.report(TourEvent.PHOTOS_PRESENT))
    }

    @Test fun aTourStartsAgainWhereItWasLeft() {
        val stops = tourStops(TourView.DARKROOM, TourContext(walk = true))
        val s = TourState()
        s.start(TourView.DARKROOM, from = WalkStops.UNDO)
        s.settle(stops)
        assertEquals(WalkStops.UNDO, s.at)
        assertEquals(stops.indexOfFirst { it.id == WalkStops.UNDO }, s.index)
        // a stop that is in the tour but not on screen yet stays asked for
        val t = TourState()
        t.start(TourView.DARKROOM, from = "dr.menu")
        t.showing(0, stops.filter { it.id != "dr.menu" }, keepAt = true)
        assertEquals("dr.menu", t.at)
    }

    @Test fun backIsTheScreensWhileAnActionStopWaitsPaused() {
        val (s, _) = running(TourView.LIGHTTABLE, TourContext(walk = true, hasPhotos = false))
        s.paused = true
        assertFalse(s.back())
        s.paused = false
        var ended: TutorialMark? = null
        s.onEnd = { _, m -> ended = m }
        assertTrue(s.back())
        assertEquals(TutorialMark.SKIPPED, ended)
    }

    // ------------------------------------------------------------------ the store

    private fun file() = File(kotlin.io.path.createTempDirectory("p13c").toFile(), "settings/tutorial.json")

    @Test fun showMeAroundStartsTheWalkAndOffersTheFirstSteps() {
        val f = file()
        TutorialStore(f).finishSetup(tour = true)
        val t = TutorialStore(f).state.value
        assertTrue(t.walking)
        assertEquals(true, t.firstStepsCard)
        assertFalse("hidden while the walk runs", t.firstStepsShown)
        assertFalse(t.closingDue)
        val o = Json.parseToJsonElement(f.readText()) as JsonObject
        assertEquals("running", o.getValue("walk").jsonPrimitive.content)
        assertEquals("shown", o.getValue("first_steps_card").jsonPrimitive.content)
        // "skip the tour": no walk, the first steps card shows at once
        val g = file()
        TutorialStore(g).finishSetup(tour = false)
        val u = TutorialStore(g).state.value
        assertFalse(u.walking)
        assertTrue(u.firstStepsShown)
    }

    @Test fun unknownKeysAreKept() {
        val f = file().apply { parentFile.mkdirs() }
        f.writeText("""{"version": 1, "setup": "done", "future_part": {"a": [1, 2]}, "note": "x"}""")
        val s = TutorialStore(f)
        s.set(TutorialPart.TOUR_LIGHTTABLE, TutorialMark.DONE)
        s.event(TourEvent.EDITED)
        val o = Json.parseToJsonElement(f.readText()) as JsonObject
        assertEquals("""{"a":[1,2]}""", o.getValue("future_part").toString())
        assertEquals("x", o.getValue("note").jsonPrimitive.content)
        assertEquals("done", o.getValue("tour_lighttable").jsonPrimitive.content)
        assertEquals("""["edit"]""", o.getValue("first_steps").toString())
        // read back
        assertEquals(setOf(FirstStep.EDIT), TutorialStore(f).state.value.firstSteps)
    }

    @Test fun anOldFileHasNoWalkAndNoCard() {
        val f = file().apply { parentFile.mkdirs() }
        f.writeText("""{"version": 1, "setup": "done", "tour_lighttable": "done", "tour_darkroom": "skipped"}""")
        val t = TutorialStore(f).state.value
        assertFalse(t.walking || t.closingDue || t.firstStepsShown)
        assertNull(t.firstStepsCard)
        assertTrue(t.at.isEmpty())
    }

    @Test fun theWalkGoesOnWhileItsTourIsNotRunning() {
        val s = TutorialStore(null)
        s.finishSetup(tour = true)
        s.at(TourView.LIGHTTABLE, WalkStops.OPEN)
        // the darkroom opened: the lighttable's tour is done, its place forgotten
        s.event(TourEvent.DARKROOM_OPENED)
        assertEquals(TutorialMark.DONE, s.state.value[TutorialPart.TOUR_LIGHTTABLE])
        assertNull(s.state.value.at[TourView.LIGHTTABLE])
        assertTrue(FirstStep.OPEN in s.state.value.firstSteps)
        // the darkroom's tour left at "export": an export done elsewhere moves it on to "back"
        s.at(TourView.DARKROOM, WalkStops.EXPORT)
        s.event(TourEvent.EDITED)
        assertEquals(WalkStops.EXPORT, s.state.value.at[TourView.DARKROOM])
        s.event(TourEvent.EXPORTED)
        assertEquals(WalkStops.BACK, s.state.value.at[TourView.DARKROOM])
        // "advance" off (the running tour took it): only the tick
        s.event(TourEvent.LIGHTTABLE_SHOWN, advance = false)
        assertEquals(WalkStops.BACK, s.state.value.at[TourView.DARKROOM])
        s.event(TourEvent.LIGHTTABLE_SHOWN)
        assertEquals(TutorialMark.DONE, s.state.value[TutorialPart.TOUR_DARKROOM])
        // both tours ended in the walk: the closing card, then the first steps card
        assertTrue(s.state.value.closingDue)
        s.endWalk()
        assertFalse(s.state.value.closingDue)
        assertTrue(s.state.value.firstStepsShown)
        // a place is not kept for a tour that ended
        s.at(TourView.DARKROOM, "dr.photo")
        assertNull(s.state.value.at[TourView.DARKROOM])
    }

    @Test fun skippingInTheWalkSkipsTheWholeWalk() {
        val s = TutorialStore(null)
        s.finishSetup(tour = true)
        s.set(TutorialPart.TOUR_LIGHTTABLE, TutorialMark.DONE)
        s.at(TourView.DARKROOM, WalkStops.TRY)
        s.skipWalk()
        val t = s.state.value
        assertEquals(WalkMark.SKIPPED, t.walk)
        assertEquals(TutorialMark.DONE, t[TutorialPart.TOUR_LIGHTTABLE])
        assertEquals(TutorialMark.SKIPPED, t[TutorialPart.TOUR_DARKROOM])
        assertFalse(t.closingDue)
        assertTrue(t.at.isEmpty())
        assertTrue(t.firstStepsShown)
    }

    @Test fun theFirstStepsCardTicksHidesAndComesBack() {
        val s = TutorialStore(null)
        // nothing is ticked before the setup
        s.event(TourEvent.EXPORTED)
        assertTrue(s.state.value.firstSteps.isEmpty())
        s.finishSetup(tour = false)
        for (e in listOf(TourEvent.DARKROOM_OPENED, TourEvent.EDITED, TourEvent.UNDONE, TourEvent.ORIGINAL_SHOWN)) s.event(e)
        assertEquals(setOf(FirstStep.OPEN, FirstStep.EDIT, FirstStep.ORIGINAL), s.state.value.firstSteps)
        s.showFirstSteps(false)
        assertFalse(s.state.value.firstStepsShown)
        s.showFirstSteps(true)
        assertTrue(s.state.value.firstStepsShown)
        assertEquals(3, s.state.value.firstSteps.size)
        s.event(TourEvent.EXPORTED); s.event(TourEvent.STYLE_APPLIED)
        assertFalse("all done: the card goes", s.state.value.firstStepsShown)
        // settings shows it again from the start
        s.showFirstSteps(true)
        assertTrue(s.state.value.firstStepsShown)
        assertTrue(s.state.value.firstSteps.isEmpty())
        // the instrumented tests see none of it
        s.markAllDone()
        assertFalse(s.state.value.firstStepsShown || s.state.value.walking)
    }

    @Test fun everyFirstStepHasItsEventAndTexts() {
        assertEquals(FirstStep.entries.size, FirstStep.entries.map { it.event }.toSet().size)
        for (f in FirstStep.entries) assertEquals(f, FirstStep.of(f.event))
    }

    // ------------------------------------------------------------------ events from the darkroom's state

    private fun mark(photo: String? = "a", end: Int = 3, size: Int = 3, undo: Boolean = true, redo: Boolean = false, original: Boolean = false, loading: Boolean = false) =
        EditMark(photo, loading, end, size, undo, redo, original)

    @Test fun editsUndoAndOriginalAreReadFromTheState() {
        assertEquals(setOf(TourEvent.EDITED), mark(end = 4, size = 4).eventsSince(mark()))
        assertEquals(setOf(TourEvent.UNDONE), mark(end = 3, size = 3, redo = true).eventsSince(mark(end = 4, size = 4)))
        assertEquals(setOf(TourEvent.ORIGINAL_SHOWN), mark(original = true).eventsSince(mark()))
        assertEquals(emptySet<TourEvent>(), mark().eventsSince(mark()))
        // the first look, another photo, a photo still opening: no event (the history it opens with is not an edit)
        assertEquals(emptySet<TourEvent>(), mark(end = 4, size = 4).eventsSince(null))
        assertEquals(emptySet<TourEvent>(), mark(photo = "b", end = 9, size = 9).eventsSince(mark()))
        assertEquals(emptySet<TourEvent>(), mark(end = 9, size = 9).eventsSince(mark(loading = true, end = 0, size = 0)))
        assertEquals(emptySet<TourEvent>(), mark(photo = null).eventsSince(mark(photo = null)))
    }

    @Test fun exportsAndStyleJobsThatEnded() {
        val run = ExportJob(ExportPhase.RUNNING, ExportTarget.DEVICE, 1)
        val done = run.copy(phase = ExportPhase.DONE, finished = 1)
        assertTrue(exportEnded(run, done))
        assertTrue(exportEnded(null, done))
        assertFalse(exportEnded(done, done))
        assertFalse(exportEnded(run, run.copy(phase = ExportPhase.FAILED, failed = 1)))
        assertFalse(exportEnded(run, run.copy(phase = ExportPhase.DONE, finished = 0)))
        val style = LighttableBatch.Job(LighttableBatch.STYLE_JOB + "bw", 2)
        assertTrue(styleJobEnded(style, style.copy(done = 2, running = false)))
        assertFalse(styleJobEnded(style, style.copy(done = 1)))
        assertFalse(styleJobEnded(null, LighttableBatch.Job("compress history", 2, done = 2, running = false)))
    }

    // ------------------------------------------------------------------ the sample photo

    @Test fun theSamplePhotoIsTheCreditedOneAndIsChecked() {
        // the same file as docs/credits/tone-samples.md credits (raw.pixls.us 3570, CC0)
        val credits = listOf(File("../../docs/credits/tone-samples.md"), File("docs/credits/tone-samples.md")).first { it.isFile }.readText()
        assertTrue(credits.contains(TestRaw.SAMPLE_SHA256))
        assertTrue(credits.contains("(${TestRaw.SAMPLE_SIZE} bytes)"))
        assertTrue(credits.contains(TestRaw.URL_SAMPLE))
        assertTrue(credits.contains("Creative Commons 0"))
        val dir = kotlin.io.path.createTempDirectory("p13c-sample").toFile()
        // a wrong file is refused and nothing is left
        val wrong = TestRaw.sample(dir) { ByteArrayInputStream(ByteArray(1000) { 7 }) }
        try { wrong.ensure(); fail("a wrong file was accepted") } catch (e: IOException) { assertTrue(e.message!!, e.message!!.contains("sample photo is not the expected file")) }
        assertFalse(File(dir, TestRaw.SAMPLE_NAME).exists())
        assertTrue(dir.listFiles()!!.isEmpty())
        try { TestRaw.sample(dir) { throw IOException("no network") }.ensure(); fail() } catch (e: IOException) { assertTrue(e.message!!.contains("the sample photo could not be fetched: no network")) }
        // the check itself, on a small file of its own
        val bytes = "a raw".toByteArray()
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val ok = TestRaw(dir, "x", TestRaw.Spec("small.raw", bytes.size.toLong(), sha, "the small photo")) { ByteArrayInputStream(bytes) }
        assertEquals("a raw", ok.ensure().readText())
        assertTrue(ok.present())
    }
}
