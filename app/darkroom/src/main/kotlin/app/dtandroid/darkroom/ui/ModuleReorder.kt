// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.InstanceKey
import app.dtandroid.darkroom.R
import app.dtandroid.darkroom.AppText
import app.dtandroid.darkroom.key
import app.dtandroid.engine.api.ModuleInstance
import app.dtandroid.ui.theme.DtTheme
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/**
 * Desktop darktable reorders the pipeline by dragging a module's header onto another (ctrl+shift+drag, develop/imageop.c
 * `_on_drag_motion`). Here: a long press on a module's header picks it up, the finger drags it over the list (which
 * scrolls by itself near its top and bottom edges) and lifting drops it. The list shows the pipeline last-first, so a
 * module dropped on one above it goes right after that one in the pipeline, and on one below right before it; the line
 * shows where it lands, in the accent colour where darktable's pipeline rules allow it and dim where they do not.
 */
object ModuleReorder {
    /** Where the dragged module lands: next to [dest], [above] it in the list (later in the pipeline) or below it. */
    data class Drop(val dest: InstanceKey, val above: Boolean)

    /** The drop with the finger over [over] in [order] (the list's keys, top to bottom); null over the module itself. */
    fun drop(order: List<InstanceKey>, dragged: InstanceKey, over: InstanceKey?): Drop? {
        if (over == null || over == dragged) return null
        val a = order.indexOf(dragged)
        val b = order.indexOf(over)
        if (a < 0 || b < 0) return null
        return Drop(over, above = b < a)
    }

    /** Whether the engine allows the drop; [targets] null: not known yet (the engine is asked when the drag starts). */
    fun allowed(d: Drop, targets: Set<InstanceKey>?): Boolean = targets == null || d.dest in targets
}

/** A drag under way: the module, the finger in the list's box, and where on the header it was taken. */
class ModuleDragState {
    var key by mutableStateOf<InstanceKey?>(null)
    var finger by mutableStateOf(Offset.Zero)
    var grab by mutableStateOf(0f)
    var targets by mutableStateOf<Set<InstanceKey>?>(null)
    var over by mutableStateOf<InstanceKey?>(null)
    internal var pointer: PointerId? = null
}

private fun keyOf(k: Any?): InstanceKey? {
    val s = k as? String ?: return null
    val i = s.lastIndexOf('/')
    if (i <= 0) return null
    return s.substring(i + 1).toIntOrNull()?.let { InstanceKey(s.substring(0, i), it) }
}

/** The module key of the list item at [y] of the list, and the item's top. */
private fun itemAt(list: LazyListState, y: Float): Pair<InstanceKey, Int>? {
    val info = list.layoutInfo.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size } ?: return null
    return keyOf(info.key)?.let { it to info.offset }
}

/**
 * The long press and drag on the list's box. The events are watched before the list and its rows see them
 * ([PointerEventPass.Initial]) and consumed only once the module is picked up, so a tap still opens a module, a quick
 * swipe still scrolls, and lifting after the drag does not open the module under the finger. Only a press on a header
 * picks up (never one on a module's sliders).
 */
