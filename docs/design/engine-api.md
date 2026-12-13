# Engine API v1

The contract between the app and the darktable engine. It exists twice with the same meaning:

- **C:** `engine/include/dtbridge.h` (`dtb_*` functions), implemented in `engine/`.
- **Kotlin:** `DarktableEngine` in `app/engine-api`, with two implementations: `FakeEngine` (pure Kotlin, for interface work and tests) and, later, the JNI one over the C bridge.

Structured data crosses the boundary as JSON with the shapes below. Pixels cross as raw RGBA8 buffers. This file is the source of truth: when C and Kotlin disagree with it, they are wrong. Changes are proposed to the reviewer, not made unilaterally. The API is frozen for Phase 2 at gate G1.

Findings this design rests on: `docs/experiments/S3-bridge-prototype.md`, `S1-android-build.md`, `S5-control-schema.md`, `G0-test-app.md`.

## 1. Model

- One process, one engine, at most one open image (a *session*).
- One engine thread owns the session. Every call except `render_cancel` runs on it; the Kotlin implementation enforces this with a single-thread dispatcher, and all Kotlin functions are `suspend`.
- A module instance is addressed by `op` (darktable's operation name, for example `exposure`) and `priority` (darktable's `multi_priority`, 0 for the first instance). Priorities can change after `instance_delete`; callers re-read `modules`.
- Errors: C functions return 0 or a negative `DTB_E_*`; `dtb_last_error()` has the text. Kotlin throws `EngineException(code, message)`.
- Coordinates for rendering are pixels of the processed image at a given `scale` (1.0 = full size after crop and distortion).

Error codes: `STATE -1`, `ARG -2`, `NOT_FOUND -3`, `TYPE -4`, `RANGE -5`, `IO -6`, `READ_ONLY -7`, `CANCELLED -8`, `ENGINE -9`.

## 2. Core (work package P1a; everything Phase 2 needs)

### 2.1 Lifecycle
| Function | Meaning |
|---|---|
| `init(paths, threads)` | Start the engine without its desktop interface. `paths`: configdir, cachedir, datadir, moduledir, tmpdir, library (`:memory:` in the app). `threads` 0 = engine default. The engine never writes an XMP on its own. |
| `shutdown()` | |
| `engine_info()` → JSON | `{ "darktable_version", "api_version": 1, "threads", "plugins": {"files","loaded","missing":[...]} }` |
| `set_threads(n)` / `set_thread_cpus(cpu_ids[])` | Limit the thread count (never above the count at `init`) and pin the engine's worker threads to the given CPUs. On phones the app passes the fast cores only: on the G0 phone 4 fast-core threads were up to six times faster than all 8 for interactive steps. The JNI layer finds the fast cores; the bridge only applies the list. |

### 2.2 Version guard
`xmp_check(xmp_path)` → JSON `{ "ok", "xmp_version", "entries", "problems": [ { "num", "operation", "modversion", "engine_version" | null, "reason": "unknown_operation" | "newer_module_version" | "newer_blend_version" | "newer_masks_version" } ] }`. Never loads the image.

### 2.3 Session
| Function | Meaning |
|---|---|
| `open(raw_path, xmp_path?)` | Import and load. The session starts from exactly the edit of `xmp_path`, or, without it, of the sidecar `<raw>.xmp` if one exists; without either, from the default edit (as a first import shows it), every time, whatever an earlier session in the same process did. The guard runs first; if it fails the image opens **read-only**: every mutating call and `xmp_write` return `READ_ONLY`. The RAW is only ever read. |
| `close()` | Does not write anything. |
| `image_info()` → JSON | `{ "width", "height" (processed, scale 1), "raw_width", "raw_height", "image_class": "bayer" | "xtrans" | "nonraw" | "monochrome", "read_only", "orientation", "exif": { "maker", "model", "lens", "iso", "aperture", "exposure", "focal_length", "datetime" }, "rating", "color_labels": [..] }`. `image_class` selects the control schema (S5). |
| `metadata_reload(xmp_path)` | Re-read rating, colour labels and tags from an XMP (after LightPhotoLibrary merged them) without touching the history. |

### 2.4 Modules and parameters
`modules()` → JSON array in pipeline order:
```
{ "op", "name", "priority", "instance_name", "iop_order",
  "enabled", "can_switch",        // false for always-on modules (no switch on desktop)
  "default_enabled", "hidden", "deprecated", "one_instance", "supports_blending",
  "version", "in_history",
  "params": { ... } }
```
`params` is the whole parameter structure through darktable's introspection: scalars as number, bool, or enum constant name; nested structs as objects; arrays as arrays (large arrays included). Non-finite numbers are `null`.

| Function | Meaning |
|---|---|
| `param_set(op, priority, path, value)` | `path` is a field name with optional steps: `exposure`, `curve[2].x`, `equalizer_y[0][3]`. Value type must match (`TYPE`), and be inside the declared range (`RANGE`). Switches the module on, as moving a control on desktop does. |
| `params_set(op, priority, {path: value, ...})` | Several fields as one history step. |
| `set_enabled(op, priority, enabled)` | `ARG` for modules with `can_switch` false. |
| `module_reset(op, priority)` | Back to the module's defaults for this image. |
| `module_action(op, priority, action, args JSON)` → JSON | Escape hatch for what a module's desktop panel computes itself. P1a implements the mechanism and these actions: `temperature`: `get_wb` → `{temperature, tint}`, `set_wb {temperature, tint}`, `list_presets`, `apply_preset {name}`; `lens`: `list_cameras`, `list_lenses {camera}`, `set_lens {camera, lens}`; `lut3d`: `set_file {path}`; `denoiseprofile`: `list_profiles` → `[ {index, name, auto, iso} ]` (`index`: position in desktop's profile list, 0 = the automatic entry), `set_profile {index}` or `{name}` (a name selects the first entry of that name; names can repeat, indices do not). Unknown action → `NOT_FOUND`. More actions are added per module in later work packages without changing this signature. |

History grouping: consecutive `param_set` calls on the same instance merge into one history item until `history_seal()`; any other mutating call seals first. The app seals when the finger lifts.

### 2.5 Instances
`instance_new`, `instance_duplicate` (→ new priority), `instance_delete`, `instance_move(direction ±1)`, `instance_rename(name)`. Behaviour follows desktop darktable as documented in `S3-bridge-prototype.md` section 6. `one_instance` modules refuse `new` and `duplicate`. `instance_move(+1)` moves the instance one step later in the pipeline (up in the module list, which shows the pipeline last-first, as on desktop); `-1` earlier. `iop_order` in `modules()` is an integer.

### 2.6 History
| Function | Meaning |
|---|---|
| `history()` → JSON | `{ "end", "items": [ { "num", "op", "priority", "name", "instance_name", "enabled", "unknown" } ] }`, `0 <= end <=` number of items. `unknown` is true for an item the engine could not load (in a read-only session: an XMP entry whose operation the engine does not know); it keeps its place and its operation name (also as `name`) and has no effect on the picture. |
| `history_goto(end)` | Works for every `end` from 0 to the number of items, unknown items included. State after the first `end` items; a following change discards the items above, as on desktop. It is navigation: allowed in a read-only session, and not an undo step (undo and redo cover edits only; this differs from desktop on purpose). |
| `history_compress()` | |
| `history_seal()` | |
| `undo()` / `redo()` / `undo_state()` → `{can_undo, can_redo}` | Step through whole-history states recorded before each sealed change (at least 50 steps). After `undo`, `modules()`, `history()` and renders equal the earlier state exactly. |

### 2.7 Rendering
All renders return RGBA8, alpha 255, in sRGB for now.

| Function | Meaning |
|---|---|
| `render_size(scale)` → `{w, h}` | |
| `render_preview(max_size)` → buffer, w, h | Whole image, from the downscaled input, for immediate feedback. |
| `render_region(x, y, w, h, scale)` → buffer | Exactly the requested region. **The bridge renders with an internal margin and crops it away**, because a bare region differs from the full render near its edges (S3, test T5): at least 32 px, wider (up to 256 px) when a switched-on module reaches further, and for raw images a window on the same colour filter phase as a full render (P1c). The differences that remain are listed with bounds in `engine/tests/t5_expected.txt`. Callers never stitch a view from several regions. |
| `render_cancel()` | From any thread. The running render returns `CANCELLED`; cancel takes effect between modules. |

The pipelines keep their caches between calls. `cache_drop()` exists for measurements.

### 2.8 Output
| Function | Meaning |
|---|---|
| `xmp_write(path)` | Refused when the session is read-only or when an existing file at `path` fails the guard. Written atomically (temporary file, then rename). |
| `export(path, options JSON)` | `{ "format": "jpeg" | "png" | "tiff" | "webp", "quality", "bit_depth", "max_width", "max_height", "upscale": false, "high_quality": true, "profile": "srgb" | "adobergb" | "displayp3" | "image" }` through darktable's own export path. Formats whose library is not built report `ARG` with a clear message. X1 adds optional keys (absent = as before): `"profile"` also `"linrec709" | "rec709" | "linrec2020" | "pqrec2020" | "hlgrec2020" | "pqp3" | "hlgp3" | "linprophoto"`, `"intent"`, `"scale"`, `"dpi"`, `"style"`, `"style_append"`, `"metadata_flags"`, `"jpeg_subsample"`, `"png_compression"`, `"tiff_compression"`, `"tiff_compression_level"`, `"tiff_grayscale"`, `"webp_lossless"`, `"webp_hint"`; see `dtbridge.h`. |

## 3. Extended (work package P1b; needed for Phase 3)

Specified in outline; P1b turns it into exact signatures and JSON for review before implementing.

- **Blending:** `blend_get(op, priority)` → JSON of all blend parameters by name; `blend_set(op, priority, {path: value})`. Mask mode flags (off, uniform, drawn, parametric, raster, combinations) as named values.
- **Masks:** `masks()` → all forms with id, type (circle, ellipse, gradient, path, brush, group), name and geometry in normalised image coordinates; `mask_create(type, geometry)`, `mask_update(id, geometry)`, `mask_delete(id)`; `mask_attach(op, priority, form_id, {combine, inverse, opacity})`, `mask_detach`; reuse of one form by several instances.
- **Mask display:** `render_*` variants that show the mask of one instance as an overlay, as desktop's "show mask".
- **Coordinates:** `coords_transform(direction, points)` between original-image and processed-image coordinates (through lens correction, rotation, crop), for on-image tools.
- **Presets and styles:** list, apply, store per module; styles: list, apply to the open photo, import from `.dtstyle` files, delete; presets: import from `.dtpreset` files. Both live in darktable's own database in the app's configuration folder, as on desktop (PLAN.md 3.9). *Exact calls: section 5 (P1b part 1).*
- **Module layouts:** list the layout presets (darktable's built-in ones and the user's), read and write one as the string darktable stores, mark one as current (PLAN.md 3.9).
- **Analysis:** histogram of the current render; colour picker (point and area) in the pipeline's working space, as the modules with pickers need.

## 4. Tests every implementation must pass

For the C bridge, on Linux in CI, against `darktable-cli` of the same build (see `engine/tests/`): render parity, parameter change, instances, history, guard, cancel, drawn mask, exports, plus new ones for each function above (arrays through `param_set`, `params_set` as one step, `can_switch`, `module_reset`, each `module_action`, undo/redo equality, region equals the crop of the full render **now required to pass** thanks to the internal margin for demosaic; a remaining difference from another module is reported per module, not hidden), thread limits, read-only refusal for every mutating call.

For `FakeEngine`: the same Kotlin test suite that later runs against the JNI implementation on the emulator, minus pixel parity.

## Clarifications after P2a (19 Nov 2026)
- **"before" view.** There is no call that renders another history position without moving the history end. The app shows "before" by `history_goto(0)`, `render_preview`, `history_goto(end)` under one lock, and keeps that picture for the session, because the state at position 0 does not change while a photo is open. A call that renders a history position or a snapshot without touching the session belongs to the extended part (snapshots, section 3). *P3h: that call is the render option `history_end` (section 8); "before" uses it.*
- **`orientation`** in `image_info()` (brief P8c) is the image's own orientation as darktable read it on import (`dt_image_orientation`: flip bits 0..7, 5 = rotate 90° clockwise, 6 = counter-clockwise), what the flip module's "auto" applies; the orientation buttons start from it on "auto".
- **`color_labels`** in `image_info()` is a list of darktable's label numbers (0 red, 1 yellow, 2 green, 3 blue, 4 purple).
- **`modules()` size.** Array parameters make the full list large. If re-reading it after every change is too slow through JNI, a call returning one module instance may be added; measure first.

## Clarifications after P2b (19 Nov 2026): what the real engine does
The contract tests were run against the real engine; where they disagreed, the engine is the reference and the stand-in engine was corrected.
- `set_threads(0)` restores the thread count chosen at init; a larger count than the device has is clamped. `set_thread_cpus([])` removes pinning. Neither is an error.
- `history_goto` with a position outside the list fails with ARG.
- `history_compress` keeps modules that end up switched off (as upstream documents) and drops the items above the end.
- `in_history` of a module is true for any item in the list, also above the end.
- Exif date and time are given as `YYYY-MM-DDTHH:MM:SS`.
- **Known gaps in the bridge, to fix in the next engine package:** in a read-only session with an unknown module, `history().end` can be larger than the number of items and `history_goto(end)` is refused (the app clamps); within one process, `open(raw, NULL)` returns the history the private library still holds for that file, not the default edit. *Fixed by P1c: see 2.3 (`open`), 2.6 (`unknown` items) and the noise profile `index` in 2.4.*


