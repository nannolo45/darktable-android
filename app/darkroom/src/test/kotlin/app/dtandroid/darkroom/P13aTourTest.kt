// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Brief P13a-2 (3.4): the tour's stops by layout: the right stops in the right order and none of the other layout's;
 * the sentences about gestures follow a changed gesture and a gesture set to "nothing"; the lighttable without photos.
 */
class P13aTourTest {
    private fun ids(view: TourView, ctx: TourContext) = tourStops(view, ctx).map { it.id }
    private fun stop(view: TourView, ctx: TourContext, id: String) = tourStops(view, ctx).first { it.id == id }
    private fun text(view: TourView, ctx: TourContext, id: String) = stop(view, ctx, id).body(ctx)

    private val panelsCommon = listOf("dr.photo", "dr.menu", "dr.leave", "dr.tabs", "dr.edit.mode")
    private val l1Common = listOf("dr.photo", "dr.compare", "dr.menu", "dr.export", "dr.leave", "dr.bar", "dr.handle", "dr.edit.mode")
    private val simplified = listOf("dr.simple.groups", "dr.layouts", "dr.simple", "dr.simple.more")
    private val modules = listOf("dr.layouts", "dr.search", "dr.module")

    // ------------------------------------------------------------------ the eight combinations

    @Test
    fun panelsWithTabs() {
        val ctx = TourContext(l1Layout = false, groups = GroupsPlacement.TABS)
        assertEquals(panelsCommon + "dr.groups" + modules + "dr.split", ids(TourView.DARKROOM, ctx))
        assertEquals(TourAnchor.DR_GROUPS, stop(TourView.DARKROOM, ctx, "dr.groups").anchor)
        assertEquals(R.string.tour_dr_groups_tabs, text(TourView.DARKROOM, ctx, "dr.groups").lines[0].res)
        assertEquals(R.string.tour_dr_split_tabs, text(TourView.DARKROOM, ctx, "dr.split").lines[1].res)
    }

    @Test
    fun panelsWithTheStrip() {
        val ctx = TourContext(l1Layout = false, groups = GroupsPlacement.STRIP)
        assertEquals(panelsCommon + "dr.groups" + modules + "dr.split", ids(TourView.DARKROOM, ctx))
        assertEquals(R.string.tour_dr_groups_strip, text(TourView.DARKROOM, ctx, "dr.groups").lines[0].res)
        assertEquals(R.string.tour_dr_split_name, text(TourView.DARKROOM, ctx, "dr.split").lines[1].res)
    }

    @Test
    fun panelsSimplifiedReplaceTheModuleStops() {
        for (g in GroupsPlacement.entries) {
            val ctx = TourContext(l1Layout = false, groups = g, simplified = true)
            assertEquals(panelsCommon + simplified + "dr.split", ids(TourView.DARKROOM, ctx))
            assertEquals(R.string.tour_dr_layouts_simplified, text(TourView.DARKROOM, ctx, "dr.layouts").lines[0].res)
        }
    }

    @Test
    fun phoneDarkroomAsList() {
        val ctx = TourContext(l1Layout = true, modulesView = L1ModulesView.LIST)
        assertEquals(l1Common + "dr.sections" + modules + listOf("dr.styles", "dr.history"), ids(TourView.DARKROOM, ctx))
        assertEquals(TourAnchor.DR_SECTIONS, stop(TourView.DARKROOM, ctx, "dr.sections").anchor)
        assertEquals(R.string.tour_dr_sections_list, text(TourView.DARKROOM, ctx, "dr.sections").lines[0].res)
        assertEquals(R.string.tour_dr_module_1, text(TourView.DARKROOM, ctx, "dr.module").lines[0].res)
    }

