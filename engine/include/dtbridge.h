// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * dtbridge.h: the only interface between the app and the darktable engine.
 *
 * Engine API v1, sections 1 and 2 ("Core") of docs/design/engine-api.md,
 * which is the source of truth for meaning and JSON shapes; section 5
 * (presets, styles, P1b part 1) and section 6 (render options, pickers,
 * histogram, coordinates, blending, masks, P1b part 2) are at the end of
 * this file. dtb_mask_add_circle() below is the prototype from S3, kept for
 * its test.
 *
 * Nothing above this header may include darktable's own headers, and this
 * header exposes no darktable type.
 *
 * Model
 * - One process holds one engine (dtb_init .. dtb_shutdown) and at most one
 *   open image (dtb_open .. dtb_close), called a session.
 * - Threading: every function except dtb_render_cancel() and
 *   dtb_export_cancel() must be called from the same thread, the "engine
 *   thread". dtb_render_cancel() may be called from any thread while a render
 *   runs on the engine thread; dtb_export_cancel() from any thread (P3g).
 * - A module instance is addressed by its operation name `op` ("exposure")
 *   and its `priority` (darktable's multi_priority, 0 for the first
 *   instance). Priorities can change when an instance is deleted; callers
 *   re-read dtb_modules().
 * - Every function returns 0 (DTB_OK) or a negative DTB_E_* code, except
 *   dtb_shutdown, dtb_render_cancel, dtb_export_cancel, dtb_last_error and dtb_free.
 *   dtb_last_error() then holds a message.
 * - JSON results are returned through a `char **json` argument, are UTF-8,
 *   owned by the caller and freed with dtb_free(). On failure *json is NULL.
 * - JSON arguments are UTF-8 text.
 * - Read-only sessions (the opened XMP failed the version guard) refuse every
 *   call that would change the edit, with DTB_E_READ_ONLY: the "mutating"
 *   calls marked [M] below.
 * - Coordinates for rendering are pixels of the processed image at a given
 *   scale: 1.0 is the full processed image after crop and distortions.
 */
#ifndef DTBRIDGE_H
#define DTBRIDGE_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

#define DTB_API_VERSION 1

/* error codes */
#define DTB_OK              0
#define DTB_E_STATE        -1  /* wrong state: not initialised, no session, nothing to undo, ... */
#define DTB_E_ARG          -2  /* bad argument, or an operation the module does not allow */
#define DTB_E_NOT_FOUND    -3  /* module instance, parameter, action or preset not found */
#define DTB_E_TYPE         -4  /* value has another type than the parameter */
#define DTB_E_RANGE        -5  /* value outside the parameter's declared range */
#define DTB_E_IO           -6  /* file could not be read or written */
#define DTB_E_READ_ONLY    -7  /* refused: session or target XMP failed the version guard */
#define DTB_E_CANCELLED    -8  /* render cancelled by dtb_render_cancel() */
#define DTB_E_ENGINE       -9  /* darktable reported a failure */

/* ---------------------------------------------------------------------- */
/* helpers (C only)                                                        */

/* Message for the last failure on this thread's engine calls. */
const char *dtb_last_error(void);
/* Free a JSON string or a buffer returned by the bridge. */
void dtb_free(void *p);

/* ---------------------------------------------------------------------- */
/* 2.1 lifecycle                                                           */

typedef struct dtb_paths_t
{
  const char *configdir;  /* darktablerc lives here; created if missing */
  const char *cachedir;   /* kernels and other caches */
  const char *datadir;    /* darktable's share/darktable */
  const char *moduledir;  /* darktable's lib/darktable (holds plugins/) */
  const char *tmpdir;     /* may be NULL */
  const char *library;    /* private library database file, or ":memory:" */
} dtb_paths_t;

/* Start the engine without its desktop interface (as darktable-cli does).
 * threads: OpenMP threads, 0 = darktable's default (all cores). The engine
 * never writes an XMP on its own (write_sidecar_files=never); only
 * dtb_xmp_write() does. */
int dtb_init(const dtb_paths_t *paths, int threads);

/* Close the session if one is open, then stop the engine. */
void dtb_shutdown(void);

/* { "darktable_version": s, "api_version": 1, "threads": n,
 *   "threads_max": n,                 the count at dtb_init, the upper limit
 *   "thread_cpus": [ cpu, ... ],      the CPUs set by dtb_set_thread_cpus, [] = not pinned
 *   "cpus_allowed": [ cpu, ... ],     the CPUs the process may use now (P1b)
 *   "cpus_configured": n,             the CPUs the device has (P1b)
 *   "plugins": { "files": n, "loaded": n, "missing": [ "<kind>/<name>", ... ],
 *                "moduledir": s,
 *                "iop" | "format" | "storage": { "files", "loaded", "not_loaded": [ name ] },
 *                "gui_only": { "views": n, "lighttable": n } } }
 * Without the desktop interface darktable loads only processing modules
 * (iop), export formats and storages; view and lighttable plugins are only
 * counted. "files" and "loaded" sum iop, format and storage. */
int dtb_engine_info(char **json);

/* Limit the number of threads darktable's parallel loops use. n <= 0
 * restores the count of dtb_init; a larger n is clamped to it (some
 * per-thread buffers are sized at start-up). No render in flight. */
int dtb_set_threads(int n);

/* Pin the engine's threads to the given CPUs: the engine thread itself and
 * every OpenMP worker thread, each with sched_setaffinity() on its own
 * thread id, so that threads created later inherit the set. The CPUs are
 * checked against what the process may use at the time of the call (its
 * cpuset and its main thread's mask, P1b): the set applied is requested ∩
 * allowed, DTB_E_ARG only when that is empty; engine_info "thread_cpus"
 * lists what was applied. n == 0 removes the pinning: back to every CPU the
 * process may use now. The caller chooses the CPUs (on phones: the fast
 * cores); the bridge only applies the list. */
int dtb_set_thread_cpus(const int *cpu_ids, int n);

/* ---------------------------------------------------------------------- */
/* 2.2 version guard (PLAN.md 2.1)                                         */

/* Check an XMP sidecar without opening the image:
 * { "ok": bool, "parsed": bool, "xmp_version": n, "entries": n,
 *   "problems": [ { "num": n, "operation": s, "modversion": n,
 *                   "engine_version": n | null,
 *                   "reason": "unknown_operation" | "newer_module_version"
 *                             | "newer_blend_version" | "newer_masks_version" } ] }
 * "ok" is false if the file cannot be parsed. DTB_E_IO if it cannot be read. */
int dtb_xmp_check(const char *xmp_path, char **json);

/* ---------------------------------------------------------------------- */
/* 2.3 session                                                             */

/* Import raw_path into the private library, load its picture, and load
 * xmp_path (NULL: a
 * sidecar named <raw>.xmp is picked up if it exists). The session starts
 * from exactly that XMP's edit; without an XMP (xmp_path NULL and no
 * sidecar) from the default edit, as a first import shows it, whatever an
 * earlier session in this process did to the image. The guard runs first;
 * if it fails, the image still opens, for viewing, read-only: every [M] call
 * and dtb_xmp_write return DTB_E_READ_ONLY. Returns DTB_OK in both cases
 * (see image_info "read_only"). The RAW file is only ever read.
 * A file without a picture darktable can decode (junk, empty, truncated,
 * unsupported) is refused with DTB_E_IO and the loader's reason; no session
 * is left open (P1b, E1). */
int dtb_open(const char *raw_path, const char *xmp_path);

/* Close the session. Writes nothing. */
int dtb_close(void);

/* { "width", "height",             processed image at scale 1
 *   "raw_width", "raw_height",     sensor data as loaded
 *   "image_class": "bayer" | "xtrans" | "nonraw" | "monochrome",
 *   "read_only": bool,
 *   "orientation": 0..7,           the image's own orientation as darktable read it
 *                                  on import (dt_image_orientation: flip bits, 1
 *                                  flip y, 2 flip x, 4 swap xy; 5 = rotate 90 CW,
 *                                  6 = 90 CCW); what the flip module's "auto"
 *                                  (ORIENTATION_NULL) applies (brief P8c)
 *   "exif": { "maker", "model", "lens", "iso", "aperture", "exposure",
 *             "focal_length", "datetime" },   datetime "YYYY-MM-DDTHH:MM:SS" or null
 *   "rating": -1 (rejected) .. 5,
 *   "color_labels": [ n, ... ] }   darktable's numbers: 0 red, 1 yellow, 2 green, 3 blue, 4 purple
 * Loads the full image if no render has done so yet. */
int dtb_image_info(char **json);

/* [M] Re-read rating, colour labels and tags from an XMP (for example after
 * LightPhotoLibrary merged them) without touching the session's history. */
int dtb_metadata_reload(const char *xmp_path);

/* Brief P8a (the lighttable): set an image's metadata without a session and
 * without the pixelpipe, and write its sidecar with darktable's own XMP
 * writer (dt_exif_xmp_write, atomically as dtb_xmp_write). The image is
 * imported into the private library and xmp_path's edit read into it first
 * (without the file: the default edit), so the written sidecar keeps the
 * edit; when the open session holds this image, the session's history is
 * written instead. Only the members given change:
 *   { "rating": -1 (rejected) .. 5,
 *     "color_labels": [ n, ... ]            the full set: 0 red .. 4 purple,
 *     "tags": [ "a|b|c", ... ]               the full set of the user's tags
 *                                            (darktable's own "darktable|…"
 *                                            tags are kept and cannot be set),
 *     "title", "description", "creator", "publisher", "rights", "notes",
 *     "version_name", "preserved_filename" (brief X2):
 *        string, or null / "" to clear,
 *     "geo": null (clear) | { "latitude": -90..90, "longitude": -180..180,
 *        "elevation": metres | null }  (brief X2; latitude and longitude
 *        both or neither),
 *     "monochrome": bool (brief X2: desktop's "monochrome" / "color" of
 *        the lighttable: the user's flag; a monochrome sensor stays),
 *     "datetime": "YYYY:MM:DD hh:mm:ss[.sss]" (brief X9: desktop's
 *        geotagging "apply offset" / "apply date/time", common/image.c
 *        dt_image_set_datetime: the capture date/time, no time zone; the
 *        sidecar's exif:DateTimeOriginal) }
 * Every value is checked before anything changes (DTB_E_ARG). Refused with
 * DTB_E_READ_ONLY when an existing xmp_path fails the version guard (it is
 * never rewritten) or the open session of this image is read-only. The RAW
 * is only ever read. */
int dtb_metadata_set(const char *raw_path, const char *xmp_path, const char *values_json);

