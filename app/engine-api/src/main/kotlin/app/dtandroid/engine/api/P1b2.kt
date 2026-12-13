// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.engine.api

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/*
 * P1b part 2: docs/design/engine-api.md section 6 (render options, pickers,
 * histogram, coordinates, blending, masks). As in Model.kt, each type parses
 * the bridge's JSON and writes the same shape back.
 */

private fun bad(what: String): Nothing = throw EngineException(EngineError.ENGINE, "engine JSON: $what")
private fun JsonElement.o(what: String) = this as? JsonObject ?: bad("$what is not an object")
private fun JsonElement.a(what: String) = this as? JsonArray ?: bad("$what is not an array")
private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: bad("\"$k\" is not a string")
private fun JsonObject.i(k: String) = (this[k] as? JsonPrimitive)?.intOrNull ?: bad("\"$k\" is not an integer")
private fun JsonObject.d(k: String) = (this[k] as? JsonPrimitive)?.doubleOrNull ?: bad("\"$k\" is not a number")
private fun JsonElement.dbl(what: String) = (this as? JsonPrimitive)?.doubleOrNull ?: bad("$what is not a number")

/** A module instance by name and priority (darktable's multi_priority). */
data class InstanceRef(val op: String, val priority: Int) {
    fun toJson(): JsonObject = buildJsonObject { put("op", op); put("priority", priority) }

    companion object {
        /** dtb_instance_move_targets: [ { "op", "priority" } ]. */
        fun listFromJson(e: JsonElement): List<InstanceRef> = e.a("move targets").map {
            val o = it as? JsonObject ?: bad("a move target is not an object")
            InstanceRef(o.s("op"), o.i("priority"))
        }
    }
}

/**
 * P12d: a view a module draws itself from a button of its desktop panel (dtbridge.h "module_view"): toneequal,
 * satcurvergb, filmicrgb, colorzones "mask"; highlights "clipped", "combine", "candidating", "strength"; demosaic
 * "dual", "sharpened", "radius"; colorbalancergb "shadows", "midtones", "highlights"; retouch "wavelet scale".
 */
data class ModuleViewRef(val op: String, val priority: Int, val view: String) {
    fun toJson(): JsonObject = buildJsonObject { put("op", op); put("priority", priority); put("view", view) }
}

/** P12d: the views each module has (dtbridge.h "module_view"). */
object ModuleViewNames {
    private val views = mapOf(
        "toneequal" to setOf("mask"), "satcurvergb" to setOf("mask"), "filmicrgb" to setOf("mask"), "colorzones" to setOf("mask"),
        "highlights" to setOf("clipped", "combine", "candidating", "strength"),
        "demosaic" to setOf("dual", "sharpened", "radius"),
        "colorbalancergb" to setOf("shadows", "midtones", "highlights"),
        "retouch" to setOf("wavelet scale", "auto levels"),
    )
    fun of(op: String): Set<String>? = views[op]
}

/**
 * Options of one render (engine-api.md 6.1). [bypass]: instances processed as if switched off for this call only
 * (no history item, no undo step, the edit untouched). [showMask]: desktop's "show mask" overlay of that instance.
 */
data class RenderOptions(
    val bypass: List<InstanceRef> = emptyList(),
    val showMask: InstanceRef? = null,
    /**
     * Brief P3h (engine-api.md 8): render the state after the first [historyEnd] history items, as
     * historyGoto(n) + render + historyGoto(back) would, without moving the history end (no library write, no
     * undo step, the open history item stays open). Render calls only (preview, region, size); null: the session's.
     */
    val historyEnd: Int? = null,
    /** P12d: a module's own view ([ModuleViewRef]); not with [showMask]. */
    val moduleView: ModuleViewRef? = null,
    /** brief X6: the darkroom's viewing aids ([DisplayAids]); render calls only, null: none. */
    val display: DisplayAids? = null,
) {
    val isNone: Boolean get() = bypass.isEmpty() && showMask == null && historyEnd == null && moduleView == null && (display == null || display.isNone)

    fun toJson(): JsonObject = buildJsonObject {
        if (bypass.isNotEmpty()) put("bypass", JsonArray(bypass.map { it.toJson() }))
        showMask?.let { put("show_mask", it.toJson()) }
        historyEnd?.let { put("history_end", it) }
        moduleView?.let { put("module_view", it.toJson()) }
        display?.takeIf { !it.isNone }?.let { put("display", it.toJson()) }
    }

    companion object {
        val NONE = RenderOptions()
        fun bypass(op: String, priority: Int) = RenderOptions(bypass = listOf(InstanceRef(op, priority)))
        fun at(historyEnd: Int) = RenderOptions(historyEnd = historyEnd)
    }
}

