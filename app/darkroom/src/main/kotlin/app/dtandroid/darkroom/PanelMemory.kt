// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.io.File

/**
 * Owner, 25 Dec 2026: what the modules' panels remember from one photo to the next and between starts, as desktop keeps
 * it in darktablerc (dt_conf_set_* in src/iop, src/develop and src/views/darkroom.c): crop's last aspect, the open module,
 * the module group, tabs and folded sections, the pickers' targets, new shapes' sizes. None of it is part of an edit: a
 * photo that has a value of its own keeps it. Values are plain numbers, words and switches by key, as darktablerc's.
 *
 * [set] changes the memory only; [flush] writes [file] (when a photo is left or the app goes to the background), so a
 * finger on a slider writes nothing. With no file (tests, the interface preview) it lasts as long as the darkroom.
 */
class PanelMemory {
    private var values: Map<String, JsonPrimitive> = emptyMap()
    private var dirty = false

    @Volatile var file: File? = null
        set(v) {
            field = v
            synchronized(this) {
                values = v?.takeIf { it.isFile }
                    ?.let { f -> runCatching { Json.parseToJsonElement(f.readText()) as? JsonObject }.getOrNull() }
                    ?.mapNotNull { (k, e) -> (e as? JsonPrimitive)?.let { k to it } }?.toMap().orEmpty()
                dirty = false
            }
        }

    @Synchronized fun get(key: String): JsonPrimitive? = values[key]
    fun text(key: String): String? = get(key)?.contentOrNull
    fun number(key: String): Double? = get(key)?.doubleOrNull
    fun int(key: String): Int? = number(key)?.toInt()
    fun flag(key: String): Boolean? = get(key)?.booleanOrNull

    @Synchronized fun set(key: String, value: JsonPrimitive) {
        if (values[key] == value) return
        values = values + (key to value)
        dirty = true
    }
    fun set(key: String, value: String) = set(key, JsonPrimitive(value))
    fun set(key: String, value: Number) = set(key, JsonPrimitive(value))
    fun set(key: String, value: Boolean) = set(key, JsonPrimitive(value))

    /** Write what changed (a write that fails keeps it for this run). */
    @Synchronized fun flush() {
        val f = file ?: return
        if (!dirty) return
        runCatching {
            f.parentFile?.mkdirs()
            val tmp = File(f.path + ".tmp")
            tmp.writeText(JsonObject(values).toString())
            if (!tmp.renameTo(f)) { f.delete(); check(tmp.renameTo(f)) }
            dirty = false
        }
    }

    // ------------------------------------------------------------------ crop's aspect (crop.c: plugins/darkroom/crop/ratio_d, ratio_n)

    /**
     * The aspect a photo's crop shows: its own, else (-1/-1: never chosen on this photo) the last one chosen on any
     * photo, as crop.c's gui_update reads it from the configuration.
     */
    fun aspect(op: String, ratioD: Int, ratioN: Int): Pair<Int, Int> =
        if (ratioD != -1 || ratioN != -1) ratioD to ratioN
        else (int("$op/ratio_d") ?: 0) to (int("$op/ratio_n") ?: 0)

    /** An aspect chosen in the list (0/0: freehand, also what crop's reset leaves). */
    fun setAspect(op: String, d: Int, n: Int) {
        set("$op/ratio_d", kotlin.math.abs(d))
        set("$op/ratio_n", kotlin.math.abs(n))
    }

    // ------------------------------------------------------------------ new shapes (masks/<shape>/..., masks/opacity)

    /** [t] with the sizes last used for its kind of shape. */
    fun shape(t: DrawTool): DrawTool {
        fun v(name: String, d: Double) = number("masks/${t.type.key}/$name") ?: d
        return t.copy(size = v("size", t.size), feather = v("feather", t.feather), hardness = v("hardness", t.hardness),
            rotation = v("rotation", t.rotation), flatness = v("flatness", t.flatness), compression = v("compression", t.compression),
            // one opacity for every shape, as desktop's
            opacity = number("masks/opacity") ?: t.opacity)
    }

    fun setShape(type: ShapeType, name: String, v: Double) = set(if (name == "opacity") "masks/opacity" else "masks/${type.key}/$name", v)

    companion object {
        const val GROUP = "groups"
        const val ACTIVE = "active"
        const val ALSO_OPEN = "expanded"
        const val ALONE = "alone"
        const val SIMPLE_GROUP = "simple/group"
        const val SIMPLE_COLOUR = "simple/colour"
        const val SIMPLE_RANGE = "simple/range"
        /** rotate and perspective's "automatic cropping": the engine reads it for the next photo's defaults (ashift.c reload_defaults) */
        const val AUTOCROP = "plugins/darkroom/ashift/autocrop_value"

        fun tab(op: String, id: Int) = "$op/tab/$id"
        fun section(op: String, id: Int) = "$op/section/$id"
        fun setting(key: String) = "setting/$key"

        fun groupKey(g: GroupTab): String = when (g) {
            GroupTab.Active -> "active"
            GroupTab.Quick -> "quick"
            GroupTab.AllModules -> "all"
            is GroupTab.Group -> "group:${g.index}"
        }

        fun group(key: String?): GroupTab? = when {
            key == "active" -> GroupTab.Active
            key == "quick" -> GroupTab.Quick
            key == "all" -> GroupTab.AllModules
            key?.startsWith("group:") == true -> key.removePrefix("group:").toIntOrNull()?.takeIf { it >= 0 }?.let { GroupTab.Group(it) }
            else -> null
        }
    }
}
