// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.TouchInjectionScope
import app.dtandroid.darkroom.ui.graph.PreciseDrag

/**
 * Brief P9c: a drag on a graph editor that brings what is under [from] to [nodeTo] with precise dragging: the finger
 * first crosses the touch slop (the drag counts from there), then travels [nodeTo] - [from] divided by the gain.
 */
fun TouchInjectionScope.preciseDrag(from: Offset, nodeTo: Offset, steps: Int = 8) {
    val d = nodeTo - from
    val len = d.getDistance()
    val dir = if (len > 0f) d / len else Offset(0f, -1f)
    val anchor = from + dir * (viewConfiguration.touchSlop * 1.5f)
    val end = anchor + d / PreciseDrag.GAIN.toFloat()
    down(from)
    moveTo(anchor)
    for (i in 1..steps) moveTo(anchor + (end - anchor) * (i / steps.toFloat()))
    up()
}
