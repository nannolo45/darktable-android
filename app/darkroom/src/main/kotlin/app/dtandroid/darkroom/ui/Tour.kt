// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import android.content.res.Resources
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import app.dtandroid.darkroom.ProvideAppText
import app.dtandroid.darkroom.R
import app.dtandroid.darkroom.TourArg
import app.dtandroid.darkroom.TourContext
import app.dtandroid.darkroom.TourLine
import app.dtandroid.darkroom.TourStop
import app.dtandroid.darkroom.TourView
import app.dtandroid.darkroom.TutorialMark
import app.dtandroid.darkroom.text
import app.dtandroid.darkroom.tourStops
import app.dtandroid.ui.theme.DtTheme
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * Brief P13a part B: the guided tour over the real screens. [TourHost] wraps the screens: while a tour runs it gives
 * them a [TourAnchors] holder (so `Modifier.tourAnchor` records where each explained element is) and draws the
 * overlay over them: the screen dimmed, the element left clear with an outline, and a card with the stop's title and
 * text, "n of N", back, next and "skip the tour". The overlay takes every touch outside the card's buttons. With no
 * tour running nothing is recorded and nothing is drawn.
 */

/** Where the elements a tour points at are, in the root's pixels; only what is on screen now is in [bounds]. */
class TourAnchors {
    val bounds = mutableStateMapOf<String, Rect>()
}

/** The running tour's anchors; null while no tour runs (then [tourAnchor] does nothing at all). */
val LocalTourAnchors = staticCompositionLocalOf<TourAnchors?> { null }

/**
 * Marks the element a tour stop explains ([app.dtandroid.darkroom.TourAnchor] ids). While no tour runs this returns
 * the modifier unchanged: nothing is added to the element, so the screen is laid out and drawn exactly as without it.
 * While one runs, the element's bounds (clipped to what shows) are kept in [LocalTourAnchors]; an element that is
 * scrolled away or leaves the screen is taken out.
 */
@Composable
fun Modifier.tourAnchor(id: String): Modifier {
    val anchors = LocalTourAnchors.current ?: return this
    DisposableEffect(anchors, id) { onDispose { anchors.bounds.remove(id) } }
    return this.onGloballyPositioned { lc ->
        val r = if (lc.isAttached) lc.boundsInRoot() else Rect.Zero
        if (r.width > 0f && r.height > 0f) { if (anchors.bounds[id] != r) anchors.bounds[id] = r }
        else if (anchors.bounds.containsKey(id)) anchors.bounds.remove(id)
    }
}

/**
 * The tour that runs, if any, and the stop it is at. Kept by the app outside the composition so the system's back key
 * can step it ([back]). [TourHost] starts and stops it; ending it ([next] on the last stop, [skip], [back] on the first)
 * tells [onEnd], which writes the tutorial's store.
 */
class TourState {
    var view by mutableStateOf<TourView?>(null)
        private set
    var index by mutableStateOf(0)
        private set

    /** how many stops show now (the overlay sets it): stops whose element is not on screen are left out */
    internal var shown = 0
    internal var onEnd: ((TourView, TutorialMark) -> Unit)? = null

    val running: Boolean get() = view != null

    internal fun start(v: TourView) { if (view != v) { view = v; index = 0; shown = 0 } }

    /** The tour goes away without being finished or skipped (its screen was left): it starts again from its first stop. */
    fun stop() { view = null; index = 0; shown = 0 }

    fun next() { if (index >= shown - 1) end(TutorialMark.DONE) else index++ }

    fun previous() { if (index > 0) index-- }

    fun skip() = end(TutorialMark.SKIPPED)

    /**
     * The system's back key: one stop back, on the first stop the tour is skipped. False when no tour shows (back then
     * does what it does without a tour).
     */
    fun back(): Boolean {
        if (view == null || shown == 0) return false
        if (index > 0) index-- else end(TutorialMark.SKIPPED)
        return true
    }

    private fun end(mark: TutorialMark) {
        val v = view ?: return
        stop()
        onEnd?.invoke(v, mark)
    }
}

/**
 * The screens ([content]) with the tour over them. [view]: the tour that is due on the screen shown now (null: none);
 * it starts once [canStart] holds (nothing is open over the screen) and then runs until it is finished or skipped
 * ([onEnd]) or its screen is left. [context] is what the stops depend on; its `tablet` is set here from the window's
 * size by the screens' own rules (the lighttable's wide layout, the darkroom's tablet layout).
 */