@Composable
fun Modifier.moduleReorder(controller: DarkroomController, list: LazyListState, mods: List<ModuleInstance>, drag: ModuleDragState,
                           enabled: Boolean): Modifier {
    val now by rememberUpdatedState(mods)
    val on by rememberUpdatedState(enabled)
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val headerPx = with(density) { (DtTheme.sizes.moduleHeader + DtTheme.sizes.moduleSeparator).toPx() }
    val edge = with(density) { DtTheme.sizes.dragScrollEdge.toPx() }
    val speed = with(density) { DtTheme.sizes.dragScrollSpeed.toPx() }
    return pointerInput(Unit) {
        coroutineScope {
            awaitEachGesture {
                val first = awaitPointerEvent(PointerEventPass.Initial)
                if (!on) return@awaitEachGesture
                val down = first.changes.firstOrNull { it.changedToDownIgnoreConsumed() } ?: return@awaitEachGesture
                if (first.changes.count { it.pressed } > 1) return@awaitEachGesture
                val (key, top) = itemAt(list, down.position.y) ?: return@awaitEachGesture
                if (down.position.y - top > headerPx || now.none { it.key == key }) return@awaitEachGesture
                val slop = viewConfiguration.touchSlop
                // the long press: the one finger stays down and still for the long-press time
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
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                drag.key = key
                drag.pointer = down.id
                drag.grab = down.position.y - top
                drag.finger = down.position
                drag.over = null
                drag.targets = null
                launch { drag.targets = controller.moveTargets(key) }
                fun hover() { drag.over = itemAt(list, drag.finger.y)?.first?.takeIf { k -> now.any { it.key == k } } }
                val auto = launch {
                    while (isActive) {
                        val v = LtDrag.edgeSpeed(drag.finger.y, size.height.toFloat(), edge, speed)
                        if (v != 0f) { list.scrollBy(v); hover() }
                        delay(REORDER_FRAME_MS)
                    }
                }
                var dropped = false
                try {
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        val ch = e.changes.firstOrNull { it.id == down.id }
                        if (e.changes.count { it.pressed } > 1) break
                        e.changes.forEach { it.consume() }
                        if (ch == null) break
                        if (!ch.pressed) { dropped = true; break }
                        drag.finger = ch.position
                        hover()
                    }
                } finally {
                    auto.cancel()
                    val d = ModuleReorder.drop(now.map { it.key }, key, drag.over)
                    val targets = drag.targets
                    drag.key = null
                    drag.pointer = null
                    drag.over = null
                    if (dropped && d != null) {
                        if (ModuleReorder.allowed(d, targets)) controller.launch { instanceMoveTo(key, d.dest) }
                        else {
                            val name = { k: InstanceKey -> now.firstOrNull { it.key == k }?.let { fullName(it) } ?: k.op }
                            controller.showMessage(AppText.or(R.string.reorder_forbidden,
                                "darktable's pipeline rules do not allow %1\$s next to %2\$s", name(key), name(d.dest)))
                        }
                    }
                }
            }
        }
    }
}

/**
 * While a module is dragged: its header under the finger and the line where it would land, in the accent colour where
 * the pipeline rules allow it, dim where they do not.
 */
@Composable
fun BoxScope.ModuleDragOverlay(list: LazyListState, mods: List<ModuleInstance>, drag: ModuleDragState) {
    val key = drag.key ?: return
    val m = mods.firstOrNull { it.key == key } ?: return
    val c = DtTheme.colors
    val density = LocalDensity.current
    val d = ModuleReorder.drop(mods.map { it.key }, key, drag.over)
    if (d != null) {
        val info = list.layoutInfo.visibleItemsInfo.firstOrNull { keyOf(it.key) == d.dest }
        if (info != null) {
            val ok = ModuleReorder.allowed(d, drag.targets)
            val lineH = DtTheme.sizes.tabIndicator
            val y = (if (d.above) info.offset.toFloat() else (info.offset + info.size).toFloat()) - with(density) { lineH.toPx() } / 2f
            Box(Modifier.offset { IntOffset(0, y.roundToInt()) }.fillMaxWidth().height(lineH)
                .background(if (ok) c.accent else c.textDisabled))
        }
    }
    val top = drag.finger.y - drag.grab
    Row(
        Modifier.offset { IntOffset(0, top.roundToInt()) }.fillMaxWidth().height(DtTheme.sizes.moduleHeader)
            .background(c.raised).border(DtTheme.sizes.border, c.accent)
            .padding(horizontal = DtTheme.space.page),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DtText(fullName(m), DtTheme.type.moduleName, c.textStrong)
    }
}

/** The dragged module's own row stays in place, dimmed. */
fun Modifier.draggedDim(drag: ModuleDragState, key: InstanceKey): Modifier = if (drag.key == key) alpha(DRAGGED_ALPHA) else this

private const val DRAGGED_ALPHA = 0.35f
private const val REORDER_FRAME_MS = 16L
