// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui.l1

import androidx.compose.foundation.background
import app.dtandroid.darkroom.ui.l1Shown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import app.dtandroid.darkroom.TourAnchor
import app.dtandroid.darkroom.ui.tourAnchor
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.DarkroomState
import app.dtandroid.darkroom.HostAction
import app.dtandroid.darkroom.InstanceKey
import app.dtandroid.darkroom.L1Divider
import app.dtandroid.darkroom.L1Prefs
import app.dtandroid.darkroom.L1Tab
import app.dtandroid.darkroom.L1Stop
import app.dtandroid.darkroom.ui.CropRotationRow
import app.dtandroid.darkroom.ui.Filmstrip
import app.dtandroid.darkroom.ui.ImportFiles
import app.dtandroid.darkroom.ui.InfoLine
import app.dtandroid.darkroom.ui.pickerLine
import app.dtandroid.darkroom.ui.LastEditLine
import app.dtandroid.darkroom.ui.LocalSliderDrag
import app.dtandroid.darkroom.ui.Notices
import app.dtandroid.darkroom.ui.PhotoView
import app.dtandroid.darkroom.ui.SliderDragWatch
import app.dtandroid.darkroom.ui.dragFade
import app.dtandroid.darkroom.ui.darkroomTopSwipe
import app.dtandroid.ui.theme.DtTheme

/**
 * Brief PUI3a: the darkroom's phone layout in the `l1` skin. Upright: the photo on top with a top bar floating over
 * it, then one panel, then the sections row (while `modules` is chosen) and the tools row. Sideways: the photo on
 * the left, then the panel, the sections column and the tools column. Everything inside is the darkroom's existing
 * content (module rows and controls, quick access panel, styles, masks tab, history), driven by the same controller.
 * While a slider is dragged everything but that slider fades and a pill names it.
 */
@Composable
fun L1Darkroom(
    controller: DarkroomController,
    s: DarkroomState,
    live: Map<Pair<InstanceKey, Int>, Double>,
    onBack: () -> Unit,
    actions: List<HostAction>,
    importFiles: ImportFiles?,
    sideways: Boolean,
) {
    val watch = remember { SliderDragWatch() }
    val ms by controller.masks.state.collectAsState()
    val draw = ms.draw
    CompositionLocalProvider(LocalSliderDrag provides watch) {
        val chrome = L1Model.chrome(s, draw != null, watch.drag)
        val fade = dragFade() ?: 1f
        val prefs = controller.l1Shown()
        val page by controller.l1.page.collectAsState()
        val content = L1Model.content(s, page)
        val chosen = L1Model.selectedTab(s, page, prefs.bar)
        val fromMore = L1Model.fromMore(s, page, prefs.bar)
        // the app's export, when the host offers one, gets the top bar's export button
        val export = actions.firstOrNull { it.label.startsWith("export") }
        val panel: @Composable (Modifier) -> Unit = { m -> L1Panel(controller, s, live, ms, content, fromMore, importFiles, fade, m) }
        val full by controller.l1.fullPhoto.collectAsState()
        val ps by controller.l1Styles.state.collectAsState()
        val previewing = ps.previewing
        // brief P8b item 4: back (top bar) ends a style preview first, as system back does
        val back = { if (!controller.l1Styles.cancelIfPreviewing()) onBack() }
        if (previewing != null) {
            // brief P8b item 4: a style shown on the photo: the photo and the bar cancel · append · apply, nothing else
            Column(Modifier.fillMaxSize().background(DtTheme.colors.photoBackground)) {
                L1PhotoArea(controller, s, chrome, fade, back, export, Modifier.weight(1f).fillMaxWidth())
                L1StyleBar(controller, previewing, ps.busy, Modifier.fillMaxWidth())
            }
        } else if (full != null) {
            // brief P8b: full photo: no panel, rows, filmstrip nor top bar; a tap on the photo or back returns
            // The tap is watched around the photo without taking the touch from it (zoom, pan and the double tap stay
            // the photo's): a single short touch that does not move, not followed by a second one, returns. (p2b: the
            // photo's own tap detector did not report the tap on the emulator.)
            val tapScope = rememberCoroutineScope()
            val downs = remember { intArrayOf(0) }
            Box(Modifier.fillMaxSize().background(DtTheme.colors.photoBackground).pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    downs[0]++
                    controller.l1.fullPhotoTouches++
                    var other = false
                    var upTime = down.uptimeMillis
                    // until every finger is up (events without this finger, as the photo's own loop takes them)
                    do {
                        val ev = awaitPointerEvent()
                        upTime = ev.changes.maxOf { it.uptimeMillis }
                        if (ev.changes.any { it.id != down.id && it.pressed }) other = true
                        ev.changes.firstOrNull { it.id == down.id }?.let { ch ->
                            if ((ch.position - down.position).getDistance() > viewConfiguration.touchSlop) other = true
                        }
                    } while (ev.changes.any { it.pressed })
                    if (other || upTime - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis) return@awaitEachGesture
                    controller.l1.fullPhotoTaps++
                    // a second touch within the double-tap time is the photo's double tap: then nothing here
                    val n = downs[0]
                    val wait = viewConfiguration.doubleTapTimeoutMillis
                    tapScope.launch { delay(wait); if (downs[0] == n) controller.l1.back() }
                }
            }) {
                PhotoView(controller, s, DtTheme.space.none, twoFingerUndo = true, Modifier.fillMaxSize(), surround = DtTheme.colors.photoBackground)
            }
        } else if (sideways) {
            Row(Modifier.fillMaxSize().background(DtTheme.colors.photoBackground)) {
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    L1PhotoArea(controller, s, chrome, fade, back, export, Modifier.weight(1f).fillMaxWidth())
                    UnderPhoto(controller, s, s.filmstrip)
                    LastEditLine(s)
                }
                panel(Modifier.width(DtTheme.l1.panelWidth).fillMaxHeight())
                if (chrome.rows) {
                    if (L1Model.sectionsShown(content, prefs)) L1Sections(controller, s, vertical = true, fade = fade)
                    L1Tabs(controller, s, prefs, chosen, vertical = true, fade = fade)
                }
            }
        } else {
            UprightL1(controller, s, chrome, fade, content, chosen, prefs, back, export, panel)
        }
    }
}

