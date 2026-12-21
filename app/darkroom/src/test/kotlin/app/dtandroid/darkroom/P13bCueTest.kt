// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import app.dtandroid.darkroom.ui.ANSWER_AT
import app.dtandroid.darkroom.ui.clearOfCard
import app.dtandroid.darkroom.ui.pathStep
import app.dtandroid.darkroom.ui.cuePath
import app.dtandroid.darkroom.ui.fingerFrame
import app.dtandroid.darkroom.ui.holdStage
import app.dtandroid.darkroom.ui.toneSampleKey
import app.dtandroid.engine.api.PixelWorkflow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Brief P13b-2: the tours' cues and the setup's pictures, without a screen. */
class P13bCueTest {
    /** default gestures, and gestures changed so that every stop's sentence names another one (or none) */
    private val gestureSets = listOf(
        Gestures(),
        Gestures().set(NavView.LIGHTTABLE, NavGesture.EDGE_LEFT, NavAction.NONE).set(NavView.LIGHTTABLE, NavGesture.TOP_RIGHT, NavAction.NONE)
            .set(NavView.LIGHTTABLE, NavGesture.BOTTOM_RIGHT, NavAction.NONE).set(NavView.LIGHTTABLE, NavGesture.TWO_DOWN, NavAction.LEFT_PANEL)
            .set(NavView.DARKROOM, NavGesture.SWIPE_LEFT, NavAction.NONE).set(NavView.DARKROOM, NavGesture.TWO_TAP, NavAction.NONE)
            .set(NavView.DARKROOM, NavGesture.TWO_RIGHT, NavAction.NONE).set(NavView.DARKROOM, NavGesture.TOP_RIGHT, NavAction.NONE),
        // nothing at all set: every sentence names its button
        NavView.entries.fold(Gestures()) { g, v -> NavGesture.of(v).fold(g) { h, x -> h.set(v, x, NavAction.NONE) } },
        // undo by a two-finger swipe up, next photo by none: the photo's cue is the undo swipe its sentence names
        Gestures().set(NavView.DARKROOM, NavGesture.SWIPE_LEFT, NavAction.NONE).set(NavView.DARKROOM, NavGesture.TWO_UP, NavAction.UNDO),
    )

    private val contexts = buildList {
        for (g in gestureSets) for (l1 in listOf(false, true)) for (s in listOf(false, true)) for (v in L1ModulesView.entries) for (t in listOf(false, true))
            for (sort in listOf(false, true)) add(TourContext(l1Layout = l1, simplified = s, modulesView = v, tablet = t, gestures = g, customSort = sort))
    }

    @Test fun theCueIsTheGestureItsSentenceNames() {
        var checked = 0
        for (ctx in contexts) for (view in TourView.entries) for (stop in tourStops(view, ctx)) {
            val cue = stop.cue(ctx) ?: continue
            val named = stop.body(ctx).gestures
            if (named.isNotEmpty()) {
                // the sentence names a gesture: the cue shows that one (the first it names), not a tap
                assertEquals("${stop.id} in $ctx", named.first(), cue.gesture)
                assertEquals("${stop.id}: the cue moves as the gesture does", named.first().cue(), cue)
                checked++
            } else {
                // no gesture named: the cue is a tap, a double tap, a hold or a drag of the element, never a navigation swipe
                assertEquals("${stop.id} in $ctx shows a gesture its sentence does not name", null, cue.gesture)
                assertFalse("${stop.id}: a two-finger cue without its sentence", cue.kind.fingers == 2)
            }
        }
        assertTrue("stops with a gesture cue were checked", checked > 50)
    }

