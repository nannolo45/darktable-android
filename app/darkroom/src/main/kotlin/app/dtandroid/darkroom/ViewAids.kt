// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.ClippingIndicator
import app.dtandroid.engine.api.DisplayAids
import app.dtandroid.engine.api.RawIndicator
import app.dtandroid.schema.PickSelection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.io.File

/*
 * Brief X6: the darkroom's viewing aids (desktop: the bottom toolbar's buttons and popovers, the scopes, the global
 * colour picker and the navigation zoom; https://docs.darktable.org/usermanual/development/en/darkroom/). On the phone
 * they live in a "view" sheet reached from the photo menu. The raw overexposed and clipping indicators and focus
 * peaking are darktable's own (render option "display"); guides, scopes, colour assessment and the picker's numbers are
 * drawn by the app from the preview's pixels, as desktop draws them over its picture.
 */

/** Desktop's "clipping preview mode" (iop/overexposed.c): which pixels count as clipped. */
enum class ClipMode(val key: String, val label: String) {
    GAMUT("gamut", "full gamut"), ANY_RGB("any_rgb", "any RGB channel"), LUMINANCE("luminance", "luminance only"),
    SATURATION("saturation", "saturation only");
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } }
}

/** Desktop's clipping "color scheme": the upper and lower marks. */
enum class ClipScheme(val key: String, val label: String) {
    BLACK_WHITE("black_white", "black & white"), RED_BLUE("red_blue", "red & blue"), PURPLE_GREEN("purple_green", "purple & green");
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } }
}

/** Desktop's raw overexposed "mode" (iop/rawoverexposed.c). */
enum class RawMode(val key: String, val label: String) {
    CFA("cfa", "mark with CFA color"), SOLID("solid", "mark with solid color"), FALSE_COLOR("false_color", "false color");
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } }
}

/** Desktop's raw overexposed "color scheme" (the solid colour). */
enum class RawColor(val key: String, val label: String) {
    RED("red", "red"), GREEN("green", "green"), BLUE("blue", "blue"), BLACK("black", "black");
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } }
}

/** Desktop's guide types (gui/guides.c, in its order); [flips]: the guide can be flipped ("support_flip"). */
enum class GuideType(val key: String, val label: String, val flips: Boolean) {
    GRID("grid", "grid", false),
    THIRDS("rules of thirds", "rules of thirds", false),
    METERING("metering", "metering", false),
    PERSPECTIVE("perspective", "perspective", false),
    DIAGONAL("diagonal method", "diagonal method", false),
    TRIANGLES("harmonious triangles", "harmonious triangles", true),
    GOLDEN_SECTIONS("golden sections", "golden sections", true),
    GOLDEN_SPIRAL("golden spiral", "golden spiral", true),
    GOLDEN_SPIRAL_SECTIONS("golden spiral sections", "golden spiral sections", true),
    GOLDEN_MEAN("golden mean (all guides)", "golden mean (all guides)", true);
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } }
}

/** Desktop's guide "flip". */
enum class GuideFlip(val key: String, val label: String, val x: Boolean, val y: Boolean) {
    NONE("none", "none", false, false), HORIZONTAL("horizontally", "horizontally", true, false),
    VERTICAL("vertically", "vertically", false, true), BOTH("both", "both", true, true);
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } }
}

/** Desktop's guide "overlay color" (dt_dev_overlay_colors_t). */
enum class OverlayColor(val key: String, val label: String) {
    GRAY("gray", "gray"), RED("red", "red"), GREEN("green", "green"), YELLOW("yellow", "yellow"), CYAN("cyan", "cyan"),
    MAGENTA("magenta", "magenta");
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } }
}

/** The scopes' modes (src/libs/scopes), in desktop's cycle order; a tap on the scope goes to the next. */
enum class ScopeMode(val key: String, val label: String) {
    HISTOGRAM("histogram", "histogram"), WAVEFORM("waveform", "waveform"), PARADE("parade", "RGB parade"),
    VECTORSCOPE("vectorscope", "vectorscope");
    fun next(): ScopeMode = entries[(ordinal + 1) % entries.size]
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } }
}

/** The vectorscope's colour space (dt_scopes_vec_vectorscope_type_names). */
enum class VectorType(val key: String, val label: String) {
    UV("uv", "u*v*"), AZBZ("azbz", "AzBz"), RYB("ryb", "RYB");
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } }
}

/**
 * Desktop's colour harmonies (libs/scopes/vectorscope.c _vec_color_harmonies): sector centres in turns and their radius
 * (0..1); drawn over the RYB vectorscope only, as desktop.
 */
enum class Harmony(val key: String, val label: String, val angles: List<Double>, val lengths: List<Double>) {
    NONE("none", "none", emptyList(), emptyList()),
    MONOCHROMATIC("monochromatic", "monochromatic", listOf(0.0), listOf(0.8)),
    ANALOGOUS("analogous", "analogous", listOf(-1 / 12.0, 0.0, 1 / 12.0), listOf(0.5, 0.8, 0.5)),
    ANALOGOUS_COMPLEMENTARY("analogous complementary", "analogous complementary", listOf(-1 / 12.0, 0.0, 1 / 12.0, 6 / 12.0), listOf(0.5, 0.8, 0.5, 0.5)),
    COMPLEMENTARY("complementary", "complementary", listOf(0.0, 6 / 12.0), listOf(0.8, 0.5)),
    SPLIT_COMPLEMENTARY("split complementary", "split complementary", listOf(0.0, 5 / 12.0, 7 / 12.0), listOf(0.8, 0.5, 0.5)),
    DYAD("dyad", "dyad", listOf(-1 / 12.0, 1 / 12.0), listOf(0.8, 0.8)),
    TRIAD("triad", "triad", listOf(0.0, 4 / 12.0, 8 / 12.0), listOf(0.8, 0.5, 0.5)),
    TETRAD("tetrad", "tetrad", listOf(-1 / 12.0, 1 / 12.0, 5 / 12.0, 7 / 12.0), listOf(0.8, 0.8, 0.5, 0.5)),
    SQUARE("square", "square", listOf(0.0, 3 / 12.0, 6 / 12.0, 9 / 12.0), listOf(0.8, 0.5, 0.5, 0.5));
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } }

    /**
     * The sectors as (start, end) in turns, with [rotation] in degrees and half-width [halfWidth] in turns, kept from
     * overlapping their neighbours as desktop does (span = min(width, half the gap)).
     */
    fun sectors(rotation: Double, halfWidth: Double): List<Pair<Double, Double>> = angles.indices.map { i ->
        val s1 = if (i > 0) minOf(halfWidth, (angles[i] - angles[i - 1]) / 2) else halfWidth
        val s2 = if (i < angles.size - 1) minOf(halfWidth, (angles[i + 1] - angles[i]) / 2) else halfWidth
        (angles[i] - s1 + rotation / 360.0) to (angles[i] + s2 + rotation / 360.0)
    }
}

