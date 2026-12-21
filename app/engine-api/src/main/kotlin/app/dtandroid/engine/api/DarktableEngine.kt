// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.engine.api

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The darktable engine as the app sees it: docs/design/engine-api.md sections
 * 1 and 2 (core, work package P1a), function for function.
 *
 * - One engine, at most one open image (a session).
 * - Every function except [renderCancel] runs on the engine's own thread;
 *   implementations switch to it themselves (single-thread dispatcher), so
 *   callers may call from any coroutine.
 * - A module instance is addressed by `op` and `priority` (darktable's
 *   multi_priority, 0 for the first instance). Priorities can change after
 *   [instanceDelete]; callers re-read [modules].
 * - Every failure throws [EngineException] with the specification's code.
 *
 * Implementations: `FakeEngine` (pure Kotlin, this module) and, later, the
 * JNI implementation over engine/include/dtbridge.h.
 */
interface DarktableEngine {
    // 2.1 lifecycle

    /** Start the engine without its desktop interface. [threads] 0 = engine default. */
    suspend fun init(paths: EnginePaths, threads: Int = 0)

    /** Brief P4b (`dtb_init_ex`): start with [options] (resources, cache sizes, OpenCL allowed). */
    suspend fun init(paths: EnginePaths, threads: Int, options: EngineStartOptions) = init(paths, threads)
    suspend fun shutdown()
    suspend fun engineInfo(): EngineInfo

    /** Limit the worker thread count (never above the count at [init]). */
    suspend fun setThreads(n: Int)

    /** Pin the engine's worker threads to these CPUs. */
    suspend fun setThreadCpus(cpuIds: List<Int>)

    // 2.2 version guard

    /** Check an XMP's history against the engine's modules. Never loads the image. */
    suspend fun xmpCheck(xmpPath: String): XmpCheck

    // 2.3 session

    /**
     * Import and load. The guard runs first; if it fails the image opens
     * read-only and every mutating call throws [EngineError.READ_ONLY].
     */
    suspend fun open(rawPath: String, xmpPath: String? = null)

    /** Close the session. Writes nothing. */
    suspend fun close()
    suspend fun imageInfo(): ImageInfo

    /** Re-read rating, colour labels and tags from an XMP without touching the history. */
    suspend fun metadataReload(xmpPath: String)

    /**
     * Brief P8a (dtb_metadata_set): set a photo's rating, colour labels, tags or metadata fields without a session and
     * write its sidecar with darktable's own writer. Only the members of [values] change. An engine without it says so.
     */
    suspend fun metadataSet(rawPath: String, xmpPath: String, values: kotlinx.serialization.json.JsonObject): Unit =
        throw EngineException(EngineError.STATE, "this engine cannot set metadata without a session")

    /** Brief P8a (dtb_metadata_get): what darktable reads from [xmpPath] for [rawPath]: rating, labels, tags, fields. */
    suspend fun metadataGet(rawPath: String, xmpPath: String): kotlinx.serialization.json.JsonObject =
        throw EngineException(EngineError.STATE, "this engine cannot read metadata without a session")

    /** Brief X2 (dtb_image_flip): desktop's lighttable rotation of a closed photo: [cw] 0 = 90° CCW, 1 = 90° CW, 2 = reset. */
    suspend fun imageFlip(rawPath: String, xmpPath: String, cw: Int): Unit =
        throw EngineException(EngineError.STATE, "this engine cannot rotate a photo without a session")

    /** Brief X2 (dtb_sidecar_load): desktop's "load sidecar file": [sourceXmp]'s history replaces the photo's. */
    suspend fun sidecarLoad(rawPath: String, xmpPath: String, sourceXmp: String): Unit =
        throw EngineException(EngineError.STATE, "this engine cannot load a sidecar file")

    /** Brief X2 (dtb_image_details): image information darktable reads on import (exposure bias, flash, GPS, timestamps…). */
    suspend fun imageDetails(rawPath: String, xmpPath: String): kotlinx.serialization.json.JsonObject =
        throw EngineException(EngineError.STATE, "this engine has no image details")