## 5. P1b part 1: exact calls (20 Nov 2026)

Brief `docs/briefs/P1b-engine-presets-styles.md`. Every call below exists in C (`dtbridge.h`), in Kotlin
(`DarktableEngine`, the JNI implementation and `FakeEngine`) and in the contract suite. Calls marked [M] change the
edit (refused in a read-only session with `READ_ONLY`, and recorded for undo as one step). Calls that change only
darktable's database of presets and styles (`data.db` in `configdir`, as on desktop) are not [M]: they need an
initialised engine, not an open image, unless said otherwise. Names are matched exactly (case included), as desktop's
database does; `name` in JSON is the stored name (presets in a submenu keep desktop's `|` separator, for example
`film|portra`).

### 5.1 Open: undecodable files (E1)
`dtb_open(raw, xmp)` loads the picture before it answers. A file without a picture darktable can decode (junk, an
empty file, a truncated or corrupt RAW, an unsupported format) is refused with **`DTB_E_IO`** and a message that
**starts with `cannot decode `** (contract: this prefix tells the undecodable case), followed by the path and the
loader's reason: `cannot decode <path>: <reason> (load status n)` with darktable's `dt_imageio_retval_t` (for example
3, "no loader could decode it (unsupported format, or a truncated or corrupt file)", or 7, "read error"), or
`cannot decode <path>: darktable does not recognise it as a picture (import refused)`. The other `IO` answers of
`open` keep their own wording and are not this case: `cannot read <path>` (the RAW or the given XMP is missing or not
a file) and `cannot load XMP <path>`. Kotlin: `EngineException.isUndecodableFile` is true exactly for the first
case. No session is left open and nothing is written. `DTB_E_IO` also for a picture of 0 x 0 pixels. After such a refusal every render, `image_info` and every
session call answer `STATE` ("no image open"), as with no `open`. Every render additionally refuses an input buffer of
0 x 0 (`ENGINE`), so no pipeline ever starts on an empty input.

### 5.2 Presets (per module)
JSON of one preset (`dtb_presets_list`):
```
{ "name": s, "description": s,
  "builtin": bool,            // darktable's own (write-protected): cannot be renamed, deleted or overwritten.
                              // Built-in names carry darktable's "_builtin_" prefix (desktop shows them translated
                              // without it); submenus are written with "|" as on desktop
  "op_version": n,            // module version the preset was stored for
  "usable": bool,             // op_version == the engine's module version (desktop greys the others out)
  "enabled": bool,            // applying it switches the instance on (true) or off
  "autoapply": bool,          // applied automatically to new edits whose image meets "match"
  "filter": bool,             // "only show this preset for matching images" (desktop's menu hides it otherwise)
  "match": {                  // the image conditions; the filter and auto-apply both use them
      "maker": s, "model": s, "lens": s,   // SQL LIKE patterns as stored, "%" = any
      "iso": [min, max|null], "exposure": [min, max|null], "aperture": [min, max|null],
      "focal_length": [min, max|null],     // null = no upper limit (darktable stores FLT_MAX)
      "format": [ "raw" | "ldr" | "hdr" | "matrix" | "monochrome" | "color", ... ]  // [] = any format
    },
  "matches": bool | null,     // the open image meets "match"; null: no image open
  "fits": bool | null,        // shown in desktop's menu for the open image: !filter || matches; null: no image open
  "active": bool | null       // the instance's parameters, blending and switch equal the preset's (desktop's
                              // check mark, dt_get_active_preset_name); null: no image open
}
```

| C | JSON / meaning |
|---|---|
| `int dtb_presets_list(const char *op, int priority, char **json)` | `[ preset, ... ]` in desktop's menu order: built-in first, then by name (case-insensitive). Every stored preset of the module, all versions; `fits`/`active` against instance (op, priority) of the open image. Without an open image `priority` is ignored. Unknown `op`: `NOT_FOUND`. |
| `int dtb_preset_apply(const char *op, int priority, const char *name)` [M] | As desktop's `dt_gui_presets_apply_preset`: parameters (the module's defaults if the preset stores none), on/off, blending and the instance label (preset's `multi_name` or name, unless the label was hand edited, `darkroom/ui/auto_module_name_update`). **One history item.** `NOT_FOUND` if there is no preset of that name at the module's version; `ARG` for a preset of another version. |
| `int dtb_preset_store(const char *op, int priority, const char *name, const char *description, int overwrite)` | Store the instance's current parameters, on/off state and blending as a user preset at the module's version, no filter, no auto-apply (as desktop's "store new preset"). Needs an open image. An existing user preset of that name: `ARG` ("exists") unless `overwrite` != 0, then replaced (its filter and auto-apply settings kept, as desktop's "update preset"). A built-in name: `ARG`. Empty name or a name with `/`: `ARG`. |
| `int dtb_preset_rename(const char *op, const char *name, const char *new_name)` | User presets only (`ARG` for built-in); `ARG` if `new_name` exists; `NOT_FOUND` if `name` does not. All versions of that name are renamed together. |
| `int dtb_preset_delete(const char *op, const char *name)` | User presets only (`ARG` for built-in); all versions of that name. |
| `int dtb_preset_import(const char *path, int overwrite, char **json)` | Import one `.dtpreset` file (desktop's `dt_presets_import_from_file`). → `{ "op": s, "name": s, "op_version": n, "usable": bool }`. Refused with `ARG` and a reason, nothing stored: unknown module (`unknown_operation`), module version newer than the engine's (`newer_module_version`), blend version newer (`newer_blend_version`), a built-in name, or an existing user preset of that name unless `overwrite`. `IO`: unreadable or not a darktable preset file. An older module version is stored as it is (desktop does the same) and shows `usable: false`. |
| `int dtb_preset_export(const char *op, const char *name, const char *dir, char **json)` | Write `<dir>/<name>.dtpreset` as desktop's `dt_presets_save_to_file` (`/<>:"\|*?[]` replaced by `_`, as desktop does; a preset of the same name of another module would get the same file name, as on desktop). The newest stored version of the name. → `{ "path": s }`. Built-in presets can be exported. `NOT_FOUND`, `IO` (folder missing or not writable). |

### 5.3 Styles
JSON of one style (`dtb_styles_list`):
```
{ "name": s, "description": s,
  "has_module_order": bool,      // the style carries a module order
  "items": [ { "num": n,          // item number in the style
               "op": s, "priority": n, "instance_name": s, "enabled": bool,
               "module_version": n, "blend_version": n,
               "problem": null | "unknown_operation" | "newer_module_version" | "newer_blend_version" } ],
  "usable": bool }               // no item has a problem
```

| C | JSON / meaning |
|---|---|
| `int dtb_styles_list(char **json)` | `[ style, ... ]` by name. Includes darktable's shipped styles (share/darktable/styles: camera styles and examples, 534 at the pinned commit): `dtb_init` imports them from the data folder as desktop and darktable-cli do at start (`dt_import_default_styles`; existing names are left alone; about 0.3 s the first time, 13 ms after, workspace). |
| `int dtb_style_apply(const char *name, const char *mode)` [M] | Apply to the open image. `mode`: `"append"` (`DT_STYLE_HISTORY_APPEND`: the style's items are added on top of the history) or `"overwrite"` (`DT_STYLE_HISTORY_OVERWRITE`: the history is replaced by the default edit plus the style, as desktop's `dt_styles_apply_to_image` with overwrite), or NULL = desktop's preference `plugins/lighttable/style/applymode`. As on desktop, the items above the history end are discarded first and every style item becomes one history item; it is **one undo step**. A style that is not `usable` is refused with `ARG` and the problems in the message (`style 'x' cannot be applied: item 2 'foo' unknown_operation; ...`), and nothing is changed. `NOT_FOUND`: no such style. The render afterwards equals darktable-cli of the XMP the bridge writes exactly, and darktable-cli `--style <name>` (its append) within 2 levels (P1b report: the two upstream paths place a new instance at different pipe positions). darktable-cli's `--style-overwrite` is not desktop's overwrite (it keeps no default edit) and is not compared. |
| `int dtb_styles_import(const char *paths_json, int overwrite, char **json)` | Import `.dtstyle` files: `paths_json` is a JSON array of paths (one or several). → `{ "imported": [ { "path", "name", "usable" } ], "refused": [ { "path", "reason" } ] }`. Each file is independent. Refused (in `refused`, not stored): not readable or not a darktable style (`reason` `"io"` / `"not_a_style"`), a style of that name exists and `overwrite` is 0 (`"exists"`). A style with an unknown or newer module **is imported** (it may become usable with a later engine, and desktop imports it too) and listed with `usable: false`; `dtb_style_apply` refuses it. The call returns `DTB_OK` when the array could be read, even if files were refused; `ARG` for a bad array. |
| `int dtb_style_delete(const char *name)` | `NOT_FOUND` if there is none. |
| `int dtb_style_create(const char *name, const char *description, const char *items_json, int overwrite)` | Create a style from the open image's history, as desktop's "create a style from the current history" (`dt_styles_create_from_image`, module order included). `items_json`: NULL = every history item up to the history end, or a JSON array of history `num`s (as `dtb_history()` lists them) to include. Desktop's dialog keeps one entry per module instance (the last one); the bridge does the same with the chosen items. `ARG`: empty name, a `num` outside 0..end-1, no module item chosen, the name exists and `overwrite` is 0. Needs an open image; `READ_ONLY` when the session's history holds items the engine could not load (`unknown` in `history()`). Does not change the edit. |

### 5.4 Module actions added (P2j section 6)
`dtb_module_action` keeps its signature; new actions and fields:
- `colorin: list_profiles` → `[ { "kind": "input" | "work", "type": s, "filename": s, "name": s, "current": bool } ]`:
  the input profiles desktop's input profile list shows for this image (embedded ICC, embedded matrix, standard
  matrix, enhanced matrix, vendor matrix, alternate matrix, as `colorin.c` `update_profile_list` builds them, then
  darktable's profiles with an input position) and the working profiles (darktable's profiles with a working
  position). `type` is the enum constant name of `dt_colorspaces_color_profile_type_t` and, with `filename` (empty
  for built-in profiles), is what `param_set`/`params_set` take for `type` / `filename` (input) and `type_work` /
  `filename_work` (working). `name` is desktop's label.
- `denoiseprofile: list_profiles`: every entry gains `"current": bool`, true for the entry the instance's parameters
  hold (as `gui_update` selects it: the automatic entry when the `a`/`b` coefficients are "auto", else the profile
  whose coefficients equal them). One entry at most is current.
- `temperature: get_wb` gains `"tuning": n | null` (the fine tuning of the matched camera preset, null when the
  mode is not a camera preset) and `"preset_index": n | null` (the position of that preset in `list_presets`).
  Brief P6a: also `"finetune_min"`, `"finetune_max"`, `"finetune_default"`: n | null, the hard limits and default of
  desktop's finetune slider (the matched camera preset's lowest, highest and untuned entry), null when desktop hides
  the slider (no camera preset matched, or one without fine tuning).