/** Desktop's harmony width (dt_scopes_vec_color_harmony_width), in turns either side of a sector's centre. */
enum class HarmonyWidth(val key: String, val label: String, val halfTurns: Double) {
    NORMAL("normal", "normal", 0.5 / 12), LARGE("large", "large", 0.75 / 12), NARROW("narrow", "narrow", 0.25 / 12), LINE("line", "line", 0.0);
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } }
}

/** The global colour picker's "color mode" (libs/colorpicker.c). */
enum class PickerMode(val key: String, val label: String) {
    RGB("rgb", "RGB"), LAB("lab", "Lab"), LCH("lch", "LCh"), HSL("hsl", "HSL"), HSV("hsv", "HSV"), HEX("hex", "Hex"), NONE("none", "none");
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } }
}

/** The global colour picker's "statistic". */
enum class PickerStat(val key: String, val label: String) {
    MEAN("mean", "mean"), MIN("min", "min"), MAX("max", "max");
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } }
}

/** The navigation zoom presets the view sheet offers (desktop: navigation module's zoom). */
enum class ZoomPreset(val label: String, val percent: Int?) {
    FIT("fit", null), FILL("fill", null), P50("50%", 50), P100("100%", 100), P200("200%", 200)
}

/**
 * The view aids as chosen (kept in `<file>`; desktop keeps them in darktablerc). Defaults are desktop's
 * (darktableconfig.xml.in and the popovers: clipping full gamut, red & blue, -12.69 EV, 99.99 %; raw mark with CFA
 * colour, red, 1.0; guides rules of thirds, gray, contrast 0.5, grid 3 x 3 with 3 subdivisions; scopes logarithmic,
 * horizontal waveform, u*v*).
 */