    /**
     * 5.8 parity (dtb_variables_expand): darktable's own expansion of [pattern] for the open photo, as its export names
     * a file (jobcode "export"); [metadataFlags] decide which tags $(TAGS) lists (null: darktable's default).
     */
    suspend fun variablesExpand(pattern: String, sequence: Int = 1, maxWidth: Int = 0, maxHeight: Int = 0, metadataFlags: Int? = null,
                                exportExtension: String? = null): String =
        throw EngineException(EngineError.STATE, "this engine cannot expand variables")

    /**
     * 5.8 parity (dtb_variables_expand "multi"): a file name pattern as darktable's storage "file on disk" expands it:
     * a list variable such as $(CATEGORY_EACH[n,category]) gives one name per value.
     */
    suspend fun fileNamesExpand(pattern: String, sequence: Int = 1, maxWidth: Int = 0, maxHeight: Int = 0, metadataFlags: Int? = null,
                                exportExtension: String? = null): List<String> =
        throw EngineException(EngineError.STATE, "this engine cannot expand variables")

    /** 5.8 parity (dtb_export_metadata_tags): the tag names desktop's calculated metadata list offers, (tag, type). */
    suspend fun exportMetadataTags(): List<Pair<String, String>> =
        throw EngineException(EngineError.STATE, "this engine has no metadata tag list")

    /** Brief X2 (dtb_metadata_fields): the metadata editor's fields with their visible / private preferences. */
    suspend fun metadataFields(): kotlinx.serialization.json.JsonArray =
        throw EngineException(EngineError.STATE, "this engine has no metadata preferences")

    /** Brief X2 (dtb_metadata_field_set): a field's visible and private preferences. */
    suspend fun metadataFieldSet(tagname: String, visible: Boolean, private: Boolean): Unit =
        throw EngineException(EngineError.STATE, "this engine has no metadata preferences")

    /**
     * Brief X4 (dtb_tag_properties_set): the whole set of the user's tag properties, `[{ "name", "category", "private",
     * "synonyms" }]`, into darktable's tag table (export honours them); tags not listed lose theirs.
     */
    suspend fun tagPropertiesSet(properties: kotlinx.serialization.json.JsonArray): Unit =
        throw EngineException(EngineError.STATE, "this engine has no tag properties")

    // 2.4 modules and parameters

    /** Every module instance in pipeline order. */
    suspend fun modules(): List<ModuleInstance>

    /**
     * Set one parameter. [path] is a field name with optional steps
     * (`exposure`, `curve[2].x`, `equalizer_y[0][3]`); [value] a number, a
     * bool or an enum constant name. Throws TYPE or RANGE. Switches the module on.
     * Consecutive calls on one instance merge into one history item until [historySeal].
     */
    suspend fun paramSet(op: String, priority: Int, path: String, value: JsonPrimitive)

    /** Several fields as one history step. */
    suspend fun paramsSet(op: String, priority: Int, values: Map<String, JsonPrimitive>)

    /** Throws ARG for modules whose `can_switch` is false. */
    suspend fun setEnabled(op: String, priority: Int, enabled: Boolean)

    /** Back to the module's defaults for this image. */
    suspend fun moduleReset(op: String, priority: Int)

    /** Escape hatch for what a module's desktop panel computes itself. Unknown action: NOT_FOUND. */
    suspend fun moduleAction(op: String, priority: Int, action: String, args: JsonObject = JsonObject(emptyMap())): JsonElement

    /**
     * Brief P6b (PLAN 4.6): darktable's LUT folder (`plugins/darkroom/lut3d/def_path`), an absolute path or null for
     * none. lut 3D's `filepath` and `set_file {path}` are relative to it. Call again with the same folder after a file
     * in it was added, changed or removed: an open image's LUT files are read again (the history is not touched).
     */
    suspend fun lutFolderSet(dir: String?) {}