    @Test fun gestureStopsHaveCues() {
        val ctx = TourContext()
        val lt = tourStops(TourView.LIGHTTABLE, ctx).associateBy { it.id }
        assertEquals(TourCue(CueKind.SWIPE, SwipeDir.RIGHT, NavGesture.EDGE_LEFT), lt.getValue("lt.left").cue(ctx))
        assertEquals(TourCue(CueKind.SWIPE, SwipeDir.LEFT, NavGesture.EDGE_RIGHT), lt.getValue("lt.right").cue(ctx))
        assertEquals(CueKind.DOUBLE_TAP, lt.getValue("lt.photos").cue(ctx)?.kind)
        assertEquals(CueKind.HOLD_DRAG, lt.getValue("lt.photos").cue(ctx.copy(customSort = true))?.kind)
        assertEquals(CueKind.TAP, lt.getValue("lt.views").cue(ctx)?.kind)
        val dr = tourStops(TourView.DARKROOM, ctx).associateBy { it.id }
        assertEquals(TourCue(CueKind.SWIPE, SwipeDir.LEFT, NavGesture.SWIPE_LEFT), dr.getValue("dr.photo").cue(ctx))
        assertEquals(CueKind.DRAG, dr.getValue("dr.split").cue(ctx)?.kind)
        assertEquals(CueKind.HOLD_DRAG, dr.getValue("dr.module").cue(ctx)?.kind)
        // a pinned panel on a wide screen: nothing to swipe
        assertEquals(null, tourStops(TourView.LIGHTTABLE, ctx.copy(tablet = true)).first { it.id == "lt.left" }.cue(ctx.copy(tablet = true)))
    }

    @Test fun theFingerRestsAtTheEndOfItsPathLiftedInTheResultFrame() {
        val from = Offset(10f, 20f)
        val to = Offset(110f, 20f)
        for (k in CueKind.entries) {
            val end = fingerFrame(k, 1f, from, to)
            assertEquals("$k rests at the end", to, end.at)
            assertEquals("$k is lifted", 0f, end.press)
            assertEquals("$k shows", 1f, end.alpha)
            assertEquals("$k: no hold ring at rest", 0f, end.ring)
            val start = fingerFrame(k, 0f, from, to)
            assertEquals("$k is not shown before it starts", 0f, start.alpha)
            if (k.moves) assertEquals("$k starts at the start", from, start.at)
        }
        // half way, a swipe is on its way and pressed
        val mid = fingerFrame(CueKind.SWIPE, 0.44f, from, to)
        assertTrue(mid.at.x > from.x && mid.at.x < to.x)
        assertEquals(1f, mid.press)
    }

    /** P13c: on the real screen a one-finger tap, double tap or hold rests on its (small) element's corner, not on the next button */
    @Test fun aTourTapRestsOnItsElement() {
        val area = Size(1000f, 2000f)
        val small = Rect(20f, 20f, 120f, 120f)
        for (cue in listOf(TourCue(CueKind.TAP), TourCue(CueKind.DOUBLE_TAP), TourCue(CueKind.HOLD))) {
            val (from, rest) = cuePath(cue, small, area, 88f, 200f, 48f, 96f, onTarget = true)
            assertEquals(from, rest)
            // the ring (radius 44) overlaps the element and leaves its centre in sight
            val nx = rest.x.coerceIn(small.left, small.right); val ny = rest.y.coerceIn(small.top, small.bottom)
            assertTrue("$cue touches its element: $rest", (rest.x - nx) * (rest.x - nx) + (rest.y - ny) * (rest.y - ny) < 44f * 44f)
            assertFalse("$cue hides the centre: $rest", Rect(rest.x - 44f, rest.y - 44f, rest.x + 44f, rest.y + 44f).contains(small.center))
        }
    }

    /** P13d: a tour's tap whose lower corner is under the card (the card below the search field) rests on the field's own row */
    @Test fun aTourTapUnderTheCardMovesToTheUpperCorner() {
        val area = Size(1000f, 2000f)
        val field = Rect(400f, 900f, 900f, 980f)
        val card = Rect(50f, 990f, 950f, 1500f)
        val tap = cuePath(TourCue(CueKind.TAP), field, area, 88f, 200f, 48f, 96f, onTarget = true)
        assertTrue(card.contains(tap.second))
        val (_, rest) = clearOfCard(tap, card, field, area, 88f, onTarget = true)
        assertFalse(card.contains(rest))
        assertTrue("on the field's row, right of its centre: $rest", rest.y in field.top..field.bottom && rest.x > field.center.x && rest.x < field.right + 44f)
    }

