// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.simple

import app.dtandroid.darkroom.InstanceKey
import app.dtandroid.darkroom.key
import app.dtandroid.engine.api.ModuleInstance
import app.dtandroid.engine.api.paramAt
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.pow

/**
 * Simplified mode (owner, 13 Dec 2026): Lightroom-style sliders that read and write ordinary darktable module
 * parameters. Nothing is stored outside the modules: every slider is computed from the module list each time it is
 * drawn, so presets and styles applied in full mode show at once as slider values, and every move is a normal history
 * item that desktop darktable reads. The plan, with the formulas: https://claude.ai/artifact/FPKt6JN23bTTWr9mf3AYHS
 */
enum class SimpleGroup(val key: String, val label: String, val short: String, val icon: String, val modules: String) {
    /**
     * Owner, 20 Dec 2026 (was the film group): the tone mapper, first as it is essential: which of sigmoid, AgX, filmic
     * rgb or spektrafilm makes the picture's tone, and that one's own controls.
     */
    TONE_MAPPER("tone", "tone mapper", "tone", "groupToneMapper", "sigmoid · AgX · filmic rgb · spektrafilm"),
    WHITE_BALANCE("wb", "white balance", "WB", "groupWhiteBalance", "white balance · color calibration"),
    LIGHT("light", "light", "light", "groupTone", "exposure · the tone mapper's contrast · tone equalizer"),
    PRESENCE("presence", "presence", "presence", "groupPresence", "local contrast · haze removal · color balance rgb"),
    MIXER("mixer", "color mixer", "mixer", "groupColor", "color equalizer"),
    GRADING("grading", "color grading", "grading", "groupGrading", "color balance rgb"),
    DETAIL("detail", "detail", "detail", "groupDetail", "sharpen · denoise (profiled)"),
    EFFECTS("effects", "effects", "effects", "groupEffect", "vignetting · grain"),
}

/**
 * How a slider's value relates to its module: [EXACT] the formula fits; [TUNED] it fits and other fields of the module
 * were changed in full mode; [CUSTOM] the fields cannot be expressed by the slider (a preset's shape, a value past the
 * slider's range): the slider shows the nearest value and a move adds on top; [OFF] the module is switched off (the
 * value is what it holds); [LOCKED] nothing sensible can be written.
 */
enum class SimpleState { EXACT, TUNED, CUSTOM, OFF, LOCKED }

data class SimpleValue(val value: Double, val state: SimpleState = SimpleState.EXACT, val note: String? = null)

/** One engine call of a slider move. */
sealed interface SimpleWrite {
    val op: String
    val priority: Int

    data class Params(override val op: String, override val priority: Int, val values: Map<String, JsonPrimitive>) : SimpleWrite
    data class Action(override val op: String, override val priority: Int, val action: String, val args: JsonObject) : SimpleWrite
    data class Enable(override val op: String, override val priority: Int, val on: Boolean) : SimpleWrite

    /**
     * An instance of its own for a slider (texture, colour noise): made after instance [priority] and labelled [name]
     * the first time, then [values] written to it. [on] false switches it off when it exists (nothing is made then).
     */
    data class Instance(override val op: String, override val priority: Int, val name: String,
                        val values: Map<String, JsonPrimitive>, val on: Boolean) : SimpleWrite
}

/** The colour equalizer's eight nodes (colorequal.c), with an approximate display colour for the swatches (0..1 RGB). */
enum class MixerColour(val key: String, val r: Double, val g: Double, val b: Double) {
    RED("red", 0.78, 0.29, 0.24), ORANGE("orange", 0.85, 0.52, 0.23), YELLOW("yellow", 0.84, 0.76, 0.29),
    GREEN("green", 0.37, 0.62, 0.37), CYAN("cyan", 0.31, 0.65, 0.69), BLUE("blue", 0.31, 0.44, 0.75),
    LAVENDER("lavender", 0.56, 0.45, 0.77), MAGENTA("magenta", 0.76, 0.34, 0.61),
}

/** color balance rgb's four ranges, by their field prefix. */
enum class GradingRange(val key: String) { SHADOWS("shadows"), MIDTONES("midtones"), HIGHLIGHTS("highlights"), GLOBAL("global") }

/** What the sliders read: the module list and what the bridge's actions answered, as the darkroom holds them. */
class SimpleInput(
    val modules: List<ModuleInstance>,
    val actionValues: Map<InstanceKey, JsonObject> = emptyMap(),
    /** each instance's mask mode ("off", "drawn", ...); an instance with a mask is never moved by a slider */
    val maskModes: Map<InstanceKey, String> = emptyMap(),
    val colour: MixerColour = MixerColour.RED,
    val range: GradingRange = GradingRange.SHADOWS,
    /**
     * Owner, 13 Dec 2026: the mask the sliders work in (Lightroom's masks), null = the whole photo. [modules] then
     * holds that mask's instances ([SimpleMasks.scoped]): each module's instance labelled with the mask's name, or a
     * stand-in at its defaults ([SimpleMasks.PHANTOM]) that the first move makes into an instance with the mask.
     */
    val scope: String? = null,
) {
    /**
     * The module's first instance (the one desktop makes), or null when the pipe has none. The instances simplified
     * mode makes for itself ([SimpleSliders.OWN_INSTANCES]) are left out: they belong to their own sliders.
     */
    fun first(op: String): ModuleInstance? {
        val all = modules.filter { it.op == op && it.instanceName !in SimpleSliders.OWN_INSTANCES }.sortedBy { it.priority }
        // owner, 13 Dec 2026: an instance with a mask (a local adjustment) is left alone: the first one without a mask
        // is the slider's; only when every instance has a mask is the first one given (and the slider adds its own)
        return all.firstOrNull { !masked(it) } ?: all.firstOrNull()
    }

    /** The instance of [op] labelled [name] (an instance made by a simplified slider), or null. */
    fun named(op: String, name: String): ModuleInstance? = modules.filter { it.op == op && it.instanceName == name }.minByOrNull { it.priority }

    /** Any instance of [op], to make a new one after. */
    fun any(op: String): ModuleInstance? = modules.filter { it.op == op }.minByOrNull { it.priority }

    /** Whether [m] has a mask. Blending without one ("uniform": an opacity or a blend mode) is not a mask. */
    fun masked(m: ModuleInstance): Boolean = scope == null && maskModes[m.key].let { it != null && it != "off" && it != "uniform" }
}

class SimpleSlider(
    /** stable index in [SimpleSliders.all] (the live drag value's id) */
    val id: Int,
    val key: String,
    val group: SimpleGroup,
    val label: String,
    val softMin: Double,
    val softMax: Double,
    /** the value a double tap resets to */
    val neutral: Double,
    val digits: Int = 0,
    /** text after the number: " EV", " K", "°", " px" */
    val unit: String = "",
    val read: (SimpleInput) -> SimpleValue,
    val write: (SimpleInput, Double) -> List<SimpleWrite>,
    /** what a double tap writes, when it is not [neutral] (white balance: back to as shot) */
    val reset: ((SimpleInput) -> List<SimpleWrite>)? = null,
    /** the neutral value inside a mask, when it differs (exposure: 0 EV on top of the whole photo's) */
    val scopeNeutral: Double? = null,
    /** whether the slider is shown for [SimpleInput] (the tone mapper's sliders: only those of the one that is on) */
    val shownIf: (SimpleInput) -> Boolean = { true },
) {
    /** The value a double tap goes back to, for [inp]'s scope. */
    fun neutralIn(inp: SimpleInput): Double = if (inp.scope != null) scopeNeutral ?: neutral else neutral
}