@Composable
fun TourHost(
    state: TourState,
    view: TourView?,
    canStart: Boolean,
    context: TourContext,
    onEnd: (TourView, TutorialMark) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    SideEffect { state.onEnd = onEnd }
    LaunchedEffect(view, canStart) {
        if (state.view != null && state.view != view) state.stop()
        if (view != null && canStart) state.start(view)
    }
    val anchors = remember { TourAnchors() }
    val active = state.view
    // the room the screens lay themselves out in (inside the system bars), to pick their layout as they do
    var room by remember { mutableStateOf(IntSize.Zero) }
    Box(modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalTourAnchors provides (if (active != null) anchors else null)) { content() }
        if (active != null) {
            ProvideAppText()
            Box(Modifier.matchParentSize().windowInsetsPadding(WindowInsets.safeDrawing).onSizeChanged { room = it })
            if (room != IntSize.Zero) {
                val z = DtTheme.sizes
                val tablet = with(LocalDensity.current) {
                    when (active) {
                        TourView.LIGHTTABLE -> room.width.toDp() >= z.wideLayout
                        TourView.DARKROOM -> room.width.toDp() >= z.tabletMinWidth && room.height.toDp() >= z.tabletMinHeight
                    }
                }
                val ctx = context.copy(tablet = tablet)
                val stops = remember(active, ctx) { tourStops(active, ctx) }
                TourOverlay(state, stops, ctx, anchors)
            }
        }
    }
}

/** The stops of [stops] that show now: their element is on screen, or they are shown without one. */
internal fun stopsShown(stops: List<TourStop>, anchors: Set<String>): List<TourStop> = stops.filter { it.floating || it.anchor in anchors }

@Composable
private fun BoxScope.TourOverlay(state: TourState, stops: List<TourStop>, ctx: TourContext, anchors: TourAnchors) {
    val shown = stopsShown(stops, anchors.bounds.keys)
    SideEffect { state.shown = shown.size }
    // nothing to point at (the screen is not laid out yet): nothing is drawn and no touch is taken
    if (shown.isEmpty()) return
    val i = state.index.coerceIn(0, shown.lastIndex)
    val stop = shown[i]
    val inRoot = anchors.bounds[stop.anchor]
    val c = DtTheme.colors
    val z = DtTheme.sizes
    val density = LocalDensity.current
    var origin by remember { mutableStateOf(Offset.Zero) }
    var area by remember { mutableStateOf(Size.Zero) }
    val target = inRoot?.translate(-origin.x, -origin.y)
    // the dimmed screen with the element left clear; it takes every touch, so nothing under the tour is tapped
    Box(
        Modifier.matchParentSize()
            .onGloballyPositioned { origin = it.positionInRoot(); area = Size(it.size.width.toFloat(), it.size.height.toFloat()) }
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } }
            .drawBehind {
                val t = target
                if (t == null) drawRect(c.scrim)
                else {
                    drawRect(c.scrim, Offset.Zero, Size(size.width, t.top.coerceAtLeast(0f)))
                    drawRect(c.scrim, Offset(0f, t.bottom), Size(size.width, (size.height - t.bottom).coerceAtLeast(0f)))
                    drawRect(c.scrim, Offset(0f, t.top), Size(t.left.coerceAtLeast(0f), t.height))
                    drawRect(c.scrim, Offset(t.right, t.top), Size((size.width - t.right).coerceAtLeast(0f), t.height))
                }
            }
            .semantics { contentDescription = "tour of the ${if (state.view == TourView.DARKROOM) "darkroom" else "lighttable"}" },
    )
    // brief P13b-2: the outline pulses gently so the eye finds it (motion off: it stays)
    val pulse = if (LocalTutorialMotion.current) rememberInfiniteTransition(label = "tour highlight")
        .animateFloat(1f, PULSE_LOW, infiniteRepeatable(tween(PULSE_MS), RepeatMode.Reverse), label = "pulse")
        else rememberUpdatedState(1f)
    if (target != null) Box(
        Modifier.offset { IntOffset(target.left.roundToInt(), target.top.roundToInt()) }
            .size(with(density) { target.width.toDp() }, with(density) { target.height.toDp() })
            .graphicsLayer { alpha = pulse.value }
            .border(z.selectRim, c.accent, RoundedCornerShape(z.radiusControl))
            .semantics { contentDescription = "tour highlight ${stop.anchor}" },
    )
    // brief P13b-2: the stop's gesture shown on the real screen over its element (the same context as its sentence),
    // never ending under the card
    var cardRect by remember { mutableStateOf<Rect?>(null) }
    val cue = remember(stop, ctx) { stop.cue(ctx) }
    if (cue != null && target != null) {
        val progress = pictureProgress(null, true)
        val finger = with(density) { z.touch.toPx() }
        val distance = with(density) { (z.gestureSwipe * CUE_SWIPE).toPx() }
        val inset = with(density) { z.edgeSwipeInset.toPx() }
        val bar = with(density) { z.bottomTabs.toPx() }
        FingerMark(cue, {
            if (area == Size.Zero) null
            else clearOfCard(cuePath(cue, target, area, finger, distance, inset, bar), cardRect?.translate(-origin.x, -origin.y), target, area, finger)
        }, progress, z.touch,
            description = "tour cue ${cue.kind.name.lowercase()} ${cue.dir.name.lowercase()}")
    }
    // the card, inside the system bars: below or above the element, else beside it
    var cardOrigin by remember { mutableStateOf(Offset.Zero) }
    val cardTarget = inRoot?.translate(-cardOrigin.x, -cardOrigin.y)
    val margin = with(density) { DtTheme.space.page.roundToPx() }
    val gap = with(density) { DtTheme.space.s2.roundToPx() }
    val widest = with(density) { z.drawerWidth.roundToPx() }
    Layout(
        content = { Box(Modifier.onGloballyPositioned { cardRect = it.boundsInRoot() }) { TourCard(stop, ctx, i + 1, shown.size, state) } },
        modifier = Modifier.matchParentSize().windowInsetsPadding(WindowInsets.safeDrawing).onGloballyPositioned { cardOrigin = it.positionInRoot() },
    ) { measurables, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val card = measurables.first().measure(Constraints(maxWidth = max(0, minOf(widest, w - 2 * margin)), maxHeight = max(0, h - 2 * margin)))
        val at = tourCardPlace(IntSize(w, h), IntSize(card.width, card.height), cardTarget, margin, gap)
        layout(w, h) { card.place(at.x, at.y) }
    }
}