/* Brief P8a: the metadata darktable reads from xmp_path for raw_path (or the
 * open session's, for its image), as dtb_metadata_set takes them; every
 * field of the metadata editor is present (null when empty):
 *   { "rating", "color_labels", "tags", "title", "description", "creator",
 *     "publisher", "rights", "notes", "version_name", "preserved_filename",
 *     "geo", "monochrome", "datetime" }   (version_name .. monochrome: brief
 *     X2; datetime, brief X9: "YYYY:MM:DD hh:mm:ss.sss" or null)
 * The answer can be given to dtb_metadata_set as it is. */
int dtb_metadata_get(const char *raw_path, const char *xmp_path, char **json);

/* Brief X2: desktop's lighttable "rotate selected images 90 degrees CCW / CW"
 * and "reset rotation" (common/image.c dt_image_flip) on a photo that is not
 * open: a flip history item with the new orientation is added (cw 0 = CCW,
 * 1 = CW, 2 = reset: orientation "auto"), and xmp_path written. Refused:
 * DTB_E_STATE when the open session holds the photo, DTB_E_READ_ONLY when
 * xmp_path fails the version guard. The RAW is only read. */
int dtb_image_flip(const char *raw_path, const char *xmp_path, int cw);

/* Brief X2: desktop's "load sidecar file..." of the history stack
 * (common/history.c dt_history_load_and_apply, history only): the history
 * of source_xmp replaces the photo's; rating, labels, tags and metadata
 * stay; xmp_path is written. Refused: source_xmp unreadable or not a
 * sidecar (DTB_E_IO), source_xmp with modules or versions this engine does
 * not know (DTB_E_READ_ONLY: they would be lost), xmp_path failing the
 * version guard (DTB_E_READ_ONLY), the photo open in the session
 * (DTB_E_STATE). */
int dtb_sidecar_load(const char *raw_path, const char *xmp_path, const char *source_xmp);

/* Brief X2: image information darktable reads on import that the app's own
 * index does not hold -> { "exposure_bias", "exposure_program",
 * "white_balance", "flash", "metering_mode", "focus_distance",
 * "crop_factor", "latitude", "longitude", "elevation", "import_timestamp",
 * "change_timestamp", "export_timestamp", "print_timestamp" (UTC,
 * "YYYY-MM-DDTHH:MM:SSZ"), "monochrome", "orientation" (the file's, as
 * image_info), "flip" (what the history's flip item applies) }; missing
 * values are null. Nothing is written. */
int dtb_image_details(const char *raw_path, const char *xmp_path, char **json);

/* Brief X2: the metadata editor's fields and their preferences (desktop's
 * metadata editor menu > preferences; data.meta_data in configdir's data.db,
 * kept across starts) -> [ { "tagname", "name", "internal", "visible",
 * "private", "display_order" } ]. Export leaves out fields that are hidden
 * or private (common/exif.cc). */
int dtb_metadata_fields(char **json);
/* Set a field's visible and private flags. DTB_E_NOT_FOUND: no such tag
 * name; DTB_E_ARG: an internal field (image id). */
int dtb_metadata_field_set(const char *tagname, int visible, int priv);

/* Brief X4: the tag dictionary's properties, as desktop's tagging module
 * keeps them in darktable's data.tags (data.db in configdir, kept across
 * starts). json is the whole set of the user's tags that have properties:
 *   [ { "name": "a|b|c", "category": bool, "private": bool,
 *       "synonyms": "x, y" }, ... ]   (category, private, synonyms optional)
 * Each listed tag is made when missing and gets exactly these flags and
 * synonyms; every other user tag loses its category and private flags and
 * its synonyms (darktable's own "darktable|..." tags are never touched).
 * darktable's export honours them (common/tags.c dt_tag_get_list_export):
 * categories are not exported, private tags only with the export's
 * DT_META_PRIVATE_TAG, synonyms with DT_META_SYNONYMS_TAG. Refused, with
 * nothing changed: not an array, an entry without a name or with a name
 * that is not a tag (empty step, "darktable|..."): DTB_E_ARG; a flag that is
 * not a boolean or synonyms that are not a text: DTB_E_TYPE. */
int dtb_tag_properties_set(const char *json);
/* Brief X4: what data.tags holds for the user's tags -> [ { "name",
 * "category", "private", "synonyms" } ] (every user tag, by name). */
int dtb_tag_properties(char **json);

/* ---------------------------------------------------------------------- */
/* 2.4 modules and parameters                                              */

/* Module instances in pipeline order:
 * [ { "op", "name", "priority", "instance_name", "iop_order",
 *     "enabled", "can_switch", "default_enabled", "hidden", "deprecated",
 *     "one_instance", "supports_blending", "version", "in_history",
 *     "params": { ... } } ]
 * params is the whole parameter structure read through darktable's
 * introspection: numbers, bools and enum constant names for scalars,
 * objects for structs, arrays for arrays, strings for char arrays.
 * Non-finite numbers are null. */
int dtb_modules(char **json);

/* [M] Set one parameter. path: a field name with optional steps, for
 * example "exposure", "curve[2].x", "equalizer_y[0][3]". value_json: a JSON
 * number (float and integer fields), true/false (bool), an enum constant
 * name as a JSON string (enum), or a JSON string (char array). Wrong type:
 * DTB_E_TYPE; outside the declared range: DTB_E_RANGE. Switches the module
 * on, as moving a control on desktop does (not for modules without an on/off
 * switch). History grouping: consecutive dtb_param_set / dtb_params_set
 * calls on the same instance merge into one history item until
 * dtb_history_seal(); any other mutating call seals first. */
int dtb_param_set(const char *op, int priority, const char *path, const char *value_json);

/* [M] Several fields as one history step: values_json is an object
 * { "<path>": value, ... }. All values are checked first; nothing changes
 * if one is refused. */
int dtb_params_set(const char *op, int priority, const char *values_json);

/* [M] Switch an instance on or off. DTB_E_ARG for modules without a switch
 * ("can_switch" false). Nothing happens if it is already in that state. */
int dtb_set_enabled(const char *op, int priority, int enabled);

/* [M] Back to the module's defaults for this image (dt_iop_reset_params),
 * as the reset button on desktop. */
int dtb_module_reset(const char *op, int priority);

/* What a module's desktop panel computes itself. args_json may be NULL
 * (= {}). *result_json receives a JSON value (may be NULL on failure).
 * Unknown action: DTB_E_NOT_FOUND. Actions that change parameters are [M].
 * docs/design/engine-api.md 2.4 and 5.4 have the JSON.
 *   temperature:    get_wb -> {temperature, tint, preset, coefficients, tuning, preset_index};
 *                   set_wb {temperature, tint} [M];
 *                   list_presets -> [ {name, kind, tuning_min, tuning_max, tuning_default} ];
 *                   apply_preset {name, tuning?} [M]
 *   lens:           list_cameras -> [ {maker, model, variant, mount, crop_factor} ];
 *                   list_lenses {camera?} -> [ {maker, model, min_focal, max_focal, min_aperture, max_aperture} ];
 *                   use_latest_md [M] (desktop's "use latest algorithm": md_version 2, scale_md_v1 0);
 *                   set_lens {camera?, lens, maker?} [M]
 *                   P6d (engine-api.md 5.4): find_cameras -> [ camera ] and find_lenses {camera?} -> [ lens ]
 *                   (desktop's auto-searches on Exif's camera and lens); get_state -> {has_been_set, camera_param,
 *                   lens_param, exif, camera|null, lens|null, focal, aperture, distance, crop};
 *                   set_camera {model, maker?, variant?} [M]; set_value {name: focal|aperture|distance, value} [M]
 *   lut3d:          set_file {path} [M]: path relative to the LUT folder
 *                   (dtb_lut_folder_set), or absolute inside it; ".." refused,
 *                   .gmz refused (no G'MIC), a missing file DTB_E_IO
 *   colorin:        list_profiles -> [ {kind: "input"|"work", type, filename, name, current} ];
 *   borders:        set_aspect {aspect} [M]: 0 (image), -1 (constant border) or 1..3;
 *                   P6e (engine-api.md 5.4): pick {which: "border"|"frame", area|point} [M] -> {picked, color,
 *                   changed}: color_picker_apply (the picked mean into color or frame_color)
 *   watermark:      P6e: pick {area|point} [M] -> {picked, color, changed} (color_picker_apply);
 *                   list_files -> {files: [ {file, label, svg, folder: "data"|"config"} ], current, found,
 *                   config_folder} (_refresh_watermarks); list_fonts -> {families: [ {family, faces: [ {face,
 *                   font} ]} ], config, default_config_fonts} (families that draw Latin text; "font" is
 *                   what the font chooser writes). filename, text and font are set with dtb_params_set.
 *   satcurvergb:    P6f (engine-api.md 5.4): pick {point|area} -> {picked, saturation, saturation_min,
 *                   saturation_max, gamut_lut}: color_picker_apply's picked saturation (pixel_s_in_norm with the
 *                   module's formula, the pipe's gamut LUT, the working profile); writes nothing.
 *   P6g (engine-api.md 5.4), one history item each [M]; a module that is off is switched on first (its own item):
 *   levels:         auto -> {values: levels[0..2], histogram_pixels, histogram_bins, changed}
 *                   (dt_iop_levels_autoadjust_callback on the histogram the pipe collects; manual mode only);
 *   basicadj:       auto {area?|point?} -> {values: exposure, brightness, contrast, black_point, hlcompr,
 *                   hlcomprthresh, changed} (process()'s _auto_exposure; the area = desktop's region tool);
 *   colorharmonizer: analyze -> {values: anchor_hue, rule, anchor_hue, histogram_total, changed}
 *                   (_auto_detect_callback on the hue histogram of the module's input);
 *   colorbalance:   pick {which: "grey"|"lift_factor"|"gamma_factor"|"gain_factor"|"lift_hue"|"gamma_hue"|
 *                   "gain_hue"|"optimize_luma"|"neutralize_colors", area|point, patches?} -> {picked, values,
 *                   patches, changed}; patches = desktop's panel memory {luma[3], luma_flags[3], color_lift[3],
 *                   color_gamma[3], color_gain[3], color_flags[3]} (flags 0 none, 1 picked, 2 taken from the
 *                   area), passed back by the caller with the next pick;
 *   spektrafilm:    pick {which: "boost"|"scale", area|point} -> {picked, values, target_lightness,
 *                   reached_lightness, changed} (color_picker_apply on the module's own film simulation;
 *                   DTB_E_STATE when it has none: no data pack);
 *   graduatednd:    get_line -> {line: [xa, ya, xb, yb] | null} (the line desktop draws, normalised in the
 *                   processed picture); set_line {line: [xa, ya, xb, yb], whole?} -> {values: rotation, offset,
 *                   line, solved, changed} (button_released after a drag of an end, or of the whole line).
 *   P1b part 2 (engine-api.md 6.3), each picks an "area" or "point" first:
 *   temperature:     wb_from_area {area} [M];
 *   exposure:        spot {area, mode: "correction"|"measure", lightness?} [M];
 *   rgblevels:       pick {which: "black"|"grey"|"white", area, channel?} [M];
 *   rgbcurve:        set_nodes_from_area {area, channel?, offset?} [M];
 *   channelmixerrgb: illuminant_from_area {area, use_mixing?} [M],
 *                    spot {area, mode: "correction", target?, use_mixing?} [M]
 *   denoiseprofile: list_profiles -> [ {index, name, auto, iso, current} ], index = position
 *                   in desktop's profile list, 0 = the automatic entry;
 *                   set_profile {index} or {name} [M] (a name selects the first
 *                   entry of that name; names can repeat, indices do not)
 *   liquify (brief P6i, engine-api.md 5.4): nodes {space?}; add_point
 *                   {point, radius?, strength?} [M]; add_path {kind, points,
 *                   radius?, strength?} [M]; move {index, handle, to} [M];
 *                   warp_type, node_type {index, type?} [M]; segment {index}
 *                   [M]; add_node {index, at} [M]; delete {index, path?} [M]
 *   overlay (composite; brief DT58-composite): set_image {path, xmp?} [M] -> {imgid, changed}
 *                   (desktop's drop of a filmstrip photo: imported with its edit, xmp else <path>.xmp;
 *                   the open photo itself and a photo that composites this one refused, DTB_E_ARG);
 *                   clear [M] -> {imgid, changed}; image -> {imgid, filename, found}. The files a photo's
 *                   composite instances name are imported into the library by dtb_open.
 *   colormapping (5.8 parity, dt58_colormapping.c): acquire {which: "source"|"target"} [M] (desktop's two
 *                   acquire buttons: L histogram and n colour clusters of the module's input in the preview
 *                   pipe; a source is remembered across images and sessions as desktop's flowback) -> clusters;
 *                   clusters -> {n, flag, source|null, target|null, source_remembered}, each side {mean, var,
 *                   weight, grid: per cluster 9 "#rrggbb" (cluster_preview_draw's 3x3 grid, row = b, col = a)};
 *                   set_clusters {n} [M] (the slider with gui_changed: a new n clears source and target) */