object SimpleSliders {
    const val NOTE_MASKED = "has a mask: edit it in full mode"
    const val NOTE_MASKED_NEW = "the module has a mask, kept as it is: moving adds an instance without one"
    const val NOTE_OFF = "module off: moving switches it on"
    const val NOTE_CUSTOM_SHAPE = "custom (a preset or full mode): moving adds on top"
    const val NOTE_RANGE = "past the slider's range"
    const val NOTE_MISSING = "not available for this photo"
    const val NOTE_TUNED = "other settings changed in full mode"
    const val NOTE_NOT_IN_MASK = "the whole photo only: not inside a mask"
    const val NOTE_FILM_GRAIN = "spektrafilm is on: its grain follows the film stock"

    /** Labels of the instances simplified mode makes for its own sliders (kept in the XMP as desktop's instance names). */
    const val TEXTURE_INSTANCE = "texture"
    const val COLOR_NOISE_INSTANCE = "color noise"
    val OWN_INSTANCES = setOf(TEXTURE_INSTANCE, COLOR_NOISE_INSTANCE)

    /** Label of the instance a slider adds when every instance of its module has a mask (found by [SimpleInput.first]). */
    const val UNMASKED_INSTANCE = "simplified"

    private fun num(m: ModuleInstance, name: String): Double? = (m.params.paramAt(name) as? JsonPrimitive)?.doubleOrNull

    private fun word(m: ModuleInstance, name: String): String? = (m.params.paramAt(name) as? JsonPrimitive)?.content

    private fun locked(note: String) = SimpleValue(0.0, SimpleState.LOCKED, note)

    private fun p(v: Double) = JsonPrimitive(v)

    /** texture's local contrast coarseness (sigma_s, desktop's default 50): fine features */
    private const val TEXTURE_COARSENESS = 10.0

    /** denoise (profiled)'s "wavelets: chroma only" preset fields (luma bands y[4][*] at 0) */
    private val CHROMA_ONLY: Map<String, JsonPrimitive> = buildMap {
        put("mode", JsonPrimitive("MODE_WAVELETS"))
        put("wavelet_color_mode", JsonPrimitive("MODE_Y0U0V0"))
        put("shadows", JsonPrimitive(0.0))
        put("bias", JsonPrimitive(0.0))
        put("compensate_hilite_pres", JsonPrimitive(false))
        for (b in 0 until 7) put("y[4][$b]", JsonPrimitive(0.0))
    }

    // ------------------------------------------------------------------ building blocks

    /**
     * One slider on one float field: slider = [toSlider](field), field = [fromSlider](slider), clamped to [hard] (the
     * field's limits). An [amount] module (local contrast, haze removal, sharpen, denoise, vignetting, grain) reads its
     * neutral value while it is off, and a move back to the neutral value switches it off, as Lightroom's 0.
     */
    private fun field(
        key: String, group: SimpleGroup, label: String, op: String, path: String,
        softMin: Double, softMax: Double, neutral: Double, hard: ClosedFloatingPointRange<Double>,
        toSlider: (Double) -> Double, fromSlider: (Double) -> Double,
        digits: Int = 0, unit: String = "", amount: Boolean = false,
        tuned: ((ModuleInstance) -> Boolean)? = null,
        extra: ((ModuleInstance, Double) -> Map<String, JsonPrimitive>)? = null,
        scopeNeutral: Double? = null,
    ): (Int) -> SimpleSlider = { id ->
        SimpleSlider(id, key, group, label, softMin, softMax, neutral, digits, unit, scopeNeutral = scopeNeutral,
            read = read@{ inp ->
                val m = inp.first(op) ?: return@read locked(NOTE_MISSING)
                if (inp.masked(m)) return@read SimpleValue(neutral, SimpleState.OFF, NOTE_MASKED_NEW)
                if (amount && !m.enabled) return@read SimpleValue(neutral)
                val f = num(m, path) ?: return@read locked(NOTE_MISSING)
                val v = toSlider(f)
                when {
                    !m.enabled -> SimpleValue(v, SimpleState.OFF, NOTE_OFF)
                    v < softMin - 1e-6 || v > softMax + 1e-6 -> SimpleValue(v.coerceIn(softMin, softMax), SimpleState.CUSTOM, NOTE_RANGE)
                    tuned?.invoke(m) == true -> SimpleValue(v, SimpleState.TUNED, NOTE_TUNED)
                    else -> SimpleValue(v)
                }
            },
            write = write@{ inp, value ->
                val m = inp.first(op) ?: return@write emptyList()
                if (inp.masked(m)) {
                    // every instance has a mask: they stay as they are, and the slider gets an instance of its own
                    val f = fromSlider(value).coerceIn(hard)
                    val off = amount && abs(value - neutral) < 1e-9
                    return@write listOf(SimpleWrite.Instance(op, m.priority, UNMASKED_INSTANCE,
                        mapOf(path to p(f)) + (extra?.invoke(m, f) ?: emptyMap()), on = !off))
                }
                if (amount && abs(value - neutral) < 1e-9) {
                    return@write if (m.enabled) listOf(SimpleWrite.Enable(op, m.priority, false)) else emptyList()
                }
                val f = fromSlider(value).coerceIn(hard)
                listOf(SimpleWrite.Params(op, m.priority, mapOf(path to p(f)) + (extra?.invoke(m, f) ?: emptyMap())))
            },
        )
    }

    private fun custom(
        key: String, group: SimpleGroup, label: String, softMin: Double, softMax: Double, neutral: Double,
        digits: Int = 0, unit: String = "",
        read: (SimpleInput) -> SimpleValue, write: (SimpleInput, Double) -> List<SimpleWrite>,
        reset: ((SimpleInput) -> List<SimpleWrite>)? = null,
    ): (Int) -> SimpleSlider = { id -> SimpleSlider(id, key, group, label, softMin, softMax, neutral, digits, unit, read, write, reset) }