    @Test
    fun phoneDarkroomAsGridAndRail() {
        val grid = TourContext(l1Layout = true, modulesView = L1ModulesView.GRID)
        assertEquals(l1Common + "dr.sections" + modules + listOf("dr.styles", "dr.history"), ids(TourView.DARKROOM, grid))
        assertEquals(TourAnchor.DR_CHIPS, stop(TourView.DARKROOM, grid, "dr.sections").anchor)
        assertEquals(R.string.tour_dr_module_tile, text(TourView.DARKROOM, grid, "dr.module").lines[0].res)
        val rail = grid.copy(modulesView = L1ModulesView.RAIL)
        assertEquals(TourAnchor.DR_RAIL, stop(TourView.DARKROOM, rail, "dr.sections").anchor)
        assertEquals(R.string.tour_dr_sections_rail, text(TourView.DARKROOM, rail, "dr.sections").lines[0].res)
        assertEquals(R.string.tour_dr_module_row, text(TourView.DARKROOM, rail, "dr.module").lines[0].res)
    }

    @Test
    fun phoneDarkroomSimplified() {
        for (v in L1ModulesView.entries) {
            val ctx = TourContext(l1Layout = true, modulesView = v, simplified = true)
            assertEquals(l1Common + simplified + listOf("dr.styles", "dr.history"), ids(TourView.DARKROOM, ctx))
        }
    }

    @Test
    fun noStopOfTheOtherLayout() {
        val onlyPanels = setOf("dr.tabs", "dr.groups", "dr.split")
        val onlyL1 = setOf("dr.compare", "dr.export", "dr.bar", "dr.handle", "dr.sections", "dr.styles", "dr.history")
        for (s in listOf(false, true)) for (g in GroupsPlacement.entries) for (v in L1ModulesView.entries) {
            val panels = ids(TourView.DARKROOM, TourContext(l1Layout = false, groups = g, modulesView = v, simplified = s))
            assertTrue("$panels", panels.none { it in onlyL1 })
            val l1 = ids(TourView.DARKROOM, TourContext(l1Layout = true, groups = g, modulesView = v, simplified = s))
            assertTrue("$l1", l1.none { it in onlyPanels })
            // no stop twice, and the text of every stop has one or two lines
            for (ctx in listOf(TourContext(l1Layout = false, groups = g, modulesView = v, simplified = s), TourContext(l1Layout = true, groups = g, modulesView = v, simplified = s))) {
                val stops = tourStops(TourView.DARKROOM, ctx)
                assertEquals(stops.size, stops.map { it.id }.toSet().size)
                for (st in stops) assertTrue(st.id, st.body(ctx).lines.size in 1..TourText.MAX_LINES)
            }
        }
    }

    @Test
    fun theBarsTabsDecideTheStylesAndHistoryStops() {
        val ctx = TourContext(l1Layout = true, bar = listOf(L1Tab.MODULES, L1Tab.EXPORT, L1Tab.MORE))
        val got = ids(TourView.DARKROOM, ctx)
        assertFalse("dr.styles" in got)
        assertFalse("dr.history" in got)
        // the bar's sentence lists the tabs as set, without "more"
        val bar = text(TourView.DARKROOM, ctx, "dr.bar").lines[0]
        assertEquals(listOf(TourArg.Tabs(listOf(L1Tab.MODULES, L1Tab.EXPORT))), bar.args)
        val history = ctx.copy(bar = listOf(L1Tab.HISTORY, L1Tab.MORE))
        assertEquals(TourAnchor.tab(L1Tab.HISTORY), stop(TourView.DARKROOM, history, "dr.history").anchor)
    }

