// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui.graph

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Brief P9c: the tone equalizer's mask histogram as the engine answers it (engine-api.md 6.3, toneequal
 * `mask_histogram`), and what desktop's graph shows of it (toneequal.c area_draw): the bins over -8..0 EV, filled to
 * `count / max * 0.96` of the graph's height, and an orange warning at the end the mask runs past (its 95 % point
 * above -0.1 EV, its 5 % point under -7.9 EV).
 */
class MaskHistogram(val counts: List<Long>, val max: Long, val firstDecile: Double, val lastDecile: Double) {
    /** desktop: "histogram overflows controls in highlights" */
    val overHighlights: Boolean get() = lastDecile > -0.1
    /** desktop: "histogram overflows controls in lowlights" */
    val overShadows: Boolean get() = firstDecile < -7.9

    /** The height of bin [k] as a fraction of the graph's (desktop: `histogram[k] / max_histogram * 0.96`). */
    fun height(k: Int): Double = if (max <= 0) 0.0 else counts[k].toDouble() / max * 0.96

    companion object {
        fun parse(o: JsonObject?): MaskHistogram? {
            if (o == null) return null
            val c = GraphHistograms.longs(o["counts"]) ?: return null
            if (c.isEmpty()) return null
            val max = (o["max"] as? JsonPrimitive)?.longOrNull ?: c.max()
            val fd = (o["first_decile"] as? JsonPrimitive)?.doubleOrNull ?: return null
            val ld = (o["last_decile"] as? JsonPrimitive)?.doubleOrNull ?: return null
            return MaskHistogram(c, max, fd, ld)
        }
    }
}

object GraphHistograms {
    internal fun longs(e: kotlinx.serialization.json.JsonElement?): List<Long>? =
        (e as? JsonArray)?.map { (it as? JsonPrimitive)?.longOrNull ?: return null }

    /**
     * The counts of one channel of a module histogram: saturation curve's (`counts` one list), colour zones' (`counts`
     * four lists, L, C, h and one unused; [channel] picks one).
     */
    fun channel(o: JsonObject?, channel: Int = 0): List<Long>? {
        val c = o?.get("counts") as? JsonArray ?: return null
        if (c.isEmpty()) return null
        return if (c[0] is JsonArray) longs(c.getOrNull(channel)) else longs(c)
    }

    /**
     * Where the tone equalizer's cursor stands on the graph's exposure axis: a fraction of -8..0 EV, clamped, and
     * whether it was outside (desktop then draws the line at the edge, thicker and orange).
     */
    fun cursorAt(ev: Double): Pair<Double, Boolean> {
        val f = (ev + 8.0) / 8.0
        return f.coerceIn(0.0, 1.0) to (f < 0.0 || f > 1.0)
    }

    /** The band nearest the exposure [ev] (desktop highlights it while the cursor is on the photo). */
    fun nearestBand(ev: Double): Int = Math.round(ev + 8.0).toInt().coerceIn(0, ToneEqMath.CHANNELS - 1)
}

/**
 * Brief P9c: colour zones' histogram (colorzones.c _area_draw_callback): the channel of the LCh histogram that is
 * the graph's x axis ("select by": lightness L, chroma C, hue h), in desktop's default log scale
 * (`log(1 + count) / log(1 + max)`).
 */
object BandHistogram {
    fun channelOf(axis: BandAxis): Int? = when (axis) {
        BandAxis.LIGHTNESS -> 0
        BandAxis.CHROMA -> 1
        BandAxis.HUE, BandAxis.HUE_NODES -> 2
        BandAxis.FREQUENCY -> null
    }

    fun heights(o: JsonObject?, axis: BandAxis): FloatArray? {
        val ch = channelOf(axis) ?: return null
        val c = GraphHistograms.channel(o, ch) ?: return null
        val peak = c.maxOrNull()?.takeIf { it > 0 } ?: return null
        val norm = kotlin.math.ln(1.0 + peak)
        return FloatArray(c.size) { (kotlin.math.ln(1.0 + c[it]) / norm).toFloat() }
    }
}