data class ViewAidsPrefs(
    val rawOn: Boolean = false,
    val rawMode: RawMode = RawMode.CFA,
    val rawColor: RawColor = RawColor.RED,
    val rawThreshold: Double = 1.0,
    val clipOn: Boolean = false,
    val clipMode: ClipMode = ClipMode.GAMUT,
    val clipScheme: ClipScheme = ClipScheme.RED_BLUE,
    val clipLower: Double = -12.69,
    val clipUpper: Double = 99.99,
    val guidesOn: Boolean = false,
    val guide: GuideType = GuideType.THIRDS,
    val gridH: Int = 3,
    val gridV: Int = 3,
    val gridSub: Int = 3,
    val flip: GuideFlip = GuideFlip.NONE,
    val overlayColor: OverlayColor = OverlayColor.GRAY,
    val contrast: Double = 0.5,
    val scopeOn: Boolean = false,
    val scopeMode: ScopeMode = ScopeMode.HISTOGRAM,
    val scopeLog: Boolean = true,
    val waveVertical: Boolean = false,
    val vectorType: VectorType = VectorType.UV,
    val vectorLog: Boolean = true,
    val harmony: Harmony = Harmony.NONE,
    val harmonyWidth: HarmonyWidth = HarmonyWidth.NORMAL,
    val harmonyRotation: Int = 0,
    /** colour harmonizer's "vectorscope two-way sync" (plugins/darkroom/colorharmonizer/sync_to_vectorscope, default off) */
    val harmonizerSync: Boolean = false,
    /** where the scope box sits: fractions of the free room left/right and top/bottom (1, 0: top right) */
    val scopeX: Double = 1.0,
    val scopeY: Double = 0.0,
    val focusPeaking: Boolean = false,
    /** colour assessment (ISO 12646): the photo framed in white on mid grey */
    val assessment: Boolean = false,
    val pickerMode: PickerMode = PickerMode.RGB,
    val pickerStat: PickerStat = PickerStat.MEAN,
    /** desktop's "display samples on image" */
    val showSamples: Boolean = true,
) {
    /** What the engine draws for the photo; null: nothing. */
    fun display(): DisplayAids? {
        val d = DisplayAids(
            clipping = if (clipOn) ClippingIndicator(clipMode.key, clipScheme.key, clipLower, clipUpper) else null,
            rawOverexposed = if (rawOn) RawIndicator(rawMode.key, rawColor.key, rawThreshold) else null,
            focusPeaking = focusPeaking,
        )
        return if (d.isNone) null else d
    }

    fun toJson(): String = buildJsonObject {
        put("raw_on", rawOn); put("raw_mode", rawMode.key); put("raw_color", rawColor.key); put("raw_threshold", rawThreshold)
        put("clip_on", clipOn); put("clip_mode", clipMode.key); put("clip_scheme", clipScheme.key); put("clip_lower", clipLower); put("clip_upper", clipUpper)
        put("guides_on", guidesOn); put("guide", guide.key); put("grid_h", gridH); put("grid_v", gridV); put("grid_sub", gridSub)
        put("flip", flip.key); put("overlay_color", overlayColor.key); put("contrast", contrast)
        put("scope_on", scopeOn); put("scope_mode", scopeMode.key); put("scope_log", scopeLog); put("wave_vertical", waveVertical)
        put("vector_type", vectorType.key); put("vector_log", vectorLog); put("harmony", harmony.key); put("harmony_width", harmonyWidth.key)
        put("harmony_rotation", harmonyRotation); put("harmonizer_sync", harmonizerSync); put("scope_x", scopeX); put("scope_y", scopeY)
        put("focus_peaking", focusPeaking); put("assessment", assessment)
        put("picker_mode", pickerMode.key); put("picker_stat", pickerStat.key); put("show_samples", showSamples)
    }.toString()

    companion object {
        fun fromJson(text: String?): ViewAidsPrefs {
            val o = text?.let { t -> runCatching { Json.parseToJsonElement(t) as JsonObject }.getOrNull() } ?: return ViewAidsPrefs()
            val d = ViewAidsPrefs()
            fun str(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
            fun bool(k: String, v: Boolean) = (o[k] as? JsonPrimitive)?.booleanOrNull ?: v
            fun num(k: String, v: Double, lo: Double, hi: Double) = (o[k] as? JsonPrimitive)?.doubleOrNull?.takeIf { it in lo..hi } ?: v
            fun int(k: String, v: Int, lo: Int, hi: Int) = (o[k] as? JsonPrimitive)?.intOrNull?.takeIf { it in lo..hi } ?: v
            return ViewAidsPrefs(
                rawOn = bool("raw_on", d.rawOn), rawMode = RawMode.of(str("raw_mode")) ?: d.rawMode,
                rawColor = RawColor.of(str("raw_color")) ?: d.rawColor, rawThreshold = num("raw_threshold", d.rawThreshold, 0.0, 2.0),
                clipOn = bool("clip_on", d.clipOn), clipMode = ClipMode.of(str("clip_mode")) ?: d.clipMode,
                clipScheme = ClipScheme.of(str("clip_scheme")) ?: d.clipScheme, clipLower = num("clip_lower", d.clipLower, -30.0, 0.0),
                clipUpper = num("clip_upper", d.clipUpper, 0.0, 100.0),
                guidesOn = bool("guides_on", d.guidesOn), guide = GuideType.of(str("guide")) ?: d.guide,
                gridH = int("grid_h", d.gridH, 0, GRID_MAX), gridV = int("grid_v", d.gridV, 0, GRID_MAX), gridSub = int("grid_sub", d.gridSub, 0, SUBDIV_MAX),
                flip = GuideFlip.of(str("flip")) ?: d.flip, overlayColor = OverlayColor.of(str("overlay_color")) ?: d.overlayColor,
                contrast = num("contrast", d.contrast, 0.0, 1.0),
                scopeOn = bool("scope_on", d.scopeOn), scopeMode = ScopeMode.of(str("scope_mode")) ?: d.scopeMode,
                scopeLog = bool("scope_log", d.scopeLog), waveVertical = bool("wave_vertical", d.waveVertical),
                vectorType = VectorType.of(str("vector_type")) ?: d.vectorType, vectorLog = bool("vector_log", d.vectorLog),
                harmony = Harmony.of(str("harmony")) ?: d.harmony, harmonyWidth = HarmonyWidth.of(str("harmony_width")) ?: d.harmonyWidth,
                harmonyRotation = int("harmony_rotation", d.harmonyRotation, 0, 359),
                harmonizerSync = bool("harmonizer_sync", d.harmonizerSync),
                scopeX = num("scope_x", d.scopeX, 0.0, 1.0), scopeY = num("scope_y", d.scopeY, 0.0, 1.0),
                focusPeaking = bool("focus_peaking", d.focusPeaking), assessment = bool("assessment", d.assessment),
                pickerMode = PickerMode.of(str("picker_mode")) ?: d.pickerMode, pickerStat = PickerStat.of(str("picker_stat")) ?: d.pickerStat,
                showSamples = bool("show_samples", d.showSamples),
            )
        }

        /** desktop's sliders: 0..12 lines (hard max 36), 0..10 subdivisions (hard max 30) */
        const val GRID_MAX = 36
        const val SUBDIV_MAX = 30
    }
}

/** The global colour picker's state: armed or not, the live sample, the saved samples (this session; not kept). */
data class GlobalPicker(
    val armed: Boolean = false,
    val live: PickSelection? = null,
    val samples: List<PickSelection> = emptyList(),
)

/** The view aids' choices (kept in [file], as the l1 choices) and the global colour picker. */
class ViewAidsStore {
    private val _prefs = MutableStateFlow(ViewAidsPrefs())
    val prefs: StateFlow<ViewAidsPrefs> = _prefs.asStateFlow()

    private val _picker = MutableStateFlow(GlobalPicker())
    val picker: StateFlow<GlobalPicker> = _picker.asStateFlow()

    /** a zoom preset the photo view applies once (then sets back to null) */
    private val _zoom = MutableStateFlow<ZoomPreset?>(null)
    val zoom: StateFlow<ZoomPreset?> = _zoom.asStateFlow()

    @Volatile var file: File? = null
        set(value) {
            field = value
            _prefs.value = ViewAidsPrefs.fromJson(value?.takeIf { it.isFile }?.let { f -> runCatching { f.readText() }.getOrNull() })
        }

    /** Change the choices; written at once (a failed write keeps them for this session). */
    @Synchronized
    fun update(change: (ViewAidsPrefs) -> ViewAidsPrefs) {
        val v = change(_prefs.value)
        if (v == _prefs.value) return
        _prefs.value = v
        file?.let { f ->
            runCatching {
                f.parentFile?.mkdirs()
                val tmp = File(f.path + ".tmp")
                tmp.writeText(v.toJson())
                if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
            }
        }
    }

    fun updatePicker(change: (GlobalPicker) -> GlobalPicker) { _picker.value = change(_picker.value) }

    fun requestZoom(z: ZoomPreset?) { _zoom.value = z }
}

// ------------------------------------------------------------------ guides (gui/guides.c)

/** One stroke of a guide, in the view's pixels. [weight]: 0 a plain guide line; grid: 1 main line, 2 subdivision. */
sealed interface GuideStroke {
    val weight: Int
    data class Line(val x0: Float, val y0: Float, val x1: Float, val y1: Float, override val weight: Int = 0) : GuideStroke
    /** an elliptic arc: centre, radii, start and sweep in degrees, clockwise from 3 o'clock (y down), as cairo's */
    data class Arc(val cx: Float, val cy: Float, val rx: Float, val ry: Float, val startDeg: Float, val sweepDeg: Float, override val weight: Int = 0) : GuideStroke
}

/**
 * Desktop's guides (gui/guides.c dt_guides_draw and the draw functions) for a picture at [left], [top], [w] x [h]:
 * drawn about the picture's centre, mirrored by [flip] for the guides that support it. A caller clips to the picture
 * (the perspective lines run past it, as on desktop).
 */
object Guides {
    private const val INVPHI = 0.61803398875f
    private const val PERSPECTIVE_LINES = 16
    private const val X_LINES = 49
    private const val Y_LINES = 33
    private const val CROSSES = 6

    fun strokes(p: ViewAidsPrefs, left: Float, top: Float, w: Float, h: Float): List<GuideStroke> {
        val cx = left + w / 2
        val cy = top + h / 2
        val flip = if (p.guide.flips) p.flip else GuideFlip.NONE
        val sx = if (flip.x) -1f else 1f
        val sy = if (flip.y) -1f else 1f
        // centred coordinates -> view
        fun X(x: Float) = cx + sx * x
        fun Y(y: Float) = cy + sy * y
        val out = ArrayList<GuideStroke>()
        fun line(x0: Float, y0: Float, x1: Float, y1: Float, weight: Int = 0) { out += GuideStroke.Line(X(x0), Y(y0), X(x1), Y(y1), weight) }
        fun arc(ax: Float, ay: Float, rx: Float, ry: Float, a0: Double, a1: Double) {
            // a mirrored arc runs the other way round: map its end points through the flip
            var start = Math.toDegrees(a0).toFloat()
            var sweep = Math.toDegrees(a1 - a0).toFloat()
            if (flip.x) { start = 180f - start; sweep = -sweep }
            if (flip.y) { start = -start; sweep = -sweep }
            out += GuideStroke.Arc(X(ax), Y(ay), rx, ry, start, sweep)
        }
        val x = -w / 2
        val y = -h / 2
        when (p.guide) {
            GuideType.GRID -> {
                // dt_draw_horizontal_lines(n): the n - 1 lines that cut the height into n
                fun lines(n: Int, weight: Int) {
                    for (k in 1 until n) {
                        val yy = y + h * k / n
                        line(x, yy, x + w, yy, weight)
                    }
                }
                fun vlines(n: Int, weight: Int) {
                    for (k in 1 until n) {
                        val xx = x + w * k / n
                        line(xx, y, xx, y + h, weight)
                    }
                }
                lines((1 + p.gridH) * (1 + p.gridSub), 2)
                vlines((1 + p.gridV) * (1 + p.gridSub), 2)
                lines(1 + p.gridH, 1)
                vlines(1 + p.gridV, 1)
            }
            GuideType.THIRDS -> {
                val x3 = w / 3; val y3 = h / 3
                line(x + x3, y, x + x3, y + h); line(x + 2 * x3, y, x + 2 * x3, y + h)
                line(x, y + y3, x + w, y + y3); line(x, y + 2 * y3, x + w, y + 2 * y3)
            }
            GuideType.METERING -> {
                val xs = w / (X_LINES - 1)
                val ys = h / (Y_LINES - 1)
                val short = minOf(w, h) * 0.02f
                val middle = short * 1.5f
                val long = middle * 1.5f
                for (i in 0 until X_LINES) {
                    val xx = x + i * xs
                    when {
                        i % 4 != 0 -> line(xx, -short, xx, short)
                        i % 12 != 0 -> line(xx, -middle, xx, middle)
                        i != X_LINES / 2 -> line(xx, -long, xx, long)
                        else -> line(xx, y, xx, y + h)
                    }
                }
                for (i in 0 until Y_LINES) {
                    val yy = y + i * ys
                    when {
                        (i - 4) % 4 != 0 -> line(-short, yy, short, yy)
                        i == Y_LINES / 2 -> line(x, yy, x + w, yy)
                        (i - 4) % 12 != 0 -> line(-middle, yy, middle, yy)
                        else -> line(-long, yy, long, yy)
                    }
                }
                val c = short * 0.5f
                for (ix in 1 until CROSSES) for (iy in 1 until CROSSES) if (ix != CROSSES / 2 && iy != CROSSES / 2) {
                    val px = x + ix * w / CROSSES
                    val py = y + iy * h / CROSSES
                    line(px - c, py, px + c, py); line(px, py - c, px, py + c)
                }
            }
            GuideType.PERSPECTIVE -> {
                val len = w * w + h * h
                for (i in 0 until PERSPECTIVE_LINES) {
                    val a = -Math.PI * (2.0 / PERSPECTIVE_LINES) * i
                    line(0f, 0f, (len * Math.cos(a)).toFloat(), (len * Math.sin(a)).toFloat())
                }
            }
            GuideType.DIAGONAL -> if (w > h) {
                line(x, y, x + h, y + h); line(x, y + h, x + h, y)
                line(x + w - h, y, x + w, y + h); line(x + w - h, y + h, x + w, y)
            } else {
                line(x, y, x + w, y + w); line(x, y + w, x + w, y)
                line(x, y + h - w, x + w, y + h); line(x, y + h, x + w, y + h - w)
            }
            GuideType.TRIANGLES -> {
                val dst = (h * Math.cos(Math.atan((w / h).toDouble())) / Math.cos(Math.atan((h / w).toDouble()))).toInt().toFloat()
                line(-w / 2, -h / 2, w / 2, h / 2)
                line(-w / 2 + dst, -h / 2, -w / 2, h / 2)
                line(w / 2, -h / 2, w / 2 - dst, h / 2)
            }
            GuideType.GOLDEN_SECTIONS, GuideType.GOLDEN_SPIRAL, GuideType.GOLDEN_SPIRAL_SECTIONS, GuideType.GOLDEN_MEAN ->
                golden(p.guide, w, h, ::line, ::arc)
        }
        return out
    }

    private class R(val left: Float, val top: Float, val width: Float, val height: Float) {
        val right get() = left + width
        val bottom get() = top + height
    }

    private fun golden(t: GuideType, w: Float, h: Float, line: (Float, Float, Float, Float, Int) -> Unit,
                       arc: (Float, Float, Float, Float, Double, Double) -> Unit) {
        val wg = w * INVPHI
        val hg = h * INVPHI
        val w2 = w / 2
        val h2 = h / 2
        val r1 = R(-w2, -h2, wg, h)
        val r2 = R(wg - w2, h2 - hg, w - wg + 1 - (w - 2 * w2), hg)
        val r3 = R(w2 - r2.width * INVPHI, -h2, r2.width * INVPHI, h - r2.height)
        val r4 = R(r2.left, r1.top, r3.left - r2.left, r3.height * INVPHI)
        val r5 = R(r4.left, r4.bottom, r4.width * INVPHI, r3.height - r4.height)
        val r6 = R(r5.left + r5.width, r5.bottom - r5.height * INVPHI, r3.left - r5.right, r5.height * INVPHI)
        val r7 = R(r6.right - r6.width * INVPHI, r4.bottom, r6.width * INVPHI, r5.height - r6.height)
        val all = t == GuideType.GOLDEN_MEAN
        if (t == GuideType.GOLDEN_SECTIONS || all) {
            line(r1.left, r2.top, r2.right, r2.top, 0)
            line(r1.left, r1.top + r2.height, r2.right, r1.top + r2.height, 0)
            line(r1.right, r1.top, r1.right, r1.bottom, 0)
            line(r1.left + r2.width, r1.top, r1.left + r2.width, r1.bottom, 0)
        }
        if (t == GuideType.GOLDEN_SPIRAL_SECTIONS || all) {
            line(r1.right, r1.top, r1.right, r1.bottom, 0)
            line(r2.left, r2.top, r2.right, r2.top, 0)
            line(r3.left, r3.top, r3.left, r3.bottom, 0)
            line(r4.left, r4.bottom, r4.right, r4.bottom, 0)
            line(r5.right, r5.top, r5.right, r5.bottom, 0)
            line(r6.left, r6.top, r6.right, r6.top, 0)
            line(r7.left, r7.top, r7.left, r7.bottom, 0)
        }
        if (t == GuideType.GOLDEN_SPIRAL || all) {
            // cairo_scale + cairo_arc in gui/guides.c: elliptic quarter arcs centred on a rectangle's corner
            val pi = Math.PI
            arc(r1.right, r1.top, r1.width, r1.height, pi / 2, pi)
            arc(r2.left, r2.top, r2.width, r2.height, 0.0, pi / 2)
            arc(r3.left, r3.bottom, r3.width, r3.height, 1.5 * pi, 2 * pi)
            arc(r4.right, r4.bottom, r4.width, r4.height, pi, 1.5 * pi)
            arc(r5.right, r5.top, r5.width, r5.height, pi / 2, pi)
            arc(r6.left, r6.top, r6.width, r6.height, 0.0, pi / 2)
            arc(r7.left, r7.bottom, r7.width, r7.height, 1.5 * pi, 2 * pi)
            arc(r7.left, r7.bottom, r6.width - r7.width, r7.height, Math.toRadians(210.0), 1.5 * pi)
        }
    }

    /**
     * A line cut to the rectangle [x0]..[x1] x [y0]..[y1] (Liang-Barsky); null when it misses it. The perspective guide's
     * lines are far longer than the picture.
     */
    fun clip(l: GuideStroke.Line, x0: Float, y0: Float, x1: Float, y1: Float): GuideStroke.Line? {
        var t0 = 0f; var t1 = 1f
        val dx = l.x1 - l.x0; val dy = l.y1 - l.y0
        val p = floatArrayOf(-dx, dx, -dy, dy)
        val q = floatArrayOf(l.x0 - x0, x1 - l.x0, l.y0 - y0, y1 - l.y0)
        for (i in 0 until 4) {
            if (p[i] == 0f) { if (q[i] < 0f) return null; continue }
            val r = q[i] / p[i]
            if (p[i] < 0f) { if (r > t1) return null; if (r > t0) t0 = r } else { if (r < t0) return null; if (r < t1) t1 = r }
        }
        return GuideStroke.Line(l.x0 + t0 * dx, l.y0 + t0 * dy, l.x0 + t1 * dx, l.y0 + t1 * dy, l.weight)
    }

    /** An arc as a polyline (enough pieces to look round at the photo's size). */
    fun points(a: GuideStroke.Arc, pieces: Int = 48): List<Pair<Float, Float>> = (0..pieces).map { i ->
        val t = Math.toRadians((a.startDeg + a.sweepDeg * i / pieces).toDouble())
        (a.cx + a.rx * Math.cos(t).toFloat()) to (a.cy + a.ry * Math.sin(t).toFloat())
    }

    /**
     * dt_draw_set_color_overlay: the overlay colour ([base], each channel 0..1) at the bright or dark amount for
     * [contrast] (bright: 0.5 + contrast / 2, dark: (1 - contrast) / 2).
     */
    fun overlayAmount(bright: Boolean, contrast: Double): Double = if (bright) 0.5 + contrast * 0.5 else (1.0 - contrast) * 0.5
}

// ------------------------------------------------------------------ colour maths for the scopes and the picker

object ViewColor {
    private val lin = DoubleArray(256) { i ->
        val c = i / 255.0
        if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
    }

    /** the sRGB byte as linear light */
    fun linear(b: Int): Double = lin[b and 0xff]

    fun linearOf(v: Double): Double = if (v <= 0.04045) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)

    /** linear sRGB to XYZ, D50 (the ICC connection space darktable's pickers use; Bradford-adapted sRGB matrix) */
    fun xyzD50(r: Double, g: Double, b: Double): DoubleArray = doubleArrayOf(
        0.4360747 * r + 0.3850649 * g + 0.1430804 * b,
        0.2225045 * r + 0.7168786 * g + 0.0606169 * b,
        0.0139322 * r + 0.0971045 * g + 0.7141733 * b,
    )

    /** linear sRGB to XYZ, D65 */
    fun xyzD65(r: Double, g: Double, b: Double): DoubleArray = doubleArrayOf(
        0.4124564 * r + 0.3575761 * g + 0.1804375 * b,
        0.2126729 * r + 0.7151522 * g + 0.0721750 * b,
        0.0193339 * r + 0.1191920 * g + 0.9503041 * b,
    )

    private const val D50X = 0.96422
    private const val D50Z = 0.82521

    private fun f(t: Double) = if (t > 216.0 / 24389.0) Math.cbrt(t) else (24389.0 / 27.0 * t + 16.0) / 116.0

    /** XYZ (D50) to CIE Lab (D50), as darktable's dt_XYZ_to_Lab */
    fun lab(xyz: DoubleArray): DoubleArray {
        val fx = f(xyz[0] / D50X); val fy = f(xyz[1]); val fz = f(xyz[2] / D50Z)
        return doubleArrayOf(116.0 * fy - 16.0, 500.0 * (fx - fy), 200.0 * (fy - fz))
    }

    /** XYZ (D50) to CIE L*u*v* (D50 white): only u*, v* are used */
    fun uv(xyz: DoubleArray): DoubleArray {
        val d = xyz[0] + 15 * xyz[1] + 3 * xyz[2]
        val dn = D50X + 15 + 3 * D50Z
        val un = 4 * D50X / dn
        val vn = 9.0 / dn
        val l = 116.0 * f(xyz[1]) - 16.0
        if (d <= 0.0) return doubleArrayOf(l, 0.0, 0.0)
        val u = 4 * xyz[0] / d
        val v = 9 * xyz[1] / d
        return doubleArrayOf(l, 13 * l * (u - un), 13 * l * (v - vn))
    }

    /** XYZ (D65) to JzAzBz (Safdar et al. 2017), as darktable's dt_XYZ_2_JzAzBz */
    fun jzazbz(xyz: DoubleArray): DoubleArray {
        val b = 1.15; val g = 0.66
        val c1 = 3424 / 4096.0; val c2 = 2413 / 128.0; val c3 = 2392 / 128.0
        val n = 2610 / 16384.0; val p = 1.7 * 2523 / 32.0
        val x = xyz[0] * b - (b - 1) * xyz[2]
        val y = xyz[1] * g - (g - 1) * xyz[0]
        val z = xyz[2]
        val lms = doubleArrayOf(
            0.41478972 * x + 0.579999 * y + 0.0146480 * z,
            -0.2015100 * x + 1.120649 * y + 0.0531008 * z,
            -0.0166008 * x + 0.264800 * y + 0.6684799 * z,
        ).map { v ->
            // darktable feeds XYZ relative to 1, scaled so that 1 is 10000 nits; diffuse white at 1 is close enough here
            val t = Math.pow(maxOf(v, 0.0) / 10000.0 * 100.0, n)
            Math.pow((c1 + c2 * t) / (1 + c3 * t), p)
        }
        val iz = 0.5 * lms[0] + 0.5 * lms[1]
        val az = 3.524000 * lms[0] - 4.066708 * lms[1] + 0.542708 * lms[2]
        val bz = 0.199076 * lms[0] + 1.096799 * lms[1] - 1.295875 * lms[2]
        return doubleArrayOf(0.44 * iz / (1 - 0.56 * iz) - 1.6295499532821566e-11, az, bz)
    }

    /** HSV hue (turns) of an RGB triple, and its chroma (max - min) */
    fun hueChroma(r: Double, g: Double, b: Double): Pair<Double, Double> {
        val mx = maxOf(r, g, b); val mn = minOf(r, g, b)
        val c = mx - mn
        if (c <= 0.0) return 0.0 to 0.0
        var h = when (mx) {
            r -> ((g - b) / c) / 6.0
            g -> ((b - r) / c + 2) / 6.0
            else -> ((r - g) / c + 4) / 6.0
        }
        if (h < 0) h += 1.0
        return h to c
    }

    private val rybX = doubleArrayOf(0.0, 1 / 6.0, 2 / 6.0, 3 / 6.0, 4 / 6.0, 5 / 6.0, 1.0)
    private val rybY = doubleArrayOf(0.0, 1 / 3.0, 0.472217, 0.611105, 0.715271, 5 / 6.0, 1.0)

    /** common/color_ryb.h dt_rgb_hue_to_ryb_hue: an RGB hue (turns) as a RYB (paint) hue */
    fun rybHue(h: Double): Double {
        val hc = h - Math.floor(h)
        var i = 0
        while (i < 5 && hc >= rybX[i + 1]) i++
        val t = (hc - rybX[i]) / (rybX[i + 1] - rybX[i])
        return rybY[i] + t * (rybY[i + 1] - rybY[i])
    }

    /**
     * The vectorscope's chromaticity of an sRGB pixel (bytes), as libs/scopes/vectorscope.c _get_chromaticity: u*v*
     * (CIE Luv, D50), AzBz (JzAzBz, D65), or RYB (hue through the paint model, chroma max - min of linear RGB).
     */
    fun chroma(type: VectorType, r: Int, g: Int, b: Int): DoubleArray {
        val lr = linear(r); val lg = linear(g); val lb = linear(b)
        return when (type) {
            VectorType.UV -> uv(xyzD50(lr, lg, lb)).let { doubleArrayOf(it[1], it[2]) }
            VectorType.AZBZ -> jzazbz(xyzD65(lr, lg, lb)).let { doubleArrayOf(it[1], it[2]) }
            VectorType.RYB -> {
                val (h, c) = hueChroma(lr, lg, lb)
                val a = 2 * Math.PI * rybHue(h)
                doubleArrayOf(Math.cos(a) * c, Math.sin(a) * c)
            }
        }
    }

    /** the vectorscope's outer radius: the farthest of the sRGB primaries and secondaries in that space */
    fun maxChroma(type: VectorType): Double {
        var m = 0.0
        for ((r, g, b) in listOf(Triple(255, 0, 0), Triple(0, 255, 0), Triple(0, 0, 255), Triple(255, 255, 0), Triple(0, 255, 255), Triple(255, 0, 255))) {
            val c = chroma(type, r, g, b)
            m = maxOf(m, Math.hypot(c[0], c[1]))
        }
        return m
    }

    /**
     * The picker's numbers for an sRGB colour [rgb] (0..1, the preview's display values) in [mode], as desktop's
     * global colour picker shows them (libs/colorpicker.c _update_sample_label): RGB 0..255, Lab and LCh (D50), HSL
     * and HSV (hue in degrees, the rest in %), Hex; NONE: nothing.
     */
    fun text(mode: PickerMode, rgb: DoubleArray): String {
        val r = rgb[0]; val g = rgb[1]; val b = rgb[2]
        return when (mode) {
            PickerMode.RGB -> "%d %d %d".format(ColorMath.toByte(r), ColorMath.toByte(g), ColorMath.toByte(b))
            PickerMode.LAB -> lab(xyzD50(linearOf(r), linearOf(g), linearOf(b))).let { "%.1f %.1f %.1f".format(it[0], it[1], it[2]) }
            PickerMode.LCH -> lab(xyzD50(linearOf(r), linearOf(g), linearOf(b))).let {
                var h = Math.toDegrees(Math.atan2(it[2], it[1])); if (h < 0) h += 360.0
                "%.1f %.1f %.1f".format(it[0], Math.hypot(it[1], it[2]), h)
            }
            PickerMode.HSL -> {
                val mx = maxOf(r, g, b); val mn = minOf(r, g, b)
                val l = (mx + mn) / 2
                val s = if (mx == mn) 0.0 else (mx - mn) / (1 - Math.abs(2 * l - 1))
                "%.1f %.1f %.1f".format(hueChroma(r, g, b).first * 360.0, 100 * s, 100 * l)
            }
            PickerMode.HSV -> ColorMath.toHsv(Rgb(r, g, b)).let { "%.1f %.1f %.1f".format(it.h, 100 * it.s, 100 * it.v) }
            PickerMode.HEX -> ColorMath.hex(Rgb(r, g, b))
            PickerMode.NONE -> ""
        }
    }
}