    /**
     * A slider with an instance of its own, labelled [name]: local contrast as texture, denoise as colour noise. It
     * reads the neutral value while the instance is missing or off; the first move away from neutral makes it (after
     * the module's first instance) with [setup] and the slider's field; a move back to neutral switches it off.
     */
    private fun ownInstance(
        key: String, group: SimpleGroup, label: String, op: String, name: String, path: String,
        softMin: Double, softMax: Double, neutral: Double, hard: ClosedFloatingPointRange<Double>,
        toSlider: (Double) -> Double, fromSlider: (Double) -> Double, setup: Map<String, JsonPrimitive>,
    ): (Int) -> SimpleSlider = { id ->
        SimpleSlider(id, key, group, label, softMin, softMax, neutral,
            read = read@{ inp ->
                if (inp.scope != null) return@read locked(NOTE_NOT_IN_MASK)
                val m = inp.named(op, name) ?: return@read if (inp.any(op) == null) locked(NOTE_MISSING) else SimpleValue(neutral)
                if (inp.masked(m)) return@read locked(NOTE_MASKED)
                if (!m.enabled) return@read SimpleValue(neutral)
                val f = num(m, path) ?: return@read locked(NOTE_MISSING)
                rangeChecked(toSlider(f), softMin, softMax)
            },
            write = write@{ inp, value ->
                if (inp.scope != null) return@write emptyList()
                val off = abs(value - neutral) < 1e-9
                val values = mapOf(path to p(fromSlider(value).coerceIn(hard)))
                val m = inp.named(op, name)
                if (m != null) {
                    if (inp.masked(m)) return@write emptyList()
                    return@write when {
                        off -> if (m.enabled) listOf(SimpleWrite.Enable(op, m.priority, false)) else emptyList()
                        else -> listOf(SimpleWrite.Params(op, m.priority, values))
                    }
                }
                val base = inp.first(op) ?: inp.any(op) ?: return@write emptyList()
                listOf(SimpleWrite.Instance(op, base.priority, name, setup + values, on = !off))
            },
        )
    }

    // ------------------------------------------------------------------ contrast: the tone mapper that is on

    /** A tone mapper's contrast field and its darktable default (the slider's 0). */
    private class Mapper(val op: String, val path: String, val c0: Double, val hard: ClosedFloatingPointRange<Double>)

    private val MAPPERS = listOf(
        Mapper("sigmoid", "middle_grey_contrast", 1.5, 0.1..10.0),
        Mapper("agx", "curve_contrast_around_pivot", 3.0, 0.1..10.0),
        Mapper("filmicrgb", "contrast", 1.0, 0.0..5.0),
    )

    /**
     * Owner, 13 Dec 2026: spektrafilm (the film simulation, last in the pipe) makes the picture's tone when it is on, so
     * contrast is its print contrast then (0.5 to 2, default 1), whatever else is on.
     */
    private val SPEKTRAFILM = Mapper("spektrafilm", "print_contrast", 1.0, 0.5..2.0)

    private fun spektrafilmOn(inp: SimpleInput) = inp.first(SPEKTRAFILM.op)?.takeIf { it.enabled }

    private fun mapperOn(inp: SimpleInput): Pair<Mapper, ModuleInstance>? {
        spektrafilmOn(inp)?.let { return SPEKTRAFILM to it }
        val on = MAPPERS.mapNotNull { mp -> inp.first(mp.op)?.takeIf { it.enabled }?.let { mp to it } }
        return on.singleOrNull()
    }

    private fun mappersOn(inp: SimpleInput) = if (spektrafilmOn(inp) != null) 1 else MAPPERS.count { mp -> inp.first(mp.op)?.enabled == true }

    private val contrast = custom("contrast", SimpleGroup.LIGHT, "contrast", -100.0, 100.0, 0.0,
        read = read@{ inp ->
            if (mappersOn(inp) > 1) return@read locked("two tone mappers are on")
            val on = mapperOn(inp)
            if (on == null) {
                val cb = inp.first("colorbalancergb") ?: return@read locked(NOTE_MISSING)
                if (inp.masked(cb)) return@read locked(NOTE_MASKED)
                val v = 200.0 * (num(cb, "contrast") ?: 0.0)
                return@read if (!cb.enabled) SimpleValue(v, SimpleState.OFF, NOTE_OFF) else rangeChecked(v, -100.0, 100.0)
            }
            val (mp, m) = on
            if (inp.masked(m)) return@read locked(NOTE_MASKED)
            val c = num(m, mp.path) ?: return@read locked(NOTE_MISSING)
            if (c <= 0.0) return@read SimpleValue(-100.0, SimpleState.CUSTOM, NOTE_RANGE)
            rangeChecked(100.0 * log2(c / mp.c0), -100.0, 100.0)
        },
        write = write@{ inp, value ->
            if (mappersOn(inp) > 1) return@write emptyList()
            val on = mapperOn(inp)
            if (on == null) {
                val cb = inp.first("colorbalancergb") ?: return@write emptyList()
                if (inp.masked(cb)) return@write emptyList()
                return@write listOf(SimpleWrite.Params(cb.op, cb.priority, mapOf("contrast" to p((value / 200.0).coerceIn(-1.0, 1.0)))))
            }
            val (mp, m) = on
            if (inp.masked(m)) return@write emptyList()
            listOf(SimpleWrite.Params(mp.op, m.priority, mapOf(mp.path to p((mp.c0 * 2.0.pow(value / 100.0)).coerceIn(mp.hard)))))
        })

    private fun rangeChecked(v: Double, lo: Double, hi: Double) =
        if (v < lo - 1e-6 || v > hi + 1e-6) SimpleValue(v.coerceIn(lo, hi), SimpleState.CUSTOM, NOTE_RANGE) else SimpleValue(v)

    // ------------------------------------------------------------------ tone equalizer: five sliders on nine bands

    /** The tone equalizer's nine bands, -8 EV to 0 EV (toneequal.c's field names). */
    val BANDS = listOf("noise", "ultra_deep_blacks", "deep_blacks", "blacks", "shadows", "midtones", "highlights", "whites", "speculars")