- `temperature: list_settings` (brief P6a) → desktop's "settings" list in its order: `[ {name, kind, current,
  choosable, reason?, tuning?, tuning_min?, tuning_max?, tuning_default?} ]`. `kind`: `mode` ("as shot", "user
  modified", "camera reference"), `picker` ("from image area": desktop arms the picker), `section` (the camera's
  maker and model, a heading), `camera` (a preset of wb_presets.json for this camera, at most 50). `current`: the
  entry desktop's gui_update shows (one entry; "from image area" while that mode is stored). `choosable` is false
  for the heading and for "user modified" (desktop restores its panel's memory of the last slider values; `reason`
  says so). A camera entry's `tuning` is what `apply_preset {name, tuning}` should get when it is chosen: desktop's
  _preset_tune_callback takes the finetune slider's value (the current preset's tuning, 0 without one); outside the
  chosen preset's tunings the untuned entry is given.
- `borders: set_aspect {"aspect": number}` [M]: writes framing's aspect including the two values desktop's list
  writes outside the field's limits, `0` ("image") and `-1` ("constant border"); any other value must be inside the
  field's limits (1..3), else `RANGE`. One history item.
- `lens: use_latest_md` [M]: what desktop's "use latest algorithm" button writes (`md_version` = 2,
  `scale_md_v1` = 0, below the field's limit 0.9). One history item.
- `lens: list_lenses {camera}`: every entry gains `"min_aperture": number | null` and `"max_aperture": number | null`
  (Lensfun's f-numbers of the lens; the aperture list of `_lens_set` runs from the largest opening to the smallest).
- Brief P6d, lens correction by hand (Lensfun method; `iop/lens.cc`). The lists the phone shows are made by the app
  (desktop's tables and `_lens_set`'s clipping, `LensLists.kt`); the engine gives the database and what desktop
  computes from it:
  - `lens: list_cameras` -> `[ {maker, model, variant, mount, crop_factor} ]` (`GetCameras()`, as before);
    `lens: list_lenses {camera?}`: `camera` (the Model string) is now optional: without it, or for a camera
    Lensfun does not know, desktop's picker lists every lens (`g->camera` NULL). A `camera` that is given but not
    in the database is still `NOT_FOUND`.
  - `lens: find_cameras` -> the same entries, desktop's "find camera" (`_camera_autosearch_clicked`):
    `FindCamerasExt(NULL, <camera of the module's defaults = Exif's model>, 0)`, the whole list when Exif has no
    camera. (Desktop passes a maker buffer it never fills; none is used.)
  - `lens: find_lenses {camera?}` -> `[ lens ]` (the `list_lenses` entries), desktop's "find lens"
    (`_lens_autosearch_clicked`): `FindLenses(camera, NULL, <lens of the module's defaults = Exif's sanitised lens
    name>, SORT_AND_UNIQUIFY)`.
  - `lens: get_state` -> `{has_been_set, camera_param, lens_param, exif: {maker, model, lens}, camera: object|null,
    lens: object|null, focal, aperture, distance, crop}`: what `gui_update` shows. Without `has_been_set` the module's
    defaults stand in for the parameters, as desktop's does. `camera` is `FindCamerasExt(NULL, camera_param)[0]`
    (`null` = "this camera is not in the Lensfun database"), `lens` is `FindLenses(camera, NULL, lens_param, 0)[0]`
    (`null` = "no matching lens in the Lensfun database"; `exif.lens` is then what desktop shows). The lens object has
    the `list_lenses` fields plus `crop_factor`, `type` (`lfLens::GetLensTypeDesc`) and `mounts` (names).
  - `lens: set_camera {model, maker?, variant?}` [M]: `_camera_menu_select`: `camera` = the model, `crop` = the
    camera's crop factor, `has_been_set` = true; the lens parameter is not touched (desktop's does not either).
    `maker` and `variant` pick one of several entries with the same model. One history item; unknown camera:
    `NOT_FOUND`.
  - `lens: set_lens {camera?, lens, maker?}` [M]: as before; `camera` is optional (without it the camera and the crop
    factor stay), `maker` picks one of several lenses with the same model.
  - `lens: set_value {name: "focal"|"aperture"|"distance", value}` [M]: what the three
    `_lens_comboentry_*_update` callbacks do: the value, then `has_been_set` = true. The value must be above 0
    (`ARG`). One history item.
  - **P6e** (brief P6e): `borders: pick {which: "border"|"frame", area|point}` [M] and `watermark: pick {area|point}`
    [M]: `color_picker_apply` of `src/iop/borders.c` / `src/iop/watermark.c`: the picked mean of the module's input
    into `color` or `frame_color` (watermark: `color`); as desktop, nothing is written when the pick equals one of the
    module's colours (framing: either; "interrupt infinite loops"). Answer `{picked, color: [r, g, b], changed}`; one
    history item when changed. The colour button itself (`_colorpick_color_set`) needs no action: `params_set` with
    `color[0..2]` (or `frame_color[0..2]`) is one history item.
  - `watermark: list_files` → `{files: [ {file, label, svg, folder} ], current, found, config_folder}`:
    `_refresh_watermarks`/`_load_watermarks`: the `.svg` and `.png` files of darktable's `watermarks` folder, then of
    the configuration folder's (`folder` "data" / "config"), each folder sorted; `label` is desktop's "name (ext)";
    `svg` false greys out text, font and colour (`_text_color_font_set_sensitive`). `filename`, `text` and `font`
    are char arrays set with `param_set`/`params_set`.
  - `watermark: list_fonts` → `{families: [ {family, faces: [ {face, font} ]} ], config, default_config_fonts}`:
    pango's families and faces as GTK's font chooser lists them, without families fontconfig cannot draw English
    with; `font` is the face's description with size 10, as `gtk_font_chooser_get_font` gives it. On Android the
    bridge writes a fontconfig configuration before `dt_init` (`<cachedir>/fontconfig/fonts.conf`: the APK's
    `share/fonts` with DejaVu Sans, `/system/fonts`, `/product/fonts`); `config` names it (null on Linux) and
    `default_config_fonts` is how many fonts fontconfig's built-in configuration found (null on Linux).
  - Brief P6f: `satcurvergb: pick {point | area}` → `{picked, saturation, saturation_min, saturation_max, gamut_lut}`:
    satcurvergb.c `color_picker_apply`: the picked mean, min and max of the module's input (working RGB) through
    `pixel_s_in_norm` (copied verbatim into `engine/src/p6f_actions.c`) with the module's formula, the gamut LUT of the
    module's piece in the bridge's pipe (a LUT of ones when it has none, as `_get_gamut_lut_for_picker`) and the
    working profile. Writes nothing (desktop only marks the values on the graph). `gamut_lut` says whether the pipe's
    LUT was used. The curves of the P6f graph editors (base curve, saturation curve, lowlight, raw denoise, denoise
    (profiled)) need no action: they are parameter arrays written with `params_set` (test C47).
  - Brief P6g (`engine/src/p6g_actions.c`, tests C48 against darktable's own functions compiled from the source,
    C49 through the API with darktable-cli parity). Each writes one history item; a module that is off is switched on
    in the same item (brief P6h, below).
    - `levels: auto` → `{values, histogram_pixels, histogram_bins, changed}`: the histogram the pipe collects for the
      module (`_histogram_collect` of pixelpipe_hb.c, copied, with the bins `commit_params` asks for: 256) on its input
      in the bridge's preview pipe, then `dt_iop_levels_compute_levels_manual` (copied). Refused in automatic mode.
    - `basicadj: auto {area? | point?}` → `{values, changed}`: process()'s `_auto_exposure` (copied with its helpers)
      on the module's input; with an area, desktop's region tool's box (`dtb__area_to_input`, as rgb levels).
    - `colorharmonizer: analyze` → `{values, rule, anchor_hue, histogram_total, changed}`: `_update_histogram`'s
      chroma-weighted hue histogram of the module's input, `_auto_detect_harmony` (copied, with the RYB tables of
      `_build_hue_luts`). "import" (set from vectorscope) is not built: it reads desktop's vectorscope guide.
    - `colorbalance: pick {which, area | point, patches?}` → `{picked, values, patches, changed}`: color_picker_apply
      (the `apply_*` functions copied); the patches desktop keeps in its panel come in and go out, the app keeps them
      per instance.
    - `spektrafilm: pick {which: boost | scale, area | point}` → `{picked, values, target_lightness,
      reached_lightness, changed}`: color_picker_apply's solvers (copied, 30 lines) on the film simulation the module
      built for its piece of the bridge's pipe (`d->sim`, behind its parameters and lock), not a copy of `_ensure_sim`.
      `DTB_E_STATE` when there is no simulation (no data pack).
    - `graduatednd: get_line` → `{line}`, `set_line {line, whole?}` → `{values, line, solved, changed}`: desktop's
      `_set_points_from_grad` and `_set_grad_from_points` (copied) on the bridge's preview pipe; `whole` keeps the
      rotation as `button_released` does after dragging the whole line.
  - Brief P6h (`engine/src/p6h_actions.c`; tests C50 to C54).
    - Every module action is one undo step and, for its module, one history item (`dtb__action_group_begin/_end`
      around `dtb_module_action`: an internal history group unless the app has one open): an auto, analyze or picker
      that switches its module on writes one item, as desktop's single `dt_dev_add_history_item(..., TRUE)`; a failed
      action leaves nothing behind (C50).
    - `channelmixerrgb: checker_list` → `{charts: [{name, patches}], chart, optimization, safety}` (darktable's charts
      and desktop's preferences); `checker_box {chart?, box?, safety?}` → `{chart, box, stored, patches}` (the box: the
      four corners top left, top right, bottom right, bottom left as fractions of the picture, from the arguments, the
      parameters' `checker_box` or desktop's first box; `patches`: each patch's sampling square through desktop's
      homography); `checker_calibrate {chart?, box?, optimization?, safety?}` → `{chart, box, report, profile: {ready,
      x, y, mix[9]}}` (desktop's "recompute": the box kept in the parameters, one item when it changed, the module on;
      `_extract_color_checker` on the module's input); `checker_validate {..}` → `{chart, box, report}`
      (`_validate_color_checker` on the module's output); `checker_accept {profile}` → `{temperature}` (desktop's
      "accept", `_commit_profile_callback`'s parameter part, one item). `report` is desktop's label text (Pango
      markup). The file compiles iop/channelmixerrgb.c and chart/common.c itself (as perspective.c does with ashift.c)
      and calls desktop's functions; C53 compares with desktop's own process() run with its "calibrate"/"validate"
      interface data.
    - `negadoctor: pick {which, area | point}` → `{picked, values}`: which is `film_material`, `D_max`, `offset`,
      `shadows`, `illuminant`, `black` or `exposure` (desktop's seven pickers); `apply_auto_*` copied; one item (C52,
      C53).
    - `graduatednd: set_line` with both ends new is desktop's right-button drag (a new line); the app's gesture is a
      long press, then a drag.
  - Brief P9c (`engine/src/p9c_actions.c`, `p6f_actions.c`, `p6g_actions.c`; test C61, contract
    `graphHistogramsAndToneEqualizerAuto`): what desktop's graphs draw behind their curves and the tone equalizer's two
    quad buttons. The histograms run the module on its input in the bridge's preview pipe (`dtb__module_input`, as the
    P6g auto actions) and write nothing; a module that is off has none (`DTB_E_ARG`, desktop draws none either).
    - `toneequal: mask_histogram` → `{bins: 256, low_ev: -8, high_ev: 0, counts[256], max, first_decile,
      last_decile, average, pixels}`: toneequal.c `compute_luminance_mask` (the luminance estimator, the boosts and the
      guided filter of the module's parameters, on its input: the mask desktop caches from its preview pipe) and
      `compute_log_histogram_and_stats` (both copied verbatim): 256 bins over -8..0 EV, `first_decile` and
      `last_decile` are the 5 % and 95 % points of the extended [-10, +6] EV histogram, `average` their middle.
      Desktop draws `counts[k] / max * 0.96` filled from the bottom and a warning when `last_decile > -0.1` or
      `first_decile < -7.9`.
    - `toneequal: auto {which: exposure | contrast}` → `{values: {exposure_boost | contrast_boost}, histogram_before,
      switched_on, changed}`: `auto_adjust_exposure_boost` / `auto_adjust_contrast_boost` (adapted: the parameters
      read through introspection) on that histogram, one history item. On a module that is off, as desktop: switched
      on, nothing else (`switched_on: true`).
    - `satcurvergb: histogram` → `{bins: 256, counts[256], log_max, pixels}`: `_update_sat_histogram` (process()'s
      matrices, `pixel_s_in_norm`, the piece's gamut LUT); desktop draws `log1p(count) / log_max`.
    - `colorzones: histogram` → `{bins, colorspace: "LCh", counts[4][bins], max[4], pixels}`: the histogram the pipe
      collects for the module (`_histogram_collect`, LCh, 256 bins); desktop draws the channel of "select by" (0 L,
      1 C, 2 h) in log scale.
  - Brief P6i (`engine/src/p6i_liquify.c`; tests C55, C56, C57): liquify's nodes. Points are `[x, y]` fractions of
    the processed picture on the bridge's full pipe (`"space": "processed"`, default) or pixels of the full image, the
    space the parameters keep (`"space": "image"`); the mapping is desktop's (`get_point_scale`: every module but
    liquify, back; `gui_post_expose`: forward). The file compiles iop/liquify.c (as perspective.c does with ashift.c) and
    calls its node functions (`node_alloc`, `alloc_*_to`, `node_delete`, `path_delete`, `smooth_paths_linsys`,
    `mix_warps`, `find_nearest_on_*_t`, `casteljau`, `_distort_paths_locked`); the parameter code of its mouse
    callbacks is copied (marked). Every writing action is desktop's `sync_pipe(TRUE)`: `smooth_paths_linsys`, then one
    history item (the module switched on). C56 drives desktop's own callbacks through the same gestures.
    - `liquify: nodes {space?}` → `{space, warps, count, max: 100, label: "warps | nodes", image_size: [w, h], nodes:
      [{index, kind: move | line | curve, prev, next, node_type: cusp | smooth | symmetrical | autosmooth, warp_type:
      linear | radial_grow | radial_shrink, center, radius, strength, ctrl1?, ctrl2? (curve nodes), control1,
      control2, radius_px, strength_px}]}`: the parameters smoothed as desktop draws them; `radius` and `strength` are
      the handles' points; `control1`/`control2` the two feathering handles (fractions of the radius).
    - `add_point {point, radius?, strength?, space?}` → the answer of `nodes` with `index`: desktop's point tool (a
      press at `point`, the strength handle dragged to `strength`); without `radius`/`strength`: 0.09 of the image's
      shorter side and 1.5 times that to the right (desktop's stamp at the "fit" view).
    - `add_path {kind: line | curve, points: [[x, y], ...] (two or more), radius?, strength?, space?}`: desktop's line
      and curve tools (a click per node, the right click that ends the path); the first node's radius and strength
      vector go to every node (button_released); curve nodes are autosmooth.
    - `move {index, handle: center | radius | strength | ctrl1 | ctrl2 | hardness1 | hardness2, to, space?}`: one
      finished drag (mouse_moved's drag, copied). A centre drag moves its handles and the neighbouring control points.
    - `warp_type {index, type?}` (a path's first node only; without `type` desktop's ctrl+click cycle), `node_type
      {index, type?}` (curve nodes; ctrl+click cycle), `segment {index}` (ctrl+alt+click: the segment ending at the
      node, line <-> curve), `add_node {index, at, space?}` (ctrl+click on the segment ending at the node; desktop
      writes no history item for a node added to a line, the bridge does), `delete {index, path?}` (right click on a
      node, or on a path: the whole path).
    - Refusals (`ARG`: no such node, a handle or type the node does not have; `RANGE`: past 100 nodes) write nothing.
  *Why module actions and not an unchecked `param_set` (P2j question 1):* the out-of-range values are fixed values one
  desktop callback writes, not a range; an action writes exactly those values and nothing else, while a flag on
  `param_set` would open every field to any value and remove the range check that protects the XMP.

### 5.5 Threads and CPUs (P2g section 5)
No signature changes. Behaviour:
- `dtb_set_thread_cpus(ids, n)`: the CPUs are checked against what the process may use **at the time of the call**
  (`sched_getaffinity` of the process's main thread, which the bridge never pins), not the start-up set. The set
  applied is `requested ∩ allowed`; `ARG` only when that is empty. `engine_info.thread_cpus` lists what was applied.
- `dtb_set_thread_cpus(NULL, 0)` restores the process's allowed set at the time of the call.
- `engine_info` gains `"cpus_allowed": [ cpu, ... ]` (the process's allowed set now) and `"cpus_configured": n`.
- The process's allowed set is its cpuset (`/proc/self/cpuset` with `/dev/cpuset/<group>/cpus` on Android, or the
  cgroup v2 `cpuset.cpus.effective`) intersected with the main thread's mask; the main thread's mask alone when the
  cgroup files cannot be read.
- Thread count when the process starts with few CPUs allowed: `dtb_init` sets `KMP_AFFINITY=disabled` (unless the
  caller set it) before darktable starts OpenMP, so that LLVM's libomp (Android) counts the online CPUs, not the
  start-up affinity mask; effective only if the OpenMP runtime has not started yet in the process. GCC's libgomp
  (Linux) does not read the variable: there `threads_max` is the mask the process had when the library loaded
  (measured: 1 under `taskset -c 0`). Not verified on a phone started in the background (P1b report).

### 5.6 Per-module times of the last render (E2)
`int dtb_render_times(char **json)` →
```
{ "pipe": "full" | "preview" | null,   // the pipe of the last render (null: none yet in this session)
  "total_ms": number,                  // wall time of that render call
  "modules": [ { "op": s, "priority": n, "instance_name": s, "ms": number, "cpu_ms": number, "tiles": n } ] }
