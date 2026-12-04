// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import app.dtandroid.engine.api.EngineError
import app.dtandroid.engine.api.EngineException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * Brief P9a-2: what the LightPhotoLibrary bridge asks of the darkroom and the engine (PLAN.md 4.1 "EditorPort", 4.5
 * "SharedPort"), with darktable's own types only. The in-process bridge ([LplLocal.Editor], [LplLocal.SharedItems]) and
 * the add-on's IPC ([DarktableBridgeService]) both call it.
 */
object DarktableEditor {
    /** darktable's LPL work folder (photo files are darktable's: PLAN.md 4.7) */
    val workRoot: File get() = File(AppHost.app.filesDir, "lpl/work")

    /** darktable's LUT folder (lut3d's def_path; AppEngine sets it) */
    val lutRoot: File get() = File(AppHost.app.filesDir, "lpl/luts")

    /** files the add-on hands over for an export to LightPhotoLibrary */
    val exportRoot: File get() = File(AppHost.app.cacheDir, "export")

    suspend fun xmpReadOnly(xmp: File): Boolean {
        if (!xmp.isFile || AppHost.engineReady() == null) return false
        return try { !AppEngine.engine.xmpCheck(xmp.path).ok } catch (e: EngineException) { false }
    }

    suspend fun writeIfOpen(raw: File) = AppHost.controller.saveIfOpen(raw.path)

    suspend fun reloadIfOpen(raw: File, xmp: File) = AppHost.controller.reloadMetadataIfOpen(raw.path, xmp.path)

    /**
     * The preview LightPhotoLibrary shows: 1920 px on the longer side, JPEG quality 90, from the full pipe (cancellable,
     * brief P2f). Starts the engine when it is not running (the add-on may bind while darktable's screen is closed).
     */
    suspend fun renderPreview(raw: File, xmp: File, out: File): Boolean {
        if (AppHost.engineReady(10_000) == null) return false
        val tmp = File(out.parentFile, "preview-tmp.jpg")
        tmp.delete()
        return try {
            val img = AppHost.controller.withPhotoSession(raw.path, xmp.path) { e -> AppHost.previewPicture(e) } ?: return false
            PreviewJpeg.write(img, tmp, AppHost.PREVIEW_QUALITY)
            tmp.isFile && tmp.length() > 0 && tmp.renameTo(out)
        } catch (e: EngineException) {
            false
        } catch (e: java.io.IOException) {
            false
        } finally {
            tmp.delete()
        }
    }

    fun isOpen(raw: File) = AppHost.controller.openRawPath() == raw.path
    fun darkroomOpen() = AppHost.controller.openRawPath() != null
    fun openVersion(raw: File): Int =
        AppHost.controller.state.value.takeIf { it.info != null }?.current?.takeIf { it.rawPath == raw.path }?.version ?: 0

    private suspend fun ready() { AppHost.engineReady() ?: throw IllegalStateException("the engine did not start") }

    /** The engine's shared items (dtb_shared_snapshot) and the app's own module layouts (not the built-in ones). */
    suspend fun sharedSnapshot(): Pair<JsonArray, List<Pair<String, String>>> {
        ready()
        val engine = AppHost.controller.bg("shared items") { e -> e.sharedSnapshot() }
        val layouts = AppHost.layouts.list().filter { !it.writeProtected }.map { it.name to it.params }
        return engine to layouts
    }

    /** [sharedSnapshot] as one JSON text for the IPC: {"engine": [...], "layouts": [{"name", "params"}]} */
    suspend fun sharedSnapshotJson(): String {
        val (engine, layouts) = sharedSnapshot()
        return buildJsonObject {
            put("engine", engine)
            put("layouts", buildJsonArray { for ((n, p) in layouts) add(buildJsonObject { put("name", n); put("params", p) }) })
        }.toString()
    }

    /** A module layout from LightPhotoLibrary: added or replaced (a built-in name is refused); the active one stays. */
    suspend fun applyLayout(name: String, params: String): Boolean {
        if (runCatching { AppHost.layouts.write(name, params) }.isFailure) return false
        runCatching { AppHost.controller.loadLayout() }
        return true
    }

    /** A style or preset body (R11) into the engine; [style]: the styles list is read again. */
    suspend fun applyEngine(body: JsonObject, style: Boolean): Boolean {
        ready()
        val usable = AppHost.controller.bg("shared apply") { e -> e.sharedApply(body) }
        if (usable && style) runCatching { AppHost.controller.stylesPresets.loadStyles(force = true) }
        return usable
    }

    suspend fun deleteLayout(name: String) {
        runCatching { AppHost.layouts.delete(name) }
        runCatching { AppHost.controller.loadLayout() }
    }

    suspend fun deleteEngine(kind: String, operation: String, opVersion: Int, name: String) {
        ready()
        try {
            AppHost.controller.bg("shared delete") { e -> e.sharedDelete(kind, operation, opVersion, name) }
        } catch (e: EngineException) {
            if (e.error != EngineError.NOT_FOUND) throw e
        }
        if (kind == "style") runCatching { AppHost.controller.stylesPresets.loadStyles(force = true) }
    }

    fun engineVersion(): String? =
        (AppEngine.status.value as? AppEngine.Status.Ready)?.let { "${it.info.darktableVersion} ${AppEngine.engineId}" }

    /** a JSON string value or null */
    internal fun str(o: JsonObject, k: String): String? = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
}
