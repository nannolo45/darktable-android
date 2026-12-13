// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.dtandroid.library.CollectionKind
import app.dtandroid.library.CollectionRule
import app.dtandroid.library.ModuleOrders
import app.dtandroid.library.NumberQuery
import app.dtandroid.library.NumberRules
import app.dtandroid.library.Sort
import app.dtandroid.schema.Dt10n
import app.dtandroid.ui.theme.DtTheme
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Brief X3: desktop's range widgets (collection filters: aperture, exposure, focal length, ISO, exposure bias, dates; the
 * collections module's range text) as a two-thumb slider. Desktop drags across a histogram strip of the values; the phone
 * keeps the histogram (the bars behind the slider, one per value present in the library) and takes the ends with two
 * thumbs, a touch size apart from each other at least.
 */

/** one stop of a range slider: a value present in the library, as the rule text writes it, with its photo count */
data class RangeStop(val text: String, val count: Int)

/**
 * The stops of a numeric or date property: [stops] in order; [text] the rule text for stops [lo]..[hi] (desktop's
 * `[a;b]`, one value alone, "" for every stop: no restriction); [indices] the stops a rule text covers (all when none).
 */
class RangeModel(val kind: CollectionKind, val stops: List<RangeStop>) {
    private val last get() = stops.size - 1

    fun text(lo: Int, hi: Int): String {
        if (stops.isEmpty() || (lo <= 0 && hi >= last)) return ""
        val a = stops[lo.coerceIn(0, last)].text; val b = stops[hi.coerceIn(0, last)].text
        return if (a == b) a else "[$a;$b]"
    }

    fun indices(value: String): Pair<Int, Int> {
        if (stops.isEmpty()) return 0 to 0
        if (value.isBlank()) return 0 to last
        val hit = stops.indices.filter { i -> covers(kind, value, stops[i].text) }
        return if (hit.isEmpty()) 0 to last else hit.first() to hit.last()
    }

    companion object {
        /** does the rule text [value] take the stop written [stop]? */
        private fun covers(kind: CollectionKind, value: String, stop: String): Boolean = when {
            kind.isDate -> app.dtandroid.library.DateQuery.parse(value)?.matches("$stop 12:00:00") == true
            else -> NumberQuery.parse(stop).let { s -> (s as? NumberQuery.Exact)?.n }?.let { n ->
                NumberQuery.parse(value)?.let { NumberRules.matches(kind, it, n) } } == true
        }

        /** the model of [kind] from the lighttable's numbers (numeric properties) or values (dates, by day) */
        fun of(kind: CollectionKind, ui: LighttableUi): RangeModel = RangeModel(kind, when {
            kind.isNumber -> ui.numbers[kind].orEmpty().map { (v, n) -> RangeStop(NumberRules.text(kind, v), n) }
            kind.isDate -> ui.values[kind].orEmpty().filter { it.first.length >= 10 }.groupBy { it.first.take(10) }.toSortedMap()
                .map { (d, l) -> RangeStop(d, l.sumOf { it.second }) }
            else -> emptyList()
        })
    }
}

/** how a stop reads under the slider: `f/2.8`, `1/250 s`, `50 mm`, `-0.70 EV`, a date as it is */
internal fun stopWords(kind: CollectionKind, text: String): String = when (kind) {
    CollectionKind.APERTURE -> "f/$text"
    CollectionKind.EXPOSURE -> if (text.endsWith("\"")) text.dropLast(1) + " s" else "$text s"
    CollectionKind.FOCAL_LENGTH -> "$text mm"
    CollectionKind.EXPOSURE_BIAS -> "$text EV"
    else -> text
}

/**
 * Brief X3: the two-thumb range slider over [stops] with their count histogram behind; a drag moves the nearer thumb (a tap
 * moves it there), the change is given when the finger lifts. One stop: its value alone, no slider.
 */