```
Renders counted: `render_preview` ("preview") and `render_region` ("full"); `export` and `image_info` are not.
`modules` in pipeline order, only the modules that ran in that render (modules whose output came from the cache are
not listed); `ms` is wall time of the module's processing (all tiles), `cpu_ms` the process CPU time over the same
span. Blending is not included. Needs an open image. Kotlin: `renderTimes(): RenderTimes`; the app's timings page
reads it instead of darktable's log.

### 5.7 Kotlin
`DarktableEngine` gains, with the same meaning and errors: `presets(op, priority): List<Preset>`,
`presetApply(op, priority, name)`, `presetStore(op, priority, name, description, overwrite = false)`,
`presetRename(op, name, newName)`, `presetDelete(op, name)`, `presetImport(path, overwrite = false): PresetRef`,
`presetExport(op, name, dir): String`, `styles(): List<Style>`, `styleApply(name, mode: StyleMode? = null)`
(`StyleMode.APPEND`, `OVERWRITE`), `stylesImport(paths, overwrite = false): StyleImport`, `styleDelete(name)`,
`styleCreate(name, description, items: List<Int>? = null, overwrite = false)`, `renderTimes(): RenderTimes`.


## 6. P1b part 2: exact calls (20 Nov 2026)

Brief `docs/briefs/P1b2-engine-masks-pickers.md`. Same conventions as section 5: [M] = changes the edit (refused with
`READ_ONLY` in a read-only session, one undo step unless said otherwise). Every call exists in C (`dtbridge.h`), in
Kotlin (`DarktableEngine`, the JNI implementation and `FakeEngine`) and in the contract suite, once built; the state of
each is in the running log and the report (`docs/experiments/P1b2-engine-masks-pickers*.md`).

**Coordinates.** Unless a call says otherwise, positions on the picture are **normalised processed-image
coordinates**: `[0,0]` is the top-left corner and `[1,1]` the bottom-right corner of the picture `render_preview`
shows (the image after crop and every distortion, at any scale). *Original-image* coordinates are normalised to the
pipeline's input (the full decoded image darktable's modules start from, the space darktable's drawn forms are
stored in). `coords_transform` converts between the two.

### 6.1 Render options (deliverables 1, 8)

```
int dtb_render_size_ex(float scale, const char *options_json, int *width, int *height);
int dtb_render_preview_ex(int max_size, const char *options_json, uint8_t **rgba8_out, int *width, int *height);
int dtb_render_region_ex(int x, int y, int w, int h, float scale, const char *options_json, uint8_t *rgba8_out);
```
`options_json` (NULL or `{}` = the plain call, which stays as it is):
```
{ "bypass": [ { "op": s, "priority": n }, ... ],   // instances left out of this render only
  "show_mask": { "op": s, "priority": n } | null } // desktop's "show mask" overlay for this instance (6.8)
```
- **bypass**: the instances are processed as if switched off, **for this call only**: no history item, no undo
  state, no change to `modules()`, `history()`, `undo_state()` or the XMP `xmp_write` produces; the next call without
  the option renders the edit as before. An instance that is already off is accepted (no effect). `NOT_FOUND`: no such
  instance; `ARG`: a module without an on/off switch (`can_switch` false: the pipe cannot run without it). Sizes and
  regions are those of the picture without the instance: `render_size_ex(1, {"bypass":[crop]})` is crop's input size,
  and `render_region_ex` regions are pixels of that picture. The picture equals the one rendered with the instance
  switched off (engine test).
- The pipelines' caches are shared: a bypass render after a plain one re-runs only the modules from the bypassed one
  on, and the plain render after it reuses its own cache lines.
- Kotlin: overloads `renderSize(scale, options: RenderOptions)`, `renderPreview(maxSize, options)`,
  `renderRegion(x, y, w, h, scale, options)` next to the plain ones (wrappers that override the plain calls keep
  working); `RenderOptions(bypass: List<InstanceRef> = emptyList(), showMask: InstanceRef? = null)`,
  `RenderOptions.bypass(op, priority)`, `RenderOptions.NONE`, `InstanceRef(op, priority)`.
- The crop tool's uncropped picture is `render_size_ex(1, bypass crop)` + `render_preview_ex(…, bypass crop)`, and its
  sharp region when zoomed in `render_region_ex(…, bypass crop)` (P3a limits 1 to 3).

### 6.2 Undo and redo keep the XMP's hashes (deliverable 3)

No signature change. `dtb_undo`/`dtb_redo` restore the whole-history state **and** the image's history hash row
(`basic_hash`, `auto_hash`, `current_hash`, `main.history_hash`) as it was at that state. The change timestamp is
**not moved** by undo or redo and not cleared: desktop's undo (`libs/history.c` `_pop_undo`) writes the history but
does not call `dt_image_cache_set_change_timestamp` (only adding a history item does, `develop.c`
`dt_dev_add_history_item`), so the XMP keeps the time of the last real change. Contract: after an undo back to a
state, the XMP written equals the XMP written at that state byte for byte, except `darktable:change_timestamp`, which
is the time of the latest change (equal too when nothing was changed in between, for example a redo after an undo).
The `darktable|changed` tag (written to the XMP's tag lists) is also restored as it was at that state: desktop keeps
it once set, the bridge does not, so that an undo back to the opened state gives the opened XMP again (apart from
the timestamp). Engine test C18.

### 6.3 Colour pickers (deliverable 4)

```
int dtb_color_pick(const char *op, int priority, const char *request_json, char **json);
```
As desktop's module picker (`dt_iop_color_picker`, statistics by `common/color_picker.c`
`dt_color_picker_helper` on the module's input and output buffers, before blending, `pixelpipe_hb.c`
`_pixelpipe_picker`), on the **preview** pipe as desktop (the whole picture, from the downscaled input), or the full
pipe on request. `op` NULL = the picture the pipe puts out (desktop's global colour picker, before the 8-bit
conversion).
```
request: { "area": [x0, y0, x1, y1] } | { "point": [x, y] }  // normalised processed-image coordinates
         + "denoise": bool          // default false; desktop's pickers with DT_COLOR_PICKER_DENOISE set it
         + "pipe": "preview" | "full"   // default "preview"
         + "bypass": [ {op, priority} ] // as 6.1
result:  { "pipe": s,
           "input":  { "colorspace": s, "mean": [4 numbers], "min": [4], "max": [4], "box": [x0, y0, x1, y1] } | null,
           "output": { ... } | null }   // null: the area is outside that buffer (desktop: no sample)
```
P4c (25 Nov 2026): a module pick also has `"work"`: the pipe's working profile (`dt_ioppr_get_pipe_work_profile_info`)
and what rgb curve's `picker_scale` makes of each RGB side, by darktable's own functions:
```
"work": null (global picker) | { "type": n, "filename": s, "nonlinear": bool,
          "luminance_coeffs": [3],                       // matrix_in's luminance row
          "input" | "output": null (not RGB) | {
            "luminance": [mean, min, max],               // dt_ioppr_get_rgb_matrix_luminance
            "grey_luminance": [mean, min, max],          // that through dt_ioppr_compensate_middle_grey
            "grey": [[r, g, b] (mean), [..] (min), [..] (max)] } }   // each channel through it
```
`colorspace` is the space of the numbers: the module's picker space as desktop sets it (`dt_color_picker_new` /
`_with_cst` in the module's `gui_init`: `"none"` = the buffer's own space, else `"raw"`, `"rgb"`, `"lab"`, `"lch"`,
`"hsl"`, `"jzczhz"`); the bridge keeps that table per module. `box` is the sampled rectangle in pixels of that buffer
(desktop's `dt_color_picker_box`). The fourth value of each vector is what desktop's helper returns there. `ARG`: bad
area (empty, outside 0..1), a module that is switched off (desktop's pickers only pick on modules that are on).
The module is forced to run once for the pick (its piece hash changed for that render, as for a bypass), on the
preview pipe at scale 1 (desktop's preview pipe renders the whole downscaled picture at scale 1); with `"pipe":
"full"` the full pipe renders the area's bounding box with a 64 px margin at scale 1. The plain renders before and
after are unaffected. The box mapping and the statistics are desktop's own functions:
`dt_color_picker_backtransform_box` (the area to a sample in the pipe's input), `dt_color_picker_box` (to the
module's input and output buffers) and `dt_color_picker_helper`; they read the global develop object's preview pipe,
which the bridge points at its own pipe for the call. Tiles of a tiled module are merged (mean weighted by pixels,
min of mins, max of maxes). Kotlin: `colorPick(op: String?, priority: Int, request: PickRequest): PickResult`
(`PickRequest.area(x0, y0, x1, y1)`, `PickRequest.point(x, y)`, `PickStats`).

**Module actions that use a picked area** (`dtb_module_action`, desktop's picker buttons; each [M]). Arguments take
`area` (or `point`) as in `dtb_color_pick`; the module's own picker runs on the preview pipe (the module must be on),
then the module's own `color_picker_apply` arithmetic is applied as desktop does it. Each returns
`{ "picked": { "input": ..., "output": ... }, ... }` plus the fields named below. `ARG` when the area gives no
sample in the module's input.
| op | action | what desktop's button does | built |
|---|---|---|---|
| `temperature` | `wb_from_area {area}` | coefficients from the input mean (green normalised, each 0..8), mode "from image area" (`temperature.c` `color_picker_apply`); → `coefficients: [4]` | yes |
| `exposure` | `spot {area, mode: "correction" (default) \| "measure", lightness?}` | `exposure.c` `_auto_set_exposure`: "measure" returns the area's lightness after exposure (and stores it as the target in `darkroom/modules/exposure/lightness`, as desktop); "correction" sets exposure so the area's lightness becomes `lightness` (default: that stored target, 50 %), black kept under white; manual mode only (`ARG` in deflicker mode); → `input_lightness`, `lightness`, `exposure` | yes |
| `rgblevels` | `pick {which: "black" \| "grey" \| "white", area, channel?: 0..2}` | `rgblevels.c` `color_picker_apply` on the input mean's first value; a history item only when a level moved; → `levels: [3]`, `changed` | yes |
| `rgbcurve` | `set_nodes_from_area {area, channel?: 0..2, offset?: "flat" \| "upper" \| "lower"}` | `rgbcurve.c` "set values" picker: the channel's curve reset, nodes at min, mean, max (luminance in linked mode, middle grey compensation), offset as desktop's ctrl / shift; → `nodes: [[x, y]]` | yes |
| `channelmixerrgb` | `illuminant_from_area {area, use_mixing?}` | the CAT tab's "from image area": `channelmixerrgb.c` `_auto_set_illuminant`, "correction" mode with a neutral target: illuminant custom, x, y so the area becomes grey, temperature from x, y (`_check_if_close_to_daylight`'s CCT); `use_mixing` default desktop's remembered toggle (on); → `x`, `y`, `temperature`, `illuminant` | yes |
| `channelmixerrgb` | `spot {area, mode: "correction", target?: {lightness, chroma, hue}, use_mixing?}` | area mapping, "correction" mode, target default desktop's remembered one (50, 0, 0); **"measure" mode not built** (`ARG`): it needs `_get_corrected_illuminant_xy`, which reads the white balance through the interface | correction only |
| `tonecurve`, `rgbcurve` | the read-only marks desktop draws on the curve | `color_picker_apply` (drawing only) | not built: `dtb_color_pick` gives the same numbers |

### 6.4 Histogram (deliverable 4)

```
int dtb_histogram(const char *request_json, char **json);
```
`request: { "max_size": n (default 1024), "bypass": [...] }`. Desktop's histogram module (`libs/histogram.c`,
waveform and vectorscope not included): computed on the preview pipe's output, RGB, in the histogram profile
(the export profile here, as every render of the bridge), 256 bins per channel, values clipped to [0, 1].
```
{ "bins": 256, "channels": ["red", "green", "blue"], "counts": [[...256], [...], [...]], "max": n,
  "pixels": n, "width": n, "height": n }