// ------------------------------------------------------------------ 6.3 colour pickers

/**
 * A picker request (engine-api.md 6.3): an [area] (x0, y0, x1, y1) or a [point] (x, y) in normalised coordinates of
 * the picture; [denoise] as desktop's pickers with DT_COLOR_PICKER_DENOISE; [fullPipe] picks on the full pipe
 * instead of the preview pipe (desktop's default); [options] as a render's (bypass).
 */
data class PickRequest(
    val area: List<Double>? = null,
    val point: List<Double>? = null,
    val denoise: Boolean = false,
    val fullPipe: Boolean = false,
    val options: RenderOptions = RenderOptions.NONE,
) {
    fun toJson(): JsonObject = buildJsonObject {
        area?.let { a -> put("area", JsonArray(a.map { JsonPrimitive(it) })) }
        point?.let { p -> put("point", JsonArray(p.map { JsonPrimitive(it) })) }
        if (denoise) put("denoise", true)
        if (fullPipe) put("pipe", "full")
        for ((k, v) in options.toJson()) put(k, v)
    }

    companion object {
        fun area(x0: Double, y0: Double, x1: Double, y1: Double) = PickRequest(area = listOf(x0, y0, x1, y1))
        fun point(x: Double, y: Double) = PickRequest(point = listOf(x, y))
    }
}

/** The statistics of one buffer: [colorspace] of the numbers ("raw", "rgb", "lab", "lch", "hsl", "jzczhz", "none"). */
data class PickStats(
    val colorspace: String,
    val mean: List<Double?>,
    val min: List<Double?>,
    val max: List<Double?>,
    /** the sampled rectangle in pixels of that buffer */
    val box: List<Int>,
    /** P4c: rgb curve's picker_scale values in the pipe's working profile (RGB sides of a module pick), else null */
    val work: PickWork? = null,
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("colorspace", colorspace)
        put("mean", JsonArray(mean.map { if (it == null) JsonNull else JsonPrimitive(it) }))
        put("min", JsonArray(min.map { if (it == null) JsonNull else JsonPrimitive(it) }))
        put("max", JsonArray(max.map { if (it == null) JsonNull else JsonPrimitive(it) }))
        put("box", JsonArray(box.map { JsonPrimitive(it) }))
    }

    companion object {
        private fun nums(o: JsonObject, k: String) = o[k].let { it ?: bad("no \"$k\"") }.a(k).map { (it as? JsonPrimitive)?.doubleOrNull }
        fun fromJson(e: JsonElement?): PickStats? {
            if (e == null || e is JsonNull) return null
            val o = e.o("pick")
            return PickStats(o.s("colorspace"), nums(o, "mean"), nums(o, "min"), nums(o, "max"),
                o["box"]!!.a("box").map { (it as JsonPrimitive).intOrNull ?: bad("box") })
        }
    }
}

/**
 * P4c (engine-api.md 6.3, "work"): the pipe's working profile ([coeffs]: its matrix_in's luminance row, [nonlinear]: a
 * tone curve before it) and, for one RGB side of a pick, what rgb curve's picker_scale computes with it by darktable's
 * own functions: [luminance] (dt_ioppr_get_rgb_matrix_luminance), [greyLuminance] (that through
 * dt_ioppr_compensate_middle_grey), [grey] (each channel through it); each as mean, min, max.
 */
