// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.engine.fake

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.pow

/**
 * Brief P9c: the stand-in's answers to the graph actions (engine-api.md 6.3, toneequal `mask_histogram` and `auto`,
 * satcurvergb and colorzones `histogram`), made from the stand-in's rendered picture: the shapes and the bookkeeping
 * of the engine's answers, not its numbers (the luminance mask and the guided filters are the engine's; C61).
 * The statistics and the auto formulas are toneequal.c's (compute_log_histogram_and_stats,
 * auto_adjust_exposure_boost, auto_adjust_contrast_boost), so the app's drawing is tried on desktop's maths.
 */
object FakeGraphHistograms {
    const val UI_SAMPLES = 256
    private val FULCRUM = 2.0.pow(-4.0)

    /** The mask histogram's answer for [luminance] (linear, one value per pixel). */
    fun maskHistogram(luminance: DoubleArray): JsonObject {
        val st = stats(luminance)
        return buildJsonObject {
            put("bins", UI_SAMPLES)
            put("low_ev", -8.0)
            put("high_ev", 0.0)
            put("counts", JsonArray(st.histogram.map { JsonPrimitive(it) }))
            put("max", st.max)
            put("first_decile", st.firstDecile)
            put("last_decile", st.lastDecile)
            put("average", (st.firstDecile + st.lastDecile) / 2)
            put("pixels", luminance.size)
        }
    }

    class Stats(val histogram: IntArray, val max: Int, val firstDecile: Double, val lastDecile: Double)

    /** toneequal.c compute_log_histogram_and_stats. */
    fun stats(luminance: DoubleArray): Stats {
        val temp = 2 * UI_SAMPLES
        val th = IntArray(temp)
        for (l in luminance) th[(((log2(l) + 10.0) / 16.0) * temp).toInt().coerceIn(0, temp - 1)]++
        val n = luminance.size
        val first = (n * 0.05f).toInt()
        val last = (n * (1.0f - 0.95f)).toInt()
        var pop = 0
        var fp = 0
        var lp = 0
        for (k in 0 until temp) { val prev = pop; pop += th[k]; if (prev < first && first <= pop) { fp = k; break } }
        pop = 0
        for (k in temp - 1 downTo 0) { val prev = pop; pop += th[k]; if (prev < last && last <= pop) { lp = k; break } }
        val h = IntArray(UI_SAMPLES)
        var mx = 1
        for (k in 0 until temp) {
            val ev = 16.0 * k / (temp - 1) - 10.0
            val i = (((ev + 8.0) / 8.0) * UI_SAMPLES).toInt().coerceIn(0, UI_SAMPLES - 1)
            h[i] += th[k]
            mx = max(mx, h[i])
        }
        return Stats(h, mx, 16.0 * fp / (temp - 1) - 10.0, 16.0 * lp / (temp - 1) - 10.0)
    }

    /** The stand-in's mask: the mean of the linear channels, the boosts as luminance_mask applies them. */
    fun mask(rgba: ByteArray, pixels: Int, exposureBoost: Double, contrastBoost: Double): DoubleArray = DoubleArray(pixels) { i ->
        var y = 0.0
        for (c in 0..2) y += ((rgba[4 * i + c].toInt() and 0xff) / 255.0).pow(2.2)
        val m = y / 3 * 2.0.pow(exposureBoost)
        ((m - FULCRUM) * 2.0.pow(contrastBoost) + FULCRUM).coerceAtLeast(2.0.pow(-16.0))
    }

    /** auto_adjust_exposure_boost / auto_adjust_contrast_boost (details EIGF, the default), the new value. */
    fun auto(exposure: Boolean, st: Stats, exposureBoost: Double, contrastBoost: Double, feathering: Double): Double {
        val fdNew = 2.0.pow(st.firstDecile)
        val ldNew = 2.0.pow(st.lastDecile)
        val e = 2.0.pow(exposureBoost)
        val c0 = 2.0.pow(contrastBoost)
        val fdOld = ((fdNew - FULCRUM) / c0 + FULCRUM) / e
        val ldOld = ((ldNew - FULCRUM) / c0 + FULCRUM) / e
        val s1 = FULCRUM - 2.0.pow(-7.0)
        val s2 = 2.0.pow(-1.0) - FULCRUM
        val mix = fdOld * s2 + ldOld * s1
        if (exposure) return log2(FULCRUM * (s1 + s2) / mix)
        var c = log2(mix / (FULCRUM * (ldOld - fdOld)) / c0)
        if (c > 0.0) {
            val correction = -0.0276 + 0.01823 * feathering + (0.7566 - 1.0) * c
            if (feathering < 5.0) c += correction else if (feathering < 10.0) c += correction * (2.0 - feathering / 5.0)
        }
        return contrastBoost + c
    }

    /** satcurvergb `histogram`: the stand-in's saturation (max - min) / max in 256 bins. */
    fun saturationHistogram(rgba: ByteArray, pixels: Int): JsonObject {
        val bins = IntArray(256)
        for (i in 0 until pixels) {
            val c = (0..2).map { (rgba[4 * i + it].toInt() and 0xff) / 255.0 }
            val hi = c.max()
            val s = if (hi > 0) (hi - c.min()) / hi else 0.0
            bins[(s * 255).toInt().coerceIn(0, 255)]++
        }
        return buildJsonObject {
            put("bins", 256)
            put("counts", JsonArray(bins.map { JsonPrimitive(it) }))
            put("log_max", max(bins.maxOf { ln(1.0 + it) }, 1e-6))
            put("pixels", pixels)
        }
    }

    /** colorzones `histogram`: four channels (L, C, h, unused) of 256 bins, as the pipe's LCh histogram. */
    fun lchHistogram(rgba: ByteArray, pixels: Int): JsonObject {
        val h = Array(4) { IntArray(256) }
        for (i in 0 until pixels) {
            val r = (rgba[4 * i].toInt() and 0xff) / 255.0
            val g = (rgba[4 * i + 1].toInt() and 0xff) / 255.0
            val b = (rgba[4 * i + 2].toInt() and 0xff) / 255.0
            val l = 0.2126 * r + 0.7152 * g + 0.0722 * b
            val a = r - g
            val bb = (r + g) / 2 - b
            val chroma = kotlin.math.sqrt(a * a + bb * bb)
            val hue = (kotlin.math.atan2(bb, a) / (2 * Math.PI) + 1.0) % 1.0
            h[0][(l * 255).toInt().coerceIn(0, 255)]++
            h[1][(chroma * 255).toInt().coerceIn(0, 255)]++
            h[2][(hue * 255).toInt().coerceIn(0, 255)]++
        }
        return buildJsonObject {
            put("bins", 256)
            put("colorspace", "LCh")
            put("counts", JsonArray(h.map { ch -> JsonArray(ch.map { JsonPrimitive(it) }) }))
            put("max", JsonArray(h.map { ch -> JsonPrimitive(ch.max()) }))
            put("pixels", pixels)
        }
    }
}