    /**
     * Brief P11e: darktable's "auto-apply pixel workflow defaults" (`plugins/darkroom/workflow`): the tone mapper and
     * defaults a photo opened without an edit starts with. One of [PixelWorkflow.values]; null = darktable's default.
     */
    suspend fun workflowSet(workflow: String?) {}

    /**
     * Brief X8: one of darktable's own preferences that change what the engine computes or writes (dtb_conf_set: the
     * pixel interpolators, LittleCMS 2, per-camera base curves, monochrome detection, automatic module names, XMP tag
     * compression, the simple tag list); [key] and [value] as darktablerc spells them, booleans "true" / "false". Another
     * key or a value darktable does not offer: [EngineError.ARG].
     */
    suspend fun confSet(key: String, value: String) {}

    // 2.5 instances

    /** New instance with default parameters; returns its priority. */
    suspend fun instanceNew(op: String, priority: Int): Int

    /** Copy of the instance; returns the new priority. */
    suspend fun instanceDuplicate(op: String, priority: Int): Int
    suspend fun instanceDelete(op: String, priority: Int)

    /** [direction] +1 moves up the pipe (later in processing), -1 down. */
    suspend fun instanceMove(op: String, priority: Int, direction: Int)

    /**
     * Desktop's drag and drop of a module header onto another: the instance goes right after [destOp]/[destPriority]
     * when it is earlier in the pipeline than that one, else right before it. One history item; switches it on.
     */
    suspend fun instanceMoveTo(op: String, priority: Int, destOp: String, destPriority: Int)

    /** The instances [instanceMoveTo] accepts as destination for this one (the pipeline rules allow), in pipeline order. */
    suspend fun instanceMoveTargets(op: String, priority: Int): List<InstanceRef>
    suspend fun instanceRename(op: String, priority: Int, name: String)

    // 2.6 history

    suspend fun history(): History

    /** State after the first [end] items; a following change discards the items above. */
    suspend fun historyGoto(end: Int)
    suspend fun historyCompress()
    suspend fun historySeal()
    suspend fun undo()
    suspend fun redo()
    suspend fun undoState(): UndoState

    // 2.7 rendering (RGBA8, alpha 255, sRGB)

    suspend fun renderSize(scale: Double): RenderSize

    /** Whole image from the downscaled input; the longer side is at most [maxSize]. */
    suspend fun renderPreview(maxSize: Int): RenderedImage

    /** Exactly the requested region of the processed image at [scale]. */
    suspend fun renderRegion(x: Int, y: Int, w: Int, h: Int, scale: Double): RenderedImage

    /**
     * From any thread, not suspending. The running render throws
     * [EngineError.CANCELLED]; cancel takes effect between modules.
     */
    fun renderCancel()

    /** Drop the pipeline caches (for measurements). */
    suspend fun cacheDrop()

    /** Brief P4a (engine-api.md 10): what the engine holds in memory. An engine without the call reports nothing. */
    suspend fun memoryInfo(): EngineMemory = EngineMemory.NONE

    /**
     * Brief P4a: give memory back. [level] 1: cached intermediate buffers and image cache entries not in use; 2: also the
     * pipelines and the open image's decoded input (the next render reads the RAW again). The open edit (history, undo)
     * is kept at both levels. Returns the memory afterwards.
     */
    suspend fun memoryTrim(level: Int): EngineMemory = EngineMemory.NONE

    /** Brief P4b (`dtb_resources_info`): darktable's memory budget and cache counters. */
    suspend fun resourcesInfo(): EngineResources = EngineResources.NONE

