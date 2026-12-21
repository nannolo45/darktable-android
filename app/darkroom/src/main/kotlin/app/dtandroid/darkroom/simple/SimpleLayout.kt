// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.simple

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Simplified layouts (owner, 13 Dec 2026): how simplified mode arranges its sliders, as module layouts arrange the
 * modules: named groups, each with an icon and its sliders in order. A slider may sit in several groups or in none.
 * A layout only chooses what is shown: the edit, presets and styles do not depend on it.
 */
data class SimpleLayoutGroup(val name: String, val icon: String, val sliders: List<String>)

data class SimpleLayout(val name: String, val groups: List<SimpleLayoutGroup>)

object SimpleLayouts {
    /** The built-in layout: simplified mode's groups, the tone mapper first. It cannot be changed or removed. */
    const val BUILTIN_NAME = "simplified: default"

    val builtin: SimpleLayout = SimpleLayout(BUILTIN_NAME, SimpleGroup.entries.map { g ->
        SimpleLayoutGroup(g.label, g.icon, SimpleSliders.of(g).map { it.key })
    })

    /** The icons a group can have: simplified mode's and the module groups' ones (ui-icons keys). */
    val icons = listOf(
        "groupBasic", "groupWhiteBalance", "groupTone", "groupPresence", "groupColor", "groupGrading", "groupDetail",
        "groupEffect", "groupToneMapper", "groupFilm", "groupCorrect", "groupFavorites", "groupTechnical", "groupActive",
    )

    /** A layout file's mark and the extension it is saved with (the app's own format: darktable has no such layouts). */
    const val FILE_MARK = "darktable_android_simplified_layout"
    const val FILE_EXTENSION = ".simplified.json"

    /** The layout named [name] among the built-in one and [user]'s, or the built-in one. */
    fun current(user: List<SimpleLayout>, name: String): SimpleLayout =
        if (name == BUILTIN_NAME) builtin else user.firstOrNull { it.name == name } ?: builtin

    /** The text a group's tab shows: the built-in groups' short names ("WB"), else the group's name. */
    fun tabLabel(g: SimpleLayoutGroup): String = SimpleGroup.entries.firstOrNull { it.label == g.name }?.short ?: g.name

    /**
     * The groups shown, by index. Owner, 20 Dec 2026: the tone mapper group is always there on the whole photo (with the
     * choice of tone mapper, so one can be turned on from the sliders); inside a mask a group of only tone mapper sliders
     * goes, as the tone mapper works on the whole photo.
     */
    fun shown(l: SimpleLayout, inp: SimpleInput): List<Int> = l.groups.indices.filter { i ->
        val sl = sliders(l.groups[i])
        sl.isEmpty() || sl.any { it.group != SimpleGroup.TONE_MAPPER } || inp.scope == null
    }

    /** The sliders of [g] that exist (a file from a later version may name others). */
    fun sliders(g: SimpleLayoutGroup): List<SimpleSlider> = g.sliders.mapNotNull { k -> SimpleSliders.all.firstOrNull { it.key == k } }

    /** The darktable modules behind [g]'s sliders, for the line under them. */
    fun modules(g: SimpleLayoutGroup): String =
        sliders(g).map { it.group.modules }.distinct().joinToString(" · ")

    fun toJson(l: SimpleLayout): JsonObject = buildJsonObject {
        put("name", l.name)
        putJsonArray("groups") {
            for (g in l.groups) add(buildJsonObject {
                put("name", g.name)
                put("icon", g.icon)
                putJsonArray("sliders") { for (k in g.sliders) add(JsonPrimitive(k)) }
            })
        }
    }

    /** A layout from JSON, or null when it is not one. Unknown slider keys are kept (a later version's). */
    fun fromJson(e: JsonElement?): SimpleLayout? {
        val o = e as? JsonObject ?: return null
        val name = (o["name"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val groups = (o["groups"] as? JsonArray)?.mapNotNull { ge ->
            val g = ge as? JsonObject ?: return@mapNotNull null
            SimpleLayoutGroup(
                (g["name"] as? JsonPrimitive)?.contentOrNull ?: "",
                (g["icon"] as? JsonPrimitive)?.contentOrNull?.takeIf { it in icons } ?: "groupBasic",
                (g["sliders"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.distinct() ?: emptyList(),
            )
        } ?: return null
        return SimpleLayout(name, groups)
    }

    /** The bytes of an exported layout file. */
    fun writeFile(l: SimpleLayout): ByteArray = buildJsonObject {
        put(FILE_MARK, 1)
        put("layout", toJson(l))
    }.toString().toByteArray()

    class FileException(message: String) : Exception(message)

    /** A layout from an exported file. */
    fun readFile(bytes: ByteArray): SimpleLayout {
        val o = runCatching { Json.parseToJsonElement(bytes.decodeToString()) as? JsonObject }.getOrNull()
            ?: throw FileException("not a simplified layout file")
        val v = (o[FILE_MARK] as? JsonPrimitive)?.intOrNull ?: throw FileException("not a simplified layout file")
        if (v > 1) throw FileException("made by a newer version of the app")
        return fromJson(o["layout"]) ?: throw FileException("the layout in the file is damaged")
    }

    /** Whether [bytes] look like a simplified layout file (the import button takes these and `.dtpreset` files). */
    fun isFile(bytes: ByteArray): Boolean = bytes.size < 1_000_000 && bytes.decodeToString().let { it.trimStart().startsWith("{") && FILE_MARK in it }

    fun fileName(name: String): String = name.replace(Regex("""[\\/:*?"<>|]"""), "_") + FILE_EXTENSION
}
