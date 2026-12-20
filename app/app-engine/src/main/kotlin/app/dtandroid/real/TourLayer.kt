// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.dtandroid.darkroom.AppPrefs
import app.dtandroid.darkroom.EditMark
import app.dtandroid.darkroom.TourContext
import app.dtandroid.darkroom.TourEvent
import app.dtandroid.darkroom.TourView
import app.dtandroid.darkroom.TutorialMark
import app.dtandroid.darkroom.TutorialStore
import app.dtandroid.darkroom.exportEnded
import app.dtandroid.darkroom.styleJobEnded
import app.dtandroid.darkroom.ui.LocalTutorialMotion
import app.dtandroid.darkroom.ui.TourHost
import app.dtandroid.darkroom.ui.TourSample
import app.dtandroid.darkroom.ui.TourState
import app.dtandroid.darkroom.ui.WalkClosing
import app.dtandroid.darkroom.ui.rememberSystemMotion
import app.dtandroid.ui.theme.DtTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Brief P13a part B: the guided tours over the app's screens ([content]). The lighttable's tour is due when the setup
 * was gone through, `tour_lighttable` is not in the tutorial's store and the lighttable is shown; the darkroom's when
 * `tour_darkroom` is not in it and the darkroom is shown with a photo loaded. A tour starts when nothing is open over
 * its screen (a panel, the full-screen preview, a menu, a drawing); finishing or skipping it writes its key.
 *
 * Brief P13c-2: after the setup's "show me around" the two tours are one walk ([app.dtandroid.darkroom.Tutorial.walking]):
 * they end with action stops that wait for what the app reports here ([TourEvent]: from the screen shown, the library,
 * the darkroom's history, the export and style jobs), a tour left in the middle starts again at the stop it was left at,
 * "skip the tour" ends the whole walk, and once both tours ended the closing card shows over the lighttable. The same
 * events tick the first steps card.
 */
@Composable
fun TourLayer(vm: AppViewModel, screen: Screen, ready: Boolean, content: @Composable BoxScope.() -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { FirstRun.store(context) }
    val tutorial by store.state.collectAsState()
    val prefs by AppHost.settings.values.collectAsState()
    if (ready) WalkEvents(vm.tour, store, screen)
    val view = when {
        !ready -> null
        screen == Screen.GRID && tutorial.lighttableTourDue -> TourView.LIGHTTABLE
        screen == Screen.DARKROOM && tutorial.darkroomTourDue -> TourView.DARKROOM
        else -> null
    }
    // the stores below are read only while a tour is due (the darkroom's exist once the engine is ready)
    val (tour, canStart) = when (view) {
        TourView.LIGHTTABLE -> lighttableTour(prefs)
        TourView.DARKROOM -> darkroomTour(vm, prefs)
        null -> TourContext() to false
    }
    val walking = tutorial.walking
    val sampleState by WalkSample.state.collectAsState()
    val sample = if (walking && view == TourView.LIGHTTABLE) TourSample(sampleState.busy, sampleState.error) { WalkSample.fetch() } else null
    // the closing card: both tours of the walk ended, the lighttable shows with nothing open over it
    val closing = ready && screen == Screen.GRID && tutorial.closingDue && !vm.tour.running
    // brief P13b-2: the cues move unless the system's "remove animations" is on
    CompositionLocalProvider(LocalTutorialMotion provides rememberSystemMotion()) {
        TourHost(vm.tour, view, canStart, tour.copy(walk = walking),
            onEnd = { v, mark -> if (mark == TutorialMark.SKIPPED && store.state.value.walking) store.skipWalk() else store.set(v.part, mark) },
            resumeAt = { v -> store.state.value.at[v] },
            onAt = { v, id -> store.at(v, id) },
            sample = sample,
        ) {
            content()
            if (closing) WalkClosing { store.endWalk() }
        }
    }
}

/**
 * Brief P13c-2: what the walk and the first steps card wait for, reported as it happens: the running tour advances when
 * its stop waits for it, else the store moves a waiting tour's saved stop on and ticks the first steps.
 */
@Composable
private fun WalkEvents(tour: TourState, store: TutorialStore, screen: Screen) {
    val fire: (TourEvent) -> Unit = { e -> val consumed = tour.report(e); store.event(e, advance = !consumed) }
    LaunchedEffect(screen) {
        when (screen) {
            Screen.GRID -> fire(TourEvent.LIGHTTABLE_SHOWN)
            Screen.DARKROOM -> fire(TourEvent.DARKROOM_OPENED)
            else -> {}
        }
    }
    val lib by AppLibrary.state.collectAsState()
    val hasPhotos = lib.images.isNotEmpty()
    LaunchedEffect(hasPhotos) { if (hasPhotos) fire(TourEvent.PHOTOS_PRESENT) }
    val controller = AppHost.controller
    // the darkroom's edits, undo and "show original", on the same photo
    LaunchedEffect(controller) {
        var last: EditMark? = null
        controller.state.map { s ->
            EditMark(s.current?.let { "${it.rawPath}|${it.xmpPath}" }, s.loading || s.info == null, s.history.end, s.history.items.size,
                s.undo.canUndo, s.undo.canRedo, s.before)
        }.distinctUntilChanged().collect { m ->
            for (e in m.eventsSince(last)) fire(e)
            last = m
        }
    }
    // an export that wrote at least one picture (the darkroom's, also when started from the lighttable)
    LaunchedEffect(controller) {
        var last = controller.exports.job.value
        controller.exports.job.collect { j -> if (exportEnded(last, j)) fire(TourEvent.EXPORTED); last = j }
    }
    // a style applied to the open photo, or a lighttable style job that ended
    LaunchedEffect(controller) {
        var last = controller.stylesPresets.state.value.applied
        controller.stylesPresets.state.map { it.applied }.distinctUntilChanged().collect { n -> if (n > last) fire(TourEvent.STYLE_APPLIED); last = n }
    }
    LaunchedEffect(controller) {
        var last = controller.lighttableBatch.job.value
        controller.lighttableBatch.job.collect { j -> if (styleJobEnded(last, j)) fire(TourEvent.STYLE_APPLIED); last = j }
    }
}

/** The lighttable's tour: what its stops depend on, and whether it may start (no panel, preview or tag page is open). */
@Composable
private fun lighttableTour(prefs: AppPrefs): Pair<TourContext, Boolean> {
    val lib by AppLibrary.state.collectAsState()
    val st by AppHost.lighttable.state.collectAsState()
    val bridge by Lpl.host.enabled.collectAsState()
    val lpl by Lpl.host.status.collectAsState()
    val tags by AppTags.state.collectAsState()
    val ctx = TourContext(
        gestures = prefs.gestures, longPress = prefs.longPress,
        // the left panel's LightPhotoLibrary module shows while the bridge is on and a server is set up
        lplBridge = bridge && lpl.line != null,
        hasPhotos = lib.images.isNotEmpty(),
        customSort = st.sort.isCustom,
    )
    return ctx to (!st.leftOpen && !st.rightOpen && st.preview == null && !tags.open)
}

/** The darkroom's tour: the layout's choices, and whether it may start (a photo is loaded and nothing is open over it). */
@Composable
private fun darkroomTour(vm: AppViewModel, prefs: AppPrefs): Pair<TourContext, Boolean> {
    val s by vm.controller.state.collectAsState()
    val l1 by vm.controller.l1.prefs.collectAsState()
    val full by vm.controller.l1.fullPhoto.collectAsState()
    val masks by vm.controller.masks.state.collectAsState()
    val styles by vm.controller.l1Styles.state.collectAsState()
    val tags by AppTags.state.collectAsState()
    val ctx = TourContext(
        l1Layout = DtTheme.l1.layout, groups = l1.groupsPlacement, modulesView = l1.modulesView, simplified = l1.simplified, bar = l1.bar,
        gestures = prefs.gestures, longPress = prefs.longPress,
    )
    val clear = s.info != null && s.overlay == null && !s.layoutEditor && !s.simpleLayoutEditor && masks.draw == null && full == null && styles.previewing == null && !tags.open
    return ctx to clear
}