    @Test fun aCueNeverHidesTheCentreOfItsElement() {
        val area = Size(1000f, 2000f)
        val target = Rect(400f, 900f, 600f, 1000f)
        val finger = 88f
        for (cue in listOf(TourCue(CueKind.TAP), TourCue(CueKind.DOUBLE_TAP), TourCue(CueKind.HOLD), TourCue(CueKind.TWO_TAP, gesture = NavGesture.TWO_TAP),
            TourCue(CueKind.DRAG, SwipeDir.DOWN), TourCue(CueKind.HOLD_DRAG, SwipeDir.DOWN), TourCue(CueKind.HOLD_DRAG, SwipeDir.RIGHT),
            NavGesture.SWIPE_LEFT.cue(), NavGesture.TOP_RIGHT.cue(), NavGesture.TWO_LEFT.cue(), NavGesture.TWO_UP.cue())) {
            val (_, rest) = cuePath(cue, target, area, finger, 200f, 48f, 96f)
            val dx = rest.x - target.center.x
            val dy = rest.y - target.center.y
            assertTrue("$cue rests beside the centre ($dx, $dy)", dx * dx + dy * dy > (finger / 2f) * (finger / 2f))
        }
        // edge swipes start at the screen's edge and go inwards
        val (from, to) = cuePath(NavGesture.EDGE_LEFT.cue(), target, area, finger, 200f, 48f, 96f)
        assertTrue(from.x < to.x && from.x <= 48f + 1f)
        val (fromR, toR) = cuePath(NavGesture.EDGE_RIGHT.cue(), target, area, finger, 200f, 48f, 96f)
        assertTrue(fromR.x > toR.x && fromR.x >= area.width - 48f - 1f)
        // across the bottom bar: at the bottom
        val (b, _) = cuePath(NavGesture.BOTTOM_LEFT.cue(), target, area, finger, 200f, 48f, 96f)
        assertTrue(b.y > area.height - 96f)
    }

    @Test fun holdPicturesAnswerAsTheLongPressDoes() {
        assertEquals(0, holdStage(LongPressAction.SELECT, 0f))
        assertEquals(3, holdStage(LongPressAction.SELECT, 1f))
        for (lp in LongPressAction.entries) {
            assertEquals(0, holdStage(lp, 0f))
            assertTrue(holdStage(lp, 1f) > 0)
            assertTrue(holdStage(lp, ANSWER_AT) > 0)
        }
    }

    @Test fun everyWorkflowHasASampleName() {
        for (w in PixelWorkflow.values) assertNotNull(w, toneSampleKey(w))
        assertEquals(PixelWorkflow.values.size, PixelWorkflow.values.mapNotNull { toneSampleKey(it) }.toSet().size)
    }

    /** a drag that would end under the tour's card is drawn the other way along its line; taps and clear moves stay */
    @Test fun aMoveNeverEndsUnderTheCard() {
        val card = Rect(0f, 500f, 400f, 900f)
        val down = Offset(200f, 400f) to Offset(200f, 600f)
        assertEquals(Offset(200f, 400f) to Offset(200f, 200f), clearOfCard(down, card))
        assertFalse(card.contains(clearOfCard(down, card).second))
        val clear = Offset(200f, 100f) to Offset(200f, 300f)
        assertEquals(clear, clearOfCard(clear, card))
        val tap = Offset(200f, 600f) to Offset(200f, 600f)
        assertEquals(tap, clearOfCard(tap, card))
        // a tap under the card rests beside its element: right of it, or left when the right is off screen
        val element = Rect(100f, 450f, 300f, 490f)
        assertEquals(Offset(380f, 470f), clearOfCard(tap, card, element, Size(1000f, 2000f), 100f).second)
        assertEquals(Offset(20f, 470f), clearOfCard(tap, card, element, Size(400f, 2000f), 100f).second)
        assertEquals(down, clearOfCard(down, null))
        // the arrow follows the path as drawn: up after the turn, not the cue's "down"
        val turned = clearOfCard(down, card)
        assertEquals(Offset(0f, -1f), pathStep(turned.first, turned.second))
        assertEquals(null, pathStep(tap.first, tap.second))
    }
}