@Composable
internal fun RangeSlider(kind: CollectionKind, stops: List<RangeStop>, lo: Int, hi: Int, description: String, onChange: (Int, Int) -> Unit) {
    val c = DtTheme.colors
    val n = stops.size
    // the ends while a finger drags (null: as given); the gesture reads the given ends through loNow / hiNow
    var drag by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val loNow by rememberUpdatedState(lo)
    val hiNow by rememberUpdatedState(hi)
    val a = (drag?.first ?: lo).coerceIn(0, maxOf(0, n - 1))
    val b = (drag?.second ?: hi).coerceIn(a, maxOf(0, n - 1))
    val change by rememberUpdatedState(onChange)
    val words = if (n == 0) Dt10n.tr("none") else if (a == b) stopWords(kind, stops[a].text) else "${stopWords(kind, stops[a].text)} – ${stopWords(kind, stops[b].text)}"
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = "$description range $words" }) {
        if (n > 1) {
            val most = stops.maxOf { it.count }.coerceAtLeast(1)
            // the histogram: one bar per value, the chosen ones in the accent
            Row(Modifier.fillMaxWidth().height(DtTheme.sizes.ratingCell), verticalAlignment = Alignment.Bottom) {
                for ((i, s) in stops.withIndex()) Box(Modifier.weight(1f).fillMaxHeight(s.count.toFloat() / most)
                    .background(if (i in a..b) c.sliderFill else c.sliderTrack))
            }
            BoxWithConstraints(Modifier.fillMaxWidth().height(DtTheme.sizes.touch).semantics { contentDescription = "$description slider" }.pointerInput(n) {
                fun at(x: Float) = (x / size.width * n).toInt().coerceIn(0, n - 1)
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val p = at(down.position.x)
                    val cur = drag ?: (loNow.coerceIn(0, n - 1) to hiNow.coerceIn(loNow.coerceIn(0, n - 1), n - 1))
                    // the nearer thumb; between equal thumbs the side the finger is on
                    val moveLow = kotlin.math.abs(p - cur.first) < kotlin.math.abs(p - cur.second) || (cur.first == cur.second && p < cur.first)
                    fun set(i: Int) {
                        val (l, h) = drag ?: cur
                        drag = if (moveLow) minOf(i, h) to h else l to maxOf(i, l)
                    }
                    set(p)
                    down.consume()
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        set(at(ch.position.x))
                        ch.consume()
                    }
                    val (l, h) = drag ?: cur
                    drag = null
                    change(l, h)
                }
            }) {
                val step = maxWidth / n
                val thumb = DtTheme.sizes.icon
                Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(DtTheme.sizes.sliderTrack).background(c.sliderTrack))
                Box(Modifier.align(Alignment.CenterStart).offset(x = step * (a + 0.5f)).width(step * (b - a)).height(DtTheme.sizes.sliderTrack)
                    .background(c.sliderFill))
                for (i in listOf(a, b)) Box(Modifier.align(Alignment.CenterStart).offset(x = step * (i + 0.5f) - thumb / 2).size(thumb)
                    .clip(CircleShape).background(c.accent))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            DtText(if (n == 0) words else stopWords(kind, stops[a].text), DtTheme.type.small, c.text)
            if (n > 1) DtText(stopWords(kind, stops[b].text), DtTheme.type.small, c.text)
        }
    }
}

/** Brief X3: how a value of a property reads (darktable's own words for the states, in the user's language) */
internal fun ruleWord(kind: CollectionKind, v: String): String = when (kind) {
    CollectionKind.HISTORY, CollectionKind.GEOTAGGING, CollectionKind.GROUPING, CollectionKind.MODULE_ORDER -> Dt10n.tr(v)
    CollectionKind.WHITE_BALANCE, CollectionKind.FLASH, CollectionKind.EXPOSURE_PROGRAM, CollectionKind.METERING_MODE -> Dt10n.tr(v)
    else -> v
}

/** Brief X3: the darktable values a state property always offers, even with no photo in that state yet */
internal fun fixedValues(kind: CollectionKind): List<String> = when (kind) {
    CollectionKind.HISTORY -> listOf(CollectionKind.HISTORY_BASIC, CollectionKind.HISTORY_AUTO, CollectionKind.HISTORY_ALTERED)
    CollectionKind.GEOTAGGING -> listOf(CollectionKind.GEO_TAGGED, CollectionKind.GEO_NOT_TAGGED)
    CollectionKind.GROUPING -> listOf(CollectionKind.GROUP_ORIGINAL, CollectionKind.GROUP_DUPLICATE)
    CollectionKind.MODULE_ORDER -> ModuleOrders.NAMES + ModuleOrders.NONE
    else -> emptyList()
}

/** The values of [kind] to choose from with their counts: the library's, and the fixed ones (count 0) it lacks. */
internal fun choices(kind: CollectionKind, ui: LighttableUi): List<Pair<String, Int>> {
    val have = ui.values[kind].orEmpty()
    val fixed = fixedValues(kind)
    if (fixed.isEmpty()) return have
    val m = have.toMap()
    return fixed.map { it to (m[it] ?: 0) } + have.filter { it.first !in fixed }
}

/** Brief X3: a drag and drop under way in custom sort: the photos [moving], the photo under the finger [target] */
data class LtReorder(val moving: Set<String>, val target: String?, val after: Boolean = false)

/**
 * Brief X3: drag and drop in custom sort (desktop drags thumbnails in the file manager when "custom sort" is the sort): a
 * long press on a photo picks it up (with the rest of the selection when it is part of a multi-selection), dragging shows
 * where it goes, lifting drops it there ([LighttableActions.onReorder]); near the top or bottom edge the grid scrolls. The
 * long press does nothing else while the sort is custom.
 */
