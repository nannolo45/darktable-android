// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui.graph

import kotlin.math.hypot

/**
 * Brief P9c: precise dragging on every graph editor (curves, levels, tone equalizer, the band editors) and on the tone
 * equalizer's drag on the photo. A node, handle or band does not jump to the finger: it keeps where it was and moves by
 * [GAIN] times the finger's travel, counted from where the finger crossed the touch slop (so nothing changes before the
 * slop, and nothing jumps when it is crossed).
 *
 * Why 0.4: on a phone the graph is 330 to 390 dp wide and a fingertip lands with about 1 mm (6 to 7 dp) of jitter;
 * desktop's mouse is exact to a pixel. At 0.4 the jitter becomes about 2.5 dp on the node (well under a node's 12 dp
 * mark) and a quarter of the graph's range, the typical correction, is a comfortable 0.6 graph-widths of travel; the
 * whole range is still reachable in one stroke (2.5 widths: the finger may leave the graph, the drag goes on).
 * Below 0.3 a mid-sized move needs more than a graph's width; above 0.5 the owner's "easy to overshoot" stays.
 */
object PreciseDrag {
    /** the node's travel per unit of the finger's travel */
    const val GAIN = 0.4

    /** The finger's travel from [anchor] to [finger], scaled by [gain]. */
    fun scaled(anchor: Double, finger: Double, gain: Double = GAIN): Double = (finger - anchor) * gain

    /** Where a value that was at [start] when the finger was at [anchor] goes for the finger at [finger]. */
    fun position(start: Double, anchor: Double, finger: Double, gain: Double = GAIN): Double = start + scaled(anchor, finger, gain)

    /** True once the finger is farther than [slop] from where it came down. */
    fun pastSlop(dx: Float, dy: Float, slop: Float): Boolean = hypot(dx, dy) > slop
}
