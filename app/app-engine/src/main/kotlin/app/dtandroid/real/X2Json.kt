// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import app.dtandroid.darkroom.ui.MetaFieldPref
import app.dtandroid.library.Geo
import app.dtandroid.library.MetaChange
import app.dtandroid.library.MetadataCopy
import app.dtandroid.library.PhotoMeta
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale

/**
 * Brief X2: the bridge's JSON for the lighttable's actions (dtb_metadata_get / set, dtb_image_details,
 * dtb_metadata_fields) to and from the library's types.
 */
object X2Json {
    private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeIf { this !is JsonNull }?.contentOrNull
    private fun JsonElement?.num(): Double? = (this as? JsonPrimitive)?.takeIf { this !is JsonNull }?.doubleOrNull

    /** dtb_metadata_get's answer */
    fun meta(o: JsonObject): PhotoMeta {
        val labels = (o["color_labels"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.intOrNull }?.fold(0) { m, c -> m or (1 shl c) } ?: 0
        val geo = (o["geo"] as? JsonObject)?.let { g ->
            val lat = g["latitude"].num(); val lon = g["longitude"].num()
            if (lat == null || lon == null) null else Geo(lat, lon, g["elevation"].num())
        }
        return PhotoMeta(
            rating = (o["rating"] as? JsonPrimitive)?.intOrNull ?: 0,
            labels = labels,
            tags = (o["tags"] as? JsonArray)?.mapNotNull { it.str() } ?: emptyList(),
            fields = MetadataCopy.FIELDS.associateWith { o[it].str() },
            geo = geo,
        )
    }

    /** dtb_metadata_set's values for [c] */
    fun change(c: MetaChange): JsonObject = buildJsonObject {
        c.rating?.let { put("rating", JsonPrimitive(it)) }
        c.labels?.let { m -> put("color_labels", buildJsonArray { for (i in 0..4) if (m and (1 shl i) != 0) add(JsonPrimitive(i)) }) }
        c.tags?.let { t -> put("tags", buildJsonArray { for (x in t) add(JsonPrimitive(x)) }) }
        for ((k, v) in c.fields) put(k, if (v.isNullOrBlank()) JsonNull else JsonPrimitive(v))
        if (c.setGeo) put("geo", c.geo?.let { g ->
            buildJsonObject {
                put("latitude", JsonPrimitive(g.latitude)); put("longitude", JsonPrimitive(g.longitude))
                put("elevation", g.elevation?.let { JsonPrimitive(it) } ?: JsonNull)
            }
        } ?: JsonNull)
    }

    /** dtb_image_details' answer as image information rows (darktable's field names as keys) */
    fun details(o: JsonObject): Map<String, String?> {
        fun f(v: Double?, fmt: String) = v?.let { String.format(Locale.ROOT, fmt, it) }
        fun time(k: String) = o[k].str()?.replace('T', ' ')?.removeSuffix("Z")?.let { "$it UTC" }
        return linkedMapOf(
            "import timestamp" to time("import_timestamp"), "change timestamp" to time("change_timestamp"),
            "export timestamp" to time("export_timestamp"), "print timestamp" to time("print_timestamp"),
            "flags" to (if ((o["monochrome"] as? JsonPrimitive)?.booleanOrNull == true) "monochrome" else null),
            "exposure bias" to f(o["exposure_bias"].num(), "%+.2f EV"), "exposure program" to o["exposure_program"].str(),
            "white balance" to o["white_balance"].str(), "flash" to o["flash"].str(), "metering mode" to o["metering_mode"].str(),
            "crop factor" to f(o["crop_factor"].num(), "%.2f"), "focus distance" to f(o["focus_distance"].num(), "%.2f m"),
            "latitude" to f(o["latitude"].num(), "%.6f°"), "longitude" to f(o["longitude"].num(), "%.6f°"),
            "elevation" to f(o["elevation"].num(), "%.1f m"),
        )
    }

    /** dtb_metadata_fields' answer by the editor's field keys */
    fun prefs(a: JsonArray): Map<String, MetaFieldPref> {
        val byTag = MetadataCopy.TAGNAMES.entries.associate { (k, t) -> t to k }
        return a.mapNotNull { e ->
            val o = e.jsonObject
            val key = byTag[o["tagname"].str()] ?: return@mapNotNull null
            key to MetaFieldPref(visible = (o["visible"] as? JsonPrimitive)?.booleanOrNull != false,
                private = (o["private"] as? JsonPrimitive)?.booleanOrNull == true)
        }.toMap()
    }
}
