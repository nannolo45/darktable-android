// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.dtandroid.darkroom.AppPrefs
import app.dtandroid.darkroom.TourContext
import app.dtandroid.darkroom.TourView
import app.dtandroid.darkroom.ui.TourHost
import app.dtandroid.ui.theme.DtTheme

/**
 * Brief P13a part B: the guided tours over the app's screens ([content]). The lighttable's tour is due when the setup
 * was gone through, `tour_lighttable` is not in the tutorial's store and the lighttable is shown; the darkroom's when
 * `tour_darkroom` is not in it and the darkroom is shown with a photo loaded. A tour starts when nothing is open over
 * its screen (a panel, the full-screen preview, a menu, a drawing); finishing or skipping it writes its key, so a tour
 * the app was left in the middle of starts again from its first stop.
 */
@Composable
fun TourLayer(vm: AppViewModel, screen: Screen, ready: Boolean, content: @Composable BoxScope.() -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { FirstRun.store(context) }
    val tutorial by store.state.collectAsState()
    val prefs by AppHost.settings.values.collectAsState()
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
    // brief P13b-2: the cues move unless the system's "remove animations" is on
    androidx.compose.runtime.CompositionLocalProvider(app.dtandroid.darkroom.ui.LocalTutorialMotion provides app.dtandroid.darkroom.ui.rememberSystemMotion()) {
        TourHost(vm.tour, view, canStart, tour, onEnd = { v, mark -> store.set(v.part, mark) }, content = content)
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