int dtb_module_action(const char *op, int priority, const char *action, const char *args_json,
                      char **result_json);

/* Brief P6b (PLAN 4.6): the LUT folder, darktable's preference
 * plugins/darkroom/lut3d/def_path (desktop sets it in preferences >
 * processing). lut3d's "filepath" and set_file {path} are relative to it.
 * dir: an absolute path, or NULL / "" for none (lut3d then renders as a
 * pass-through, as on desktop). With an image open, its pipelines are made
 * again and their caches emptied (the history is not touched), so lut3d
 * reads its file again: call it again
 * with the same folder after a file in it was added, changed or removed.
 * A file that is missing or unreadable renders as a pass-through (the picture
 * is unchanged), as desktop does. */
int dtb_lut_folder_set(const char *dir);

/* 1 when lut3d reads a file of this name: a suffix .png .PNG .cube .CUBE
 * .3dl .3DL, spelt as iop/lut3d.c's _calculate_clut() tests them (desktop's
 * list shows ".Cube" too, but renders nothing for it). No G'MIC in this
 * build, so never for .gmz. Needs no engine. */
int dtb_lut_name_usable(const char *name);

/* Brief P11e: darktable's preference "auto-apply pixel workflow defaults"
 * (plugins/darkroom/workflow, preferences > processing): which tone mapper
 * and defaults a photo without an edit starts with. One of darktable's
 * values, spelt as in its preferences: "scene-referred (sigmoid)",
 * "scene-referred (filmic)", "scene-referred (AgX)", "scene-referred
 * (spektrafilm)", "display-referred (legacy)", "none"; NULL or "" =
 * darktable's default (sigmoid). Anything else: DTB_E_ARG. Applies to the
 * next photo opened without an edit (an open edit is not changed): the
 * modules whose built-in presets follow the key (sigmoid, filmic rgb, ...)
 * make them again, as desktop does when its preferences change. */
int dtb_workflow_set(const char *workflow);

/* Brief X8: darktable's own preferences (darktablerc keys of desktop's
 * preferences dialog) that change what the engine computes or writes. Only
 * these keys are taken; any other key: DTB_E_ARG. Values as darktable spells
 * them; booleans "true" / "false" (any case).
 *   plugins/lighttable/export/pixel_interpolator_warp   bilinear | bicubic | lanczos2
 *   plugins/lighttable/export/pixel_interpolator        bilinear | bicubic | lanczos2 | lanczos3
 *   plugins/lighttable/export/force_lcms2               bool
 *   plugins/darkroom/basecurve/auto_apply_percamera_presets  bool
 *   ui/detect_mono_exif                                 bool
 *   darkroom/ui/auto_module_name_update                 bool
 *   compress_xmp_tags                                   never | always | only large entries
 *   omit_tag_hierarchy                                  bool
 *   opencl_scheduling_profile                           default | multiple GPUs | very fast GPU
 *   opencl_fast                                         bool
 *   plugins/ai/models/active/<task>  (task: mask, denoise, rawdenoise, upscale)
 *                                    a model id, or "" for none (desktop's
 *                                    per-model "enabled": one model per task)
 *   plugins/ai/provider                                 auto | CPU
 *   plugins/darkroom/ashift/autocrop_value              0 | 1 | 2 (off, largest area, original format: the
 *                                    default of the next photo opened)
 * (brief ai-tab-parity: the AI keys; a model id with "/", "\\", ",", a
 * control character, "." or ".." is refused.)
 * (brief X8b: the profile is applied at once while OpenCL runs, and again by
 * dtb_opencl_set; fast mode counts from the next start of OpenCL, as
 * desktop's "restart required".)
 * A value darktable does not offer: DTB_E_ARG, nothing changed. The two
 * interpolators and force_lcms2 have an open image's pipes made again (its
 * history is not touched); the others apply the next time darktable reads
 * them (the next photo opened, the next XMP written). */
int dtb_conf_set(const char *key, const char *value);
/* The value of one of the keys above (booleans "true" / "false"); *value is
 * freed with dtb_free(). */
int dtb_conf_get(const char *key, char **value);

/* ---------------------------------------------------------------------- */
/* 2.5 instances                                                           */

/* [M] New instance with default parameters, placed after the base instance.
 * *new_priority (may be NULL) receives its priority. DTB_E_ARG for
 * one_instance modules. */
int dtb_instance_new(const char *op, int priority, int *new_priority);
/* [M] Same, copying parameters, blending and (shared) masks from the base. */
int dtb_instance_duplicate(const char *op, int priority, int *new_priority);
/* [M] Delete an instance and every history item that refers to it, as
 * desktop does. The last instance of a module cannot be deleted (DTB_E_ARG).
 * If priority 0 is deleted, the next instance becomes priority 0. */
int dtb_instance_delete(const char *op, int priority);
/* [M] Move one step in the pipeline: direction +1 = later in the pipeline
 * (up in darktable's module list, which shows the pipeline last-first),
 * -1 = earlier. iop_order in dtb_modules() grows along the pipeline. Skips hidden modules; refuses moves the
 * pipeline rules forbid (DTB_E_ARG). As on desktop, moving switches the
 * module on. */
int dtb_instance_move(const char *op, int priority, int direction);
/* [M] Drag and drop as desktop's module headers (ctrl+shift+drag): put the
 * instance right after dest when it is earlier in the pipeline than dest,
 * else right before it. One history item; switches the module on. Refuses
 * a hidden dest, dest = itself and moves the pipeline rules forbid
 * (DTB_E_ARG); DTB_E_NOT_FOUND for an unknown instance. */
int dtb_instance_move_to(const char *op, int priority, const char *dest_op, int dest_priority);
/* The instances dtb_instance_move_to() accepts as dest for this one, in
 * pipeline order -> [ { "op", "priority" } ]. Needs a session (read only
 * is fine). */
int dtb_instance_move_targets(const char *op, int priority, char **json);
/* [M] Set the instance label. A non-empty name is kept as typed (hand
 * edited); an empty name returns the label to darktable's automatic one. */
int dtb_instance_rename(const char *op, int priority, const char *name);

/* ---------------------------------------------------------------------- */
/* 2.6 history                                                             */

/* { "end": n, "items": [ { "num", "op", "priority", "name",
 *                          "instance_name", "enabled", "unknown" } ] }
 * 0 <= end <= number of items. "unknown" is true for an item the engine
 * could not load: in a read-only session, an entry of the XMP whose
 * operation the engine does not know. Such an item keeps its place, its
 * operation name (also as "name") and its fields as the XMP gives them; it
 * has no effect on the picture. */
int dtb_history(char **json);
/* Show the state after the first `end` items (0 = original), for every end
 * from 0 to the number of items, unknown items included. A following
 * change discards the items above `end`, as on desktop. Navigation: allowed
 * in a read-only session, and not an undo step (undo and redo cover edits
 * only, unlike desktop). */
int dtb_history_goto(int end);
/* [M] Compress history (darktable's dt_history_compress_on_image). */
int dtb_history_compress(void);
/* Close the current history item: the next change starts a new one. */
int dtb_history_seal(void);
/* [M] Step back to the whole-history state recorded before the last sealed
 * change, or forward again. At least 50 steps are kept. DTB_E_STATE when
 * there is nothing to undo or redo. The image's history hashes and its
 * "darktable|changed" tag come back with the state; the change timestamp is
 * not moved, as on desktop (P1b part 2, engine-api.md 6.2). */
int dtb_undo(void);
int dtb_redo(void);
/* { "can_undo": bool, "can_redo": bool } */
int dtb_undo_state(char **json);

/* ---------------------------------------------------------------------- */
/* masks (prototype from S3, for its test only; replaced in P1b)           */

/* [M] Give an instance a drawn circle mask. cx, cy, radius and border are
 * in darktable's normalised image coordinates (0..1 of the full input). */
int dtb_mask_add_circle(const char *op, int priority,
                        float cx, float cy, float radius, float border);

/* ---------------------------------------------------------------------- */
/* 2.7 rendering                                                           */
/* All renders return RGBA8 with A = 255, in the output colour profile of the
 * history (sRGB by default), processed as an export: same pipeline type and
 * the same 8-bit conversion as darktable-cli. */

