// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import app.dtandroid.darkroom.SwipeDir
import app.dtandroid.ui.theme.DtTheme

/**
 * Brief P11b: a swipe across a bar (the top bar, the lighttable's bottom bar) or an open panel. Android's own gestures
 * own the screen's edges, so these swipes are on the bars instead. The finger is watched before the bar's buttons see it;
 * once it moved [DtTheme.sizes.gestureSwipe] clearly left or right (or up or down, with [vertical]), [onSwipe] is told
 * the direction, and when it did something the rest of the touch is consumed, so the button under the finger does not
 * fire on lifting. Short moves and taps are left alone. [anyFingers]: more than one finger may be down (an open panel:
 * a two-finger swipe there closes it as well). [vertical]: up and down count too, with two fingers only (one finger up
 * or down scrolls).
 */
@Composable
fun Modifier.swipeAcross(vertical: Boolean = false, anyFingers: Boolean = false, onSwipe: (SwipeDir) -> Boolean): Modifier {
    val min = DtTheme.sizes.gestureSwipe
    val act by rememberUpdatedState(onSwipe)
    val haptic = LocalHapticFeedback.current
    return pointerInput(vertical, anyFingers) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var moved = Offset.Zero
            var done = false
            var most = 1
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                val ch = ev.changes.firstOrNull { it.id == down.id }
                if (ch == null || !ch.pressed) break
                if (done) { ev.changes.forEach { it.consume() }; continue }
                if ((!anyFingers && ev.changes.count { it.pressed } > 1) || ch.isConsumed) break
                most = maxOf(most, ev.changes.count { it.pressed })
                moved += ch.positionChange()
                val dir = swipeDir(moved, min.toPx(), vertical && most >= 2) ?: continue
                if (!act(dir)) break
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                done = true
                ev.changes.forEach { it.consume() }
            }
        }
    }
}

/** The direction of a move of [d] once it is at least [min] and clearly along one axis; vertical only with [vertical]. */
internal fun swipeDir(d: Offset, min: Float, vertical: Boolean): SwipeDir? {
    val ax = kotlin.math.abs(d.x); val ay = kotlin.math.abs(d.y)
    return when {
        ax >= min && ax >= 2 * ay -> if (d.x < 0) SwipeDir.LEFT else SwipeDir.RIGHT
        vertical && ay >= min && ay >= 2 * ax -> if (d.y < 0) SwipeDir.UP else SwipeDir.DOWN
        else -> null
    }
}