    /** Each slider's band shape, EV at +100: blacks, shadows, midtones, highlights, whites. */
    val SHAPES: List<DoubleArray> = listOf(
        doubleArrayOf(1.0, 0.7, 0.3, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0),
        doubleArrayOf(0.3, 0.75, 1.35, 1.5, 0.9, 0.3, 0.0, 0.0, 0.0),
        doubleArrayOf(0.0, 0.0, 0.0, 0.25, 0.75, 1.0, 0.75, 0.25, 0.0),
        doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.15, 0.6, 1.35, 1.5, 0.75),
        doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.2, 0.6, 1.0),
    )

    /** Leftover (EV, any band) above which the band shape is called custom. */
    const val TONE_RESIDUAL = 0.1

    /** Least-squares slider values (-1..1 = -100..100) for [bands], and the largest leftover in any band. */
    fun toneFit(bands: DoubleArray): Pair<DoubleArray, Double> {
        val k = SHAPES.size
        val ata = Array(k) { i -> DoubleArray(k) { j -> (0 until 9).sumOf { b -> SHAPES[i][b] * SHAPES[j][b] } } }
        val atv = DoubleArray(k) { i -> (0 until 9).sumOf { b -> SHAPES[i][b] * bands[b] } }
        val s = solve(ata, atv)
        val res = (0 until 9).maxOf { b -> abs(bands[b] - (0 until k).sumOf { i -> SHAPES[i][b] * s[i] }) }
        return s to res
    }

    /** Gaussian elimination with partial pivoting ([a] is small and well conditioned). */
    private fun solve(a0: Array<DoubleArray>, b0: DoubleArray): DoubleArray {
        val n = b0.size
        val a = Array(n) { a0[it].copyOf() }
        val b = b0.copyOf()
        for (c in 0 until n) {
            val piv = (c until n).maxBy { abs(a[it][c]) }
            val tr = a[c]; a[c] = a[piv]; a[piv] = tr
            val tb = b[c]; b[c] = b[piv]; b[piv] = tb
            for (r in c + 1 until n) {
                val f = a[r][c] / a[c][c]
                for (j in c until n) a[r][j] -= f * a[c][j]
                b[r] -= f * b[c]
            }
        }
        val x = DoubleArray(n)
        for (r in n - 1 downTo 0) x[r] = (b[r] - (r + 1 until n).sumOf { a[r][it] * x[it] }) / a[r][r]
        return x
    }

    private fun bandsOf(m: ModuleInstance): DoubleArray? {
        val v = BANDS.map { num(m, it) ?: return null }
        return v.toDoubleArray()
    }

    private fun tone(key: String, label: String, shape: Int) = custom(key, SimpleGroup.LIGHT, label, -100.0, 100.0, 0.0,
        read = read@{ inp ->
            val m = inp.first("toneequal") ?: return@read locked(NOTE_MISSING)
            if (inp.masked(m)) return@read locked(NOTE_MASKED)
            val bands = bandsOf(m) ?: return@read locked(NOTE_MISSING)
            val (s, res) = toneFit(bands)
            val v = 100.0 * s[shape]
            when {
                !m.enabled -> SimpleValue(v.coerceIn(-100.0, 100.0), SimpleState.OFF, NOTE_OFF)
                res > TONE_RESIDUAL -> SimpleValue(v.coerceIn(-100.0, 100.0), SimpleState.CUSTOM, NOTE_CUSTOM_SHAPE)
                abs(v) > 100.0 + 1e-6 -> SimpleValue(v.coerceIn(-100.0, 100.0), SimpleState.CUSTOM, NOTE_RANGE)
                else -> SimpleValue(v)
            }
        },
        write = write@{ inp, value ->
            val m = inp.first("toneequal") ?: return@write emptyList()
            if (inp.masked(m)) return@write emptyList()
            val bands = bandsOf(m) ?: return@write emptyList()
            val (s, _) = toneFit(bands)
            val delta = value / 100.0 - s[shape].coerceIn(-1.0, 1.0)
            val out = BANDS.indices.associate { b -> BANDS[b] to p((bands[b] + SHAPES[shape][b] * delta).coerceIn(-2.0, 2.0)) }
            listOf(SimpleWrite.Params(m.op, m.priority, out))
        })

    // ------------------------------------------------------------------ white balance

    private const val TINT_DUV = 0.02

    private fun catActive(inp: SimpleInput): ModuleInstance? {
        val cm = inp.first("channelmixerrgb") ?: return null
        if (!cm.enabled || inp.masked(cm)) return null
        val adaptation = word(cm, "adaptation") ?: return null
        if (adaptation == "DT_ADAPTATION_RGB" || adaptation == "4") return null
        val ill = word(cm, "illuminant") ?: return null
        if (ill in listOf("DT_ILLUMINANT_FROM_WB", "11", "DT_ILLUMINANT_PIPE", "0")) return null
        return cm
    }

    /** The colour calibration illuminant's chromaticity as temperature (K) and Duv, with a note on where it comes from. */
    private fun catCct(cm: ModuleInstance): Triple<Double, Double, String?>? {
        val ill = word(cm, "illuminant") ?: return null
        val t = num(cm, "temperature") ?: 5003.0
        val xy = when (ill) {
            "DT_ILLUMINANT_D", "2" -> Planck.daylightXy(t)
            "DT_ILLUMINANT_BB", "6" -> Planck.planckXy(t)
            else -> (num(cm, "x") ?: return null) to (num(cm, "y") ?: return null)
        }
        val (cct, duv) = Planck.cctDuv(xy.first, xy.second)
        val note = when (ill) {
            "DT_ILLUMINANT_CAMERA", "10" -> "as shot in camera"
            "DT_ILLUMINANT_D", "2", "DT_ILLUMINANT_BB", "6", "DT_ILLUMINANT_CUSTOM", "7" -> null
            else -> "illuminant from full mode: moving sets a custom one"
        }
        return Triple(cct, duv, note)
    }

    private fun catWrite(cm: ModuleInstance, cct: Double, duv: Double): List<SimpleWrite> {
        val t = cct.coerceIn(Planck.T_MIN, Planck.T_MAX)
        val (x, y) = Planck.xyAt(t, duv.coerceIn(-0.05, 0.05))
        return listOf(SimpleWrite.Params(cm.op, cm.priority, mapOf(
            "illuminant" to JsonPrimitive("DT_ILLUMINANT_CUSTOM"), "x" to p(x), "y" to p(y), "temperature" to p(t),
        )))
    }

    /** The white balance module's temperature (K) and tint as its panel shows them (bridge action get_wb). */
    private fun wbValues(inp: SimpleInput): Pair<ModuleInstance, Pair<Double, Double>>? {
        val tm = inp.first("temperature") ?: return null
        val v = inp.actionValues[tm.key] ?: return null
        val t = (v["temperature"] as? JsonPrimitive)?.doubleOrNull ?: return null
        val tint = (v["tint"] as? JsonPrimitive)?.doubleOrNull ?: return null
        return tm to (t to tint)
    }

    /** darktable's tint is a factor (below 1 magenta, above 1 green); Lightroom's tint is + for magenta. */
    fun tintToSlider(dt: Double): Double = if (dt <= 0.0) 100.0 else -100.0 * log2(dt)

    fun sliderToTint(s: Double): Double = 2.0.pow(-s / 100.0)

    private fun wbWrite(tm: ModuleInstance, t: Double, tint: Double): List<SimpleWrite> =
        listOf(SimpleWrite.Action(tm.op, tm.priority, "set_wb", JsonObject(mapOf("temperature" to p(t), "tint" to p(tint)))))

    /**
     * White balance's double tap (owner, 13 Dec 2026): back to as shot, the photo's own white balance, not a fixed
     * temperature: colour calibration's illuminant "as shot in camera", or the white balance module's "as shot".
     */
    private fun wbReset(inp: SimpleInput): List<SimpleWrite> {
        val cm = catActive(inp)
        if (cm != null) return listOf(SimpleWrite.Params(cm.op, cm.priority, mapOf("illuminant" to JsonPrimitive("DT_ILLUMINANT_CAMERA"))))
        val tm = inp.first("temperature") ?: return emptyList()
        if (inp.masked(tm)) return emptyList()
        return listOf(SimpleWrite.Action(tm.op, tm.priority, "apply_preset", JsonObject(mapOf("name" to JsonPrimitive("as shot")))))
    }

    private val temperature = custom("temperature", SimpleGroup.WHITE_BALANCE, "temperature", 2000.0, 12000.0, 5000.0, unit = " K",
        read = read@{ inp ->
            val cm = catActive(inp)
            if (cm != null) {
                val (cct, _, note) = catCct(cm) ?: return@read locked(NOTE_MISSING)
                return@read SimpleValue(cct.coerceIn(2000.0, 12000.0), if (note != null && note != "as shot in camera") SimpleState.CUSTOM else SimpleState.EXACT, note)
            }
            val (_, v) = wbValues(inp) ?: return@read locked(NOTE_MISSING)
            rangeChecked(v.first, 2000.0, 12000.0)
        },
        write = write@{ inp, value ->
            val cm = catActive(inp)
            if (cm != null) {
                val (_, duv, _) = catCct(cm) ?: return@write emptyList()
                return@write catWrite(cm, value, duv)
            }
            val (tm, v) = wbValues(inp) ?: return@write emptyList()
            wbWrite(tm, value, v.second)
        }, reset = ::wbReset)

    private val tint = custom("tint", SimpleGroup.WHITE_BALANCE, "tint", -100.0, 100.0, 0.0,
        read = read@{ inp ->
            val cm = catActive(inp)
            if (cm != null) {
                val (_, duv, note) = catCct(cm) ?: return@read locked(NOTE_MISSING)
                val v = -100.0 * duv / TINT_DUV
                return@read SimpleValue(v.coerceIn(-100.0, 100.0), if (note != null && note != "as shot in camera") SimpleState.CUSTOM else SimpleState.EXACT, note)
            }
            val (_, v) = wbValues(inp) ?: return@read locked(NOTE_MISSING)
            rangeChecked(tintToSlider(v.second), -100.0, 100.0)
        },
        write = write@{ inp, value ->
            val cm = catActive(inp)
            if (cm != null) {
                val (cct, _, _) = catCct(cm) ?: return@write emptyList()
                return@write catWrite(cm, cct, -value / 100.0 * TINT_DUV)
            }
            val (tm, v) = wbValues(inp) ?: return@write emptyList()
            wbWrite(tm, v.first, sliderToTint(value))
        }, reset = ::wbReset)

    // ------------------------------------------------------------------ colour mixer (colour equalizer)

    private fun mixer(key: String, label: String, prefix: String, toSlider: (Double) -> Double, fromSlider: (Double) -> Double,
                      hard: ClosedFloatingPointRange<Double>) = custom(key, SimpleGroup.MIXER, label, -100.0, 100.0, 0.0,
        read = read@{ inp ->
            val m = inp.first("colorequal") ?: return@read locked(NOTE_MISSING)
            if (inp.masked(m)) return@read locked(NOTE_MASKED)
            val f = num(m, prefix + inp.colour.key) ?: return@read locked(NOTE_MISSING)
            val v = toSlider(f)
            if (!m.enabled) SimpleValue(v.coerceIn(-100.0, 100.0), SimpleState.OFF, NOTE_OFF) else rangeChecked(v, -100.0, 100.0)
        },
        write = write@{ inp, value ->
            val m = inp.first("colorequal") ?: return@write emptyList()
            if (inp.masked(m)) return@write emptyList()
            listOf(SimpleWrite.Params(m.op, m.priority, mapOf(prefix + inp.colour.key to p(fromSlider(value).coerceIn(hard)))))
        })

    // ------------------------------------------------------------------ colour grading (color balance rgb)

    private fun grading(key: String, label: String, suffix: String, softMin: Double, softMax: Double, scale: Double,
                        hard: ClosedFloatingPointRange<Double>, unit: String = "") =
        custom(key, SimpleGroup.GRADING, label, softMin, softMax, 0.0, unit = unit,
            read = read@{ inp ->
                val m = inp.first("colorbalancergb") ?: return@read locked(NOTE_MISSING)
                if (inp.masked(m)) return@read locked(NOTE_MASKED)
                val f = num(m, inp.range.key + suffix) ?: return@read locked(NOTE_MISSING)
                val v = f * scale
                if (!m.enabled) SimpleValue(v.coerceIn(softMin, softMax), SimpleState.OFF, NOTE_OFF) else rangeChecked(v, softMin, softMax)
            },
            write = write@{ inp, value ->
                val m = inp.first("colorbalancergb") ?: return@write emptyList()
                if (inp.masked(m)) return@write emptyList()
                listOf(SimpleWrite.Params(m.op, m.priority, mapOf(inp.range.key + suffix to p((value / scale).coerceIn(hard)))))
            })

    /** Balance b (-1..1) and blending k (0..1) from the two fall-off weights, and back (plan section 4). */
    fun balanceBlending(ws: Double, wh: Double): Pair<Double, Double> =
        0.5 * log2(wh / ws) to 0.25 * log2(wh * ws) + 0.5

    fun weights(b: Double, k: Double): Pair<Double, Double> =
        2.0.pow(-b + 2 * k - 1).coerceIn(0.0, 3.0) to 2.0.pow(b + 2 * k - 1).coerceIn(0.0, 3.0)

    private fun weightsSlider(key: String, label: String, balance: Boolean) =
        custom(key, SimpleGroup.GRADING, label, if (balance) -100.0 else 0.0, 100.0, if (balance) 0.0 else 50.0,
            read = read@{ inp ->
                val m = inp.first("colorbalancergb") ?: return@read locked(NOTE_MISSING)
                if (inp.masked(m)) return@read locked(NOTE_MASKED)
                val ws = num(m, "shadows_weight") ?: return@read locked(NOTE_MISSING)
                val wh = num(m, "highlights_weight") ?: return@read locked(NOTE_MISSING)
                if (ws <= 0.0 || wh <= 0.0) return@read SimpleValue(if (balance) 0.0 else 50.0, SimpleState.CUSTOM, NOTE_RANGE)
                val (b, k) = balanceBlending(ws, wh)
                val v = 100.0 * if (balance) b else k
                if (!m.enabled) SimpleValue(v, SimpleState.OFF, NOTE_OFF) else rangeChecked(v, if (balance) -100.0 else 0.0, 100.0)
            },
            write = write@{ inp, value ->
                val m = inp.first("colorbalancergb") ?: return@write emptyList()
                if (inp.masked(m)) return@write emptyList()
                val ws = (num(m, "shadows_weight") ?: 1.0).coerceAtLeast(0.01)
                val wh = (num(m, "highlights_weight") ?: 1.0).coerceAtLeast(0.01)
                val (b0, k0) = balanceBlending(ws, wh)
                val (s, h) = if (balance) weights(value / 100.0, k0) else weights(b0, value / 100.0)
                listOf(SimpleWrite.Params(m.op, m.priority, mapOf("shadows_weight" to p(s), "highlights_weight" to p(h))))
            })

    // ------------------------------------------------------------------ grain size: darktable's coarseness on a log scale

    private const val GRAIN_SCALE_FACTOR = 213.2
    private const val GRAIN_MIN = 20.0 / GRAIN_SCALE_FACTOR
    private const val GRAIN_MAX = 6400.0 / GRAIN_SCALE_FACTOR

    fun grainSize(scale: Double): Double = 100.0 * ln(scale.coerceAtLeast(GRAIN_MIN) / GRAIN_MIN) / ln(GRAIN_MAX / GRAIN_MIN)

    fun grainScale(size: Double): Double = GRAIN_MIN * (GRAIN_MAX / GRAIN_MIN).pow(size / 100.0)

    // ------------------------------------------------------------------ film: spektrafilm's own controls

    /**
     * Owner, 13 Dec 2026: a spektrafilm effect with its own switch ([onPath]) and strength ([amountPath], darktable's
     * default 1): 0 switches the effect off, 50 is the default strength, 100 twice it.
     */
    private fun filmAmount(key: String, label: String, onPath: String, amountPath: String): (Int) -> SimpleSlider =
        custom(key, SimpleGroup.TONE_MAPPER, label, 0.0, 100.0, 50.0,
            read = read@{ inp ->
                val m = inp.first(SPEKTRAFILM.op) ?: return@read locked(NOTE_MISSING)
                if (inp.masked(m)) return@read locked(NOTE_MASKED)
                val on = word(m, onPath)?.let { it == "true" || it == "1" } ?: true
                val v = if (!on) 0.0 else 50.0 * (num(m, amountPath) ?: 1.0)
                if (!m.enabled) SimpleValue(v, SimpleState.OFF, NOTE_OFF) else rangeChecked(v, 0.0, 100.0)
            },
            write = write@{ inp, value ->
                val m = inp.first(SPEKTRAFILM.op) ?: return@write emptyList()
                if (inp.masked(m)) return@write emptyList()
                val values = if (value < 1e-9) mapOf(onPath to JsonPrimitive(false))
                else mapOf(onPath to JsonPrimitive(true), amountPath to p((value / 50.0).coerceIn(0.0, 8.0)))
                listOf(SimpleWrite.Params(m.op, m.priority, values))
            })

    private val filmGrain = filmAmount("film_grain", "film grain", "grain_on", "grain_amount")

    // ------------------------------------------------------------------ the tone mapper (owner, 20 Dec 2026)

    /** The tone mappers simplified mode chooses between, in the order it offers them (darktable's module names). */
    val TONE_MAPPERS = listOf("sigmoid", "agx", "filmicrgb", "spektrafilm")

    /** The tone mappers that are on (the first instance of each). */
    fun toneMappersOn(inp: SimpleInput): List<String> = TONE_MAPPERS.filter { inp.first(it)?.enabled == true }

    /**
     * The tone mapper that makes the picture's tone: spektrafilm when it is on (it comes last and makes its own print),
     * else the one of the others that is on; null when none is on or two are.
     */
    fun toneMapper(inp: SimpleInput): String? = mapperOn(inp)?.first?.op

    /** What choosing [op] (null: none) writes: that one on, the other tone mappers off. One history step. */
    fun chooseToneMapper(inp: SimpleInput, op: String?): List<SimpleWrite> = TONE_MAPPERS.mapNotNull { t ->
        val m = inp.first(t) ?: return@mapNotNull null
        if (m.enabled == (t == op)) null else SimpleWrite.Enable(t, m.priority, t == op)
    }

    private fun onlyWith(vararg ops: String): (SimpleInput) -> Boolean = { inp -> toneMapper(inp) in ops }

    /** A slider of the tone mapper group shown only while one of [ops] is the tone mapper. */
    private fun withMapper(b: (Int) -> SimpleSlider, vararg ops: String): (Int) -> SimpleSlider = { id ->
        val sl = b(id)
        SimpleSlider(id, sl.key, sl.group, sl.label, sl.softMin, sl.softMax, sl.neutral, sl.digits, sl.unit, sl.read, sl.write, sl.reset,
            sl.scopeNeutral, shownIf = onlyWith(*ops))
    }

    /** One tone mapper's field behind a slider shared by several (white and black relative exposure, balance). */
    private class MapperField(val path: String, val default: Double, val hard: ClosedFloatingPointRange<Double>,
                              val toSlider: (Double) -> Double, val fromSlider: (Double) -> Double)

    /**
     * A slider on the field of whichever tone mapper is on ([fields] by module name): the white and black points of AgX
     * and filmic rgb (EV from middle grey, so they follow the exposure slider), sigmoid's skew and filmic's balance.
     * A double tap writes the field's darktable default for that tone mapper.
     */
    private fun mapperSlider(key: String, label: String, softMin: Double, softMax: Double, neutral: Double, digits: Int, unit: String,
                             fields: Map<String, MapperField>): (Int) -> SimpleSlider = { id ->
        SimpleSlider(id, key, SimpleGroup.TONE_MAPPER, label, softMin, softMax, neutral, digits, unit,
            read = read@{ inp ->
                val op = toneMapper(inp) ?: return@read locked(NOTE_MISSING)
                val f = fields[op] ?: return@read locked(NOTE_MISSING)
                val m = inp.first(op) ?: return@read locked(NOTE_MISSING)
                if (inp.masked(m)) return@read locked(NOTE_MASKED)
                rangeChecked(f.toSlider(num(m, f.path) ?: f.default), softMin, softMax)
            },
            write = write@{ inp, value ->
                val op = toneMapper(inp) ?: return@write emptyList()
                val f = fields[op] ?: return@write emptyList()
                val m = inp.first(op) ?: return@write emptyList()
                if (inp.masked(m)) return@write emptyList()
                listOf(SimpleWrite.Params(op, m.priority, mapOf(f.path to p(f.fromSlider(value).coerceIn(f.hard)))))
            },
            reset = reset@{ inp ->
                val op = toneMapper(inp) ?: return@reset emptyList()
                val f = fields[op] ?: return@reset emptyList()
                val m = inp.first(op) ?: return@reset emptyList()
                if (inp.masked(m)) emptyList() else listOf(SimpleWrite.Params(op, m.priority, mapOf(f.path to p(f.default))))
            },
            shownIf = onlyWith(*fields.keys.toTypedArray()))
    }

    private val same: (Double) -> Double = { it }

    private val toneWhite = mapperSlider("tone_white", "white point", 1.0, 12.0, 6.5, 2, " EV", mapOf(
        "agx" to MapperField("range_white_relative_ev", 6.5, 0.1..20.0, same, same),
        "filmicrgb" to MapperField("white_point_source", 4.0, 0.1..16.0, same, same),
    ))

    private val toneBlack = mapperSlider("tone_black", "black point", -16.0, -2.0, -10.0, 2, " EV", mapOf(
        "agx" to MapperField("range_black_relative_ev", -10.0, -20.0..-0.1, same, same),
        "filmicrgb" to MapperField("black_point_source", -8.0, -16.0..-0.1, same, same),
    ))

    private val toneBalance = mapperSlider("tone_balance", "shadows ↔ highlights", -100.0, 100.0, 0.0, 0, "", mapOf(
        "sigmoid" to MapperField("contrast_skewness", 0.0, -1.0..1.0, { it * 100.0 }, { it / 100.0 }),
        "filmicrgb" to MapperField("balance", 0.0, -50.0..50.0, { it * 2.0 }, { it / 2.0 }),
    ))

    /** The light group's contrast, also in the tone mapper group (it is the tone mapper's contrast while one is on). */
    private val toneContrast: (Int) -> SimpleSlider = { id ->
        val c = contrast(id)
        SimpleSlider(id, "tone_contrast", SimpleGroup.TONE_MAPPER, c.label, c.softMin, c.softMax, c.neutral, c.digits, c.unit, c.read, c.write,
            c.reset, shownIf = { inp -> toneMapper(inp) != null })
    }

    /**
     * Owner, 13 Dec 2026: while spektrafilm is on, the effects group's grain is spektrafilm's film grain (two grains
     * would stack) and grain size is locked (spektrafilm's grain follows the film).
     */
    private fun onFilm(base: (Int) -> SimpleSlider, film: ((Int) -> SimpleSlider)?): (Int) -> SimpleSlider = { id ->
        val b = base(id)
        val f = film?.invoke(id)
        SimpleSlider(id, b.key, b.group, b.label, b.softMin, b.softMax, b.neutral, b.digits, b.unit,
            read = { inp -> if (spektrafilmOn(inp) == null) b.read(inp) else f?.read(inp) ?: locked(NOTE_FILM_GRAIN) },
            write = { inp, v -> if (spektrafilmOn(inp) == null) b.write(inp, v) else f?.write(inp, v) ?: emptyList() },
            reset = b.reset, scopeNeutral = b.scopeNeutral, shownIf = b.shownIf)
    }

    // ------------------------------------------------------------------ the sliders, group by group

    private val builders: List<(Int) -> SimpleSlider> = listOf(
        // the tone mapper (owner, 20 Dec 2026): first; the choice and spektrafilm's film stock are above the sliders
        // (SimplePanel); each slider shows only with the tone mappers it works on
        toneContrast, toneWhite, toneBlack, toneBalance,
        temperature,
        tint,
        // neutral = darktable's default for a raw in the scene-referred workflow (exposure.c reload_defaults: +0.7 EV),
        // so a double tap returns to the photo's default as the full module's slider does
        field("exposure", SimpleGroup.LIGHT, "exposure", "exposure", "exposure", -5.0, 5.0, 0.7, -18.0..18.0,
            { it }, { it }, digits = 2, unit = " EV", scopeNeutral = 0.0),
        contrast,
        tone("highlights", "highlights", 3),
        tone("shadows", "shadows", 1),
        tone("whites", "whites", 4),
        tone("blacks", "blacks", 0),
        tone("midtones", "midtones", 2),
        field("clarity", SimpleGroup.PRESENCE, "clarity", "bilat", "detail", -100.0, 100.0, 0.0, -1.0..4.0,
            { it * 100.0 }, { it / 100.0 }, amount = true),
        // texture (owner, 13 Dec 2026): a second local contrast instance in bilateral grid mode with a fine
        // coarseness, so it works on medium detail and leaves clarity's local laplacian instance alone
        ownInstance("texture", SimpleGroup.PRESENCE, "texture", "bilat", TEXTURE_INSTANCE, "detail", -100.0, 100.0, 0.0,
            -1.0..4.0, { it * 100.0 }, { it / 100.0 },
            mapOf("mode" to JsonPrimitive("s_mode_bilateral"), "sigma_s" to p(TEXTURE_COARSENESS), "sigma_r" to p(20.0), "midtone" to p(0.5))),
        field("dehaze", SimpleGroup.PRESENCE, "dehaze", "hazeremoval", "strength", -100.0, 100.0, 0.0, -1.0..1.0,
            { it * 100.0 }, { it / 100.0 }, amount = true),
        field("vibrance", SimpleGroup.PRESENCE, "vibrance", "colorbalancergb", "vibrance", -100.0, 100.0, 0.0, -1.0..1.0,
            { it * 100.0 }, { it / 100.0 }),
        field("saturation", SimpleGroup.PRESENCE, "saturation", "colorbalancergb", "chroma_global", -100.0, 100.0, 0.0, -1.0..1.0,
            { it * 100.0 }, { it / 100.0 }),
        mixer("mixer_hue", "hue", "hue_", { it / 0.3 }, { it * 0.3 }, -180.0..180.0),
        mixer("mixer_saturation", "saturation", "sat_", { (it - 1.0) * 100.0 }, { 1.0 + it / 100.0 }, 0.0..2.0),
        mixer("mixer_luminance", "luminance", "bright_", { if (it <= 0.0) -1000.0 else 100.0 * log2(it) }, { 2.0.pow(it / 100.0) }, 0.0..2.0),
        grading("grading_hue", "hue", "_H", 0.0, 360.0, 1.0, 0.0..360.0, unit = "°"),
        grading("grading_strength", "strength", "_C", 0.0, 100.0, 100.0, 0.0..1.0),
        grading("grading_luminance", "luminance", "_Y", -100.0, 100.0, 100.0, -1.0..1.0),
        weightsSlider("grading_balance", "balance", balance = true),
        weightsSlider("grading_blending", "blending", balance = false),
        field("sharpening", SimpleGroup.DETAIL, "sharpening", "sharpen", "amount", 0.0, 150.0, 0.0, 0.0..2.0,
            { it * 100.0 }, { it / 100.0 }, amount = true),
        field("sharpen_radius", SimpleGroup.DETAIL, "radius", "sharpen", "radius", 0.5, 3.0, 2.0, 0.0..99.0,
            { it }, { it }, digits = 1, unit = " px"),
        field("noise", SimpleGroup.DETAIL, "noise reduction", "denoiseprofile", "strength", 0.0, 100.0, 0.0, 0.001..4.0,
            { it * 50.0 }, { it / 50.0 }, amount = true),
        // colour noise (owner, 13 Dec 2026): a second denoise (profiled) instance set as darktable's built-in preset
        // "wavelets: chroma only" (denoiseprofile.c init_presets): wavelets in Y0U0V0 with the luma bands at 0
        ownInstance("color_noise", SimpleGroup.DETAIL, "color noise", "denoiseprofile", COLOR_NOISE_INSTANCE, "strength",
            0.0, 100.0, 0.0, 0.001..4.0, { it * 50.0 }, { it / 50.0 }, CHROMA_ONLY),
        field("vignette", SimpleGroup.EFFECTS, "vignette", "vignette", "brightness", -100.0, 100.0, 0.0, -1.0..1.0,
            { it * 100.0 }, { it / 100.0 }, amount = true,
            tuned = { m -> val b = num(m, "brightness") ?: 0.0; abs((num(m, "saturation") ?: 0.0) - b / 2) > 0.01 },
            extra = { _, f -> mapOf("saturation" to p(f / 2)) }),
        field("vignette_midpoint", SimpleGroup.EFFECTS, "midpoint", "vignette", "scale", 0.0, 100.0, 50.0, 0.0..200.0,
            { it / 1.6 }, { it * 1.6 }),
        field("vignette_feather", SimpleGroup.EFFECTS, "feather", "vignette", "falloff_scale", 0.0, 100.0, 50.0, 0.0..200.0,
            { it }, { it }),
        onFilm(field("grain", SimpleGroup.EFFECTS, "grain", "grain", "strength", 0.0, 100.0, 0.0, 0.0..100.0,
            { it }, { it }, amount = true), filmGrain),
        onFilm(field("grain_size", SimpleGroup.EFFECTS, "grain size", "grain", "scale", 0.0, 100.0, grainSize(1600.0 / GRAIN_SCALE_FACTOR),
            GRAIN_MIN..GRAIN_MAX, { grainSize(it) }, { grainScale(it) }), null),
        // spektrafilm (owner, 13 Dec 2026): print exposure, halation and grain while it is the tone mapper; the film
        // stock is a list above them (SimplePanel), spektrafilm's own computed list
        withMapper(field("film_print_exposure", SimpleGroup.TONE_MAPPER, "print exposure", "spektrafilm", "print_exposure_ev", -3.0, 3.0, 0.0, -3.0..3.0,
            { it }, { it }, digits = 2, unit = " EV"), "spektrafilm"),
        withMapper(filmAmount("film_halation", "halation", "halation_on", "halation_amount"), "spektrafilm"),
        withMapper(filmGrain, "spektrafilm"),
    )

    val all: List<SimpleSlider> = builders.mapIndexed { i, b -> inMask(b(i)) }

    /** Inside a mask, a slider whose module is not offered there says so (the module is there for the whole photo). */
    private fun inMask(sl: SimpleSlider): SimpleSlider = SimpleSlider(sl.id, sl.key, sl.group, sl.label, sl.softMin, sl.softMax, sl.neutral,
        sl.digits, sl.unit, read = { inp ->
            val v = sl.read(inp)
            if (inp.scope != null && v.state == SimpleState.LOCKED && v.note == NOTE_MISSING) v.copy(note = NOTE_NOT_IN_MASK) else v
        }, write = sl.write, reset = sl.reset, scopeNeutral = sl.scopeNeutral, shownIf = sl.shownIf)

    fun of(group: SimpleGroup): List<SimpleSlider> = all.filter { it.group == group }

    fun byKey(key: String): SimpleSlider = all.first { it.key == key }

    /** Whether any slider of [group] is away from its neutral value (the group's edit dot; temperature has no neutral value). */
    fun edited(group: SimpleGroup, inp: SimpleInput): Boolean = edited(of(group), inp)

    /** Whether any of [sliders] is away from its neutral value (a simplified layout group's edit dot). */
    fun edited(sliders: List<SimpleSlider>, inp: SimpleInput): Boolean = sliders.filter { it.key != "temperature" }.any { sl ->
        val v = sl.read(inp)
        v.state != SimpleState.LOCKED && v.state != SimpleState.OFF && abs(v.value - sl.neutralIn(inp)) > 0.5 * 10.0.pow(-sl.digits)
    }
}

