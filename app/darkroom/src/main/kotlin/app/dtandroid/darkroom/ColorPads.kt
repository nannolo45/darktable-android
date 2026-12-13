// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.ModuleInstance
import app.dtandroid.engine.api.paramAt
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.exp
import kotlin.math.hypot

const val COLORCORRECTION_OP = "colorcorrection"
const val MONOCHROME_OP = "monochrome"

/**
 * Brief X7: the a/b pads of color correction (the split-toning grid) and monochrome (the filter graph), desktop's
 * drawing areas (colorcorrection.c / monochrome.c `_draw`, `motion_notify`, `button_press`, `scrolled`). Positions on
 * the pad are fractions 0..1, x to the right, y up (desktop flips y the same way). The pads write the module's
 * parameters directly, as desktop's callbacks do.
 */
object ColorPads {
    /** colorcorrection.c DT_COLORCORRECTION_MAX: the a/b of the pad's edge */
    const val CC_MAX = 40.0
    /** monochrome.c PANEL_WIDTH: the a/b span of the pad */
    const val MONO_SPAN = 256.0
    /** monochrome.c: the filter size's limits (mouse wheel and picker) and default */
    const val MONO_SIZE_MIN = 0.5
    const val MONO_SIZE_MAX = 3.0
    const val MONO_SIZE_DEFAULT = 2.0
    /** desktop's grid: 8 x 8 cells, grey L of sRGB 0.5 */
    const val CELLS = 8
    const val GREY_L = 53.390011

    fun handles(op: String) = op == COLORCORRECTION_OP || op == MONOCHROME_OP

    private fun num(m: ModuleInstance, path: String, def: Double) = (m.params.paramAt(path) as? JsonPrimitive)?.doubleOrNull ?: def

    // ------------------------------------------------------------------ color correction

    /** The two points: shadows (lo, drawn dark) and highlights (hi, drawn bright), as a, b. */
    data class Split(val loa: Double, val lob: Double, val hia: Double, val hib: Double, val saturation: Double)

    fun split(m: ModuleInstance) = Split(num(m, "loa", 0.0), num(m, "lob", 0.0), num(m, "hia", 0.0), num(m, "hib", 0.0), num(m, "saturation", 1.0))

    /** a or b of the pad's fraction [f] (motion_notify: (2x - w) * MAX / w), clamped to the pad */
    fun ccValue(f: Double) = (2.0 * f.coerceIn(0.0, 1.0) - 1.0) * CC_MAX

    /** the pad's fraction of a or b (draw: (w + w * a / MAX) / 2) */
    fun ccFraction(v: Double) = 0.5 * (1.0 + v / CC_MAX)

    /** The Lab colour of cell [i], [j] (columns from the left, rows from the bottom), as desktop's grid draws it. */
    fun ccCell(i: Int, j: Int, saturation: Double): DoubleArray {
        val span = GREY_L * 0.05 * CC_MAX
        return doubleArrayOf(GREY_L, saturation * span * (i / (CELLS - 1.0) - 0.5), saturation * span * (j / (CELLS - 1.0) - 0.5))
    }

    /**
     * Which point a finger at ([x], [y]) takes: 1 = shadows, 2 = highlights, 0 = none (farther than [reach], a fraction
     * of the pad). Desktop picks the nearer within its threshold; on a tie the highlights.
     */
    fun nearest(s: Split, x: Double, y: Double, reach: Double): Int {
        val dl = hypot(ccFraction(s.loa) - x, ccFraction(s.lob) - y)
        val dh = hypot(ccFraction(s.hia) - x, ccFraction(s.hib) - y)
        return when {
            dl < reach && dl < dh -> 1
            dh < reach && dh <= dl -> 2
            else -> 0
        }
    }

    /** The parameters point [which] at ([x], [y]) writes. */
    fun ccWrites(which: Int, x: Double, y: Double): Map<String, JsonPrimitive> {
        val a = JsonPrimitive(ccValue(x).toFloat().toDouble())
        val b = JsonPrimitive(ccValue(y).toFloat().toDouble())
        return when (which) {
            1 -> linkedMapOf("loa" to a, "lob" to b)
            2 -> linkedMapOf("hia" to a, "hib" to b)
            else -> emptyMap()
        }
    }

    /** Double click: the point under the finger back to 0, else every parameter back to the defaults ([defaults]). */
    fun ccReset(which: Int, defaults: Split): Map<String, JsonPrimitive> {
        val z = JsonPrimitive(0.0)
        return when (which) {
            1 -> linkedMapOf("loa" to z, "lob" to z)
            2 -> linkedMapOf("hia" to z, "hib" to z)
            else -> linkedMapOf("hia" to JsonPrimitive(defaults.hia), "hib" to JsonPrimitive(defaults.hib), "loa" to JsonPrimitive(defaults.loa),
                "lob" to JsonPrimitive(defaults.lob), "saturation" to JsonPrimitive(defaults.saturation))
        }
    }

    /** colorcorrection.c's defaults (the params' introspection: everything 0, saturation 1) */
    val CC_DEFAULTS = Split(0.0, 0.0, 0.0, 0.0, 1.0)

    // ------------------------------------------------------------------ monochrome

    data class Filter(val a: Double, val b: Double, val size: Double)

    fun filter(m: ModuleInstance) = Filter(num(m, "a", 0.0), num(m, "b", 0.0), num(m, "size", MONO_SIZE_DEFAULT))

    /** a or b of the pad's fraction (motion_notify: PANEL_WIDTH * (x - w/2) / w) */
    fun monoValue(f: Double) = MONO_SPAN * (f.coerceIn(0.0, 1.0) - 0.5)

    fun monoFraction(v: Double) = v / MONO_SPAN + 0.5

    /** the filter circle's radius as a fraction of the pad's width (draw: w * 0.22 * size) */
    fun monoRadius(size: Double) = 0.22 * size

    /** monochrome.c `_color_filter` */
    fun colorFilter(ai: Double, bi: Double, a: Double, b: Double, size: Double): Double {
        val dbl = 40.0 * 40.0 * size * size
        return exp(-(((ai - a) * (ai - a) + (bi - b) * (bi - b)) / dbl).coerceIn(0.0, 1.0))
    }

    /** The Lab colour of cell [i], [j]: grey darkened by the filter (desktop squares it to show it better). */
    fun monoCell(i: Int, j: Int, f: Filter): DoubleArray {
        val a = MONO_SPAN * (i / (CELLS - 1.0) - 0.5)
        val b = MONO_SPAN * (j / (CELLS - 1.0) - 0.5)
        val k = colorFilter(a, b, f.a, f.b, f.size)
        return doubleArrayOf(GREY_L * k * k, a, b)
    }

    fun monoWrites(x: Double, y: Double): Map<String, JsonPrimitive> =
        linkedMapOf("a" to JsonPrimitive(monoValue(x).toFloat().toDouble()), "b" to JsonPrimitive(monoValue(y).toFloat().toDouble()))

    /** The mouse wheel's size change (CLAMP(size - dy * 0.1, 0.5, 3)), here from a pinch: [factor] > 1 widens. */
    fun monoSize(size: Double, factor: Double): Double = (size * factor).coerceIn(MONO_SIZE_MIN, MONO_SIZE_MAX)

    /** Double click: a, b and size back to the defaults. */
    fun monoReset(): Map<String, JsonPrimitive> =
        linkedMapOf("a" to JsonPrimitive(0.0), "b" to JsonPrimitive(0.0), "size" to JsonPrimitive(MONO_SIZE_DEFAULT))
}
