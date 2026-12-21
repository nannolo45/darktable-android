// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import kotlin.math.pow

/**
 * Retouch's fill colour between the pipe's RGB (where darktable stores it) and display sRGB (darktable 5.8,
 * retouch.c _fill_color_to_gui / _fill_color_from_gui): through the engine's matrix to linear sRGB, then sRGB's
 * transfer curve, clipped to 0..1 as desktop's colour button. Without a matrix the values pass through, as on desktop.
 */
object FillColorSpace {
    private fun encode(v: Double) = if (v <= 0.0031308) 12.92 * v else 1.055 * v.pow(1 / 2.4) - 0.055
    private fun decode(v: Double) = if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)

    fun toDisplay(pipe: List<Double>, m: List<Double>?): List<Double> {
        if (m == null || m.size != 9 || pipe.size < 3) return pipe
        return (0..2).map { i -> encode((0..2).sumOf { j -> m[3 * i + j] * pipe[j] }.coerceIn(0.0, 1.0)).coerceIn(0.0, 1.0) }
    }

    fun fromDisplay(display: List<Double>, m: List<Double>?): List<Double> {
        if (m == null || m.size != 9 || display.size < 3) return display
        val lin = display.take(3).map { decode(it.coerceIn(0.0, 1.0)) }
        val inv = invert(m) ?: return display
        return (0..2).map { i -> (0..2).sumOf { j -> inv[3 * i + j] * lin[j] } }
    }

    private fun invert(a: List<Double>): List<Double>? {
        val det = a[0] * (a[4] * a[8] - a[5] * a[7]) - a[1] * (a[3] * a[8] - a[5] * a[6]) + a[2] * (a[3] * a[7] - a[4] * a[6])
        if (det == 0.0 || det.isNaN()) return null
        val c = listOf(
            a[4] * a[8] - a[5] * a[7], a[2] * a[7] - a[1] * a[8], a[1] * a[5] - a[2] * a[4],
            a[5] * a[6] - a[3] * a[8], a[0] * a[8] - a[2] * a[6], a[2] * a[3] - a[0] * a[5],
            a[3] * a[7] - a[4] * a[6], a[1] * a[6] - a[0] * a[7], a[0] * a[4] - a[1] * a[3],
        )
        return c.map { it / det }
    }
}