/* Size of the processed image at `scale`. */
int dtb_render_size(float scale, int *width, int *height);

/* Whole image fitting in max_size x max_size, from darktable's downscaled
 * input (as the darkroom's preview pipe), for immediate feedback.
 * *rgba8_out is allocated by the bridge and freed with dtb_free(). */
int dtb_render_preview(int max_size, uint8_t **rgba8_out, int *width, int *height);

/* Exactly the region (x, y, w, h) of the processed image at `scale` into
 * rgba8_out (w*h*4 bytes). The bridge renders a larger region and crops it
 * away, so that the region equals the same crop of a full render: an
 * internal margin of at least 32 px on every side that lies inside the
 * image, wider (up to 256 px) when a switched-on module reaches further
 * (its own tiling overlap), and, for raw images, a window moved so that
 * demosaic starts on the same colour filter phase as in a full render.
 * Known exceptions, with bounds: engine/tests/t5_expected.txt. Do not
 * stitch a view from several regions. */
int dtb_render_region(int x, int y, int w, int h, float scale, uint8_t *rgba8_out);

/* P1b part 2 (engine-api.md 6.1): the same three calls with options for
 * this call only. options_json NULL or "{}" = the plain call:
 * { "bypass": [ { "op": s, "priority": n }, ... ],
 *     the instances are processed as if switched off, for this call only: no
 *     history item, no undo state, no change to modules(), history() or the
 *     XMP; sizes and regions are those of the picture without them.
 *     DTB_E_NOT_FOUND: no such instance; DTB_E_ARG: a module without an on/off
 *     switch.
 *   "show_mask": { "op": s, "priority": n } | null,
 *     desktop's "show mask" overlay of that instance (6.8).
 *   "module_view": { "op": s, "priority": n, "view": s } | null }
 *     P12d: a view the module draws itself from a button of its desktop
 *     panel: toneequal, satcurvergb, filmicrgb, colorzones "mask";
 *     highlights "clipped" | "combine" | "candidating" | "strength";
 *     demosaic "dual" | "sharpened" | "radius"; colorbalancergb "shadows" |
 *     "midtones" | "highlights"; retouch "wavelet scale" | "auto levels".
 *     DTB_E_ARG: the instance is off, has no such view, or show_mask is
 *     given too. Retouch's levels go into its params through the module
 *     action "auto_levels" {"max_size": n (1024)}.
 *   "display": { (X6) the darkroom's viewing aids, render calls only:
 *     "clipping": { "mode": "gamut" | "any_rgb" | "luminance" | "saturation",
 *       "scheme": "black_white" | "red_blue" | "purple_green", "lower": EV
 *       -30..0, "upper": % 0..100 } | null   desktop's clipping indicator
 *       (iop/overexposed.c; defaults gamut, red_blue, -12.69, 99.99),
 *     "raw_overexposed": { "mode": "cfa" | "solid" | "false_color", "color":
 *       "red" | "green" | "blue" | "black", "threshold": 0..2 } | null
 *       desktop's raw overexposed indicator (iop/rawoverexposed.c; defaults
 *       cfa, red, 1.0); raw images with a CFA only, else nothing is marked.
 *       A preview with it is rendered from the full-size input (slower),
 *     "focus_peaking": bool   desktop's focus peaking
 *       (common/focus_peaking.h) drawn over the returned picture }
 *     Nothing outside the one render changes. */
int dtb_render_size_ex(float scale, const char *options_json, int *width, int *height);
int dtb_render_preview_ex(int max_size, const char *options_json, uint8_t **rgba8_out, int *width,
                          int *height);
int dtb_render_region_ex(int x, int y, int w, int h, float scale, const char *options_json,
                         uint8_t *rgba8_out);

/* Ask the render running on the engine thread to stop. Safe from any
 * thread. The running render returns DTB_E_CANCELLED; the pipeline stops
 * between modules. A cancel while no render runs has no effect. Must not be
 * called concurrently with dtb_close(). */
void dtb_render_cancel(void);

/* Drop the decoded images of the last opened image from the engine's
 * memory caches, so the next dtb_open() and render start from the RAW
 * again. Only while no image is open. For measurements. */
int dtb_cache_drop(void);

/* Brief P4a (engine-api.md 10): what the engine holds in memory, in bytes,
 * as JSON: {"pipe_full", "pipe_full_peak", "pipe_preview",
 * "pipe_preview_peak" (the pipelines' cached intermediate buffers, now and
 * the most so far), "pipes_ready" (0..2), "mipmap_full", "mipmap_f",
 * "mipmap_thumbs" (the image cache's bytes per level) each with "_entries"
 * and "_quota" (darktable's limit: bytes for thumbs, entries for full and f),
 * "rss" (the process's resident memory)}. Works with or without an image
 * open. */
int dtb_memory_info(char **json);

/* Give memory back (Android's onTrimMemory). Level 1: the pipelines'
 * cached intermediate buffers and every image cache entry not in use
 * (other images, thumbnails); the next render recomputes the modules.
 * Level 2: also the pipelines themselves and the open image's decoded
 * input; the next render reads the RAW again. The open image's history and
 * its undo steps are not touched at either level. On the engine thread
 * like every call (so never during a render). json (may be NULL): the
 * memory_info afterwards. DTB_E_ARG for another level. */
int dtb_memory_trim(int level, char **json);

/* ---------------------------------------------------------------------- */
/* 2.7b speed (brief P4b, engine-api.md 11)                                */

/* dtb_init with start-up options, as JSON (NULL or "{}" = dtb_init):
 *   "opencl": bool         true: dtb_opencl_set(1) may start OpenCL later.
 *                          Either way darktable starts with --disable-opencl:
 *                          no OpenCL library is opened at start, and until
 *                          dtb_opencl_set(1) nothing differs from an engine
 *                          built without OpenCL. Default false.
 *   "resource_level": s    darktable's resourcelevel ("small", "default",
 *                          "large", "unrestricted"); absent = darktable's own
 *                          choice
 *   "resource_values": s   that level's four numbers, "a b c d" as in
 *                          darktablerc's resource_<level> (fractions of 1024:
 *                          memory for processing and tiling, single buffer,
 *                          thumbnail cache, OpenCL device memory)
 *   "pipe_cache_fraction": [full, preview]  the bridge's two pipelines may
 *                          cache (available memory / n) bytes of
 *                          intermediate buffers; 0 = darktable's 8 for both
 *   "opencl_kernel_dir": s where darktable keeps its compiled OpenCL kernels
 *                          (default: under the cache folder)
 *   "inputs_kept": n       decoded inputs (DT_MIPMAP_FULL and DT_MIPMAP_F) the
 *                          image cache keeps, the open image's included;
 *                          0 = darktable's (worker threads + 1)
 * Unknown members are refused (DTB_E_ARG). dtb_resources_info tells what
 * darktable made of them. */
int dtb_init_ex(const dtb_paths_t *paths, int threads, const char *options_json);

/* { "level": s, "values": s, "total_memory": bytes (darktable's, after its
 *   own adjustment), "available_memory": dt_get_available_mem(),
 *   "singlebuffer_memory": dt_get_singlebuffer_mem(), "mipmap_memory": bytes,
 *   "pipe_cache_fraction": [full, preview], "pipe_cache_limit": [bytes, bytes],
 *   "inputs_kept": n, "worker_threads": n,
 *   "pipe_full_hits", "pipe_full_tests", "pipe_preview_hits",
 *   "pipe_preview_tests": darktable's pipeline cache counters since the pipe
 *   was made (dt_dev_pixelpipe_cache_t hits and tests),
 *   "mipmap_full_decodes", "mipmap_f_decodes": how many times the image
 *   cache made a full or downscaled input (a RAW decoded) since the start } */
int dtb_resources_info(char **json);

/* OpenCL (opt-in, PLAN.md F8). { "built": bool (HAVE_OPENCL), "allowed":
 * bool (dtb_init_ex "opencl"), "started": bool (dt_opencl_init ran),
 * "library": s | null, "inited": bool (a usable device was found),
 * "enabled": bool, "running": bool (enabled and not stopped after
 * errors), "stopped": bool, "error_count": n, "devices": [ { "name",
 * "platform", "version", "memory": bytes, "unified": bool, "disabled": bool } ],
 * "renders": n, "renders_gpu": n, "renders_fallback": n,
 * "last_render": "none" | "cpu" | "gpu" | "fallback",
 * "scheduling_profile": "default" | "multiple GPUs" | "very fast GPU" | null
 * (the profile darktable applies; null before OpenCL started; brief X8b),
 * "fast_mode": bool (OpenCL fast mode in the kernels built) }
 * Exports count as renders too. A render counts as "gpu" when OpenCL was running when it started and
 * darktable reported no OpenCL error during it; "fallback" when darktable
 * reported one (it then ran the pipe again on the CPU, develop/pixelpipe_hb.c
 * dt_dev_pixelpipe_process). */
int dtb_opencl_info(char **json);

/* Switch OpenCL on or off for the following renders. The first switch on
 * starts darktable's OpenCL (dt_opencl_init: opens the vendor library,
 * finds devices and builds or loads its kernels, which can take minutes
 * the first time); later switches only change darktable's "opencl"
 * setting. Platforms darktable does not name (Qualcomm, ARM) need its
 * "clplatform_other" setting, which a switch on sets. DTB_E_STATE when
 * dtb_init_ex did not allow OpenCL or the engine was built without it (the
 * message says which). json (may be NULL): dtb_opencl_info afterwards. No
 * render in flight. */
int dtb_opencl_set(int enabled, char **json);

/* Brief P4d. OpenCL libraries to try first at the first switch on, before
 * the built-in list, separated by ':' (names the app already loaded with
 * System.loadLibrary, so they sit in the app's linker namespace, or paths).
 * Built-in list after them: darktablerc's opencl_library, libOpenCL.so,
 * libOpenCL.so.1, libOpenCL_adreno.so, /vendor/lib64/libOpenCL.so,
 * /vendor/lib64/libOpenCL_adreno.so, /system/vendor/lib64/libOpenCL.so,
 * /vendor/lib/libOpenCL.so. Each is opened (dlopen) and asked for its
 * platforms; the first with a platform, else the first with
 * clGetPlatformIDs, becomes darktable's "opencl_library" for
 * dt_opencl_init. DTB_E_STATE once OpenCL was started or when built
 * without OpenCL. NULL or "" = only the built-in list. */
int dtb_opencl_library(const char *names);