/**
 * Where the card goes in [area] for an element at [target] (null: no element, the card sits in the middle): below the
 * element when it fits there, else above, else to its right, else to its left, always [gap] away from it and [margin]
 * inside the area, so it never covers the element. Only when no side has the room (the element fills the screen) the
 * card goes to the bottom or top edge, whichever side of the element is larger, and overlaps it.
 */
fun tourCardPlace(area: IntSize, card: IntSize, target: Rect?, margin: Int, gap: Int): IntOffset {
    fun x(centre: Float) = (centre - card.width / 2f).roundToInt().coerceIn(margin, max(margin, area.width - card.width - margin))
    fun y(centre: Float) = (centre - card.height / 2f).roundToInt().coerceIn(margin, max(margin, area.height - card.height - margin))
    if (target == null) return IntOffset(x(area.width / 2f), y(area.height / 2f))
    val below = area.height - target.bottom
    val above = target.top
    val right = area.width - target.right
    val left = target.left
    val needH = card.height + gap + margin
    val needW = card.width + gap + margin
    return when {
        below >= needH -> IntOffset(x(target.center.x), (target.bottom + gap).roundToInt())
        above >= needH -> IntOffset(x(target.center.x), (target.top - gap - card.height).roundToInt())
        right >= needW -> IntOffset((target.right + gap).roundToInt(), y(target.center.y))
        left >= needW -> IntOffset((target.left - gap - card.width).roundToInt(), y(target.center.y))
        below >= above -> IntOffset(x(target.center.x), max(margin, area.height - card.height - margin))
        else -> IntOffset(x(target.center.x), margin)
    }
}

/** A line of a stop's text in the language of [r]. */
fun TourLine.resolve(r: Resources): String {
    if (args.isEmpty()) return r.getString(res)
    val words = args.map { a ->
        when (a) {
            is TourArg.Line -> a.line.resolve(r)
            is TourArg.Gesture -> a.gesture.text()
            is TourArg.LongPress -> a.action.text()
            is TourArg.Settings -> a.category.text()
            is TourArg.Tabs -> a.tabs.joinToString(", ") { it.label }
        }
    }
    return r.getString(res, *words.toTypedArray())
}

@Composable
private fun TourCard(stop: TourStop, ctx: TourContext, number: Int, count: Int, state: TourState) {
    val c = DtTheme.colors
    val sp = DtTheme.space
    val shape = RoundedCornerShape(DtTheme.sizes.radiusControl)
    val r = LocalContext.current.resources
    val body = remember(stop, ctx) { stop.body(ctx) }
    Column(
        Modifier.clip(shape).background(c.panel).border(DtTheme.sizes.border, c.border, shape)
            .padding(start = sp.s3, end = sp.s3, top = sp.s1, bottom = sp.s2)
            .semantics { contentDescription = "tour stop ${stop.id}" },
        verticalArrangement = Arrangement.spacedBy(sp.s1),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            DtText(stringResource(R.string.tour_count, number, count), DtTheme.type.small, c.textMuted,
                Modifier.weight(1f).semantics { contentDescription = "tour count $number of $count" })
            DtTextButton(stringResource(R.string.setup_skip_tour), { state.skip() }, compact = true)
        }
        DtText(stringResource(stop.title), DtTheme.type.title, c.textStrong, maxLines = TITLE_LINES)
        for (line in body.lines) DtText(line.resolve(r), DtTheme.type.label, c.text, maxLines = BODY_LINES)
        Row(Modifier.fillMaxWidth().padding(top = sp.s1), verticalAlignment = Alignment.CenterVertically) {
            if (number > 1) DtTextButton(stringResource(R.string.firstrun_back), { state.previous() })
            Spacer(Modifier.weight(1f))
            DtTextButton(stringResource(if (number == count) R.string.tour_finish else R.string.firstrun_next), { state.next() }, selected = true)
        }
    }
}

/** brief P13b-2: the highlight's pulse (its outline's lowest opacity, one way's time) and how far a cue's swipe goes, in swipes */
private const val PULSE_LOW = 0.45f
private const val PULSE_MS = 900
private const val CUE_SWIPE = 1.5f

/** how far a title and one line of a stop may wrap on a narrow phone before they are cut */
private const val TITLE_LINES = 2
private const val BODY_LINES = 6