data class PickWork(
    val type: Int,
    val filename: String,
    val nonlinear: Boolean,
    val coeffs: List<Double>,
    val luminance: List<Double>,
    val greyLuminance: List<Double>,
    val grey: List<List<Double>>,
)

/** A pick: the module's [input] and [output] (null where the area gives no sample); the global picker fills [output]. */
data class PickResult(val pipe: String, val input: PickStats?, val output: PickStats?) {
    fun toJson(): JsonObject = buildJsonObject {
        put("pipe", pipe)
        put("input", input?.toJson() ?: JsonNull)
        put("output", output?.toJson() ?: JsonNull)
        val w = input?.work ?: output?.work
        if (w == null) put("work", JsonNull)
        else put("work", buildJsonObject {
            put("type", w.type); put("filename", w.filename); put("nonlinear", w.nonlinear)
            put("luminance_coeffs", JsonArray(w.coeffs.map { JsonPrimitive(it) }))
            for ((k, side) in listOf("input" to input, "output" to output)) {
                val sw = side?.work
                if (sw == null) put(k, JsonNull)
                else put(k, buildJsonObject {
                    put("luminance", JsonArray(sw.luminance.map { JsonPrimitive(it) }))
                    put("grey_luminance", JsonArray(sw.greyLuminance.map { JsonPrimitive(it) }))
                    put("grey", JsonArray(sw.grey.map { r -> JsonArray(r.map { JsonPrimitive(it) }) }))
                })
            }
        })
    }

    companion object {
        private fun dbls(e: JsonElement?, k: String) = (e ?: bad("no \"$k\"")).a(k).map { (it as? JsonPrimitive)?.doubleOrNull ?: bad(k) }

        private fun work(w: JsonObject?, side: String): PickWork? {
            w ?: return null
            val o = w[side] as? JsonObject ?: return null
            return PickWork((w["type"] as? JsonPrimitive)?.intOrNull ?: 0, (w["filename"] as? JsonPrimitive)?.content ?: "",
                (w["nonlinear"] as? JsonPrimitive)?.booleanOrNull ?: false, dbls(w["luminance_coeffs"], "luminance_coeffs"),
                dbls(o["luminance"], "luminance"), dbls(o["grey_luminance"], "grey_luminance"),
                (o["grey"] ?: bad("no \"grey\"")).a("grey").map { dbls(it, "grey") })
        }

        fun fromJson(e: JsonElement): PickResult {
            val o = e.o("pick result")
            val w = o["work"] as? JsonObject
            return PickResult(o.s("pipe"), PickStats.fromJson(o["input"])?.copy(work = work(w, "input")),
                PickStats.fromJson(o["output"])?.copy(work = work(w, "output")))
        }
    }
}

// ------------------------------------------------------------------ 6.4 histogram

/** Desktop's RGB histogram of the preview pipe's picture (engine-api.md 6.4); [counts] per channel, [bins] each. */
data class Histogram(
    val bins: Int,
    val channels: List<String>,
    val counts: List<List<Long>>,
    val max: Long,
    val pixels: Long,
    val width: Int,
    val height: Int,
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("bins", bins)
        put("channels", JsonArray(channels.map { JsonPrimitive(it) }))
        put("counts", JsonArray(counts.map { c -> JsonArray(c.map { JsonPrimitive(it) }) }))
        put("max", max); put("pixels", pixels); put("width", width); put("height", height)
    }

    companion object {
        fun fromJson(e: JsonElement): Histogram {
            val o = e.o("histogram")
            fun l(k: String) = (o[k] as? JsonPrimitive)?.content?.toLongOrNull() ?: bad("\"$k\" is not an integer")
            return Histogram(o.i("bins"), o["channels"]!!.a("channels").map { (it as JsonPrimitive).content },
                o["counts"]!!.a("counts").map { c -> c.a("counts").map { (it as JsonPrimitive).content.toLong() } },
                l("max"), l("pixels"), o.i("width"), o.i("height"))
        }
    }
}