/* Brief P4d. Why darktable did or did not find a GPU:
 * { "built", "started", "preferred": s|null, "chosen": s|null (the library
 *   handed to darktable), "loaded": s|null (what darktable opened),
 *   "library_tries": [ { "name", "from" ("app", "darktablerc", "darktable",
 *     "qualcomm", "vendor path"), "loaded": bool, "symbol": bool
 *     (clGetPlatformIDs), "error": s|null (dlerror), "status": n and
 *     "platforms": n when clGetPlatformIDs was called } ],
 *   "init_log": s|null (darktable's -d opencl -d verbose output of
 *     dt_opencl_init, at most 256 KiB), "init_log_cut": bool,
 *   "platforms": [ { "name", "vendor", "version", "profile",
 *     "devices_status": n (clGetDeviceIDs), "devices": [ { "name",
 *     "vendor", "version", "driver", "c_version", "extensions", "type",
 *     "available", "image_support", "little_endian", "global_memory",
 *     "max_alloc" } ] } ] (what the loaded library reports, whatever
 *     darktable decided; empty when no library was loaded) } */
int dtb_opencl_diagnostics(char **json);

/* Brief P4e. darktable's per-module log of one render: dtb_render_trace(1, ...) arms it, and the next render
 * (or export) runs with darktable's -d perf -d tiling -d opencl -d memory output caught, as for darktable's
 * own command line; later renders are not caught until it is armed again. json (may be NULL), written before
 * arming: { "armed": bool, "log": s|null (the output of the last caught render, at most 256 KiB; also
 * written to stdout), "cut": bool }. dtb_render_trace(0, &json) only reads. */
int dtb_render_trace(int arm, char **json);

/* ---------------------------------------------------------------------- */
/* 2.8 output                                                              */

/* Write the session's history as a darktable XMP sidecar. Refused
 * (DTB_E_READ_ONLY) if the session is read-only or if an existing file at
 * xmp_path fails the version guard. Written atomically: to a temporary file
 * in the same folder, then renamed over xmp_path. */
int dtb_xmp_write(const char *xmp_path);

/* Export through darktable's own export path (dt_imageio_export).
 * options_json (may be NULL = all defaults):
 * { "format": "jpeg" (default) | "png" | "tiff" | "webp" | "avif" | "jxl" | "exr" | "j2k",
 *   "quality": 1..100 (jpeg, webp, avif, jxl, j2k; default 95),
 *   "bit_depth": 8 (default) | 16 (png, tiff, jxl, exr) | 32 (tiff, jxl, exr) | 10, 12 (avif, jxl),
 *   "max_width": n, "max_height": n (0 = no limit, default),
 *   "upscale": false, "high_quality": true,
 *   "profile": "image" (default: the history's output profile) | "srgb"
 *              | "adobergb" | "displayp3" | "linrec709" | "rec709"
 *              | "linrec2020" | "pqrec2020" | "hlgrec2020" | "pqp3" | "hlgp3"
 *              | "linprophoto",
 *   X1 (desktop's export module; every key optional, absent = as before):
 *   "intent": "image" (default: the history's) | "perceptual" | "relative"
 *             | "saturation" | "absolute",
 *   "scale": factor (0, 100] = desktop's "set size: by scale" (it replaces
 *            max_width and max_height; above 1 needs "upscale"),
 *   "dpi": 1..9600, the resolution written into JPEG/TIFF (desktop's print
 *          size; pixels are max_width/max_height, the caller computes them),
 *   "style": a style's full name, applied at export; "style_append": false
 *            (default: replace history) | true (append history),
 *   "metadata_flags": darktable's DT_META_* bits (common/metadata_export.h;
 *            default exif|metadata|geotag|tag|dt_history),
 *   "jpeg_subsample": 0 auto (default) | 1 4:4:4 | 2 4:4:0 | 3 4:2:2 | 4 4:2:0,
 *   "png_compression": 0..9 (default 5),
 *   "tiff_compression": 0 none | 1 deflate | 2 deflate with predictor (default),
 *   "tiff_compression_level": 1..9 (default 6), "tiff_grayscale": false,
 *   "webp_lossless": false, "webp_hint": 0 default | 1 picture | 2 photo | 3 graphic,
 *   "tiff_float": false (16 bit as half float),
 *   "avif_lossless": false, "jxl_effort": 1..9 (default 7), "jxl_float": false (16 bit as half float),
 *   "exr_compression": 0 none | 1 RLE | 2 ZIPS | 3 ZIP | 4 PIZ (default) | 5 PXR24 | 6 B44 | 7 B44A | 8 DWAA | 9 DWAB,
 *   5.8 parity: "metadata_list": [[tag, formula], ...] desktop's calculated
 *            metadata (libs/export_metadata.c, common/exif.cc
 *            dt_exif_xmp_attach_export): each formula is expanded with
 *            darktable's variables into the Xmp./Iptc./Exif. tag; "" removes
 *            the tag, "=" keeps an Exif. tag when EXIF data is off }
 * An unknown style: DTB_E_ARG. A value out of range: DTB_E_RANGE.
 * A format whose library is not built: DTB_E_ARG with a message. */
int dtb_export(const char *path, const char *options_json);

/* 5.8 parity: darktable's variables (common/variables.c dt_variables_expand)
 * expanded for the open image as storage "file on disk" does for a file name
 * (jobcode "export"). options_json (may be NULL): { "sequence": 1,
 * "max_width": 0, "max_height": 0, "metadata_flags": DT_META_* bits (the tags
 * $(TAGS) lists; default darktable's export default), "jobcode": "export",
 * "export_extension": the format's extension ($(EXPORT.EXTENSION)),
 * "multi": false | true (a file name pattern as storage "file on disk"
 * expands it, dt_variables_expand_path_multi: $(CATEGORY_EACH[n,c]) gives
 * one name per value) }.
 * *json = { "text": "...", "texts": [ ... ] (with multi) } (dtb_free). No
 * session: DTB_E_STATE. */
int dtb_variables_expand(const char *pattern, const char *options_json, char **json);

/* 5.8 parity: the tags desktop's calculated metadata list offers
 * (common/exif.cc dt_exif_get_exiv2_taglist), sorted:
 * [ { "tag": "Xmp.dc.title", "type": "LangAlt" }, ... ] (dtb_free). */
int dtb_export_metadata_tags(char **json);

/* P3g (engine-api.md 6.10): the same export with progress, and a cancel.
 * progress (may be NULL) is called on the engine thread, inside the export,
 * in this order: PREPARING once (fraction 0), PROCESSING once per module of
 * the export pipe as it starts (module = 1..modules, the count of enabled
 * modules of that pipe), WRITING once, DONE once (fraction 1) on success
 * only. fraction (0..1) never goes back. The callback must return quickly
 * and must not call the bridge, except dtb_export_cancel().
 * The file is written under a temporary name in path's folder and renamed
 * to path only on success: a cancelled or failed export leaves no file.
 * Returns DTB_E_CANCELLED after dtb_export_cancel(). dtb_export(p, o) is
 * dtb_export_ex(p, o, NULL, NULL). */
typedef enum dtb_export_step_t
{
  DTB_EXPORT_PREPARING = 0,
  DTB_EXPORT_PROCESSING = 1,
  DTB_EXPORT_WRITING = 2,
  DTB_EXPORT_DONE = 3
} dtb_export_step_t;
typedef void (*dtb_export_progress_f)(int step, int module, int modules, double fraction, void *user);
int dtb_export_ex(const char *path, const char *options_json, dtb_export_progress_f progress, void *user);

/* Ask the export running on the engine thread to stop. Safe from any thread,
 * also from the progress callback. The pipe stops after the module that is
 * processing; nothing is written once the cancel arrived. A cancel while no
 * export runs has no effect (the next export starts uncancelled). */
void dtb_export_cancel(void);


/* ---------------------------------------------------------------------- */
/* 5.2 presets (P1b; docs/design/engine-api.md section 5.2 has the JSON)   */
/* Presets live in darktable's database in configdir (data.db), as on
 * desktop. Calls that only change that database are not [M]. */

/* Every stored preset of module `op`, all versions, in desktop's menu
 * order: [ { "name", "description", "builtin", "op_version", "usable",
 * "enabled", "autoapply", "filter", "match": { "model", "maker", "lens",
 * "iso": [min, max|null], "exposure": [..], "aperture": [..],
 * "focal_length": [..], "format": [ "raw"|"ldr"|"hdr"|"matrix"|"monochrome"
 * |"color" ] }, "matches", "fits", "active" } ]. "matches", "fits" and
 * "active" refer to the open image and instance (op, priority); null when
 * no image is open. Unknown op: DTB_E_NOT_FOUND. */
int dtb_presets_list(const char *op, int priority, char **json);
/* [M] Apply a preset to an instance as desktop does: one history item. */
int dtb_preset_apply(const char *op, int priority, const char *name);
/* Store the instance's parameters, switch and blending as a user preset
 * (needs an open image). An existing user preset of that name: DTB_E_ARG
 * unless overwrite != 0. Built-in names: DTB_E_ARG. */
int dtb_preset_store(const char *op, int priority, const char *name, const char *description, int overwrite);
/* User presets only (DTB_E_ARG for built-in ones); every version of the name. */
int dtb_preset_rename(const char *op, const char *name, const char *new_name);
int dtb_preset_delete(const char *op, const char *name);
/* Import one .dtpreset file -> { "op", "name", "op_version", "usable" }.
 * Refused (DTB_E_ARG, nothing stored) for an unknown module, a newer module
 * or blend version, a built-in name, or an existing user preset of that
 * name unless overwrite != 0. DTB_E_IO: not a readable preset file. */
int dtb_preset_import(const char *path, int overwrite, char **json);
/* Write <dir>/<name>.dtpreset as desktop does -> { "path" }. */
int dtb_preset_export(const char *op, const char *name, const char *dir, char **json);
/* Brief X5: desktop's "edit preset" dialog (gui/presets.c
 * _edit_preset_response) on every version of a user preset; members as
 * dtb_presets_list gives them, each optional: { "description", "autoapply",
 * "filter", "match": { "model", "maker", "lens" (SQL LIKE patterns, "%" any;
 * "" = "%"), "iso", "exposure", "aperture", "focal_length": [min, max |
 * null = no limit], "format": [ "raw", "ldr", "hdr", "monochrome", "color" ]
 * (the dialog's five buttons; "matrix" is kept as stored) } }. darktable
 * itself honours them: "autoapply" presets whose match fits are applied when
 * a photo without an edit is opened (develop.c _dev_auto_apply_presets);
 * "filter" decides "fits" in dtb_presets_list. Built-in preset: DTB_E_ARG;
 * none of that name: DTB_E_NOT_FOUND; a bad value: DTB_E_ARG, nothing
 * changed. */
int dtb_preset_update(const char *op, const char *name, const char *changes_json);