@Composable
internal fun Modifier.reorderDrag(ui: LighttableUi, a: LighttableActions, state: androidx.compose.runtime.MutableState<LtReorder?>,
                                  keyAt: (Offset) -> String?, scrollBy: suspend (Float) -> Unit): Modifier {
    val now by rememberUpdatedState(ui)
    val act by rememberUpdatedState(a)
    val hit by rememberUpdatedState(keyAt)
    val scroll by rememberUpdatedState(scrollBy)
    val haptic = LocalHapticFeedback.current
    val edgeDp = DtTheme.sizes.dragScrollEdge
    val speedDp = DtTheme.sizes.dragScrollSpeed
    return pointerInput(Unit) {
        coroutineScope {
            awaitEachGesture {
                val first = awaitPointerEvent(PointerEventPass.Initial)
                val down = first.changes.firstOrNull { it.changedToDownIgnoreConsumed() } ?: return@awaitEachGesture
                if (first.changes.count { it.pressed } > 1) return@awaitEachGesture
                val slop = viewConfiguration.touchSlop
                val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        val ch = ev.changes.firstOrNull { it.id == down.id }
                        if (ch == null || !ch.pressed || ch.isConsumed || ev.changes.count { it.pressed } > 1) break
                        if ((ch.position - down.position).getDistance() > slop) break
                    }
                    true
                }
                if (ended != null) return@awaitEachGesture
                val u = now
                val order = u.rows.map { it.key }
                val start = hit(down.position)?.takeIf { it in order } ?: return@awaitEachGesture
                val moving = if (start in u.selection && u.selection.size > 1) u.selection else setOf(start)
                val firstMoving = order.indexOfFirst { it in moving }
                state.value = LtReorder(moving, start)
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                var pos = down.position
                fun over(p: Offset) {
                    val k = hit(p)?.takeIf { it in order } ?: return
                    state.value = LtReorder(moving, k, order.indexOf(k) > firstMoving)
                }
                val edge = edgeDp.toPx(); val speed = speedDp.toPx()
                val auto = launch {
                    while (isActive) {
                        val v = LtDrag.edgeSpeed(pos.y, size.height.toFloat(), edge, speed)
                        if (v != 0f) { scroll(v); over(pos) }
                        delay(REORDER_FRAME_MS)
                    }
                }
                // dropped only when the finger lifts (a second finger, or the handler stopping, cancels)
                var dropped = false
                try {
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        val ch = e.changes.firstOrNull { it.id == down.id }
                        if (e.changes.count { it.pressed } > 1) break
                        e.changes.forEach { it.consume() }
                        if (ch == null || !ch.pressed) { dropped = true; break }
                        pos = ch.position
                        over(pos)
                    }
                } finally {
                    auto.cancel()
                    val r = state.value
                    state.value = null
                    val target = r?.target
                    if (dropped && target != null && target !in moving) act.onReorder(moving, Sort.dropBefore(order, moving, target))
                }
            }
        }
    }
}

/** a tile's look during a drag and drop: the moving photos dimmed, an accent bar on the side the drop goes */
@Composable
internal fun ReorderMark(key: String, r: LtReorder?, content: @Composable () -> Unit) {
    if (r == null) { content(); return }
    Box(Modifier.alpha(if (key in r.moving) DtTheme.alpha.dimmed else 1f)) {
        content()
        if (key == r.target && key !in r.moving) Box(Modifier.align(if (r.after) Alignment.CenterEnd else Alignment.CenterStart)
            .width(DtTheme.sizes.selectRim * 2).fillMaxHeight().clip(RoundedCornerShape(DtTheme.sizes.radiusControl)).background(DtTheme.colors.accent)
            .semantics { contentDescription = "drop ${if (r.after) "after" else "before"} here" })
    }
}

private const val REORDER_FRAME_MS = 16L

/** a collection rule with the text of a range (or "" for every value) */
internal fun CollectionRule.withRange(m: RangeModel, lo: Int, hi: Int) = copy(value = m.text(lo, hi))

/** Brief X3: a range filter's words for the summary line (`f/2.8–f/8`, `≥ 1/60 s`) */
fun rangeWords(kind: CollectionKind, value: String): String = when (val q = NumberQuery.parse(value)) {
    is NumberQuery.Between -> "${stopWords(kind, NumberRules.text(kind, q.lo))}–${stopWords(kind, NumberRules.text(kind, q.hi))}"
    is NumberQuery.Exact -> stopWords(kind, NumberRules.text(kind, q.n))
    is NumberQuery.Compare -> "${q.op} ${stopWords(kind, NumberRules.text(kind, q.n))}"
    null -> value
}
