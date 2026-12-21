// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.ModuleInstance
import app.dtandroid.engine.api.paramAt
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import java.io.File

const val OVERLAY_OP = "overlay"

/**
 * Brief DT58-composite (darktable 5.8, src/iop/overlay.c; the manual's "composite" page): the module composites
 * another photo of the library over this one. Desktop's area shows that photo and takes a photo dropped from the
 * filmstrip; here the area is tapped and the filmstrip's photos are offered in a sheet. The 3 x 3 alignment toggles
 * are watermark's (FramingWatermarkPanel's AlignmentGrid). Schema nodes, from `schema/ui-schema.json`:
 * 0 the area (graph), 8 the alignment grid (label 9, toggles 10..18).
 */
object CompositeNodes {
    const val AREA = 0
    const val ALIGNMENT_GRID = 8

    fun handles(op: String, id: Int): Boolean = op == OVERLAY_OP && (id == AREA || id == ALIGNMENT_GRID)
}

class Composite(private val c: DarkroomController) {
    /** the overlay photo's file as the parameters hold it ("" = none) */
    fun filename(m: ModuleInstance): String = (m.params.paramAt("filename") as? JsonPrimitive)?.takeIf { it.isString }?.content ?: ""

    /** the overlay photo's place in the series, or -1 when it is not one of its photos */
    fun seriesIndex(s: DarkroomState, filename: String): Int {
        if (filename.isEmpty()) return -1
        val canon = runCatching { File(filename).canonicalPath }.getOrDefault(filename)
        return s.series.items.indexOfFirst { it.rawPath == filename || runCatching { File(it.rawPath).canonicalPath }.getOrNull() == canon }
    }

    /** whether the phone has the overlay photo's file */
    fun present(filename: String): Boolean = filename.isNotEmpty() && File(filename).isFile

    /** Open the photo chooser of instance [key] (thumbnails a memory trim dropped come back). */
    fun open(key: InstanceKey) {
        c.setOverlay(Overlay.CompositeImages(key))
        c.launch { restoreThumbnails() }
    }

    fun choose(key: InstanceKey, item: SeriesItem) {
        c.setOverlay(null)
        c.launch { chooseOverlayImage(key, item) }
    }

    fun clear(key: InstanceKey) {
        c.setOverlay(null)
        c.launch { clearOverlayImage(key) }
    }

    fun alignment(m: ModuleInstance): Int = (m.params.paramAt("alignment") as? JsonPrimitive)?.doubleOrNull?.toInt() ?: 4
}