    /** Brief P4b (`dtb_opencl_info`): OpenCL's state and how the renders ran. */
    /**
     * Brief P10a: darktable's AI features (dtbridge.h section 13), JSON as the bridge gives it. An engine built
     * without them (and the fake engine) answers {"built":false} here and fails the other two with STATE.
     */
    suspend fun aiInfo(): String = "{\"built\":false}"
    /** Brief P10a: install a downloaded .dtmodel archive with darktable's installer */
    suspend fun aiModelInstall(path: String): String = throw EngineException(EngineError.STATE, "this engine has no AI features")
    /** Brief P10a: the AI benchmark (dtb_ai_benchmark); minutes on the engine thread; its "text" is for the owner to copy */
    suspend fun aiBenchmark(argsJson: String): String = throw EngineException(EngineError.STATE, "this engine has no AI features")
    /** Brief P10b (dtbridge.h 13.2): desktop's "enable AI features" in the engine */
    suspend fun aiEnable(on: Boolean): Unit = throw EngineException(EngineError.STATE, "this engine has no AI features")
    /** Brief P10b: delete an installed model */
    suspend fun aiModelDelete(id: String): Unit = throw EngineException(EngineError.STATE, "this engine has no AI features")
    /** Brief P10b: queue an AI job on the engine's AI thread -> {"job", "ahead", "need_mb"} */
    suspend fun aiJobStart(task: String, argsJson: String): String = throw EngineException(EngineError.STATE, "this engine has no AI features")
    /** Brief P10b: a job's state, from any thread, waiting up to [waitMs] for a change (blocks the caller, not the engine) */
    fun aiJobStatus(job: Int, waitMs: Int): String = throw EngineException(EngineError.STATE, "this engine has no AI features")
    /** Brief P10b: cancel a job, from any thread */
    fun aiJobCancel(job: Int): Unit = throw EngineException(EngineError.STATE, "this engine has no AI features")
    /** Brief P10b: an ended job's finishing steps (import, grouping, sidecar) and result */
    suspend fun aiJobEnd(job: Int): String = throw EngineException(EngineError.STATE, "this engine has no AI features")
    /** Brief P10b: {"available_mb"}, from any thread */
    fun aiMemory(): String = "{\"available_mb\":-1}"
    /** Brief P10b: the last decoded object mask into instance (op, priority)'s mask, one undo step */
    suspend fun aiObjectCommit(op: String, priority: Int): String = throw EngineException(EngineError.STATE, "this engine has no AI features")
    /** Brief P10b: free the object mask's model */
    suspend fun aiObjectRelease() {}

    suspend fun openclInfo(): OpenClInfo = OpenClInfo.NONE

    /**
     * Brief P4b (`dtb_opencl_set`): OpenCL on or off for the next renders; the first switch on starts darktable's
     * OpenCL (can take minutes the first time). Throws [EngineException] (STATE) when the engine has no OpenCL or the
     * start did not allow it.
     */
    suspend fun openclSet(enabled: Boolean): OpenClInfo = throw EngineException(EngineError.STATE, "this engine has no OpenCL")

    /**
     * Brief P4d (`dtb_opencl_library`): OpenCL libraries to try first at the first [openclSet] (true), before the
     * engine's own list. Throws [EngineException] (STATE) once OpenCL was started. Engines without OpenCL ignore it.
     */
    suspend fun openclLibraries(names: List<String>) {}

    /** Brief P4d (`dtb_opencl_diagnostics`): which library was tried and loaded, darktable's OpenCL log, the platforms. */
    suspend fun openclDiagnostics(): OpenClDiagnostics = OpenClDiagnostics.NONE

    /**
     * Brief P4e (`dtb_render_trace`): darktable's -d perf -d tiling -d opencl -d memory output of the last caught render,
     * or null; [arm] = catch the next render (or export) too. Engines without it: null, nothing caught.
     */
    suspend fun renderTrace(arm: Boolean): String? = null

    // 2.8 output

    /** Refused for a read-only session and when an existing file at [path] fails the guard. Atomic. */
    suspend fun xmpWrite(path: String)
    suspend fun export(path: String, options: ExportOptions)