    @Test
    fun theTabletLayoutIsTheSameInEveryTheme() {
        val want = listOf("dr.photo", "dr.menu", "dr.leave", "dr.tablet.left", "dr.edit.mode", "dr.groups", "dr.search", "dr.module")
        assertEquals(want, ids(TourView.DARKROOM, TourContext(tablet = true, l1Layout = false)))
        assertEquals(want, ids(TourView.DARKROOM, TourContext(tablet = true, l1Layout = true)))
        assertEquals(listOf("dr.photo", "dr.menu", "dr.leave", "dr.tablet.left", "dr.edit.mode") + simplified,
            ids(TourView.DARKROOM, TourContext(tablet = true, simplified = true)))
        // the tablet's photo takes no navigation gesture: the tour names the buttons, whatever is set
        val ctx = TourContext(tablet = true)
        assertTrue(text(TourView.DARKROOM, ctx, "dr.photo").gestures.isEmpty())
        assertTrue(text(TourView.DARKROOM, ctx, "dr.leave").gestures.isEmpty())
    }

    // ------------------------------------------------------------------ the lighttable

    @Test
    fun lighttableStopsInOrder() {
        val ctx = TourContext()
        assertEquals(listOf("lt.views", "lt.photos", "lt.left", "lt.right", "lt.bar", "lt.selection", "lt.settings"), ids(TourView.LIGHTTABLE, ctx))
        // the same stops in the phone darkroom's themes: the lighttable is one layout
        assertEquals(ids(TourView.LIGHTTABLE, ctx), ids(TourView.LIGHTTABLE, ctx.copy(l1Layout = true)))
        // only the selection bar's stop shows without its element (nothing is selected)
        assertEquals(listOf("lt.selection"), tourStops(TourView.LIGHTTABLE, ctx).filter { it.floating }.map { it.id })
    }

    @Test
    fun withoutPhotosTheSecondStopPointsAtImportAndTheBarsAreLeftOut() {
        val ctx = TourContext(hasPhotos = false)
        assertEquals(listOf("lt.views", "lt.empty", "lt.left", "lt.right", "lt.settings"), ids(TourView.LIGHTTABLE, ctx))
        val empty = stop(TourView.LIGHTTABLE, ctx, "lt.empty")
        assertEquals(TourAnchor.LT_LEFT, empty.anchor)
        assertEquals(R.string.tour_lt_empty_title, empty.title)
    }

    @Test
    fun theLongPressSentenceFollowsTheSetting() {
        for (lp in LongPressAction.entries) {
            val ctx = TourContext(longPress = lp)
            assertEquals(TourLine(R.string.tour_lt_photos_long, listOf(TourArg.LongPress(lp))), text(TourView.LIGHTTABLE, ctx, "lt.photos").lines[1])
        }
        // with the custom sort a long press moves the photo, whatever the setting
        assertEquals(TourLine(R.string.tour_lt_photos_long_sort), text(TourView.LIGHTTABLE, TourContext(customSort = true), "lt.photos").lines[1])
    }

    @Test
    fun theLeftPanelMentionsLightPhotoLibraryOnlyWithItsModule() {
        assertEquals(R.string.tour_lt_left_1, text(TourView.LIGHTTABLE, TourContext(), "lt.left").lines[0].res)
        assertEquals(R.string.tour_lt_left_1_lpl, text(TourView.LIGHTTABLE, TourContext(lplBridge = true), "lt.left").lines[0].res)
    }

    // ------------------------------------------------------------------ gesture sentences