```
Desktop draws it in linear or logarithmic height (`plugins/darkroom/histogram/histogram`: "linear" draws
`count / max`, "logarithmic" draws `log(1 + count) / log(1 + max)`): the app scales; the bridge returns counts.
Kotlin: `histogram(maxSize = 1024, options = RenderOptions.NONE): Histogram`.

### 6.5 Coordinates (deliverable 5)

```
int dtb_coords_transform(const char *request_json, char **json);
```
```
request: { "direction": "to_processed" | "to_original",
           "points": [ [x, y], ... ],          // normalised, see the section head
           "bypass": [ {op, priority} ] }      // optional, as 6.1 (for example the crop tool's picture without crop)
result:  { "points": [ [x, y], ... ],          // same order; null for a point a module cannot map
           "original": { "width", "height" },  // the pipeline's input size (pixels of the full decoded image)
           "processed": { "width", "height" } } // render_size(1) with the same bypass
```
Through every switched-on module that moves pixels (lens correction, rotate and perspective, crop, orientation,
framing, liquify, ...), as `dt_dev_distort_transform_plus` / `dt_dev_distort_backtransform_plus` (develop.c) over the
bridge's full pipe with `DT_DEV_TRANSFORM_DIR_ALL`. Points outside the picture are mapped too (they can lie outside
0..1). Kotlin: `coordsTransform(direction: CoordsDirection, points: List<Pair<Double, Double>>, options = RenderOptions.NONE): CoordsResult`.

### 6.6 Blending (deliverable 6)

```
int dtb_blend_get(const char *op, int priority, char **json);
int dtb_blend_set(const char *op, int priority, const char *values_json);   // [M]
```
`blend_get` →
```
{ "supported": bool,                       // the module supports blending (desktop shows the blending section)
  "masks": "off" | "uniform" | "drawn" | "parametric" | "drawn_parametric" | "raster" | "flexi",
                                           // mask_mode as desktop's mode buttons set it: off = DISABLED,
                                           // uniform = ENABLED, drawn = ENABLED|MASK, parametric = ENABLED|CONDITIONAL,
                                           // drawn_parametric = ENABLED|MASK|CONDITIONAL, raster = ENABLED|RASTER,
                                           // flexi = ENABLED|FLEXI (desktop's "drawn & parametric" since masks v7)
  "mask_mode_flags": [ "enabled", "drawn", "parametric", "raster", "flexi" ],  // the raw flags, as named values
  "colorspace": "default" | "raw" | "lab" | "rgb_display" | "rgb_scene",       // blend_cst; "default" = the module's
  "mode": s,                               // blend mode: "normal", "average", "difference", "lighten", ... (enum names
                                           // without DEVELOP_BLEND_, lower case); obsolete modes as stored
  "reverse": bool,                         // DEVELOP_BLEND_REVERSE
  "parameter": number,                     // blend fulcrum (EV), scene-referred modes
  "opacity": number,                       // 0..100
  "combine": { "invert": bool, "mode": "exclusive" | "inclusive" },   // mask_combine
  "feathering_radius": number, "feathering_guide": "input_before_blur" | "output_before_blur"
                                           | "input_after_blur" | "output_after_blur",
  "blur_radius": number, "contrast": number, "brightness": number, "details": number,
  "parametric": { "<channel>": { "active": bool, "invert": bool, "range": [a, b, c, d], "boost": number }, ... },
                                           // channels of the blend colour space as desktop names them:
                                           // lab: L_in, a_in, b_in, C_in, h_in and _out; rgb: g_in, R_in, G_in, B_in,
                                           // Jz_in, Cz_in, hz_in (scene) or H_in, S_in, l_in (display), and _out
  "raster": { "op": s, "priority": n, "invert": bool } | null,
  "mask_id": n | null,                     // the group of drawn forms (6.7), null = none
  "mask_lock": bool }
```
`blend_set(op, priority, {path: value, ...})`: the same names as paths (`opacity`, `masks`, `combine.invert`,
`parametric.L_in.range`, ...); all values checked first, nothing changes if one is refused: `TYPE`, `RANGE` (desktop's
slider limits: opacity 0..100, feathering 0..250, blur 0..100, contrast and brightness -1..1, details -1..1, the
parametric range points 0..1 or the channel's own range and in order a <= b <= c <= d), `ARG` (a module without
blending, a blend mode or colour space desktop does not offer for the module, a raster source that writes no raster
mask). As on desktop, changing `colorspace` resets the parametric channels to the defaults of the new space
(`dt_develop_blend_init_blendif`). History: one item per call, merged with following `blend_set` / `param_set` calls on
the same instance until `history_seal` (as `param_set`), so a slider drag is one item.
Kotlin: `blendGet(op, priority): Blend`, `blendSet(op, priority, values: Map<String, JsonElement>)`.

### 6.7 Drawn masks (deliverable 7)

At the pinned commit a module's mask is a **flexi mask** (upstream `dev-doc/masks_data_model.md`): a tree of groups.
A group is a `DT_MASKS_GROUP` form whose first point is a *marker* holding the group's settings (operator, inversion,
bypass, opacity, name); its other points are *members* (a shape or a nested group) with their own opacity, inversion
and "disabled". A group folds its members in order with its operator: `maximum` (default), `screen`, `minimum`,
`product`, `sum`, `difference`, `exclusion`. Classic masks of older edits are converted when an edit is loaded (by
darktable). So the "combine mode" of the brief is the operator of the group a form is in, set with
`dtb_mask_group_set`; inversion and opacity belong to the member. Forms are darktable's `dt_masks_form_t` in the
session (`dev->forms`), written to the XMP with the history (`masks_history`).

JSON of one form (`dtb_masks`):
```
{ "id": n, "type": "circle" | "ellipse" | "gradient" | "path" | "brush" | "group" | "parametric" | "raster"
          | "object" | "clone" | "unknown",
  "name": s, "version": n,       // darktable's masks version of the form (7)
  "geometry": {...},             // normalised original-image coordinates (the pipe's input):
     circle:   { "center": [x, y], "radius": r, "border": b }
     ellipse:  { "center": [x, y], "radius": [a, b], "rotation": deg, "border": b, "proportional": bool }
     gradient: { "anchor": [x, y], "rotation": deg, "compression": c, "steepness": s, "curvature": k,
                 "state": "linear" | "sigmoidal" }
     path:     { "points": [ { "corner": [x, y], "ctrl1": [x, y], "ctrl2": [x, y], "border": [b1, b2] } ] }  (closed)
     brush:    { "points": [ { "corner", "ctrl1", "ctrl2", "border": [b1, b2], "density": d, "hardness": h } ] }
     group:    { "flexi": bool,
                 // flexi only: the marker's settings
                 "operator": s, "invert": bool, "bypass": bool, "opacity": o, "group_name": s,
                 "members": [ { "id": n, "inverse": bool, "opacity": o, "disabled": bool,
                                "combine": "union" | ... }  // "combine" only in a classic (non-flexi) group
                            ] }
     other types: {}
  "used_by": [ { "op": s, "priority": n, "root": bool } ] }   // instances whose mask holds it; root: it is the mask