    /**
     * P3g (engine-api.md section 7): [export] with progress. [onProgress] is called on the engine thread, in
     * order: PREPARING, PROCESSING once per module of the export pipe, WRITING, DONE (only on success); it must
     * return quickly and call nothing of the engine. A cancelled export ([exportCancel]) throws
     * [EngineError.CANCELLED] and leaves no file at [path]. This default reports only the start and the end.
     */
    suspend fun export(path: String, options: ExportOptions, onProgress: (ExportProgress) -> Unit) {
        onProgress(ExportProgress(ExportStep.PREPARING, 0, 0, 0.0))
        export(path, options)
        onProgress(ExportProgress(ExportStep.DONE, 0, 0, 1.0))
    }

    /** P3g: from any thread, not suspending. The running export throws [EngineError.CANCELLED]; no export running: no effect. */
    fun exportCancel() {}

    // 5 (P1b part 1): presets, styles, render times. docs/design/engine-api.md section 5.

    /** Every stored preset of [op], desktop's menu order; fits/active refer to instance ([op], [priority]) of the open image. */
    suspend fun presets(op: String, priority: Int = 0): List<Preset>

    /** Apply a preset to an instance: one history item. */
    suspend fun presetApply(op: String, priority: Int, name: String)

    /** Store the instance's state as a user preset. An existing user preset of that name: ARG unless [overwrite]. */
    suspend fun presetStore(op: String, priority: Int, name: String, description: String = "", overwrite: Boolean = false)

    /** User presets only (ARG for built-in ones). */
    suspend fun presetRename(op: String, name: String, newName: String)
    suspend fun presetDelete(op: String, name: String)

    /** Import one .dtpreset file. Refused (ARG) for an unknown module or a newer version, a built-in name, or an existing name unless [overwrite]. */
    suspend fun presetImport(path: String, overwrite: Boolean = false): PresetRef

    /** Write <dir>/<name>.dtpreset; returns its path. */
    suspend fun presetExport(op: String, name: String, dir: String): String

    /** Brief X5: desktop's edit preset dialog on every version of a user preset (built-in: ARG; none: NOT_FOUND). */
    suspend fun presetUpdate(op: String, name: String, changes: PresetChanges)

    suspend fun styles(): List<Style>

    /** Apply a style to the open image ([mode] null = desktop's preference). A style with an item the engine cannot use: ARG, nothing changes. */
    suspend fun styleApply(name: String, mode: StyleMode? = null)

    /** Import .dtstyle files, one or several. */
    suspend fun stylesImport(paths: List<String>, overwrite: Boolean = false): StyleImport
    suspend fun styleDelete(name: String)

    /**
     * Create a style from the open image's history: [items] null = every item below the end, else history nums.
     * [moduleOrder]: the style carries the image's module order (desktop's "module order" row, on by default).
     */
    suspend fun styleCreate(name: String, description: String = "", items: List<Int>? = null, overwrite: Boolean = false,
                            moduleOrder: Boolean = true)

    /** Brief X5: write <dir>/<name>.dtstyle per style with darktable's writer; an existing file is kept unless [overwrite]. */
    suspend fun stylesExport(names: List<String>, dir: String, overwrite: Boolean = true): StyleExport

    /** Brief X5: desktop's style edit dialog (rename, description, items kept, module order, duplicate). */
    suspend fun styleUpdate(name: String, changes: StyleChanges)

    // R11 (brief P3l, PLAN.md 4.5): styles and presets shared through LightPhotoLibrary. Bodies as 4.5 defines them.

    /**
     * Every shared item of the engine's database (user presets of processing modules, every style):
     * `[{kind, operation, op_version, name, hash, body}]`. The fake engine leaves `hash` out (the app computes it).
     */
    suspend fun sharedSnapshot(): kotlinx.serialization.json.JsonArray

    /** Store one preset or style body; false = an operation, module or blend version this engine cannot use (nothing written). */
    suspend fun sharedApply(body: JsonObject): Boolean

    /** Remove a user preset (name + operation + version) or a style (name). NOT_FOUND if there is none. */
    suspend fun sharedDelete(kind: String, operation: String, opVersion: Int, name: String)

    // 9 (P3j): copy and paste of the history, docs/design/engine-api.md section 9.

    /** The open photo's items as desktop's "selective copy" dialog lists them (one per module instance). */
    suspend fun historyCopyItems(): CopyItems