/* ---------------------------------------------------------------------- */
/* 5.3 styles (P1b)                                                        */

/* [ { "name", "description", "has_module_order", "usable",
 *     "items": [ { "num", "op", "priority", "instance_name", "enabled",
 *                  "module_version", "blend_version", "problem": null |
 *                  "unknown_operation" | "newer_module_version"
 *                  | "newer_blend_version" } ] } ] by name. */
int dtb_styles_list(char **json);
/* [M] Apply a style to the open image. mode "append", "overwrite", or NULL
 * = desktop's preference. One undo step. A style with an item the engine
 * cannot use is refused with DTB_E_ARG and nothing changes. */
int dtb_style_apply(const char *name, const char *mode);
/* Import .dtstyle files: paths_json is a JSON array of paths ->
 * { "imported": [ { "path", "name", "usable" } ],
 *   "refused": [ { "path", "reason": "io" | "not_a_style" | "exists" } ] }. */
int dtb_styles_import(const char *paths_json, int overwrite, char **json);
int dtb_style_delete(const char *name);
/* Create a style from the open image's history: items_json NULL = every
 * item below the history end, else a JSON array of history nums.
 * module_order non-zero = the style carries the image's module order
 * (desktop's "module order" row of the dialog, on by default). Does not
 * change the edit. */
int dtb_style_create(const char *name, const char *description, const char *items_json, int overwrite,
                     int module_order);

/* Brief X5: desktop's styles module "export...": each style of names_json (a
 * JSON array of style names) written as <dir>/<name>.dtstyle by darktable's
 * own writer (dt_styles_save_to_file; / < > : " \ | * ? [ ] in the name
 * become _). No session needed. ->
 * { "written": [ { "name", "path" } ],
 *   "refused": [ { "name", "reason": "not_found" | "exists" | "io" } ] }
 * "exists": that file is in dir and overwrite == 0 (it is left as it is). */
int dtb_styles_export(const char *names_json, const char *dir, int overwrite, char **json);
/* Brief X5: desktop's style edit dialog (gui/styles_dialog.c). changes_json,
 * every member optional:
 * { "name": new name, "description",
 *   "items": [ style item nums to keep ] (absent = all; dtb_styles_list's
 *     "num"),
 *   "module_order": bool: the style carries a module order (its own when it
 *     has one, else the open image's, else darktable's default); absent =
 *     unchanged,
 *   "duplicate": bool: desktop's "create duplicate" box: a new style "name"
 *     is made of the kept items (dt_styles_create_from_style) and the style
 *     itself is not changed }
 * No session needed. Refused, nothing changed: DTB_E_NOT_FOUND (no style),
 * DTB_E_ARG (no item kept, a num the style lacks, a new name that exists,
 * a duplicate without a new name, a value of the wrong type). */
int dtb_style_update(const char *name, const char *changes_json);

/* ---------------------------------------------------------------------- */
/* R11 styles and presets shared through LightPhotoLibrary (P3l, PLAN.md  */
/* 4.5, request R11). Bodies and hashes exactly as 4.5; layouts are the    */
/* app's own (layouts.json) and never pass through here.                   */

/* Every shared item of the app's data.db: user presets (writeprotect = 0)
 * of processing modules, and every style ->
 * [ { "kind": "preset" | "style", "operation", "op_version", "name",
 *     "hash", "body": {...} } ]. Characters outside the BMP are written as
 * \u surrogate pairs (valid JSON, same text). */
int dtb_shared_snapshot(char **json);
/* Store one body (a JSON object as 4.5): a preset row is inserted or
 * replaces the one with the same name + operation + op_version
 * (writeprotect = 0; a built-in one of that key: DTB_E_ARG); a style
 * replaces the style of that name and its items. One transaction. ->
 * { "usable": true | false }: false = an operation the engine does not
 * have or a module or blend version newer than the engine's; nothing is
 * written then (dtb_last_error says why). Body columns the table does not
 * have are ignored; table columns the body lacks are NULL. A body that is
 * not a preset or style, or a value of the wrong form: DTB_E_ARG. */
int dtb_shared_apply(const char *body_json, char **json);
/* Remove a user preset (kind "preset": name + operation + op_version) or
 * a style (kind "style": name). DTB_E_NOT_FOUND if there is none. */
int dtb_shared_delete(const char *kind, const char *operation, int op_version, const char *name);
/* The hash of any body (preset, layout or style) ->
 * { "hash", "canonical" }: for tests and for the app to check its own
 * computation; needs no initialised engine. */
int dtb_shared_hash(const char *body_json, char **json);

/* ---------------------------------------------------------------------- */
/* 9 copy and paste of the history (P3j; engine-api.md 9 has the JSON)     */

/* The items desktop's "selective copy" dialog lists for the open image:
 * { "items": [ { "num", "op", "priority", "name", "instance_name",
 *   "enabled", "mask", "safe" } ], "module_order": s }. safe = a plain
 * copy takes it (not flagged unsafe to copy, as white balance or raw
 * black/white point). */
int dtb_history_copy_items(char **json);
/* Copy the open image's history to the engine's clipboard (it outlives the
 * session). options_json NULL = desktop's "copy" (the whole history, unsafe
 * modules left out), or { "items": [num...], "reset": [num...],
 * "module_order": bool } = "selective copy" of listed items; "items": []
 * with "module_order": true copies the module order alone (a paste then
 * sets the target's module order, its multi-instances kept, and leaves its
 * history alone). Needs a writable session; does not change the edit. */
int dtb_history_copy(const char *options_json);
/* The clipboard: "null", or { "parts", "copy_module_order", "order_only",
 * "items": [ as above plus "selected" ], "module_order" }. */
int dtb_history_clipboard(char **json);
/* [M] Paste onto the open image; options_json NULL or { "mode": "append" |
 * "overwrite" | null, "items": [...], "reset": [...] } (items = selective
 * paste; the selection is kept for later pastes, as on desktop). One undo
 * step. STATE: nothing copied. */
int dtb_history_paste(const char *options_json);
/* Paste onto photos that are not open (no session may be open): targets_json
 * [ { "raw", "xmp" } ]; each XMP is read (or the default edit made when it
 * does not exist), pasted on and written atomically. -> [ { "raw", "xmp",
 * "code", "error" } ] in order; code READ_ONLY: the XMP failed the version
 * guard and was not touched. */
int dtb_history_paste_files(const char *targets_json, const char *options_json, char **json);

/* ---------------------------------------------------------------------- */
/* 5.6 per-module times of the last render (P1b, E2)                       */

/* { "pipe": "full" | "preview" | null, "total_ms",
 *   "modules": [ { "op", "priority", "instance_name", "ms", "cpu_ms", "tiles" } ] }
 * The modules that ran in the last render, in pipeline order. */
int dtb_render_times(char **json);

/* ---------------------------------------------------------------------- */
/* 6.3, 6.4 colour pickers and histogram (P1b part 2; engine-api.md)       */

/* Desktop's module picker on instance (op, priority), or with op NULL the
 * picture the pipe puts out (desktop's global picker). request_json:
 * { "area": [x0, y0, x1, y1] } or { "point": [x, y] } in normalised
 * coordinates of the picture, plus "denoise": bool, "pipe": "preview"
 * (default) | "full", "bypass": [...] (as the render options) ->
 * { "pipe", "input": { "colorspace", "mean": [4], "min": [4], "max": [4],
 *   "box": [x0, y0, x1, y1] } | null, "output": { ... } | null,
 *   "work": null (global picker) | { "type", "filename", "nonlinear",
 *   "luminance_coeffs": [3] (the pipe's working profile,
 *   dt_ioppr_get_pipe_work_profile_info: matrix_in's Y row), "input" | "output":
 *   null (not RGB) | { "luminance": [mean, min, max]
 *   (dt_ioppr_get_rgb_matrix_luminance), "grey_luminance": [3] (that through
 *   dt_ioppr_compensate_middle_grey), "grey": [[r, g, b] x 3] (each channel
 *   through it) } } } (P4c: what rgb curve's picker_scale uses).
 * DTB_E_ARG: bad area, or the instance is switched off. */
int dtb_color_pick(const char *op, int priority, const char *request_json, char **json);

/* Histogram of the preview pipe's picture: request_json { "max_size": n
 * (default 1024), "bypass": [...] } -> { "bins": 256, "channels": ["red",
 * "green", "blue"], "counts": [[256], [256], [256]], "max", "pixels",
 * "width", "height" }. */
int dtb_histogram(const char *request_json, char **json);

/* ---------------------------------------------------------------------- */
/* 6.5 coordinates (P1b part 2)                                            */

/* Points between the original image (the pipe's input, the space drawn
 * forms are stored in) and the processed picture, both normalised:
 * request_json { "direction": "to_processed" | "to_original",
 * "points": [ [x, y], ... ], "bypass": [...] } -> { "points": [ [x, y] |
 * null, ... ], "original": { "width", "height" }, "processed": { "width",
 * "height" } }. Through every switched-on module that moves pixels
 * (dt_dev_distort_transform_plus / _backtransform_plus, all directions). */
int dtb_coords_transform(const char *request_json, char **json);

/* ---------------------------------------------------------------------- */
/* 6.6 blending (P1b part 2)                                               */

/* The instance's blend settings by name (engine-api.md 6.6): { "supported",
 * "masks", "mask_mode_flags", "colorspace", "effective_colorspace", "mode",
 * "reverse", "parameter", "opacity", "combine": { "invert", "mode" },
 * "feathering_radius", "feathering_guide", "blur_radius", "contrast",
 * "brightness", "details", "parametric": { "<channel>": { "active",
 * "invert", "range": [a, b, c, d], "boost" } }, "raster", "mask_id",
 * "mask_lock", "parameter_used", "raster_sources": [ { "op", "priority",
 * "id", "name", "usable", "enabled" } ] }. X7: "parameter_used" is whether
 * desktop shows the fulcrum ("parameter") for the blend mode (RGB scene:
 * addition, multiply, subtract, divide, RGB channels); "raster_sources" are
 * the masks other instances offer as raster masks (desktop's "add raster
 * mask" menu), in pipe order, those after this instance not usable. */
int dtb_blend_get(const char *op, int priority, char **json);
/* [M] Set blend settings: { "<path>": value, ... } with the names of
 * blend_get ("combine.invert", "parametric.L_in.range", ...). Checked first,
 * nothing changes if one is refused (TYPE, RANGE, ARG, NOT_FOUND). Merged
 * into one history item with following blend_set / param_set calls on the
 * same instance until dtb_history_seal(), as param_set. A blend mode that
 * does not use the fulcrum sets "parameter" back to 0 (desktop). */