```
An instance's mask group is `blend_get(...).mask_id`.

| C | meaning |
|---|---|
| `int dtb_masks(char **json)` | `[ form, ... ]`, every form of the session in darktable's order. |
| `int dtb_mask_create(const char *type, const char *geometry_json, const char *name, char **json)` [M] | A new form (`circle`, `ellipse`, `gradient`, `path`, `brush`) used by no instance; → `{ "id": n }`. `name` NULL or empty: darktable's automatic name (`dt_masks_assign_unique_name`). Geometry as above; missing sizes take desktop's remembered values (`plugins/darkroom/masks/<shape>/...`). A path needs 3 points, a brush 2; a point without `ctrl1`/`ctrl2` gets them as `path.c` / `brush.c` `_*_init_ctrl_points` computes them. A brush may instead be `{ "stroke": [ [x, y], ... ], "size"?, "hardness"?, "density"? }`: samples as from a finger, simplified and given control points exactly as desktop's brush tool does on button release (`brush.c`: Ramer-Douglas-Peucker with desktop's `brush_smoothing` epsilon, then `_brush_init_ctrl_points`; no pressure). Recorded as one history item of darktable's "mask manager", as desktop's mask manager does. |
| `int dtb_mask_update(int id, const char *geometry_json)` [M] | New geometry, same rules (same type). |
| `int dtb_mask_rename(int id, const char *name)` [M] | |
| `int dtb_mask_delete(int id)` [M] | Removes the form and its member points from every group. `ARG` for a form that is an instance's whole mask. |
| `int dtb_mask_attach(const char *op, int priority, int id, const char *options_json)` [M] | The form (or a group) becomes a member of the instance's mask, as desktop's panel adds a new shape (`dt_masks_group_insert_point`: the instance's flexi group is created with its marker when it has none) and the mask is switched on as flexi (`mask_mode` ENABLED \| FLEXI, `_blendop_mask_enable`). `options`: `{ "inverse": bool, "opacity": 0..1, "disabled": bool }` (defaults: not inverted, opaque, enabled). A form may be in several instances' masks. `ARG`: a module without drawn masks (no blending, or `IOP_FLAGS_NO_MASKS`), already a member, a group into itself. |
| `int dtb_mask_detach(const char *op, int priority, int id)` [M] | Removes the member from the instance's mask group (the form stays). |
| `int dtb_mask_member_set(const char *op, int priority, int id, const char *options_json)` [M] | The member's `inverse`, `opacity`, `disabled`. |
| `int dtb_mask_group_create(const char *member_ids_json, const char *name, char **json)` [M] | A flexi group of existing forms (`[id, ...]`, each an opaque member), → `{ "id" }`; attach it like a form. |
| `int dtb_mask_group_set(int id, const char *options_json)` [M] | A flexi group's marker: `{ "operator", "invert", "bypass", "opacity": 0..1, "name" }`. |
Errors: `NOT_FOUND` (form or instance), `ARG`, `TYPE`, `RANGE` (positions -1..2, sizes as desktop's limits). Each
call is one history item: a masks history item (`dt_dev_add_masks_history_item_ext`) of the instance it concerns, of
the first instance whose mask holds the form (update, rename, delete, group settings), or of darktable's mask manager
for forms no instance uses. Undo and redo cover them. The S3 prototype `dtb_mask_add_circle` stays (it equals
`mask_create("circle")` + `mask_attach`). Not built: retouch's and liquify's own shapes (not in this package), raster
and parametric members (`masks` lists them, nothing creates them), moving a member inside a group.
Kotlin: `masks(): List<MaskForm>`, `maskCreate(type, geometry: JsonObject, name: String? = null): Int`, `maskUpdate`,
`maskRename`, `maskDelete`, `maskAttach(op, priority, id, MaskMember())`, `maskDetach`, `maskMemberSet`,
`maskGroupCreate(ids, name): Int`, `maskGroupSet(id, settings: JsonObject)`; `MaskForm`, `MaskUser`, `MaskMember`.

### 6.8 Mask display (deliverable 8)

`render_preview_ex` / `render_region_ex` with `"show_mask": {op, priority}`: the picture as desktop's darkroom shows
it with that instance's "display mask" button on (`DT_DEV_PIXELPIPE_DISPLAY_MASK`): the picture in grey and the mask
in yellow (`iop/gamma.c` `_mask_display`, mix as desktop's `darkroom/ui/develop_mask_mix`). For that render the
bridge gives blend.c what it asks for (the instance has the focus, the pipe is the develop object's full pipe) and
runs the pipe with gamma; nothing of the edit changes, and the next plain render is the one from before. Two
modules that the bridge's export-type pipe runs and desktop's darkroom pipe does not run that way drop the mask
channel (colorout, and colorin's blue-mapping path): while a mask is shown the bridge carries the channel through
every module after the shown one whose input and output windows coincide, as desktop's modules do with
`dt_iop_alpha_copy`. `ARG` when the instance's mask mode is off or uniform (desktop shows no mask then), or the
instance is off. The stand-in engine (`FakeEngine`) answers with its picture in grey (it draws no masks).

### 6.9 Mask tree, history groups, parametric elements (P3d stage 2a, 22 Nov 2026)

What desktop does at the pinned commit: a module's mask is always a flexi tree. Desktop's mask panel has no mode
buttons any more, only on/off (`blend_gui.c` `_blendop_mask_enable` sets ENABLED | FLEXI); "drawn & parametric"
(`DEVELOP_MASK_MASK_CONDITIONAL`) survives only as a name of legacy edits, which `masks/migrate_legacy.c`
`_migrate_drawn_and_parametric` converts into a tree whose parametric channels are **parametric elements**
(`DT_MASKS_PARAMETRIC` forms, `dt_masks_point_parametric_t`, one channel each, `blend_gui.c`
`_add_parametric_channel`). So the bridge adds parametric elements to the tree; `blend_set`'s classic `parametric.*`
paths stay as they are (6.6).

```
int dtb_history_group_begin(void);                                   // [M]
int dtb_history_group_end(int keep);
int dtb_mask_add(const char *op, int priority, const char *request_json, char **json);   // [M]
int dtb_mask_member_move(int group, int id, int to_group, int position);                 // [M]
int dtb_mask_member_remove(int group, int id);                                           // [M]
int dtb_mask_member_update(int group, int id, const char *options_json);                 // [M]
int dtb_mask_group_wrap(int group, const char *member_ids_json, const char *op, char **json);  // [M]
```

**One history item per shape.** `mask_add(op, priority, {type, geometry, name?, group?, member?})` creates the form
and adds it to the instance's mask (its own group, created as `mask_attach` does, or `group`, a flexi group in the
instance's tree, on top of it), as one masks history item of the instance → `{ "id" }`. `type` is `circle`,
`ellipse`, `gradient`, `path`, `brush` (geometry as 6.7) or `parametric`. `member`: `{inverse, opacity, disabled}`.
The mask is switched on as `mask_attach` does. Errors as 6.7; `ARG` for a `group` not in the instance's tree.

**History groups.** Smallest sound design for "a brush session of n strokes is one item": the bridge's own undo
already records one state per change (`dtb__change_begin`); `group_begin` makes only the first change inside the
group record it and seal, later changes neither record nor seal, so darktable's `_dev_add_history_item_ext` merges
the masks items of the same instance into its open item (it starts a new item only for another module or after a
seal). `history_seal` inside a group does nothing (the group's item stays open). `group_end(1)`: one undo step
(none if nothing changed); `group_end(0)` (cancel): back to the state the group started from, no item, nothing to
redo. Undo, redo, `history_goto` and `history_compress` end an open group, keeping it. `STATE`: a group already open
(begin) or none open (end). Changes of different instances inside one group stay separate items but one undo step.

**Tree editing** (each one history item: of the first instance whose mask holds `group`, else the mask manager's).
`group` and `to_group` are flexi groups (`ARG` otherwise: not a group, a classic or clone group); a module's own
group is `blend_get(...).mask_id`. Member lists are bottom first, as desktop folds them (6.7).
- `member_move(group, id, to_group, position)`: position 0 = bottom, -1 = top, of `to_group` after the member left
  `group` (may be the same group: a reorder). The member's settings go with it. `ARG`: a group into itself or into
  its own tree; already a member of `to_group`; deeper than desktop allows (`_may_move_into`: the depth of
  `to_group` plus the height of the member at most `DT_MASKS_NESTING_MAX`, or no deeper than before). `RANGE`:
  position. The same place: nothing happens, no item.
- `member_remove(group, id)`: from any group; the form stays in the session.
- `member_update(group, id, {inverse, opacity, disabled})`: in any group. For a member that is a group only
  `disabled` (`ARG` otherwise): desktop keeps a group's invert and opacity on its marker (`mask_group_set`); the
  reference stays neutral (`dt_masks_group_insert_point`).
- `group_wrap(group, [id, ...], op)`: "wrap in group" (one id) and "group together" (several), as desktop's
  `dt_masks_model_group_points`: a new flexi group (operator `op`, NULL = maximum; named "group #n" as
  `_new_nested_group`) in the place of the topmost of the members, which move into it in their order with their
  settings; the reference to it is neutral. `NOT_FOUND`: an id that is not a member of `group`; `ARG`: empty or
  repeated ids, unknown operator, nesting (`depth(group) + 1 + max(1, height) > DT_MASKS_NESTING_MAX`).

**Parametric elements.** Geometry for `mask_add` / `mask_update` (same rules, a channel fixed after creation):
`{ "channel": s, "in": [a, b, c, d], "out": [a, b, c, d], "boost": EV 0..18, "show_output": bool }`. Channels of
the instance's blend colour space, named as `blend_get` names them without `_in`: lab `L a b C h`, display RGB
`g R G B H S l`, scene RGB `g R G B Jz Cz hz`. A new element starts from the module's default blendif settings
with the polarity bits clear (as `_add_parametric_channel`). A range other than the whole `[0, 0, 1, 1]` makes its
channel take part (the active bit), the whole range takes it out. `boost` rescales the ranges as desktop's slider
does (`_param_boost_apply`); only for channels with a boost factor (`ARG` otherwise for a value other than 0).
Invert and opacity are the member's (`member_update`), as on desktop's element row. `dtb_masks` reads it back:
```
parametric: { "colorspace": s, "channel": s, "in": [4], "out": [4], "in_active": bool, "out_active": bool,
              "polarity": [in, out], "boost_supported": bool, "boost": EV, "show_output": bool,
              "whole_range": bool }   // whole_range: dt_masks_parametric_is_noop, desktop's warning badge