    /** Copy the open photo's history to the engine's clipboard: [selection] null = desktop's "copy" (the whole history without the modules unsafe to copy), else "selective copy". READ_ONLY in a read-only session. */
    suspend fun historyCopy(selection: HistorySelection? = null)

    /** What was copied; null = nothing yet. The clipboard outlives the photo's session. */
    suspend fun historyClipboard(): Clipboard?

    /** Paste onto the open photo, one undo step. [mode] null = desktop's preference (append). [selection]: a selective paste (its choice is kept, as on desktop). STATE: nothing copied. */
    suspend fun historyPaste(mode: PasteMode? = null, selection: HistorySelection? = null)

    /** Paste onto photos that are not open (no photo may be open: STATE); each XMP written. A target whose XMP fails the version guard is left alone (READ_ONLY in its result). */
    suspend fun historyPasteFiles(targets: List<PasteTarget>, mode: PasteMode? = null, selection: HistorySelection? = null): List<PasteResult>

    /** Per-module times of the last render. */
    suspend fun renderTimes(): RenderTimes

    // 6 (P1b part 2): docs/design/engine-api.md section 6.

    /** [renderSize] with [options] for this call only (6.1): with a bypass, the size of the picture without the instance. */
    suspend fun renderSize(scale: Double, options: RenderOptions): RenderSize

    /** [renderPreview] with [options] for this call only (6.1). */
    suspend fun renderPreview(maxSize: Int, options: RenderOptions): RenderedImage

    /** [renderRegion] with [options] for this call only (6.1); the region is in the picture the options give. */
    suspend fun renderRegion(x: Int, y: Int, w: Int, h: Int, scale: Double, options: RenderOptions): RenderedImage

    /**
     * 6.3: desktop's module picker on ([op], [priority]): statistics of the area on the module's input and output;
     * [op] null = the picture the pipe puts out (desktop's global picker). ARG for a switched-off module or a bad area.
     */
    suspend fun colorPick(op: String?, priority: Int, request: PickRequest): PickResult

    /** 6.4: desktop's RGB histogram of the preview pipe's picture, at most [maxSize] on the longer side. */
    suspend fun histogram(maxSize: Int = 1024, options: RenderOptions = RenderOptions.NONE): Histogram

    /** 6.5: normalised points between the original image and the picture, through every module that moves pixels. */
    suspend fun coordsTransform(direction: CoordsDirection, points: List<Pair<Double, Double>>, options: RenderOptions = RenderOptions.NONE): CoordsResult

    /** 6.6: the blend settings of an instance by name. */
    suspend fun blendGet(op: String, priority: Int): Blend

    /**
     * 6.6: set blend settings by path (`opacity`, `masks`, `colorspace`, `mode`, `combine.invert`,
     * `parametric.<channel>.range`, ...), checked as desktop's panel constrains them; nothing changes if one is
     * refused. Merges with following blendSet / paramSet calls on the instance until [historySeal].
     */
    suspend fun blendSet(op: String, priority: Int, values: Map<String, JsonElement>)

    /** 6.7: every form of the session. */
    suspend fun masks(): List<MaskForm>

    /** 6.7: a new form (circle, ellipse, gradient, path, brush) used by no instance yet; returns its id. */
    suspend fun maskCreate(type: String, geometry: JsonObject, name: String? = null): Int

    suspend fun maskUpdate(id: Int, geometry: JsonObject)
    suspend fun maskRename(id: Int, name: String)

    /** Removes the form from every group; ARG for a form that is an instance's whole mask. */
    suspend fun maskDelete(id: Int)

    /** Add a form to an instance's mask (its flexi group, created if needed; the mask switched on). */
    suspend fun maskAttach(op: String, priority: Int, id: Int, member: MaskMember = MaskMember())
    suspend fun maskDetach(op: String, priority: Int, id: Int)
    suspend fun maskMemberSet(op: String, priority: Int, id: Int, member: MaskMember)