int dtb_blend_set(const char *op, int priority, const char *values_json);

/* ---------------------------------------------------------------------- */
/* 6.7 drawn masks (P1b part 2; engine-api.md 6.7 has the JSON)            */

/* Every form of the session: [ { "id", "type", "name", "version",
 * "geometry": {...}, "used_by": [ { "op", "priority", "root" } ] } ].
 * Coordinates are normalised to the original image (the pipe's input). */
int dtb_masks(char **json);
/* [M] A new form (circle, ellipse, gradient, path, brush) used by no
 * instance yet; name NULL = darktable's automatic name -> { "id" }. A brush
 * may be given as a "stroke" of points, turned into brush points as
 * desktop's brush tool does. */
int dtb_mask_create(const char *type, const char *geometry_json, const char *name, char **json);
/* [M] New geometry for a form (same type). */
int dtb_mask_update(int id, const char *geometry_json);
/* [M] */
int dtb_mask_rename(int id, const char *name);
/* [M] Delete a form and remove it from every group. DTB_E_ARG for a form
 * that is an instance's whole mask. */
int dtb_mask_delete(int id);
/* [M] Add a form (or group) to an instance's mask, as desktop's panel adds
 * a shape: the instance's flexi group is created if needed and its mask
 * switched on. options_json: { "inverse": bool, "opacity": 0..1,
 * "disabled": bool } or NULL. A form may be in several instances' masks. */
int dtb_mask_attach(const char *op, int priority, int id, const char *options_json);
/* [M] Remove a form from an instance's mask (the form stays). */
int dtb_mask_detach(const char *op, int priority, int id);
/* [M] Change inverse, opacity, disabled of a form in an instance's mask. */
int dtb_mask_member_set(const char *op, int priority, int id, const char *options_json);
/* [M] A flexi group of existing forms ([id, ...]) -> { "id" }. */
int dtb_mask_group_create(const char *member_ids_json, const char *name, char **json);
/* [M] A flexi group's own settings: { "operator": "maximum" | "screen" |
 * "minimum" | "product" | "sum" | "difference" | "exclusion", "invert",
 * "bypass", "opacity": 0..1, "name" }. An instance's mask is such a group
 * (blend_get "mask_id"). */
int dtb_mask_group_set(int id, const char *options_json);

/* ---------------------------------------------------------------------- */
/* 6.9 mask tree editing, history groups, parametric elements (P3d stage   */
/* 2a; engine-api.md 6.9 has the JSON)                                     */

/* [M] Start a history group: every change until dtb_history_group_end is one
 * undo step, and changes of one instance merge into one history item (a
 * brush session of several strokes). DTB_E_STATE if one is open. */
int dtb_history_group_begin(void);
/* End the open group: keep != 0 keeps its changes (one undo step, none if
 * nothing changed); keep == 0 restores the state it started from (cancel:
 * no history item, nothing to redo). DTB_E_STATE when none is open. Undo,
 * redo, history_goto and history_compress end an open group, keeping it. */
int dtb_history_group_end(int keep);
/* [M] A new element in an instance's mask as one history item of that
 * instance (dtb_mask_create + dtb_mask_attach in one step). request:
 * { "type": "circle" | "ellipse" | "gradient" | "path" | "brush" | "parametric"
 *   | "raster" (X7: geometry { "source": op, "priority": n, "id"?: mask id,
 *   default 0 } of a blend_get "raster_sources" entry that is usable; read
 *   back by dtb_masks with "source_found"),
 *   "geometry": {...}, "name"?: s, "group"?: id (a flexi group in the
 *   instance's tree; default its own group, created if needed),
 *   "member"?: { "inverse", "opacity", "disabled" } } -> { "id": n }. */
int dtb_mask_add(const char *op, int priority, const char *request_json, char **json);
/* [M] Move member `id` of flexi group `group` to `position` (0 = bottom,
 * -1 = top) of flexi group `to_group` (may be `group`). Settings go with it.
 * DTB_E_ARG: a group into itself or its own tree, deeper than darktable's
 * nesting limit, already a member of to_group; DTB_E_RANGE: position. */
int dtb_mask_member_move(int group, int id, int to_group, int position);
/* [M] Remove member `id` from flexi group `group` (any group; the form stays). */
int dtb_mask_member_remove(int group, int id);
/* [M] A member's "inverse", "opacity", "disabled" in any flexi group. For a
 * member that is a group only "disabled" (its invert and opacity are its
 * marker's: dtb_mask_group_set), else DTB_E_ARG. */
int dtb_mask_member_update(int group, int id, const char *options_json);
/* [M] "wrap in group" (one id) and "group together" (several): the members
 * `[id, ...]` of flexi group `group` go, in their order, into a new flexi
 * group (operator `op`, NULL = maximum) in the place of the topmost of them.
 * -> { "id": the new group }. */
int dtb_mask_group_wrap(int group, const char *member_ids_json, const char *op, char **json);

/* ---------------------------------------------------------------------- */
/* 6.10 retouch (P3m; engine-api.md 6.10 has the JSON)                     */

/* Retouch instance (op "retouch", else DTB_E_ARG): its own shapes, in its
 * parameter order, and the module's settings -> { "group": id | null,
 * "count": shapes in its group (every wavelet scale), "max": 300,
 * "algorithm": "clone" | "heal" | "blur" | "fill", "num_scales",
 * "curr_scale", "merge_from_scale", "blur_type": "gaussian" | "bilateral",
 * "blur_radius", "fill_mode": "erase" | "color", "fill_color": [3],
 * "fill_brightness", "shapes": [ { "id", "index", "type": "circle" |
 * "ellipse" | "path" | "brush", "name", "clone": bool, "geometry": {...}
 * (as dtb_masks, plus "source": [x, y] for clone and heal), "opacity",
 * "scale", "algorithm", "blur_type", "blur_radius", "fill_mode",
 * "fill_color", "fill_brightness" } ] }. */
int dtb_retouch(const char *op, int priority, char **json);
/* [M] A new shape, as desktop's shape buttons: { "type": "circle" |
 * "ellipse" | "path" | "brush", "geometry": {...} (as dtb_mask_add),
 * "source": [x, y] (needed for clone and heal), "algorithm"?: name (the
 * module's algorithm from now on, as desktop's algorithm buttons), "name"? }
 * -> { "id" }. The shape takes the module's algorithm and its blur or fill
 * settings and the current wavelet scale; the module is switched on; one
 * history item. DTB_E_RANGE when the module holds 300 shapes. */
int dtb_retouch_add(const char *op, int priority, const char *request_json, char **json);
/* [M] Change shape `id`: { "geometry"?, "source"?, "opacity"? (clamped to
 * 0.05..1 as desktop), "algorithm"? (only clone <-> heal and blur <-> fill,
 * as desktop's ctrl+click; else DTB_E_ARG), "blur_type"?, "blur_radius"?
 * (blur shapes), "fill_mode"?, "fill_color"?, "fill_brightness"? (fill
 * shapes) }. Settings also become the module's, as desktop's controls do.
 * With geometry, source or opacity: one history item; settings alone merge
 * as dtb_param_set until dtb_history_seal(). */
int dtb_retouch_shape_set(const char *op, int priority, int id, const char *request_json);
/* [M] Delete shape `id` for good (desktop's remove); an emptied shape group
 * goes too. One history item. */
int dtb_retouch_shape_remove(const char *op, int priority, int id);
/* [M] Desktop's selection of a shape: the module's algorithm and blur or
 * fill settings take the shape's (no history item when nothing changes;
 * merges as dtb_param_set). */
int dtb_retouch_select(const char *op, int priority, int id);
/* P4c: retouch's focus, desktop's view while retouch is the focused module.
 * action "begin": from now on every bridge render, render size, image_info
 * size, coordinate transform and picker leaves out the modules desktop skips
 * while retouch has the focus (after retouch in the pipe, tagged decoration
 * or cropping: crop, borders, ...), so they show the whole, uncropped
 * picture; the edit, the history and the XMP are untouched (exports never
 * see it). "end" gives the focus back; "pause" / "resume": the edit as it
 * is until "resume", for renders made for someone else while focused;
 * "state": nothing changes. Not a change: allowed on a read-only session.
 * -> { "focused", "paused", "left_out": [ { "op", "priority" } ], "frame":
 * [[x, y] x 4] | null } (frame: the corners of the edit's picture, top-left,
 * top-right, bottom-right, bottom-left, as fractions of the whole picture;
 * null when nothing is left out or no picture moves). json may be NULL. */
int dtb_retouch_focus(const char *op, int priority, const char *action, char **json);

/* ---------------------------------------------------------------------- */
/* 6.11 rotate and perspective: structure, guides, fit (P3n; engine-api.md */
/* 6.11 has the JSON)                                                      */

/* Rotate and perspective instance (op "ashift", else DTB_E_ARG): desktop's
 * structure and fit buttons and its mouse handlers on the photo, run by
 * darktable's own code (iop/ashift.c). request { "action": ...,
 * "radius"?: touch radius, a fraction of the picture's width }:
 *   "begin"   the module takes the focus (desktop's gui_focus): from now on
 *             the bridge's renders show its whole, uncropped picture and the
 *             calls below work; "end" gives the focus back (drawn lines and
 *             rectangle saved in the parameters, structure dropped);
 *   "state"   nothing changes; "pause" / "resume": renders show the edit
 *             as it is (cropped) until "resume", for renders made for someone
 *             else while focused; nothing else changes;
 *   "structure" { "method": "lines_found" | "rectangle" | "drawn",
 *             "enhance"?: "none" | "edges" | "detail" | "both" } the
 *             structure buttons (a button that is on goes off);
 *   "fit"     { "axis": "vertical" | "horizontal" | "both", "variant"?:
 *             "plain" | "rotation" | "shift" | "no_shear" (both only) };
 *   "pointer" { "event": "move" | "press" | "release", "x", "y" (fractions
 *             of the rendered picture), "button"?: 1 | 3, "shift"?: bool }
 *             desktop's mouse on the photo;
 *   "changed" { "what"?: "cropmode" } after dtb_param_set on the module:
 *             desktop's gui_changed (the automatic crop follows), merged into
 *             that change's history item.
 * -> the state: { "focused", "enabled", "method": "none" | "lines_found" |
 * "rectangle" | "drawn", "structure": { "lines_found", "rectangle", "drawn" },
 * "fit_enabled", "vertical", "horizontal", "flipped", "handled", "size":
 * [w, h], "lines": [ { "p": [x1, y1, x2, y2], "kind": "vertical_used" |
 * "vertical_outlier" | "horizontal_used" | "horizontal_outlier" | "other",
 * "color": "green" | "red" | "blue" | "yellow" | "grey" } ] | null,
 * "handles": [ { "p": [x, y] } ], "rev", "near_lines": [i], "near_handles": [i], "area": { "from": [x, y], "select" }
 * | null, "clip": [[x, y] x 4] | null, "crop": [cl, cr, ct, cb], "params": {
 * "rotation", "lensshift_v", "lensshift_h", "shear", "cropmode",
 * "saved_lines" }, "message": string | null }; positions are fractions of the
 * rendered picture. Changes are one history item per request (one undo
 * step); DTB_E_STATE without "begin". "lines" and "handles" are null when
 * they did not change since the request's "known_rev" (the last "rev" the
 * caller got). */