/**
 * Correlated colour temperature and Duv (CIE 1960 uv) to and from xy chromaticity: the Planckian locus by Kim et al.'s
 * cubic fit (1667 K to 25000 K), CIE daylight for the D illuminant, and the nearest locus point by a search on the mired
 * scale (Duv positive above the locus, toward green).
 */
object Planck {
    const val T_MIN = 1667.0
    const val T_MAX = 25000.0

    fun planckXy(t0: Double): Pair<Double, Double> {
        val t = t0.coerceIn(T_MIN, T_MAX)
        val t2 = t * t
        val t3 = t2 * t
        val x = if (t <= 4000.0) -0.2661239e9 / t3 - 0.2343589e6 / t2 + 0.8776956e3 / t + 0.179910
        else -3.0258469e9 / t3 + 2.1070379e6 / t2 + 0.2226347e3 / t + 0.240390
        val x2 = x * x
        val x3 = x2 * x
        val y = when {
            t <= 2222.0 -> -1.1063814 * x3 - 1.34811020 * x2 + 2.18555832 * x - 0.20219683
            t <= 4000.0 -> -0.9549476 * x3 - 1.37418593 * x2 + 2.09137015 * x - 0.16748867
            else -> 3.0817580 * x3 - 5.87338670 * x2 + 3.75112997 * x - 0.37001483
        }
        return x to y
    }