/** A sample's statistics over the preview (display values 0..1): mean, min and max per channel. */
data class SampleStats(val mean: DoubleArray, val min: DoubleArray, val max: DoubleArray) {
    fun of(stat: PickerStat): DoubleArray = when (stat) { PickerStat.MEAN -> mean; PickerStat.MIN -> min; PickerStat.MAX -> max }
}

// ------------------------------------------------------------------ the scopes (src/libs/scopes)

/**
 * The scopes, computed from the preview's 8-bit display pixels (desktop computes them from the preview pipe's output
 * converted to the histogram profile, sRGB by default: the same values before the 8-bit rounding).
 */
object Scopes {
    const val HISTOGRAM_BINS = 256
    /** libs/scopes/waveform.c: tones per channel and at most this many bins across */
    const val WAVEFORM_TONES = 160
    const val WAVEFORM_MAX_BINS = 360
    const val VECTOR_DIAMETER = 128

    /** Counts per channel (R, G, B) over [HISTOGRAM_BINS] bins: [counts] is 3 x 256, [max] the largest count. */
    class Histogram(val counts: IntArray, val max: Int)

    fun histogram(rgba: ByteArray, w: Int, h: Int, area: PickSelection? = null): Histogram {
        val c = IntArray(3 * HISTOGRAM_BINS)
        forEachPixel(rgba, w, h, area) { i ->
            c[rgba[i].toInt() and 0xff]++
            c[HISTOGRAM_BINS + (rgba[i + 1].toInt() and 0xff)]++
            c[2 * HISTOGRAM_BINS + (rgba[i + 2].toInt() and 0xff)]++
        }
        return Histogram(c, c.maxOrNull() ?: 0)
    }