// ------------------------------------------------------------------ 6.5 coordinates

enum class CoordsDirection(val json: String) { TO_PROCESSED("to_processed"), TO_ORIGINAL("to_original") }

/** Points mapped by [DarktableEngine.coordsTransform]: normalised; null for a point no module could map. */
data class CoordsResult(
    val points: List<Pair<Double, Double>?>,
    val originalWidth: Int,
    val originalHeight: Int,
    val processedWidth: Int,
    val processedHeight: Int,
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("points", JsonArray(points.map { p -> if (p == null) JsonNull else JsonArray(listOf(JsonPrimitive(p.first), JsonPrimitive(p.second))) }))
        put("original", buildJsonObject { put("width", originalWidth); put("height", originalHeight) })
        put("processed", buildJsonObject { put("width", processedWidth); put("height", processedHeight) })
    }

    companion object {
        fun request(direction: CoordsDirection, points: List<Pair<Double, Double>>, options: RenderOptions): JsonObject = buildJsonObject {
            put("direction", direction.json)
            put("points", JsonArray(points.map { JsonArray(listOf(JsonPrimitive(it.first), JsonPrimitive(it.second))) }))
            for ((k, v) in options.toJson()) put(k, v)
        }

        fun fromJson(e: JsonElement): CoordsResult {
            val o = e.o("coords")
            val pts = o["points"]!!.a("points").map { p ->
                if (p is JsonNull) null else p.a("point").let { it[0].dbl("x") to it[1].dbl("y") }
            }
            val orig = o["original"]!!.o("original")
            val proc = o["processed"]!!.o("processed")
            return CoordsResult(pts, orig.i("width"), orig.i("height"), proc.i("width"), proc.i("height"))
        }
    }
}

// ------------------------------------------------------------------ 6.6 blending

/** One parametric channel of a blend (engine-api.md 6.6): [range] a <= b <= c <= d in 0..1. */
data class BlendChannel(val active: Boolean, val invert: Boolean, val range: List<Double>, val boost: Double)

/**
 * The blend settings of an instance (engine-api.md 6.6), as [DarktableEngine.blendGet] gives them; [json] is the
 * whole answer. [blendSet] takes the same names as paths (`opacity`, `masks`, `combine.invert`,
 * `parametric.L_in.range`, ...).
 */