```
Kotlin: `historyGroupBegin()`, `historyGroupEnd(keep)`, `maskAdd(op, priority, type, geometry, name, group, member)`,
`maskMemberMove`, `maskMemberRemove`, `maskMemberUpdate`, `maskGroupWrap(group, ids, operator)`; JNI entry
`NativeBridge.p3d`. The stand-in engine keeps them as data (it merges a group's items of one instance as the bridge
does). Bridge test C26 (`engine/tests/dtb_test_p3d.c`).

### 6.10 Retouch shapes (P3m, 24 Nov 2026)

At the pinned commit retouch (`IOP_FLAGS_NO_MASKS`) has two groups: its own shapes (`blend_params->mask_id`, a
`DT_MASKS_GROUP | DT_MASKS_CLONE` group without a marker) and its blend mask (`dt_develop_blend_mask_group_id`, which
6.7 and 6.9 edit). A shape is a circle, ellipse, path or brush form with `DT_MASKS_CLONE` (clone, heal; `source` is
where the pixels come from, the position of the centre or of the first point) or `DT_MASKS_NON_CLONE` (blur, fill).
The module's `rt_forms[300]` hold one entry per shape; desktop keeps them in step in `gui_update`
(`rt_resynch_params`), which the bridge never calls, so every call below runs a copy of it (through the
introspection, entries moved as blocks) before recording the masks history item.

```c
int dtb_retouch(const char *op, int priority, char **json);
int dtb_retouch_add(const char *op, int priority, const char *request_json, char **json);
int dtb_retouch_shape_set(const char *op, int priority, int id, const char *request_json);
int dtb_retouch_shape_remove(const char *op, int priority, int id);
int dtb_retouch_select(const char *op, int priority, int id);
```

- `dtb_retouch` -> `{ "group", "count" (shapes in the group, every scale), "max": 300, "algorithm", "num_scales",
  "curr_scale", "merge_from_scale", "blur_type", "blur_radius", "fill_mode", "fill_color", "fill_brightness",
  "shapes": [ { "id", "index", "type", "name", "clone", "geometry" (6.7, plus "source"), "opacity", "scale",
  "algorithm", "blur_type", "blur_radius", "fill_mode", "fill_color", "fill_brightness" } ] }`. Names: algorithms
  `clone heal blur fill`, blur types `gaussian bilateral`, fill modes `erase color`.
- `dtb_retouch_add` `{ "type", "geometry", "source"?, "algorithm"?, "name"? }`: as `rt_add_shape` and
  `dt_masks_gui_form_save_creation`; the shape takes the module's algorithm (set first from `algorithm`), its blur or
  fill settings and `curr_scale`; one history item; the module switched on. `ARG`: clone or heal without a source, a
  gradient; `RANGE`: 300 shapes.
- `dtb_retouch_shape_set` `{ "geometry"?, "source"?, "opacity"? (clamped 0.05..1), "algorithm"? (clone <-> heal,
  blur <-> fill only, desktop's ctrl+click), "blur_type"?, "blur_radius"? (blur shapes), "fill_mode"?, "fill_color"?,
  "fill_brightness"? (fill shapes) }`: settings also become the module's (desktop's controls); with geometry, source
  or opacity one history item, settings alone merge as `dtb_param_set`.
- `dtb_retouch_shape_remove`: the shape deleted for good, an emptied group too (`dt_masks_form_remove`).
- `dtb_retouch_select`: `rt_shape_selection_changed` (the module takes the shape's algorithm and blur or fill
  settings); no item when nothing changes.
- 6.7 changes: `dtb_masks` flags retouch shapes and the shape group `"retouch": true` and gives `geometry.source` for
  clone forms; `dtb_mask_update` and `dtb_mask_delete` refuse retouch shapes (`ARG`, as `dtb_mask_attach` did).
- Wavelet settings are never written by these calls. JNI: codes 7..11 of the `p3d` entry point.
- `dtb_retouch_focus(op, priority, action, json)` (P4c, 25 Nov 2026): desktop's view while retouch is the focused
  module. `"begin"`: from then on every bridge render, render size, `dtb_image_info` size, coordinate transform and
  picker leaves out the modules desktop skips for the focused module (`imageop.c` `dt_iop_module_is_skipped`: after
  retouch in the pipe, `operation_tags()` meeting retouch's `operation_tags_filter()`, decoration and cropping: crop,
  borders, ...), as `"bypass"` does (6.1); the bridge's pipes are export pipes, for which darktable itself never
  skips. `"end"` gives the focus back; `"pause"` / `"resume"` show the edit as it is in between (renders for someone
  else, as 6.11); `"state"` changes nothing. No history item, allowed read-only; exports never see it; the focus ends
  with the session or when the instance is deleted. Result `{ "focused", "paused", "left_out": [ {op, priority} ],
  "frame": [[x, y] x 4] | null }`: the edit's picture's corners (top-left, top-right, bottom-right, bottom-left) in the
  whole picture, fractions (taken back to the original and forward with the left-out modules), null when nothing is
  left out. JNI: code 13 of the `p3d` entry point.

### 6.11 Rotate and perspective: structure, guides, fit (P3n, 25 Nov 2026)

At the pinned commit `iop/ashift.c` keeps line detection (LSD with edge and detail enhancement), outlier removal
(RANSAC), the fit (`nmsfit`), the automatic crop (`do_crop`, `crop_adjust`), the rectangle and drawn lines and desktop's
mouse handlers in static functions working on the module's interface data. `engine/src/perspective.c` compiles
`iop/ashift.c` itself, unmodified (as darktable's own generated `introspection_ashift.c` does), with every symbol hidden,
and calls desktop's functions: the structure and fit button handlers with desktop's ctrl/shift, `mouse_moved`,
`button_pressed`, `button_released`, `gui_focus`, `gui_changed`, `_event_process_after_preview_callback` and
`_get_points`. What the interface supplies is supplied by macros visible only to that file (widget states, the click's
button and modifiers, history items, log messages, the touch radius for `near_delta` and `DT_PIXEL_APPLY_DPI`, the
preview pipe). `g->buf` is filled by the same code as `process()`, run by a hook after ashift's process on the bridge's
preview pipe. Between "begin" and "end" the bridge's pipes give the piece the data `commit_params` gives a focused
module (no crop) and a changed hash: renders show the whole picture.

```c
int dtb_ashift(const char *op, int priority, const char *request_json, char **json);
```
- request `{ "action", "radius"? }`; actions `begin`, `end`, `state`, `structure` `{ "method": "lines_found" |
  "rectangle" | "drawn", "enhance"?: "none" | "edges" | "detail" | "both" }`, `fit` `{ "axis": "vertical" |
  "horizontal" | "both", "variant"?: "plain" | "rotation" | "shift" | "no_shear" }`, `pointer` `{ "event": "move" |
  "press" | "release", "x", "y", "button"?: 1 | 3, "shift"?: bool }`, `changed` `{ "what"?: "cropmode" }` (after a
  `dtb_param_set` on the module: `gui_changed`, merged into that item).
- result: `{ "focused", "enabled", "method", "structure": { "lines_found", "rectangle", "drawn" }, "fit_enabled",
  "vertical", "horizontal", "flipped", "handled", "size", "lines": [ { "p": [x1, y1, x2, y2], "kind", "color", "near" }
  ], "handles": [ { "p", "near" } ], "area": { "from", "select" } | null, "clip": [[x, y] x 4] | null, "crop": [cl, cr,
  ct, cb], "params": { "rotation", "lensshift_v", "lensshift_h", "shear", "cropmode", "saved_lines" }, "message" }`;
  positions are fractions of the rendered picture.
- One history item (undo step) per request that changes the edit, opened at the first item. `STATE` without "begin",
  `ARG` for another module or a bad request, `READ_ONLY` for anything but "state" on a read-only session.
- Desktop writes the shadow crop to the parameters when the focus leaves; the bridge writes it at the end of every
  request, so the module's parameters always equal the history.
- `pause` / `resume` (allowed read-only, no history): between them the pipes show the edit as it is (cropped); the app
  brackets LightPhotoLibrary's renders on the open photo with them (`DarkroomController.withPhotoSession`).
- Every answer carries `"rev"`, the revision of `lines` and `handles`; with `"known_rev"` equal to it in the request they
  come as null (unchanged), while `"near_lines"` and `"near_handles"` (indices) come every time. `JniEngine` keeps the
  last copy per instance and fills them in.
- Kotlin: `ashift(op, priority, request: JsonObject): PerspectiveState`; JNI code 12 of the `p3d` entry point.

## 7. P3g: export progress and cancel (23 Nov 2026)

`export` (2.8) reports nothing while it runs and cannot be stopped. Two calls add both; `export` itself is
unchanged (it is `export_ex` without a callback, and its output is the same byte for byte: test C27).

| C | Kotlin (`DarktableEngine`) | Meaning |
|---|---|---|
| `int dtb_export_ex(path, options_json, progress, user)` | `suspend fun export(path, options, onProgress: (ExportProgress) -> Unit)` | The export of 2.8 with progress. `progress(step, module, modules, fraction, user)` is called on the engine thread inside the export, in this order: `PREPARING` once (fraction 0); `PROCESSING` once per module of the export pipe as it starts (`module` = 1..`modules`, `modules` = the enabled modules of that pipe); `WRITING` once; `DONE` once (fraction 1) on success only. `fraction` never goes back. The callback returns quickly and calls nothing of the bridge but `export_cancel`. The file is written under a temporary name (`.<name>.dtb-part-<pid>.<ext>`) in the target folder and renamed to `path` only on success: a cancelled or failed export leaves no file, and a file already at `path` stays as it was. |
| `void dtb_export_cancel(void)` | `fun exportCancel()` | From any thread (also from the callback). The export returns `CANCELLED`; the pipe stops after the module that is processing; nothing is written once the cancel arrived, also when it arrives after the last module. A cancel while no export runs has no effect: the next export starts uncancelled. |

`ExportProgress(step: ExportStep, module: Int, modules: Int, fraction: Double)`, `ExportStep` = `PREPARING`,
`PROCESSING`, `WRITING`, `DONE`.

**Where the progress comes from (no change to upstream).** darktable has no progress callback for one export:
desktop's export job reports only "image n of N" (`control/jobs/control_jobs.c`), and
`dt_imageio_export_with_flags` (`imageio/imageio.c`) keeps its pipe on its own stack. The bridge reaches into it at
two places that upstream already routes through replaceable function pointers:
- every module's pixel code runs through `module->process_plain` (`default_process`, `develop/imageop.c`), which
  each instance copies from its library's `so->process_plain` (`dt_iop_load_module_by_so`); the bridge has wrapped
  it since P1b for module times (`engine/src/times.c`). Before each module the wrapper now calls the export hook
  (`engine/src/output.c`), which counts the modules of the export pipe (`dt_pipe_is_export`) and, after a cancel,
  stops that pipe with `dt_dev_pixelpipe_set_shutdown(pipe, DT_DEV_PIXELPIPE_STOP_PIECE)` — the stopper a module
  itself uses (`dt_dev_piece_shutdown`), which `_module_pipe_stop` (`develop/pixelpipe_hb.c`) never ignores, unlike
  `STOP_NODES`/`STOP_DATA` late in the pipe;
- the format's `write_image`: the export is given a copy of the format module whose `write_image` is the bridge's;
  it reports `WRITING`, and refuses to write after a cancel.

So the processing part is real pipeline progress ("module n of N"), not an estimate. It counts modules, not time:
demosaic and the heavy modules take a larger share of the time than of the bar. Limits: a module processed by
OpenCL (`process_cl`) is not seen (the bridge runs on the CPU); an enabled module whose pixel code is not reached
through `process_plain` is not counted, and the bar then jumps from the last module seen to writing (C27 reports
modules seen against modules enabled). A cancel takes effect when the module processing at that moment ends.

Shares of the bar: preparing 0 to 5 %, modules 5 to 90 % (module n starting = 5 + 85·(n−1)/N), writing 90 %, done
100 %. The app adds a share per photo for a series and its own steps (sending, sharing) outside the engine.

Tests (C27, `engine/tests/dtb_test_p3g.c`): events in order and ending at 100 %; cancel while preparing, at the
first, middle and last module, while writing, and over an older file, from the callback; cancel from another
thread at 30 % and 60 % of the export's time; each leaves no file and no temporary file; an idle cancel does not
affect the next export; the export after the cancels equals the first byte for byte, `export` equals `export_ex`,
and the first export is compared with `darktable-cli` (run_tests.sh, as X1).

## 8. P3h: render a history position (snapshots, "before") (23 Nov 2026)

The clarification after P2a ("before" view) named a missing call: one that renders another history position
without touching the session. It is a render option, so preview, region and size all have it with the options they
already take (6.1: `bypass`, `show_mask`).

| C | Kotlin | Meaning |
|---|---|---|
| `"history_end": n` in `options_json` of `dtb_render_preview_ex`, `dtb_render_region_ex`, `dtb_render_size_ex` | `RenderOptions(historyEnd = n)`, `RenderOptions.at(n)` | The picture (and size) of the state after the first `n` history items, 0 <= n <= the number of items `history()` lists, as `history_goto(n)`, the same render, `history_goto(back)` give it. The session does not move: no XMP change, `history()` and its end, `undo_state()` and the open history item (and an open group) stay as they were; the next change still merges into the open item. `null` or absent: the session's own end. ARG: n outside 0..items; TYPE: not an integer. Cancel-safe as every render (`dtb_render_cancel`): a cancelled render returns CANCELLED and leaves the session as it was. |

How (history.c, `dtb__history_at_begin` / `_end`): the steps `history_goto` takes, there and back: the
library is written, the end moved, the develop object reloaded (the private library only, never the XMP). What
`history_goto` does besides is left out: an open history group stays open, the top item is not sealed, and the
module of the open item is found again after the reload, so the next change still merges into it. A first version
moved only the module state in memory (`dt_dev_pop_history_items_ext` there and back); C28 showed its pictures
differ from `history_goto`'s from some positions on, so it was replaced (P3h report).
Shapes kept across the reload (C28 fix, branch c28-live-render-fix): darktable reads back only the masks of the
items below the history end (`dt_masks_read_masks_history`: `num < history_end`), so a reload at a lower end left
the items above it without their shapes and the next library write dropped them; `history_goto` and back lost a
drawn mask this way. The bridge now keeps every item's shapes across that reload (history.c
`_reload_keeping_forms`).
In a read-only session `n` counts the rows `history()` lists (unknown items included), as `history_goto` does.

Pickers, histogram and coordinates do not take `history_end` (their options are 6.1's; the member is ignored there).

Tests: C28 (`engine/tests/dtb_test_p3h.c`): for positions 0, 1, n/2, n-2, n-1 and n of a history with a new
instance and a drawn mask, preview, size and a region equal `history_goto` + render + `history_goto` back pixel for
pixel; `history()`, `undo_state()` and the live render are unchanged, and the open item is still open; positions
out of range and a string are refused; a full-size render cancelled from another thread returns CANCELLED and
leaves everything as it was. Kotlin contract test `aRenderOfAHistoryPositionEqualsGotoAndBack` (stand-in engine on
the JVM, real engine on the emulator).

The app's "before" view uses it (`RenderOptions.at(0)`), no longer `history_goto(0)` + render + `history_goto(end)`.

## 9. P3j: copy and (selective) paste of the history (23 Nov 2026)

Desktop's lighttable "history stack" module: copy, selective copy…, paste, selective paste…, mode append / overwrite
(`libs/copy_history.c`, `common/history.c`, the dialog `gui/hist_dialog.c`). The user manual's page could not be
fetched from the build workspace (no approval for the fetch); upstream's source at the pinned commit is the reference.

| C | Kotlin (`DarktableEngine`) | Meaning |
|---|---|---|
| `int dtb_history_copy_items(char **json)` | `historyCopyItems(): CopyItems` | The open photo's items as desktop's selective dialog lists them (`dt_history_get_items(imgid, FALSE, TRUE, FALSE)` without hidden modules: one per module instance, newest instance first): `{ "items": [ { "num", "op", "priority", "name", "instance_name", "enabled", "mask", "safe" } ], "module_order": "v3.0" }`. `safe`: not flagged `IOP_FLAGS_UNSAFE_COPY`/`DEPRECATED`/`HIDDEN` (`dt_history_module_skip_copy`): a plain copy takes it. Unsafe at the pinned commit: temperature (white balance), rawprepare, flip, gamma, mask_manager, rotatepixels, scalepixels. Needs a session. |
| `int dtb_history_copy(const char *options_json)` | `historyCopy(selection: HistorySelection?)` | NULL = desktop's "copy" (`dt_history_copy`: whole history, `full_copy` FALSE so unsafe modules are skipped, module order copied). `{ "items": [num…], "reset": [num…], "module_order": bool }` = "selective copy" (`dt_history_copy_parts`: `full_copy` TRUE, the chosen items, `reset` = desktop's "reset" column, i.e. pasted with default parameters; `module_order` = the dialog's "module order" box, default true). `items` must be listed by `copy_items` and not empty (ARG). READ_ONLY in a read-only session. Does not change the edit. |
| `int dtb_history_clipboard(char **json)` | `historyClipboard(): Clipboard?` | `null` or `{ "parts", "copy_module_order", "items": [ … + "selected" ], "module_order" }`: what a selective paste dialog shows (desktop ticks the chosen items, all of them after a plain copy). |
| `int dtb_history_paste(const char *options_json)` [M] | `historyPaste(mode, selection)` | Onto the open photo. `{ "mode": "append" \| "overwrite" \| null, "items": […], "reset": […] }`; mode null = desktop's preference `plugins/lighttable/copy_history/pastemode` (append). `items` = a selective paste: it replaces the clipboard's choice for later pastes too, as desktop's dialog does (`copy_paste.selops`). One undo step; the pasted modules become history items as on desktop (one per module; overwrite replaces the history). STATE: nothing copied. READ_ONLY: read-only session. |
| `int dtb_history_paste_files(const char *targets_json, const char *options_json, char **json)` | `historyPasteFiles(targets, mode, selection): List<PasteResult>` | Onto photos that are not open; no session may be open (STATE: the app saves and closes the darkroom's photo first). `targets_json` `[ { "raw", "xmp" } ]`. Per target: the XMP's guard first (an XMP that fails it is not touched: code READ_ONLY, rule 4); the photo into the library as `dtb_open` does; its XMP read, or, when it does not exist, the default edit made as `dtb_open` shows it (this decodes the RAW: white balance defaults come from it); the paste; the XMP written atomically. The RAW is never written. → `[ { "raw", "xmp", "code", "error" } ]` in order; the call returns OK when the array could be read. |

**How (engine/src/copypaste.c).** Desktop's copy remembers only the image; its paste reads that image's history from
the library. The engine re-reads a photo's XMP into the library at every open, and versions of one RAW share one
library image, so the copied history is kept under an image of its own: the clipboard image, a library duplicate of
the copied photo (`dt_image_duplicate_with_version`, version 32000; the bridge looks photos up without it, `dtb__image_id`) holding a verbatim copy of its history rows, masks, module order and history end. Both that copy and
every paste are upstream's own `dt_history_copy_and_paste_on_image()` (the copy: its overwrite of the whole stack with
`copy_full`), so selection, append (`_history_copy_and_paste_on_image_merge` through
`dt_history_merge_module_into_history`, masks of pasted modules included), overwrite (a verbatim row copy without the
unsafe modules), module order and locked masks are desktop's. Its interface parts do nothing without the interface
(no view manager, `darktable.develop` holds no image, `darktable.undo` NULL), except the two undo snapshots it takes of
the target in `memory.snapshot_*`, the tables of the bridge's own undo: they are cleared right after the call. One
clipboard image serves the engine's life (each copy overwrites it); it is removed at `dtb_shutdown`, and at `dtb_init` if an earlier process left one.
Raster-mask data files (`dt_dtdata_merge`) follow upstream's call too; the app makes none.

As desktop, pasting onto the photo the history was copied from is refused (ARG; versions of one RAW share one image, so
they count as that photo). Difference from desktop, on purpose: a photo without an XMP gets the
default edit first (desktop's images have it from their first thumbnail).

Tests: C29 (`engine/tests/dtb_test_p3j.c`, run_tests.sh): copy all + overwrite onto a byte copy of the RAW equals the
source's history rows without the unsafe modules (desktop's overwrite is a verbatim row copy; reference = the source
XMP's own items) and renders as darktable-cli renders the written XMP; a selective copy of every item + overwrite
gives the source's pixels; a selective copy of a new instance with a drawn circle + append keeps the target's own
modules and values and brings the circle; paste onto the open photo is one undo step and its XMP reopens with the same
history; refusals (nothing copied, a session open for `paste_files`, a target XMP with an unknown module left
unchanged, a read-only session, items not listed, bad mode); the RAW's checksum is unchanged. Kotlin contract test
`copyAndPasteTheHistoryBetweenPhotos` (stand-in on the JVM, real engine on the emulator).

## 10. P4a: memory held and given back (25 Nov 2026)

| C | Kotlin | Behaviour |
|---|---|---|
| `int dtb_memory_info(char **json)` | `memoryInfo(): EngineMemory` | `{ "pipe_full", "pipe_full_peak", "pipe_preview", "pipe_preview_peak", "pipes_ready", "mipmap_full", "mipmap_full_entries", "mipmap_full_quota", "mipmap_f", …, "mipmap_thumbs", …, "rss" }`: the two bridge pipelines' cached intermediate buffers in bytes (`dt_dev_pixelpipe_cache_t.allmem`, now and the most so far), how many pipelines exist (0..2), darktable's image cache per level (`mip_full`, `mip_f`, `mip_thumbs`: bytes summed over the entries' `data_size`, the number of entries, and `cost_quota`, which upstream counts in bytes for thumbs but in buffers for full and f, `dt_mipmap_cache_init`: worker threads + 1), and the process's resident memory (`/proc/self/statm`). With or without a photo open. |
| `int dtb_memory_trim(int level, char **json)` | `memoryTrim(level): EngineMemory` | Level 1: every cache line of both pipelines invalidated and freed (`dt_dev_pixelpipe_cache_flush`, then `dt_dev_pixelpipe_cache_checkmem(pipe, TRUE)`; the two alternating lines below `DT_PIPECACHE_MIN` stay), and the image cache's entries that nobody holds removed (`dt_cache_gc(cache, 0)` under the cache's lock, each level). The pipelines keep their read locks on the open image's inputs, so those stay. Level 2: the pipelines are freed as at `dtb_close` (`dtb__pipes_free`: their input locks released), then the same gc, which now also removes the open image's decoded inputs: the next render builds its pipeline and reads the RAW again. At neither level is `dtb_S.dev` (history, module parameters, masks) or the undo list touched. ARG for another level. `json` (may be NULL): `memory_info` afterwards. |

On the engine thread like every call, so never during a render. The app maps Android's `onTrimMemory` levels to these
(`MemoryTrim.plan`: running low 1, running critical 2, UI hidden 1, background and above 2, `onLowMemory` 2) and also
drops filmstrip thumbnails far from the open photo (they come back from storage in the foreground). A render whose
engine or Java buffer runs out of memory (`EngineException.isOutOfMemory`) gets one level-2 trim and one more try in
the darkroom; then it fails with a message, the edit kept.

Test: C34 (`engine/tests/dtb_test_p4a.c`): numbers before and after renders and both levels in `p4a_memory.txt`; level 1
keeps the pipelines and frees buffers, level 2 frees the pipelines and the open image's input; after each, the history
count and end, the exposure parameter and undo are as before, and the preview and a region render byte for byte as
before the trim.

## 11. P4b: start-up options, resources, OpenCL opt-in (25 Nov 2026)

| C | Kotlin | Behaviour |
|---|---|---|
| `int dtb_init_ex(const dtb_paths_t *paths, int threads, const char *options_json)` | `init(paths, threads, EngineStartOptions)` | `dtb_init` with options (NULL = `dtb_init`): `"opencl"` (bool: `dtb_opencl_set(1)` may start OpenCL later), `"resource_level"` + `"resource_values"` (darktable's `resourcelevel` and `resource_<level>`, passed as `--conf`, nothing written to darktablerc), `"pipe_cache_fraction": [full, preview]` (the bridge pipelines' `dt_dev_pixelpipe_cache_t.mem_fraction`, set right after `dt_dev_pixelpipe_init`; their cache may hold available memory / n bytes), `"inputs_kept"` (the image cache's `mip_full` and `mip_f` `cost_quota`, set after `dt_init`). Unknown members, wrong types or ranges: ARG / TYPE / RANGE, before darktable starts. darktable always starts with `--disable-opencl`. |
| `int dtb_resources_info(char **json)` | `resourcesInfo(): EngineResources` | `{ "level", "values", "total_memory", "available_memory" (dt_get_available_mem), "singlebuffer_memory", "mipmap_memory", "pipe_cache_fraction": [f, p], "pipe_cache_limit": [bytes, bytes], "inputs_kept", "worker_threads", "pipe_full_hits", "pipe_full_tests", "pipe_preview_hits", "pipe_preview_tests", "mipmap_full_requests", "mipmap_full_misses" }`. |
| `int dtb_opencl_info(char **json)` | `openclInfo(): OpenClInfo` | `{ "built", "allowed", "started", "library", "inited", "enabled", "running", "stopped", "error_count", "devices": [ { "name", "platform", "version", "memory", "unified", "disabled" } ], "renders", "renders_gpu", "renders_fallback", "last_render" }`. A render (`_pipe_run`) counts as `gpu` when `dt_opencl_running()` was true at its start and darktable's OpenCL error count did not change, `fallback` when it changed (darktable then ran the pipe again on the CPU, `dt_dev_pixelpipe_process`), else `cpu`. Exports (darktable's own export pipe) are not counted. |
| `int dtb_opencl_set(int enabled, char **json)` | `openclSet(enabled): OpenClInfo` | Sets darktable's `opencl` and calls `dt_opencl_update_settings`. The first switch on also sets `clplatform_other` (Qualcomm and ARM platforms have no key of their own), chooses the library (darktable's own names first, then the Android vendor paths; a path found that way becomes `opencl_library` for the session) and runs `dt_opencl_init` once, as desktop's background job does after the modules are loaded (kernels are made per device on first use). STATE when the start did not allow OpenCL or the engine has none. |

The app (brief P4b): `ProcessingResources.plan` chooses the options by total memory and "processing memory";
`GpuCheck` switches OpenCL on only after a CPU and a GPU test render agree (PSNR ≥ 40 dB); `JniEngine.onOpenClTrouble`
reports renders that fell back to the CPU (crash log).

Tests: C35 (`engine/tests/dtb_test_p4b.c` `resources`, `resources1`): wrong options refused; the values reach darktable;
OpenCL not allowed: no library, `dtb_opencl_set` refused; two copies of the RAW opened in turn: with 3 inputs kept going
back decodes nothing and renders the same, with 1 it decodes again. C36 (`opencl`): OpenCL allowed and switched on;
without a device the picture is the CPU's byte for byte; with one (PoCL on the runner) the PSNR against the CPU.

## 12. P4e: one render's per-module log (25 Nov 2026)

`int dtb_render_trace(int arm, char **json)`: json (may be NULL) = `{ "armed": bool, "log": s|null, "cut": bool }`, the
output of the last caught render; then, if `arm`, the next render or export runs with darktable's `-d perf -d tiling
-d opencl -d memory` output caught (stdout to a file for that render, then also written to the normal stdout), at most
256 KiB. Later renders are not caught until it is armed again. Kotlin: `DarktableEngine.renderTrace(arm)` gives the log
(null on engines without it); `PerfLog` turns darktable's `[dev_pixelpipe] took … processed `op' on GPU|CPU [with
tiling]` lines into a per-module table. Tested by C36 (`RESULT render_trace`).

## 13. P6a: pickers and "auto" buttons from the audit (26 Nov 2026)

Module actions (`dtb_module_action`), each [M] one history item (the module switched on), as the module's own
callback does it; picker actions take `"area": [x0, y0, x1, y1]` or `"point": [x, y]` (normalised in the picture, as
6.3) and pick on the module's input as desktop's picker of that control (its colour space; AgX's with desktop's
denoise flag). Answers: `{picked: {input, output}, values: {field: number}, changed: bool}` (AgX: `values` holds the
exposure range, pivot and gamma). Engine test C43 (`dtb_pickref p6a`) runs desktop's callbacks compiled verbatim on
the same picks.

| Module | Action | Desktop's code |
|---|---|---|
| `rgblevels` | `auto_levels {channel?, area?}`: without an area the whole picture ("auto"), with one the "auto region" box; `channel` the tab shown (independent channels) | `_auto_levels_callback`, the region tool, `process()`: `_get_selected_area`, `_auto_levels` on the module's input of the preview pipe |
| `levels` | `pick {which: black \| grey \| white}` | `color_picker_apply` |
| `invert` | `pick` | `color_picker_apply` (the film colour, four channels of the raw input) |
| `splittoning` | `pick {which: shadows \| highlights}` | `color_picker_apply` (nothing written within 1e-4) |
| `colorize` | `pick` | `color_picker_apply` (nothing written within 1e-4) |
| `profile_gamma` | `pick {which: grey \| black \| dynamic_range \| auto}` | `apply_auto_grey`, `apply_auto_black`, `apply_auto_dynamic_range`, `apply_autotune` |
| `basicadj` | `pick_grey` | `color_picker_apply` (middle grey) |
| `colorequal` | `white_level` | `color_picker_apply` (white level; `_pipe_RGB_to_Ych`; picked in the module's default colour space, as its `dt_color_picker_new`, not the hue shift picker's JzCzhz) |
| `colorzones` | `set_curve_from_area {channel}` | `color_picker_apply` for "create curve" (the curve of tab `channel` back to its default, nodes at the picked min, mean, max; flat: desktop's ctrl/shift variants are not offered) |
| `colorharmonizer` | `pick_hue {which: "anchor" \| 0..3}` | `color_picker_apply`, `_picked_color_to_hue` (UCS hue in the pipe's working profile) |
| `agx` | `pick {which: black \| white \| range \| pivot_x \| pivot_xy}` | `color_picker_apply`, `_apply_auto_*`, `_update_pivot_x` (the gamma desktop shows is not written) |
| `agx` | `read_exposure` | `_read_exposure_params_callback` (the exposure module's effective exposure: the enabled instance as `dt_iop_get_module_enabled_preferring_unmasked_first_instance` picks it; 0 in deflicker mode, where desktop takes its panel's value) |
| `agx` | `curve` | brief X7, read-only: `_agx_draw_curve`'s curve (201 points `[x, y]` of `_apply_curve` over the normalised log input; SDR pipe, so `_rendered_curve` = `_apply_curve`), `black_relative_ev`, `white_relative_ev`, `curve_gamma`, `pivot`, `toe_warning_end` / `shoulder_warning_start` (null when desktop draws no warning) |
| `colorin`, `colorout` | `user_profiles` | brief X7: the user's ICC files in `<configdir>/color/in` and `/out` (folders made if missing): `{files: [{kind input/output, file, filename, name, loaded, working, reason}], added, folder_in, folder_out}`. A file the profile lists lack is added as `load_profile_from_dir` / `dt_colorspaces_init` add it at start (input: after the last input position; output: after the last output position and, for a matrix profile, after the last working and category position); grey profiles (darktable converts them at start) and non-ICC files are listed with `loaded` false and a reason. Writes no history. |
| `colorout` | `list_profiles` | brief X7, read-only: the export profile list (profiles with an output position, in that order) as colorin's `list_profiles` entries, kind `output`, the current one marked |
| `agx` | `reset_primaries {preset: blender \| smooth \| unmodified}` | `_apply_primaries_from_menu_callback` |
| `agx` | `primaries_from_above` | `_set_post_curve_primaries_from_pre_callback` |

Internal: `dtb__module_input(m, fn, user)` (pickers.c) renders the bridge's preview pipe at scale 1 with the module
forced to run and calls `fn` on the module's input buffer, as desktop's `process()` sees it on the preview pipe;
`dtb__area_to_input` maps an area's two corners back to the pipe's input as desktop's region tools keep them.

## X5: styles and presets as desktop's dialogs change them (13 Dec 2026)

Three calls, declared in `engine/include/dtbridge.h` (sections 5.2 and 5.3), implemented in `engine/src/x5_styles.c`, tested by C74 and C75 (`engine/tests/dtb_test_x5.c`). None needs a session.

| C | Kotlin (`DarktableEngine`) | What |
|---|---|---|
| `dtb_styles_export(names_json, dir, overwrite, &json)` | `stylesExport(names, dir, overwrite)` | desktop's styles module "export...": `<dir>/<name>.dtstyle` per style, darktable's writer (`dt_styles_save_to_file`); `{written: [{name, path}], refused: [{name, reason: not_found / exists / io}]}` |
| `dtb_style_update(name, changes_json)` | `styleUpdate(name, StyleChanges)` | desktop's style edit dialog: `{name, description, items: [nums kept], module_order, duplicate}`, every member optional; `duplicate` = a new style (`dt_styles_create_from_style`) |
| `dtb_preset_update(op, name, changes_json)` | `presetUpdate(op, name, PresetChanges)` | desktop's edit preset dialog on a user preset: `{description, autoapply, filter, match: {model, maker, lens, iso, exposure, aperture, focal_length, format}}` as `dtb_presets_list` gives them |

Auto-apply needs nothing more from the bridge: darktable's own `_dev_auto_apply_presets` (develop/develop.c, `dt_presets_stage_auto_apply` in common/presets.c) applies user presets with `autoapply = 1` whose match fits when a photo without an edit is opened; C75 checks it on a RAW copy.
