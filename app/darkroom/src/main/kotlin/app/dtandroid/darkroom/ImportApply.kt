// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.library.ImportParams
import app.dtandroid.library.LibraryImage
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Brief P9l: what the import module's parameters write to a photo that came into the library without a sidecar: its
 * initial rating (when darktable's engine would not hold it anyway) and, with "apply metadata", the title, description,
 * creator, publisher, rights and tags. The values go to `dtb_metadata_set`, which writes the sidecar once; a photo that
 * has a sidecar is never touched (desktop: the XMP wins).
 */
object ImportApply {
    /**
     * The rating the engine gives a photo it imports into its private library when no sidecar says otherwise: darktable's
     * default of `ui_last/import_initial_rating` (the app never changes that key). A photo whose initial rating is another
     * number gets it written, so the index row and the sidecar the engine writes later agree.
     */
    const val ENGINE_DEFAULT_RATING = 1

    /**
     * the `dtb_metadata_set` values for one new photo of [rating] (its index row's), or null when there is nothing to write;
     * brief X8: [always] (desktop's "create XMP files: on import") writes the rating whatever it is, so every new photo
     * gets its sidecar
     */
    fun values(p: ImportParams, rating: Int, always: Boolean = false): JsonObject? {
        val o = buildJsonObject {
            if (always || rating != ENGINE_DEFAULT_RATING) put("rating", rating)
            if (p.applyMetadata) {
                for ((k, v) in listOf("title" to p.title, "description" to p.description, "creator" to p.creator, "publisher" to p.publisher, "rights" to p.rights))
                    if (v.isNotBlank()) put(k, v.trim())
                val tags = p.tagList()
                if (tags.isNotEmpty()) put("tags", JsonArray(tags.map { JsonPrimitive(it) }))
            }
        }
        return o.takeIf { it.isNotEmpty() }
    }

    /** the photos of a scan's new rows that get something written: they have no sidecar (yet) and [values] has something for them */
    fun pending(p: ImportParams, rows: List<LibraryImage>, hasSidecar: (LibraryImage) -> Boolean = { java.io.File(it.xmpPath).isFile },
                always: Boolean = false): List<LibraryImage> =
        rows.filter { it.version == 0 && !hasSidecar(it) && values(p, it.rating, always) != null }

    /** the rows that were to get the rating but did not (stopped, failed): what the engine holds for them, so row and sidecar agree */
    fun unwritten(pending: List<LibraryImage>, written: Set<String>): List<LibraryImage> =
        pending.filter { "${it.path}#${it.version}" !in written && it.rating != ENGINE_DEFAULT_RATING }
}