    fun daylightXy(t0: Double): Pair<Double, Double> {
        val t = t0.coerceIn(4000.0, 25000.0)
        val x = if (t <= 7000.0) -4.6070e9 / (t * t * t) + 2.9678e6 / (t * t) + 0.09911e3 / t + 0.244063
        else -2.0064e9 / (t * t * t) + 1.9018e6 / (t * t) + 0.24748e3 / t + 0.237040
        return x to (-3.0 * x * x + 2.87 * x - 0.275)
    }

    fun uv(x: Double, y: Double): Pair<Double, Double> {
        val d = -2 * x + 12 * y + 3
        return 4 * x / d to 6 * y / d
    }

    fun xy(u: Double, v: Double): Pair<Double, Double> {
        val d = 2 * u - 8 * v + 4
        return 3 * u / d to 2 * v / d
    }

    private fun locusUv(t: Double) = planckXy(t).let { uv(it.first, it.second) }

    /** The locus' unit normal at [t], pointing above it (larger v). */
    private fun normal(t: Double): Pair<Double, Double> {
        val a = locusUv(t * 0.995)
        val b = locusUv(t * 1.005)
        var nu = -(b.second - a.second)
        var nv = b.first - a.first
        val len = kotlin.math.sqrt(nu * nu + nv * nv)
        nu /= len; nv /= len
        return if (nv < 0) -nu to -nv else nu to nv
    }