data class Blend(val json: JsonObject) {
    private fun str(k: String) = (json[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun num(k: String) = (json[k] as? JsonPrimitive)?.doubleOrNull
    private fun bool(k: String) = (json[k] as? JsonPrimitive)?.content == "true"
    val supported: Boolean get() = bool("supported")
    /** "off", "uniform", "drawn", "parametric", "drawn_parametric", "raster", "flexi" (or "other") */
    val masks: String? get() = str("masks")
    val colorspace: String? get() = str("colorspace")
    val effectiveColorspace: String? get() = str("effective_colorspace")
    val mode: String? get() = str("mode")
    val reverse: Boolean get() = bool("reverse")
    val opacity: Double? get() = num("opacity")
    val parameter: Double? get() = num("parameter")
    val featheringRadius: Double? get() = num("feathering_radius")
    val blurRadius: Double? get() = num("blur_radius")
    val contrast: Double? get() = num("contrast")
    val brightness: Double? get() = num("brightness")
    val details: Double? get() = num("details")
    val combineInvert: Boolean get() = ((json["combine"] as? JsonObject)?.get("invert") as? JsonPrimitive)?.content == "true"
    val combineMode: String? get() = ((json["combine"] as? JsonObject)?.get("mode") as? JsonPrimitive)?.content
    val maskId: Int? get() = (json["mask_id"] as? JsonPrimitive)?.intOrNull
    /** brief X7: desktop's mask lock (a locked mask cannot be edited) */
    val maskLock: Boolean get() = bool("mask_lock")
    /** brief X7: whether desktop shows the fulcrum slider for the blend mode (RGB scene arithmetic and channel modes) */
    val parameterUsed: Boolean get() = bool("parameter_used")
    /** brief X7: the masks other instances offer as raster masks (desktop's "add raster mask"), in pipe order */
    val rasterSources: List<RasterSource>
        get() = (json["raster_sources"] as? JsonArray)?.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val op = (o["op"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            RasterSource(op, (o["priority"] as? JsonPrimitive)?.intOrNull ?: 0, (o["id"] as? JsonPrimitive)?.intOrNull ?: 0,
                (o["name"] as? JsonPrimitive)?.content ?: op, (o["usable"] as? JsonPrimitive)?.content == "true",
                (o["enabled"] as? JsonPrimitive)?.content != "false")
        } ?: emptyList()
    val parametric: Map<String, BlendChannel>
        get() = (json["parametric"] as? JsonObject)?.mapValues { (_, v) ->
            val o = v.o("channel")
            BlendChannel((o["active"] as JsonPrimitive).content == "true", (o["invert"] as JsonPrimitive).content == "true",
                o["range"]!!.a("range").map { it.dbl("range") }, o.d("boost"))
        } ?: emptyMap()

    companion object {
        fun fromJson(e: JsonElement) = Blend(e.o("blend"))
    }
}

// ------------------------------------------------------------------ 6.7 drawn masks

/** An instance that uses a form: [root] when the form is the instance's whole mask (its group). */
data class MaskUser(val op: String, val priority: Int, val root: Boolean)

/**
 * One form of the session (engine-api.md 6.7): [type] "circle", "ellipse", "gradient", "path", "brush", "group" or
 * another darktable type by name; [geometry] in normalised original-image coordinates, as the JSON gives it.
 */
/** Brief X7: a mask another instance offers as a raster mask; [usable] false for instances after the one asking. */
data class RasterSource(val op: String, val priority: Int, val id: Int, val name: String, val usable: Boolean, val enabled: Boolean)

data class MaskForm(
    val id: Int,
    val type: String,
    val name: String,
    val version: Int,
    val geometry: JsonObject,
    val usedBy: List<MaskUser>,
    /** P3m: one of retouch's own shapes or its shape group (not a mask; [DarktableEngine.retouch] lists them) */
    val retouch: Boolean = false,
) {
    /** For a group: its members' ids in order. */
    val members: List<Int>
        get() = (geometry["members"] as? JsonArray)?.map { (it as JsonObject).i("id") } ?: emptyList()

    fun toJson(): JsonObject = buildJsonObject {
        put("id", id); put("type", type); put("name", name); put("version", version); put("geometry", geometry)
        put("used_by", JsonArray(usedBy.map { buildJsonObject { put("op", it.op); put("priority", it.priority); put("root", it.root) } }))
        if (retouch) put("retouch", true)
    }

    companion object {
        fun listFromJson(e: JsonElement): List<MaskForm> = e.a("masks").map { f ->
            val o = f.o("form")
            MaskForm(o.i("id"), o.s("type"), o.s("name"), o.i("version"), o["geometry"]!!.o("geometry"),
                o["used_by"]!!.a("used_by").map { u -> u.o("user").let { MaskUser(it.s("op"), it.i("priority"), (it["root"] as JsonPrimitive).content == "true") } },
                (o["retouch"] as? JsonPrimitive)?.content == "true")
        }
    }
}

/** A member's settings in an instance's mask: null = leave as it is (attach: desktop's defaults). */
data class MaskMember(val inverse: Boolean? = null, val opacity: Double? = null, val disabled: Boolean? = null) {
    fun toJson(): JsonObject = buildJsonObject {
        inverse?.let { put("inverse", it) }; opacity?.let { put("opacity", it) }; disabled?.let { put("disabled", it) }
    }
}