    /**
     * The height of a histogram bar 0..1 for [count] of [max]: linear, or desktop's logarithmic scale
     * (log(1 + count) / log(1 + max), libs/scopes/histogram.c _hist_draw).
     */
    fun barHeight(count: Int, max: Int, log: Boolean): Double =
        if (max <= 0) 0.0 else if (log) Math.log1p(count.toDouble()) / Math.log1p(max.toDouble()) else count.toDouble() / max

    /**
     * Desktop's waveform (libs/scopes/waveform.c _wave_process): columns (rows when [vertical]) binned into at most
     * [WAVEFORM_MAX_BINS] equal bins of whole pixels, each channel's value v placed at tone ceil(8/9 v (tones - 1))
     * (1.0 at 8/9 of the height). [counts]: 3 x bins x tones; [perBin]: the pixels that fall in one bin.
     */
    class Waveform(val bins: Int, val tones: Int, val counts: IntArray, val perBin: Int)

    fun waveform(rgba: ByteArray, w: Int, h: Int, vertical: Boolean, tones: Int = WAVEFORM_TONES, maxBins: Int = WAVEFORM_MAX_BINS): Waveform {
        val across = if (vertical) h else w
        val spb = Math.ceil(across / maxBins.toDouble()).toInt().coerceAtLeast(1)
        val bins = Math.ceil(across / spb.toDouble()).toInt().coerceAtLeast(1)
        val counts = IntArray(3 * bins * tones)
        val tone = IntArray(256) { b -> Math.ceil((8.0 / 9.0) * (b / 255.0) * (tones - 1)).toInt().coerceIn(0, tones - 1) }
        for (y in 0 until h) for (x in 0 until w) {
            val i = 4 * (y * w + x)
            val bin = (if (vertical) y else x) / spb
            for (ch in 0 until 3) counts[tones * (ch * bins + bin) + tone[rgba[i + ch].toInt() and 0xff]]++
        }
        return Waveform(bins, tones, counts, spb * (if (vertical) w else h))
    }