int dtb_ashift(const char *op, int priority, const char *request_json, char **json);

/* ---------------------------------------------------------------------- */
/* 13 darktable's AI features (brief P10a, feasibility)                    */
/* Present in every engine; they work only in an engine built with         */
/* darktable's USE_AI (tools/build-engine-*.sh with DTA_AI=1). Elsewhere    */
/* dtb_ai_info answers {"built": false} and the others DTB_E_STATE.         */
/* Models live in DTB_AI_MODELS_DIR (environment, read at dtb_init) or      */
/* <configdir>/ai-models. Every call runs on the engine thread and blocks   */
/* it for as long as the model takes. Nothing here changes an edit.         */

/* {"built", "download_built", "enabled", "darktable_version", "ort_library",
 * "ort_version", "ort_providers", "models_dir", "models": [{"id", "task",
 * "default", "installed", "name", "version" (null when not on disk),
 * "min_version", "status": "not_downloaded" | "downloaded" |
 * "update_available" | "update_required", "from_catalog", "origin": "file" |
 * "owner/repo" | null, "active"}], "active": {"mask", "denoise",
 * "rawdenoise", "upscale": the model darktable uses for the task, "" none},
 * "repository": desktop's official repository (plugins/ai/repository),
 * "provider"} (brief ai-tab-parity added everything after "installed") */
int dtb_ai_info(char **json);
/* install a .dtmodel archive (a zip with <id>/config.json and the .onnx
 * files) with darktable's installer; {"install_ms"} */
int dtb_ai_model_install(const char *dtmodel_path, char **json);
/* run one task through darktable's own code: task "mask" (object mask from
 * one point; args "x", "y" as fractions of the picture), "denoise",
 * "upscale" (2x), "rawdenoise" (Bayer, a centred "crop" of the sensor,
 * needs an open image). args: "source" "session" (the open image) or
 * "synthetic" (a test pattern, "width" x "height"), "size" (long edge of the
 * session render), "out" (a PGM/PPM file of the result), "input_out".
 * Result: timings in ms ("load_ms", "encode_ms", "decode_first_ms",
 * "decode_again_ms", "run_ms", "run_ms_per_input_mpix" or
 * "run_ms_per_mpix"), sizes, "coverage" or "psnr_vs_input_db", "provider",
 * "threads", "rss_before_mb", "rss_after_mb", "peak_rss_mb",
 * "peak_is_since_start". */
int dtb_ai_run(const char *task, const char *args_json, char **json);
/* one .onnx file run directly on ONNX Runtime with an execution provider:
 * args {"model": path, "provider": "CPU" | "XNNPACK" | "NNAPI", "dim":
 * size for free dimensions (512), "runs" (2), "threads" (0: all cores)};
 * result {"ok", "error", "inputs", "load_ms", "first_run_ms", "run_ms",
 * memory as dtb_ai_run}. A provider that fails is DTB_OK with "ok": false. */
int dtb_ai_ort_bench(const char *args_json, char **json);
/* the benchmark of the app's settings > about: dtb_ai_run for "mask",
 * "denoise", "upscale" (and "rawdenoise" with a session), then every model
 * file on ONNX Runtime per provider. args {"source": "synthetic" | "session",
 * "providers": ["CPU", "XNNPACK", "NNAPI"], "skip": ["<model file>:<provider>"]
 * (default: upscale on XNNPACK, which exhausted a 6 GB emulator's memory),
 * "out_dir"}; result {"info",
 * "results": [...], "text": a plain-text summary to copy}. Takes minutes. */
int dtb_ai_benchmark(const char *args_json, char **json);

/* ---------------------------------------------------------------------- */
/* 13.2 AI in the app (brief P10b): jobs on a thread of their own          */
/* Every model run goes through one bridge worker, the AI thread, so the   */
/* engine thread is never blocked by a model. Exceptions to the threading  */
/* rule: dtb_ai_job_status, dtb_ai_job_cancel, dtb_ai_jobs and             */
/* dtb_ai_memory may be called from any thread. Interactive jobs           */
/* (mask_*) run before queued background jobs, never during a running one. */
/* Locking is described at the top of engine/src/p10b_ai.c.                */

/* desktop's "enable AI features" (plugins/ai/enabled; off by default on
 * desktop); the jobs refuse with DTB_E_STATE while it is off */
int dtb_ai_enable(int on);
/* delete an installed model (darktable's dt_ai_models_delete); DTB_E_STATE
 * while a job runs or the object mask holds a model */
int dtb_ai_model_delete(const char *id);
/* {"available_mb"}: the kernel's MemAvailable; any thread */
int dtb_ai_memory(char **json);
/* queue a job -> {"job": id, "ahead": jobs before it, "need_mb"}. Refused
 * (DTB_E_STATE, a plain message) when free memory is below what the task
 * needs (the phone's peaks; args "min_free_mb" overrides, for tests).
 * task "rawdenoise" / "denoise": {"raw": source file, "xmp": its sidecar
 *   (default raw + ".xmp"), "out_dir" (default the source's folder),
 *   "out_xmp_dir" (default next to the output), "strength" 0..1 (1),
 *   "bpp" 8 | 16 | 32 (denoise's TIFF, 16)}: desktop's neural restore:
 *   <name>_raw-denoise.dng / <name>_denoise.tif (then _1, _2, ...);
 * task "mask_encode": {"size": long edge of the render (1536)}: the open
 *   photo rendered and encoded for the object mask (needs a session);
 * task "mask_decode": {"points": [[x, y, label], ...] fractions of the
 *   processed picture, label 1 add / 0 remove; "out": a PGM of the mask};
 * task "mask_release": the object mask's model freed;
 * task "install": {"path": a .dtmodel file} installed with darktable's
 *   installer (as dtb_ai_model_install, off the engine thread). */
int dtb_ai_job_start(const char *task, const char *args_json, char **json);
/* any thread: {"job", "task", "state": "queued" | "running" | "done" |
 * "failed" | "cancelled", "phase", "progress" 0..1, "error", "waited_ms",
 * "running_ms", and when done "out", "sensor", "width", "height",
 * "coverage", "load_ms", "run_ms", "write_ms"}. wait_ms > 0 waits until the
 * job ends, changes phase or the time is up. */
int dtb_ai_job_status(int job, int wait_ms, char **json);
/* any thread: a queued job is dropped at once, a running one stops at the
 * model's next tile (raw denoise, denoise) or after the step that runs
 * (render, encode, decode); nothing is written */
int dtb_ai_job_cancel(int job);
/* any thread: every job not ended yet, as dtb_ai_job_status gives them */
int dtb_ai_jobs(char **json);
/* engine thread, once the job has ended: for a restore that is done, the
 * output imported into the library as desktop imports it (rating, labels,
 * location, metadata, tags of the source; grouped with it), its sidecar
 * written -> the status JSON with "out_xmp", "source", "grouped"; frees the
 * job (its id is unknown afterwards) */
int dtb_ai_job_end(int job, char **json);
/* [M] engine thread: the last decoded object mask as darktable path forms
 * (desktop's vectorised object: an outline with its holes a difference
 * group, several areas a union group) in instance (op, priority)'s mask,
 * one undo step -> {"id": the object's form, "paths"} */
int dtb_ai_object_commit(const char *op, int priority, const char *options_json, char **json);
/* the object mask's model and encoding freed (on the AI thread); also done
 * by dtb_close */
int dtb_ai_object_release(void);

/* 14 neural restore of a whole photo, as desktop writes it (brief P10f)   */
/* desktop's lighttable module "neural restore" (libs/neural_restore.c,    */
/* batch path) on the open image; AI engines only (else DTB_E_STATE).      */

/* progress: phase "load" (the model), "render" (denoise / upscale: the    */
/* export pipe), "model" (fraction 0..1 = tiles done), "write". Called on  */
/* the engine thread and on a ticker thread of the bridge; it must return  */
/* quickly and may call no bridge function but dtb_ai_restore_cancel().    */
typedef void (*dtb_ai_progress_f)(const char *phase, double fraction, void *user);
/* task "rawdenoise": the sensor data through the raw denoise model of its
 * sensor class (Bayer, X-Trans, linear) -> a DNG (CFA or LinearRaw) with the
 * source's Exif, its embedded JPEG as preview and darktable's "already
 * denoised" mark. task "denoise" / "upscale": the edit exported in linear
 * Rec.2020 (full size) through the model -> a TIFF with the output profile
 * embedded. out_path is written under a temporary name in its folder
 * (".<name>.dtb-part-<pid>.<ext>") and renamed on success only.
 * options_json (NULL = desktop's defaults):
 * { "strength": 0..100 (denoise: detail recovery below 100; rawdenoise:
 *     blend with the source; default 100),
 *   "scale": 2 | 4 (upscale, default 2),
 *   "bit_depth": 8 | 16 (default) | 32, "compression": "none" | "deflate" |
 *     "deflate_predictor" (default), "profile": "image" (default: the
 *     working profile) | "srgb" | "adobergb" | "displayp3" | "linear_rec2020",
 *   "preserve_wide_gamut": true (default),
 *   "input_max": long edge of the export fed to the model, 0 = full size
 *     (default, as desktop; other values are for tests and estimates) }
 * Result {"task", "out", "format": "dng" | "tiff", "sensor", "input_width",
 * "input_height", "width", "height", "load_ms", "run_ms", "write_ms",
 * "total_ms", "input_mpix"}. DTB_E_NOT_FOUND: the model is not installed;
 * DTB_E_CANCELLED after dtb_ai_restore_cancel(). */
int dtb_ai_restore(const char *task, const char *out_path, const char *options_json,
                   dtb_ai_progress_f progress, void *user, char **json);
/* Ask the restore running now to stop: darktable checks between tiles (a
 * tile takes seconds); nothing is written. Safe from any thread. */
void dtb_ai_restore_cancel(void);

#ifdef __cplusplus
}
#endif

#endif /* DTBRIDGE_H */
