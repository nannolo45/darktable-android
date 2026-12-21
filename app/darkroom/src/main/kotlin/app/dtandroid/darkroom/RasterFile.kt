// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.EngineException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.io.File

/*
 * darktable 5.8 "external raster masks" (src/iop/rasterfile.c; the manual's "external raster masks" page): desktop's
 * import button reads a PNG or PFM, keeps the channels of the module's mode and stores the mask in the photo's .dtdata
 * sidecar ("<photo>.dtdata", beside the photo, as desktop with sidecar files on); "vectorize" traces it into path
 * masks in the mask manager. Here the file is chosen with Android's picker, copied into the app's cache, and the
 * engine's module actions "import" / "vectorize" / "info" (engine/src/x58_rasterfile.c) do the rest.
 */

const val RASTERFILE_OP = "rasterfile"

/** What the module's file row shows (desktop's info label) and the last action's note. */
data class RasterFileUi(
    /** "none", "sidecar" or "folder" */
    val source: String = "none",
    val entry: String = "",
    val file: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val present: Boolean = true,
    val note: String? = null,
    val busy: Boolean = false,
)

class RasterFile internal constructor(private val c: DarkroomController) {
    private val _ui = MutableStateFlow(RasterFileUi())
    val ui: StateFlow<RasterFileUi> = _ui.asStateFlow()

    /** Android's picker, set by the app; it passes the picked file (name, bytes) to [import]. */
    @Volatile var picker: ((InstanceKey) -> Unit)? = null

    /** Where a picked file is copied before the engine reads it (the app's cache). */
    @Volatile var workDir: File? = null

    fun pick(key: InstanceKey) { picker?.invoke(key) }

    /** desktop's info label: the engine's "info" of [key]. */
    suspend fun refresh(key: InstanceKey) {
        val o = runCatching { c.engineRead { e -> e.moduleAction(key.op, key.priority, "info") } }.getOrNull() as? JsonObject
            ?: return
        _ui.update { parse(o).copy(note = it.note, busy = it.busy) }
    }

    /** The picked file into the photo's sidecar: one history step. */
    suspend fun import(key: InstanceKey, name: String, bytes: ByteArray) {
        val ext = extension(name) ?: run {
            _ui.update { it.copy(note = AppText.or(R.string.x58_raster_not_mask, "not a PNG or PFM file: %1\$s", name)) }
            return
        }
        val dir = workDir ?: run { _ui.update { it.copy(note = "no work folder") }; return }
        val tmp = File(dir, "raster-import.$ext")
        _ui.update { it.copy(busy = true, note = null) }
        try {
            tmp.writeBytes(bytes)
            var answer: JsonObject? = null
            c.engineChange { e ->
                answer = e.moduleAction(key.op, key.priority, "import", buildJsonObject { put("path", tmp.absolutePath) }) as? JsonObject
                e.historySeal()
            }
            val w = (answer?.get("width") as? JsonPrimitive)?.intOrNull ?: 0
            val h = (answer?.get("height") as? JsonPrimitive)?.intOrNull ?: 0
            _ui.update { it.copy(note = AppText.or(R.string.x58_raster_imported, "%1\$s imported, %2\$d x %3\$d", name, w, h)) }
        } catch (x: EngineException) {
            _ui.update { it.copy(note = x.detail) }
        } catch (x: java.io.IOException) {
            _ui.update { it.copy(note = x.message) }
        } finally {
            tmp.delete()
            _ui.update { it.copy(busy = false) }
        }
        refresh(key)
    }

    /** desktop's "vectorize": path masks in the mask manager, one history step. */
    suspend fun vectorize(key: InstanceKey) {
        _ui.update { it.copy(busy = true, note = null) }
        try {
            var count = 0
            c.engineChange { e ->
                val o = e.moduleAction(key.op, key.priority, "vectorize") as? JsonObject
                count = (o?.get("count") as? JsonPrimitive)?.intOrNull ?: 0
                e.historySeal()
            }
            // rasterfile.c's two messages
            val note = if (count == 0)
                AppText.or(R.string.x58_raster_none_extracted, "no mask extracted from the raster file\nmake sure the masks have proper contrast")
            else AppText.or(R.string.x58_raster_extracted, "%1\$d mask(s) extracted from the raster file", count)
            _ui.update { it.copy(note = note) }
        } catch (x: EngineException) {
            _ui.update { it.copy(note = x.detail) }
        } finally {
            _ui.update { it.copy(busy = false) }
        }
    }

    fun clearNote() = _ui.update { it.copy(note = null) }

    companion object {
        /** "png" or "pfm" for a name desktop's chooser offers (*.png, *.PNG, *.pfm, *.PFM), else null */
        fun extension(name: String): String? {
            val ext = name.substringAfterLast('/').substringAfterLast('.', "").lowercase()
            return if (ext == "png" || ext == "pfm") ext else null
        }

        fun parse(o: JsonObject): RasterFileUi {
            fun s(k: String) = (o[k] as? JsonPrimitive)?.content ?: ""
            fun i(k: String) = (o[k] as? JsonPrimitive)?.intOrNull ?: 0
            return RasterFileUi(
                source = s("source").ifEmpty { "none" }, entry = s("entry"), file = s("file"),
                width = i("width"), height = i("height"),
                present = (o["present"] as? JsonPrimitive)?.booleanOrNull ?: true,
            )
        }

        /** desktop's _update_info text: "mask <8 chars after the dash>, w x h", "folder: file", "no mask imported" */
        fun label(u: RasterFileUi): String = when (u.source) {
            "sidecar" -> {
                val id = u.entry.substringAfter('-', u.entry).take(8)
                val base = if (u.width > 0 && u.height > 0)
                    AppText.or(R.string.x58_raster_mask_size, "mask %1\$s, %2\$d x %3\$d", id, u.width, u.height)
                else AppText.or(R.string.x58_raster_mask, "mask %1\$s", id)
                if (u.present) base else "$base (" + AppText.or(R.string.x58_raster_missing, "missing from sidecar") + ")"
            }
            "folder" -> AppText.or(R.string.x58_raster_folder, "folder: %1\$s", u.file)
            else -> AppText.or(R.string.x58_raster_no_mask, "no mask imported")
        }
    }
}