    /**
     * A waveform cell's brightness 0..1: desktop scales a count by tones / 40 per pixel of a bin
     * (libs/scopes/waveform.c, "brightness"), then a display gamma; here a square root stands in for its HLG curve.
     */
    fun waveLevel(count: Int, wf: Waveform): Double =
        if (count <= 0) 0.0 else Math.sqrt((count.toDouble() * wf.tones / 40.0 / wf.perBin).coerceAtMost(1.0))

    /** The vectorscope: [d] x [d] cells (y down), counts and the mean display colour per cell. */
    class Vectorscope(val d: Int, val counts: IntArray, val red: FloatArray, val green: FloatArray, val blue: FloatArray, val max: Int)

    /**
     * Desktop's vectorscope (libs/scopes/vectorscope.c _vec_process): every second pixel in both directions, its
     * chromaticity in [type] binned into a [d] x [d] plot whose radius is the farthest sRGB primary or secondary;
     * [log]: desktop's logarithmic radius.
     */
    fun vectorscope(rgba: ByteArray, w: Int, h: Int, type: VectorType, log: Boolean, d: Int = VECTOR_DIAMETER): Vectorscope {
        val counts = IntArray(d * d)
        val rs = FloatArray(d * d); val gs = FloatArray(d * d); val bs = FloatArray(d * d)
        val maxR = ViewColor.maxChroma(type)
        var y = 0
        while (y < h - 1) {
            var x = 0
            while (x < w - 1) {
                val i = 4 * (y * w + x)
                val r = rgba[i].toInt() and 0xff; val g = rgba[i + 1].toInt() and 0xff; val b = rgba[i + 2].toInt() and 0xff
                val c = ViewColor.chroma(type, r, g, b)
                val (px, py) = plot(c[0], c[1], maxR, log)
                val cx = ((px + 1) / 2 * (d - 1)).toInt().coerceIn(0, d - 1)
                val cy = ((py + 1) / 2 * (d - 1)).toInt().coerceIn(0, d - 1)
                val k = cy * d + cx
                counts[k]++
                rs[k] += r / 255f; gs[k] += g / 255f; bs[k] += b / 255f
                x += 2
            }
            y += 2
        }
        for (k in 0 until d * d) if (counts[k] > 0) { rs[k] /= counts[k]; gs[k] /= counts[k]; bs[k] /= counts[k] }
        return Vectorscope(d, counts, rs, gs, bs, counts.maxOrNull() ?: 0)
    }

