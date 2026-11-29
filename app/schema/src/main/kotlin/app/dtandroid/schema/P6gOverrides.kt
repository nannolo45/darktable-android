// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.schema

import app.dtandroid.schema.SchemaLoader.SchemaException
import app.dtandroid.schema.SchemaLoader.int
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * Brief P6g: a stack whose shown page desktop chooses by the image in reload_defaults (raw denoise:
 * gtk_stack_set_visible_child_name(..., dt_image_is_raw ? "raw" : "non_raw")): [raw] for a raw image (Bayer, X-Trans,
 * monochrome raw), [nonRaw] otherwise.
 */
data class RawPages(val stackId: Int, val raw: Int, val nonRaw: Int) {
    fun page(isRaw: Boolean) = if (isRaw) raw else nonRaw
}

internal object P6gOverrides {
    fun apply(m0: ModuleSchema, o: JsonObject, file: String): ModuleSchema {
        val list = o["raw_pages"] as? JsonArray ?: return m0
        val out = LinkedHashMap(m0.rawPages)
        for (ee in list) {
            val e = ee.jsonObject
            val node = e.int("node") ?: throw SchemaException("$file: raw_pages without node")
            val st = m0.control(node) as? Control.Stack ?: throw SchemaException("$file: raw_pages: node $node is not a stack")
            val raw = e.int("raw") ?: throw SchemaException("$file: raw_pages $node without raw")
            val nonRaw = e.int("non_raw") ?: throw SchemaException("$file: raw_pages $node without non_raw")
            val ids = st.pages.map { it.id }
            if (raw !in ids || nonRaw !in ids) throw SchemaException("$file: raw_pages: pages $raw and $nonRaw are not both pages of stack $node")
            out[node] = RawPages(node, raw, nonRaw)
        }
        return m0.copy(rawPages = out)
    }
}