    /** A flexi group of existing forms; returns its id. */
    suspend fun maskGroupCreate(memberIds: List<Int>, name: String? = null): Int

    /** A flexi group's settings: operator, invert, bypass, opacity, name (engine-api.md 6.7). */
    suspend fun maskGroupSet(id: Int, settings: JsonObject)

    // ---- 6.9 (P3d stage 2a): history groups, one-step shapes, tree editing, parametric elements

    /** Start a history group: changes until [historyGroupEnd] are one undo step, one item per instance. */
    suspend fun historyGroupBegin()

    /** End the open group: keep its changes, or (keep = false) go back to where it started (cancel). */
    suspend fun historyGroupEnd(keep: Boolean)

    /**
     * A new element in the instance's mask as one history item: [type] circle, ellipse, gradient, path, brush or
     * parametric; [group] a flexi group in the instance's tree, null = its own group. Returns the form id.
     */
    suspend fun maskAdd(op: String, priority: Int, type: String, geometry: JsonObject, name: String? = null,
                        group: Int? = null, member: MaskMember = MaskMember()): Int

    /** Move member [id] of [group] to [position] (0 = bottom, -1 = top) of [toGroup]. */
    suspend fun maskMemberMove(group: Int, id: Int, toGroup: Int, position: Int)

    /** Remove member [id] from any flexi [group] (the form stays). */
    suspend fun maskMemberRemove(group: Int, id: Int)

    /** A member's inverse, opacity, disabled in any flexi group (a group member: disabled only). */
    suspend fun maskMemberUpdate(group: Int, id: Int, member: MaskMember)

    /** Wrap in group (one id) / group together (several): a new flexi group in the place of the topmost; its id. */
    suspend fun maskGroupWrap(group: Int, ids: List<Int>, operator: String? = null): Int

    // ---- 6.10 (P3m): retouch's own shapes

    /** The retouch instance's shapes (every wavelet scale) and the module's settings. ARG for another module. */
    suspend fun retouch(op: String, priority: Int): RetouchState

    /**
     * A new retouch shape as one history item ([type] circle, ellipse, path, brush; [geometry] as [maskAdd];
     * [source] original-image fractions, needed for clone and heal; [algorithm] becomes the module's first). It takes
     * the module's algorithm, blur or fill settings and current scale; the module is switched on. Returns its id.
     */
    suspend fun retouchAdd(op: String, priority: Int, type: String, geometry: JsonObject, source: Pair<Double, Double>?,
                           algorithm: String? = null): Int

    /**
     * Change a shape: "geometry", "source", "opacity" (one history item), "algorithm" (clone <-> heal, blur <-> fill
     * only), "blur_type", "blur_radius", "fill_mode", "fill_color", "fill_brightness" (merge as [paramSet]).
     */
    suspend fun retouchShapeSet(op: String, priority: Int, id: Int, changes: JsonObject)

    /** Delete a shape for good (one history item). */
    suspend fun retouchShapeRemove(op: String, priority: Int, id: Int)

    /** Desktop's selection: the module's algorithm and blur or fill settings take the shape's. */
    suspend fun retouchSelect(op: String, priority: Int, id: Int)

    /**
     * P4c: retouch's focus ([action] begin, end, pause, resume, state), desktop's view while retouch is the focused
     * module: renders show the whole, uncropped picture until "end" (or between "pause" and "resume"). Nothing in the
     * edit changes. ARG for another module.
     */
    suspend fun retouchFocus(op: String, priority: Int, action: String): RetouchFocus

    // ---- 6.11 (P3n): rotate and perspective's structure, guides and fit

    /**
     * Desktop's structure and fit buttons and its mouse on the photo for a rotate and perspective instance, run by
     * darktable's own code; [request] holds "action" (begin, end, state, structure, fit, pointer, changed) and its
     * fields (engine-api.md 6.11). Changes are one history item per request. ARG for another module.
     */
    suspend fun ashift(op: String, priority: Int, request: JsonObject): PerspectiveState
}