/**
 * Brief P8b item 1: upright, the photo, the handle row and the panel share the height above the bottom rows; the
 * handle's stop sets the panel's height ([L1Divider]). While the handle is dragged the photo is only re-fitted
 * ([DarkroomController.setPanelDrag]); the stop is remembered on release.
 */
@Composable
private fun UprightL1(controller: DarkroomController, s: DarkroomState, chrome: L1Chrome, fade: Float, content: L1Content, chosen: L1Tab,
                      prefs: L1Prefs, onBack: () -> Unit, export: HostAction?, panel: @Composable (Modifier) -> Unit) {
    val l1 = DtTheme.l1
    val tab = L1Model.stopKey(chosen)
    val stop = prefs.stopFor(tab)
    BoxWithConstraints(Modifier.fillMaxSize().background(DtTheme.colors.photoBackground)) {
        val density = LocalDensity.current
        fun px(d: Dp): Float = with(density) { d.toPx() }
        val rows = if (chrome.rows) px(l1.toolsRow) + (if (L1Model.sectionsShown(content, prefs)) px(l1.sectionsRow) else 0f) else 0f
        val room = (px(maxHeight) - rows - px(l1.handleRow)).coerceAtLeast(0f)
        val h = L1Divider.heights(room, px(DtTheme.sizes.touch), px(l1.panelMaxHeight), l1.toolsShare, px(l1.photoStrip))
        val hysteresis = px(l1.snapHysteresis)
        val pull = px(l1.fullPhotoPull)
        // the finger's panel height while the handle is dragged (not clamped: below 0 when pulled under "photo")
        var drag by remember { mutableStateOf<Float?>(null) }
        val panelPx = drag?.let { L1Divider.shown(it, h) } ?: h[stop]
        val strip = s.filmstrip && L1Divider.filmstripFits(room, panelPx, px(l1.filmstripRoom))
        val snapping = drag?.let { if (it <= h.photo - pull) L1Stop.FULL_PHOTO else L1Divider.nearest(it, h) }
        Column(Modifier.fillMaxSize()) {
            L1PhotoArea(controller, s, chrome, fade, onBack, export, Modifier.weight(1f).fillMaxWidth())
            UnderPhoto(controller, s, strip)
            L1Handle(
                title = content.label, status = s.lastEdit, stop = stop, snapping = snapping, fade = fade,
                onDragStart = { controller.setPanelDrag(true); drag = h[stop] },
                onDrag = { dy -> drag = (drag ?: h[stop]) - dy },
                onDragEnd = {
                    drag?.let { controller.l1.setStop(tab, L1Divider.snap(stop, it, h, hysteresis, pull)) }
                    drag = null
                    controller.setPanelDrag(false)
                },
                onStop = { controller.l1.setStop(tab, it) },
                modifier = Modifier.tourAnchor(TourAnchor.DR_SPLIT),
            )
            if (panelPx > 0f) panel(Modifier.fillMaxWidth().height(with(density) { panelPx.toDp() }))
            if (chrome.rows) {
                if (L1Model.sectionsShown(content, prefs)) L1Sections(controller, s, vertical = false, fade = fade)
                L1Tabs(controller, s, prefs, chosen, vertical = false, fade = fade)
            }
        }
    }
}

/**
 * What the other phone layout shows under the photo: the filmstrip ([strip]: brief P8b, only while the photo has room
 * for it), notices, crop's rotation, the picked values. The last edit's line is in the handle row (upright).
 */
@Composable
private fun UnderPhoto(controller: DarkroomController, s: DarkroomState, strip: Boolean) {
    if (strip) Filmstrip(controller, s, DtTheme.sizes.filmstripPhone, DtTheme.sizes.thumbPhoneWidth, DtTheme.sizes.thumbPhoneHeight, centered = false)
    Notices(s)
    // brief P3a deliverable 4: rotation and straighten while the crop tool is open
    CropRotationRow(controller, s)
    // the crop size or the picked values while those tools are open
    if (s.cropTool != null || pickerLine(s, controller.showPickedValues)) InfoLine(s, controller.showPickedValues)
}

/** The photo, fitted on black, the top bar over it, and the pill while a slider is dragged. */
@Composable
private fun L1PhotoArea(controller: DarkroomController, s: DarkroomState, chrome: L1Chrome, fade: Float, onBack: () -> Unit, export: HostAction?,
                        modifier: Modifier) {
    Box(modifier.tourAnchor(TourAnchor.DR_PHOTO)) {
        PhotoView(controller, s, DtTheme.space.none, twoFingerUndo = true, Modifier.fillMaxSize(), surround = DtTheme.colors.photoBackground)
        L1TopBar(controller, s, fade, onBack, export, Modifier.align(Alignment.TopCenter).darkroomTopSwipe(controller))
        chrome.pill?.let { L1Pill(it, Modifier.align(Alignment.TopCenter)) }
    }
}