    /** The chromaticity at temperature [t] and [duv] from the locus. */
    fun xyAt(t: Double, duv: Double): Pair<Double, Double> {
        val (u, v) = locusUv(t)
        val (nu, nv) = normal(t)
        return xy(u + duv * nu, v + duv * nv)
    }

    /** Temperature (K) and Duv of the chromaticity (x, y). */
    fun cctDuv(x: Double, y: Double): Pair<Double, Double> {
        val (u, v) = uv(x, y)
        fun dist(mired: Double): Double { val (lu, lv) = locusUv(1e6 / mired); return (lu - u) * (lu - u) + (lv - v) * (lv - v) }
        val lo = 1e6 / T_MAX
        val hi = 1e6 / T_MIN
        var best = lo
        var bestD = Double.MAX_VALUE
        val steps = 400
        for (i in 0..steps) {
            val m = lo + (hi - lo) * i / steps
            val d = dist(m)
            if (d < bestD) { bestD = d; best = m }
        }
        val step = (hi - lo) / steps
        var a = (best - step).coerceAtLeast(lo)
        var b = (best + step).coerceAtMost(hi)
        repeat(60) {
            val m1 = a + (b - a) / 3
            val m2 = b - (b - a) / 3
            if (dist(m1) < dist(m2)) b = m2 else a = m1
        }
        val t = 1e6 / ((a + b) / 2)
        val (lu, lv) = locusUv(t)
        val (nu, nv) = normal(t)
        val duv = (u - lu) * nu + (v - lv) * nv
        return t to duv
    }
}