    @Test
    fun panelSentencesFollowTheGesturesAsSet() {
        // the defaults: the edge swipes
        val d = TourContext()
        assertEquals(TourLine(R.string.tour_open_gesture, listOf(TourArg.Gesture(NavGesture.EDGE_LEFT))), text(TourView.LIGHTTABLE, d, "lt.left").lines[1])
        assertEquals(TourLine(R.string.tour_open_gesture, listOf(TourArg.Gesture(NavGesture.EDGE_RIGHT))), text(TourView.LIGHTTABLE, d, "lt.right").lines[1])
        // changed: two fingers down open the left panel, the others no longer do
        var g = Gestures()
        for (x in listOf(NavGesture.EDGE_LEFT, NavGesture.TOP_RIGHT, NavGesture.BOTTOM_RIGHT)) g = g.set(NavView.LIGHTTABLE, x, NavAction.NONE)
        val none = TourContext(gestures = g)
        assertNull(none.gestureFor(NavView.LIGHTTABLE, NavAction.LEFT_PANEL))
        // set to nothing: the button is named, no gesture
        assertEquals(TourLine(R.string.tour_open_button), text(TourView.LIGHTTABLE, none, "lt.left").lines[1])
        assertTrue(text(TourView.LIGHTTABLE, none, "lt.left").gestures.isEmpty())
        val changed = TourContext(gestures = g.set(NavView.LIGHTTABLE, NavGesture.TWO_DOWN, NavAction.LEFT_PANEL))
        assertEquals(listOf(NavGesture.TWO_DOWN), text(TourView.LIGHTTABLE, changed, "lt.left").gestures)
        // the right panel's sentence is untouched by that
        assertEquals(listOf(NavGesture.EDGE_RIGHT), text(TourView.LIGHTTABLE, changed, "lt.right").gestures)
        // a wide screen pins the panels: no gesture, no button
        assertEquals(TourLine(R.string.tour_open_pinned), text(TourView.LIGHTTABLE, changed.copy(tablet = true), "lt.left").lines[1])
    }

    @Test
    fun darkroomSentencesFollowTheGesturesAsSet() {
        for (l1 in listOf(false, true)) {
            val d = TourContext(l1Layout = l1)
            // defaults: one finger left is the next photo, a two-finger tap undoes, right across the top bar leaves
            assertEquals(listOf(NavGesture.SWIPE_LEFT, NavGesture.TWO_TAP), text(TourView.DARKROOM, d, "dr.photo").gestures)
            assertEquals(listOf(NavGesture.TOP_RIGHT), text(TourView.DARKROOM, d, "dr.leave").gestures)
            // changed: two fingers up undo
            val g = Gestures().set(NavView.DARKROOM, NavGesture.TWO_TAP, NavAction.NONE).set(NavView.DARKROOM, NavGesture.TWO_UP, NavAction.UNDO)
            assertEquals(listOf(NavGesture.SWIPE_LEFT, NavGesture.TWO_UP), text(TourView.DARKROOM, d.copy(gestures = g), "dr.photo").gestures)
            // nothing set for undo, the next photo or leaving: the buttons are named instead
            var none = Gestures()
            for (x in NavGesture.of(NavView.DARKROOM)) none = none.set(NavView.DARKROOM, x, NavAction.NONE)
            val n = d.copy(gestures = none)
            val photo = text(TourView.DARKROOM, n, "dr.photo")
            assertTrue(photo.gestures.isEmpty())
            assertTrue(photo.resources.toString(), (if (l1) R.string.tour_b_next_l1 else R.string.tour_b_next_panels) in photo.resources)
            assertTrue(photo.resources.toString(), (if (l1) R.string.tour_b_undo_bar else R.string.tour_b_undo_history) in photo.resources)
            val leave = text(TourView.DARKROOM, n, "dr.leave")
            assertTrue(leave.gestures.isEmpty())
            assertEquals(if (l1) R.string.tour_dr_leave_back else R.string.tour_dr_leave_switch, leave.lines[0].res)
        }
    }

    @Test
    fun aTourIsItsOwnKeyOfTheStore() {
        assertEquals(TutorialPart.TOUR_LIGHTTABLE, TourView.LIGHTTABLE.part)
        assertEquals(TutorialPart.TOUR_DARKROOM, TourView.DARKROOM.part)
        // finishing one tour leaves the other due
        val store = TutorialStore(null)
        store.finishSetup(tour = true)
        store.set(TourView.LIGHTTABLE.part, TutorialMark.DONE)
        assertFalse(store.state.value.lighttableTourDue)
        assertTrue(store.state.value.darkroomTourDue)
        store.set(TourView.DARKROOM.part, TutorialMark.SKIPPED)
        assertFalse(store.state.value.darkroomTourDue)
    }
}