    /**
     * A chromaticity ([a], [b]) in the plot's -1..1 square (x right, y down); [log] maps the radius as desktop's
     * logarithmic scale does (more room for the weak colours near the centre).
     */
    fun plot(a: Double, b: Double, maxR: Double, log: Boolean): Pair<Double, Double> {
        val r = Math.hypot(a, b)
        if (r <= 0.0 || maxR <= 0.0) return 0.0 to 0.0
        val n = (r / maxR).coerceAtMost(1.0)
        val m = if (log) radiusLog(n) else n
        return (a / r * m) to (b / r * m)
    }

    /** desktop's logarithmic vectorscope radius, for a radius 0..1 */
    fun radiusLog(n: Double): Double = Math.log1p(n * LOG_BASE) / Math.log1p(LOG_BASE)
    private const val LOG_BASE = 20.0

    /** A scope drawn as ARGB pixels, [w] x [h], for a bitmap. */
    class ScopeImage(val w: Int, val h: Int, val argb: IntArray)

    /** The colours a scope image is drawn in: ARGB ints of the ground and of the red, green and blue channels. */
    class Palette(val bg: Int, val red: Int, val green: Int, val blue: Int) {
        val channels get() = intArrayOf(red, green, blue)
    }

    private fun ch(c: Int, shift: Int) = (c shr shift) and 0xff
    private fun argb(a: Int, r: Int, g: Int, b: Int) = (a shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    /** the ground plus each channel colour weighted by its level 0..1 (desktop draws the channels with ADD) */
    private fun add(p: Palette, l0: Double, l1: Double, l2: Double): Int {
        if (l0 <= 0.0 && l1 <= 0.0 && l2 <= 0.0) return p.bg
        val c = p.channels
        var r = ch(p.bg, 16).toDouble(); var g = ch(p.bg, 8).toDouble(); var b = ch(p.bg, 0).toDouble()
        for ((k, l) in doubleArrayOf(l0, l1, l2).withIndex()) if (l > 0.0) {
            r += ch(c[k], 16) * l; g += ch(c[k], 8) * l; b += ch(c[k], 0) * l
        }
        return argb(0xff, r.toInt(), g.toInt(), b.toInt())
    }

    /** the histogram as [w] x [h] pixels: each channel a filled curve from the bottom, at half strength where they overlap */
    fun histogramImage(hg: Histogram, w: Int, h: Int, log: Boolean, p: Palette): ScopeImage {
        val out = IntArray(w * h)
        val tops = Array(3) { IntArray(w) }
        for (x in 0 until w) {
            val bin = (x * HISTOGRAM_BINS / w).coerceIn(0, HISTOGRAM_BINS - 1)
            for (k in 0 until 3) tops[k][x] = (barHeight(hg.counts[k * HISTOGRAM_BINS + bin], hg.max, log) * h).toInt()
        }
        for (y in 0 until h) {
            val fromBottom = h - 1 - y
            for (x in 0 until w) out[y * w + x] = add(p,
                if (fromBottom < tops[0][x]) HIST_ALPHA else 0.0, if (fromBottom < tops[1][x]) HIST_ALPHA else 0.0, if (fromBottom < tops[2][x]) HIST_ALPHA else 0.0)
        }
        return ScopeImage(w, h, out)
    }
    private const val HIST_ALPHA = 0.5

    /** the waveform: horizontal, bins across and tones up; vertical, tones across and bins down (as desktop) */
    fun waveformImage(wf: Waveform, vertical: Boolean, p: Palette): ScopeImage {
        val w = if (vertical) wf.tones else wf.bins
        val h = if (vertical) wf.bins else wf.tones
        val out = IntArray(w * h)
        for (bin in 0 until wf.bins) for (t in 0 until wf.tones) {
            val l = DoubleArray(3) { k -> waveLevel(wf.counts[wf.tones * (k * wf.bins + bin) + t], wf) }
            val x = if (vertical) t else bin
            val y = if (vertical) bin else wf.tones - 1 - t
            out[y * w + x] = add(p, l[0], l[1], l[2])
        }
        return ScopeImage(w, h, out)
    }

    /** RGB parade: the horizontal waveform of each channel side by side, red, green, blue */
    fun paradeImage(wf: Waveform, p: Palette): ScopeImage {
        val w = 3 * wf.bins
        val h = wf.tones
        val out = IntArray(w * h)
        for (k in 0 until 3) for (bin in 0 until wf.bins) for (t in 0 until wf.tones) {
            val l = waveLevel(wf.counts[wf.tones * (k * wf.bins + bin) + t], wf)
            out[(wf.tones - 1 - t) * w + k * wf.bins + bin] = add(p, if (k == 0) l else 0.0, if (k == 1) l else 0.0, if (k == 2) l else 0.0)
        }
        return ScopeImage(w, h, out)
    }

    /** the vectorscope: each cell in its pixels' mean colour, brighter the more pixels it holds (logarithmic) */
    fun vectorscopeImage(v: Vectorscope, p: Palette): ScopeImage {
        val out = IntArray(v.d * v.d)
        val lm = Math.log1p(v.max.toDouble()).coerceAtLeast(1e-9)
        for (k in 0 until v.d * v.d) {
            val n = v.counts[k]
            out[k] = if (n == 0) p.bg else {
                val l = 0.35 + 0.65 * Math.log1p(n.toDouble()) / lm
                // the cell's colour brought to full brightness, then scaled by its count
                val m = maxOf(v.red[k], v.green[k], v.blue[k]).coerceAtLeast(1e-3f)
                argb(0xff, (v.red[k] / m * 255 * l).toInt(), (v.green[k] / m * 255 * l).toInt(), (v.blue[k] / m * 255 * l).toInt())
            }
        }
        return ScopeImage(v.d, v.d, out)
    }

    /** The scope [p] asks for, from the preview's pixels; null for an empty picture. */
    fun image(prefs: ViewAidsPrefs, rgba: ByteArray, w: Int, h: Int, histW: Int, histH: Int, pal: Palette): ScopeImage? {
        if (w <= 0 || h <= 0 || rgba.size < 4 * w * h) return null
        return when (prefs.scopeMode) {
            ScopeMode.HISTOGRAM -> histogramImage(histogram(rgba, w, h), histW.coerceAtLeast(1), histH.coerceAtLeast(1), prefs.scopeLog, pal)
            ScopeMode.WAVEFORM -> waveformImage(waveform(rgba, w, h, prefs.waveVertical), prefs.waveVertical, pal)
            ScopeMode.PARADE -> paradeImage(waveform(rgba, w, h, false, maxBins = WAVEFORM_MAX_BINS / 3), pal)
            ScopeMode.VECTORSCOPE -> vectorscopeImage(vectorscope(rgba, w, h, prefs.vectorType, prefs.vectorLog), pal)
        }
    }

    /** A sample's mean, min and max over the preview's pixels (display values 0..1); null when it covers no pixel. */
    fun sample(rgba: ByteArray, w: Int, h: Int, sel: PickSelection): SampleStats? {
        val sum = DoubleArray(3); val mn = DoubleArray(3) { 1.0 }; val mx = DoubleArray(3)
        var n = 0
        forEachPixel(rgba, w, h, sel) { i ->
            n++
            for (c in 0 until 3) {
                val v = (rgba[i + c].toInt() and 0xff) / 255.0
                sum[c] += v; if (v < mn[c]) mn[c] = v; if (v > mx[c]) mx[c] = v
            }
        }
        if (n == 0) return null
        return SampleStats(DoubleArray(3) { sum[it] / n }, mn, mx)
    }

    /** every pixel of [area] (whole picture when null; a point: the pixel under it) as its byte offset */
    private inline fun forEachPixel(rgba: ByteArray, w: Int, h: Int, area: PickSelection?, f: (Int) -> Unit) {
        var x0 = 0; var y0 = 0; var x1 = w; var y1 = h
        area?.area?.let { a ->
            x0 = (minOf(a[0], a[2]) * w).toInt().coerceIn(0, w - 1); x1 = (maxOf(a[0], a[2]) * w).toInt().coerceIn(x0 + 1, w)
            y0 = (minOf(a[1], a[3]) * h).toInt().coerceIn(0, h - 1); y1 = (maxOf(a[1], a[3]) * h).toInt().coerceIn(y0 + 1, h)
        }
        area?.point?.let { p ->
            val px = (p[0] * w).toInt(); val py = (p[1] * h).toInt()
            if (px !in 0 until w || py !in 0 until h) return
            x0 = px; x1 = px + 1; y0 = py; y1 = py + 1
        }
        if (rgba.size < 4 * w * h) return
        for (y in y0 until y1) for (x in x0 until x1) f(4 * (y * w + x))
    }
}

/**
 * The view sheet's zoom chips as the photo view's zoom factor (1 = the photo fits the view): fit, fill (the view
 * covered), or a share of the photo's own pixels; kept between fit and [maxOver100] times 100 % as a pinch is (50 % of a
 * photo smaller than twice the view is fit).
 */
object ViewZoom {
    fun factor(z: ZoomPreset, viewW: Int, viewH: Int, iw: Int, ih: Int, maxOver100: Float): Float {
        if (viewW <= 0 || viewH <= 0 || iw <= 0 || ih <= 0) return 1f
        val fit = minOf(viewW.toFloat() / iw, viewH.toFloat() / ih)
        val zoom100 = maxOf(1f, 1f / fit)
        val want = when (z) {
            ZoomPreset.FIT -> 1f
            ZoomPreset.FILL -> maxOf(viewW.toFloat() / iw, viewH.toFloat() / ih) / fit
            else -> (z.percent ?: 100) / 100f / fit
        }
        return want.coerceIn(1f, zoom100 * maxOver100)
    }
}
