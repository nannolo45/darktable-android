# Moving to darktable 5.8: what upstream changed since our pin

Assessment written 9 Dec 2026. Not the migration itself: it says what the bump to 5.8 will touch and how much work it
is. The steps it plugs into are PLAN.md section 5 and `docs/UPDATE.md`.

## 1. Where we are and what we compared

| | commit | date | what it is |
|---|---|---|---|
| our pin (`upstream/darktable`) | `04477d32` | 18 Nov 2026 | master, 5.7 development line |
| upstream master = nightly | `f100cb14` | 9 Dec 2026 | what the "nightly build 20261209" is built from |
| `release-5.8.0` | not tagged yet | expected December | `RELEASE_NOTES.md` on master already reads "5.8.0" |

There is no `darktable-5.8.x` branch yet (branches stop at `darktable-5.6.x`); the last tag is `release-5.7.0`. So 5.8.0
will be cut from master, and master today is the best preview of it.

**The headline: the gap is small.** The port has followed the 5.7 line since November, so every big 5.8 feature
(spektrafilm, saturation curve, contrast & texture, the new masks panel, AgX changes, AI masks) is already in our pin.
Between the pin and today's master there are 152 commits, most of them OpenCL precision work, translations and
fixes. Measured on the two trees:

- **No module changed its parameter version** (`DT_MODULE_INTROSPECTION` is identical in every `src/iop` file), no module
  was added or removed. XMP sidecars stay readable both ways between the app on our pin, the app on 5.8 and a PC on
  5.8 (PLAN.md 2.1 rule holds without a forced simultaneous update).
- **No dependency minimum changed** (top-level `CMakeLists.txt` and `cmake/` unchanged apart from packaging and
  `FindONNXRuntime.cmake`). `deps/` should not need to change.
- **Our one patch still applies** (`0001-basic-cl-no-vector-subscripts.patch`, offset 1 line), and after it
  `tools/check-vector-subscripts.py` finds 0 vector subscripts in all of master's kernels.
- **No bridge-used public function was removed or changed its signature** (script below: every `dt_*` call in
  `engine/src` checked against the header prototypes of both trees). One struct the bridge fills gained a field (3.1).
  The one compile break is in a *static* function of `channelmixerrgb.c`, which the bridge compiles itself (3.0).

## 2. Trial build against master (CI)

Branch `dt58-trial-master` (not for merging) moves the pin to `f100cb14`; workflow `g0-app` builds the Android engine
for both ABIs, the test APK and the Linux engine, and runs the bridge tests. Result in section 7: **darktable master
builds for Android unchanged; the bridge needed one two-line fix to compile; of the 310 bridge tests that ran, one
fails because of 5.8 (C29, fix known) and two fail on main already.**

## 3. Changes the bridge must follow

### 3.0 Colour calibration's colour checker: compile break and float flags (must fix, found by CI)
`engine/src/p6h_actions.c` compiles `iop/channelmixerrgb.c` itself to call its colour-checker helpers. On master
`_validate_color_checker()` and `_extract_color_checker()` take one more argument, the pipe piece (upstream `9024621`
and the removal of `dt_dev_exposure_get_exposure/black`): the exposure normalisation is now read from the exposure
piece's new `linear` record through the pipe instead of from the GUI proxy. Fix: pass `piece` (two lines, done on the
trial branch). Side benefit: the "normalization values" in the report now work without desktop's GUI proxy.

Also new on master: upstream compiles channelmixerrgb with `-fno-fast-math -ffp-contract=off`
(`src/iop/CMakeLists.txt`, `5efe83d`), while the bridge compiles the same source with fast math. Give
`src/p6h_actions.c` the same flags in `engine/CMakeLists.txt` so C53 keeps comparing like with like. **Rule for every
bump:** any bridge file that compiles an upstream module source (`p6h_actions.c`, `p6i_liquify.c`, `perspective.c`)
copies that module's `target_compile_options` from `src/iop/CMakeLists.txt`.

### 3.1 AI object masks: `dt_masks_pixel_grid_t` gained `history_end` (must fix)
Upstream `5138ff0` ("masks: place stored object masks through the render's own pipe") adds
`int32_t history_end` to `dt_masks_pixel_grid_t` and now re-creates the render's pipe from it in
`dt_masks_pixel_to_render()` / `dt_masks_pixel_store()` (`src/develop/masks/pixel_mask.c`, `_render_geometry`). The
reason upstream gives: the preview pipe rounds its crops on the downscaled mipmap and put masks 5 to 10 px off.

`engine/src/p10b_ai.c:730` fills the grid with a positional compound literal of five values, so `history_end` stays 0
(compiles silently). With 0 upstream falls back to the database's `history_end`; that is right as long as the bridge
has flushed history before the render, wrong if it has not. Also new: `_render_geometry` returns failure when the
history now gives another frame size than the grid recorded, so a crop changed after the AI render makes placing fail
instead of misplacing. Work: set `history_end` from the engine's `dev->history_end`, map the new failure to a clear
error, and check whether the bridge's own coordinate path at `p10b_ai.c:1649` (written to match the old
`dt_masks_pixel_grid_to_preview` placement) should now go through upstream's pipe-based placing. Tests C62 to C66.

### 3.2 Verbatim copies to refresh (docs/UPDATE.md list)
`tools/upstream-verbatim-check.py` compares every block marked "copied verbatim" line by line with the pin and with master.

| bridge file | from | change on master | action |
|---|---|---|---|
| `p6f_actions.c` | `satcurvergb.c` | gamut LUT bin uses `& (LUT_ELEM - 1)` instead of `% LUT_ELEM` (`36a17f1`) | refresh 2 lines (same result for LUT_ELEM a power of two) |
| `p6g_actions.c` | `colorharmonizer.c` | `* DT_ONE_THIRD` for `* (1.0f / 3.0f)` | refresh 1 line |
| `p9c_actions.c` | `toneequal.c` | `MIN_FLOAT` macro removed upstream, `_luminance_from_module_buffer` inlined | keep our copy of the macro, check the copied functions still match |
| `p6a_actions.c` (rgblevels, colorequal, colorzones, colorharmonizer), `p6a_agx.c`, `p6g_actions.c` (pixelpipe, basicadj, colorbalance, spektrafilm picker, graduatednd) | | unchanged | none |
| `p6h_actions.c` (channelmixerrgb, negadoctor), `p6i_liquify.c` | | partial copies; the copied lines are unchanged | none; C43/C48/C55 confirm |

Also: `p6g_actions.c` reads spektrafilm's private `dt_iop_spektrafilm_data_t` by layout. The struct is **identical** on
master (only the `kernel_passthrough` member of the global data went, which we do not read).

### 3.3 Re-implemented desktop behaviour that changed upstream
- **Color harmonizer** (`colorharmonizer.c`, `get_weighted_hue_shift`): nodes now blend across a 0.01 boundary band
  instead of a hard switch, and a gamut LUT was added. The render changes slightly near node boundaries (release notes:
  "edits made with earlier versions change slightly"). Our picker copy (`p6a_actions.c` `_picked_color_to_hue`) is
  unchanged; the rendered reference images for colorharmonizer must be regenerated.
- **Tone equalizer** (`toneequal.c`): cursor readout and scroll now skip when the luminance is not valid. The app's
  tone equalizer interaction (P9c) only copies the curve math; no change needed, check C-tests.
- **ashift**: `canvas_overlay_active()` removed; `perspective.c` and the liquify/channelmixer files declare it
  `#pragma weak`, so nothing breaks. Liquify's version now claims the pointer only for armed tools or hovered handles
  and `_start_new_shape` returns when all nodes are used (`ef61998`, crash fix). Our liquify copy is unaffected; worth
  adding the same "all nodes in use" guard in `p6i_liquify.c` if the app can start a shape there.
- **iop_api `canvas_overlay_active` meaning** changed (now "claims the pointer"); the app does not use it.

### 3.4 Behaviour that follows automatically (the bridge calls upstream)
- **Copy/paste now includes white balance** between raws of the same camera model and between non-raws
  (`31c8e64`, white balance's flag `IOP_FLAGS_UNSAFE_COPY` became the new `IOP_FLAGS_INPUT_SPECIFIC_COPY`).
  `engine/src/copypaste.c` calls `dt_history_copy_and_paste_on_image()`, so pasting follows desktop by itself; the
  comparisons with desktop's path in C29 pass. What breaks is the list the app shows: `_item_json` reports
  `"safe": !dt_history_module_skip_copy(flags)`, which is now TRUE for white balance, and C29 asserts it is FALSE
  (fails: "temperature is listed as safe to copy"). Fix: report a third state (`"input_specific": true`) so the app can
  say "only between photos of the same camera", and update C29. For Tom: pasting an edit between two photos of one
  camera will also paste white balance, as on desktop 5.8.
- **Export file names**: `$(FILE.BASE_NAME)` and `$(EXPORT.EXTENSION)` are new variables and a pattern that already
  ends in the extension no longer gets it twice (`61aa0cc`, `storage/disk.c`). If the app's export screen lists
  variables (P3g), add the two.
- **White balance / colour calibration temperature steps** are now 1 mired per step (desktop slider behaviour). The
  app's sliders use their own step from the schema; check after `schema-diff`.
- **Quick access default preset** (`bca8212`, `modulegroups.c`): white balance temperature/tint instead of colour
  calibration's CAT controls; with the spektrafilm workflow, film stock and print paper are added; AgX's auto tune
  levels shown (`f23485d`). The app's layouts come from the extracted schema, so a re-extract picks it up.
- **Masks**: brush strokes rounded to the nearest pixel, invert-before-adding allowed, flexi group sequencing and two
  deadlock fixes (`4a95fad`, `ecc1816`). `engine/src/masks.c`/`instances.c` call upstream; C-tests for masks (P3d)
  cover it. Brush stroke rounding may move reference renders by a pixel.
- **Flip at reduced scale** mirrors mask points like pixels (`7dd434c`): fixes a mask offset on rotated images in
  previews; might change preview-size reference renders.

## 4. Build changes
- **LibRaw now links the thread-safe `libraw_r` and decodes from a memory-mapped file** (`112c5e6`; fixes striped
  images when several thumbnails decode at once). We build darktable's bundled LibRaw (`-DUSE_LIBRAW=ON`,
  `DONT_USE_INTERNAL_LIBRAW=OFF`), so `libraw_r` needs pthreads, which bionic has. The mapping uses
  `g_mapped_file_new()` on the file path: fine for the app's cache files; it would fail on a path that cannot be
  mmapped (a content:// stream), which the app does not pass today.
- **`FindONNXRuntime.cmake`** now downloads from NuGet with pinned SHA-512 instead of GitHub tarballs. We pass
  `-D_ORT_HEADER`, `-D_ORT_LIBRARY` and `ONNXRUNTIME_OFFLINE=ON`, which master still honours (it keeps cache values that
  exist on disk), so `tools/fetch-onnxruntime.sh` (ORT 1.24.3 from Maven) stays as is.
- **Per-file float flags**: `colorin`, `highlights`, `demosaic`, `iop_profile.c`, `masks/detail.c` and
  `box_filters.cc` now compile with `-fno-fast-math` / `-ffp-contract=off` so CPU and OpenCL agree. Our NDK clang
  accepts those; the CPU render on the phone moves slightly toward the OpenCL one.
- `src/common/sse.h` deleted and SSE paths removed (colorbalance). We do not use SSE on arm64; x86_64 emulator builds
  lose nothing.
- `masks/detail.c` is now its own compile unit (`725aec0`): affects `tools/engine-load-order.sh` only if it lists
  object files; the CI build answers it.
- RawSpeed submodule moved (`974510a`): new camera support only.

## 5. OpenCL (the phone's Adreno GPU)
Most of the 152 commits are OpenCL precision and speed work: `common.h` (+378 lines), a new `hdr_transfer.h`,
rewritten `channelmixer.cl`, `basic.cl`, `demosaic_markesteijn.cl` (fused kernels, horizontal tiling),
`colorspace.h`, a reworked OpenCL tiling fit (`5f6eb03`) and a new `dtcl_recip()`. Our vector-subscript check passes,
but the Adreno compiler has refused other things before (P4e). **Phone test needed:** start with OpenCL on and look for
"failed to build" in the log (all kernel files), then run the P4d speed set, because the tiling change alters how much
the GPU takes at once on a 12 GB phone.

## 6. Settings and app-visible changes
- New conf key `plugins/darkroom/spektrafilm/default_pack` (8 hex digits of an installed pack; empty = usual default).
  The app's spektrafilm pack handling (P6b) could offer it in settings; optional.
- `opencl` "fast mode" description changed only.
- Workflow choices are unchanged since our pin (sigmoid, filmic, AgX, spektrafilm, display-referred, none).
- The release notes' larger 5.8 items not in the app and not needed: darktable-mcp, Windows printing, HDR/wide-gamut
  display on Wayland/macOS, HDR merge alignment (needs OpenCV, which we build without).

## 7. Trial build result (CI, x86_64 runners, not phone numbers)

Runs of `g0-app` on branch `dt58-trial-master` (pin `f100cb14` plus the two-line fix of 3.0):

| step | result |
|---|---|
| darktable master for Android, arm64-v8a and x86_64 (engine job) | **builds**, no change to `deps/`, patches or build scripts |
| bridge for Android and Linux | first run: compile error in `p6h_actions.c` (3.0); after the fix: builds |
| test APK | builds (run 48390463388) |
| P4e kernel check (vector subscripts) and OpenCL patched vs upstream kernels on PoCL | 0 subscripts; spektrafilm, mask groups, exposure identical, 98-100 dB vs CPU |
| bridge tests, mire1.cr2 (run 48401353072, stopped after 20 min) | **307 pass, 3 fail**: C29, C53, C61 |
| bridge tests, xtransIV.raf and hlrecovery.arw | not reached in the 20 minutes (the full suite now takes longer than that; rerun on the real bump) |

The three failures, checked against the same tests on `main` (our pin, run 48411733797, tests C29 C53 C61 on all three
images):

| test | on master | on main (pin) | cause |
|---|---|---|---|
| C29 copy/paste | FAIL "temperature is listed as safe to copy" | PASS | **caused by 5.8**: white balance copy rule (3.4) |
| C53 colour checker vs desktop, cr2 | FAIL `checker_2000_maxdE calibrate` (one matrix entry 1.0082 vs 1.0083) | **FAIL, same case** | already failing on main; not a 5.8 change |
| C61 histograms | FAIL "colour zones histogram not in LCh" (reports RGB) | **FAIL on cr2, raf, arw** | already failing on main; not a 5.8 change |

So the only regression the bump brings in the tests that ran is C29, and its fix is known. C53 (cr2) and C61 are broken
on main today and should be fixed there independently of 5.8: C61 reads `histogram_cst`, which colorzones sets only in
its `gui_init`, which the engine never runs (colorzones.c line 2616 is unchanged between the two trees); C53's cr2
case differs in the fourth decimal of one matrix entry.

## 8. Work breakdown for the 5.8 bump

| # | work | size | notes |
|---|---|---|---|
| 1 | `tools/bump-upstream release-5.8.0`, commit pin | 0.5 h | patch applies today |
| 2 | `p6h_actions.c`: pass `piece` to the two checker helpers, copy channelmixerrgb's float flags (3.0) | 1 h | fix already on `dt58-trial-master` |
| 2b | Fix `p10b_ai.c` grid `history_end`; decide on upstream placing (3.1); C62-C66 | 0.5 to 1 day | the largest real change found |
| 2c | Copy list: report white balance as "same camera only"; update C29; app shows it (3.4) | 2 to 3 h | |
| 3 | Refresh verbatim blocks (satcurvergb, colorharmonizer, toneequal) and run C43/C48/C55 | 2 h | |
| 4 | Regenerate render references that moved (colorharmonizer, colormapping black pixels, channelmixerrgb CIEDE2000, brush rounding, CPU float flags) and re-run `render-compare` against 5.8's darktable-cli | 0.5 day | expected diffs, not bugs |
| 5 | `schema-extract` + `schema-diff`; update layouts/quick access default; export variables in the app | 0.5 day | satcurvergb gained a "curve" action group |
| 6 | Linux engine for LPL (p10f) on 5.8, so NAS and phone render alike | 1 h + CI | |
| 7 | Phone: OpenCL kernels build on the Adreno, P4d speed set, device checklist | 0.5 day with Tom | |
| 8 | Optional: settings entry for spektrafilm default pack; liquify "all nodes in use" guard | 2 h | |

**Total: about 3 days of work**, most of it checking rather than changing. Not counted: fixing C61 and C53 (cr2),
which fail on main already. If 5.8.0 is tagged soon after today,
rows 1-6 can be prepared on master now and only re-run on the tag.

## How to reproduce
```
git clone --filter=blob:none https://github.com/darktable-org/darktable dt && cd dt
git diff --stat 04477d32 <master>                       # 231 files
for f in src/iop/*.c; do diff <(git show 04477d32:$f | grep -o 'DT_MODULE_INTROSPECTION([0-9]*') \
                              <(git show <master>:$f | grep -o 'DT_MODULE_INTROSPECTION([0-9]*') >/dev/null || echo $f; done
patch -p1 --dry-run < ../darktable-android/patches/0001-basic-cl-no-vector-subscripts.patch
python3 -I ../darktable-android/tools/check-vector-subscripts.py data/kernels   # after applying the patch
```
The verbatim-block and prototype checks are `tools/upstream-verbatim-check.py` and `tools/upstream-prototype-check.py` (header of each says how to call it).

## 9. Update 21 Dec 2026: darktable 5.8.0 is out

`release-5.8.0` is tag `f3d0530` (20 Dec), on branch `darktable-5.8.x`. Compared with our pin (`04477d32`, still the pin on
main) and with the master this assessment used (`f100cb14`):

- **Edits stay compatible:** no module changed its parameter version, no module was added or removed, blend parameters
  are still version 15. No new preference keys since `f100cb14`.
- **New since `f100cb14`, and it matters: our kernel patch no longer applies.** `basic.cl` was reworked again; in
  `colorin_rgb` the only change around our hunk is `clamp(linear, 0.0f, 1.0f)` → `clip4(linear)`, and the three vector
  subscripts the Adreno compiler refuses are still there (`basic.cl:1755`, `1761`). `patches/0001` needs that one
  context line refreshed; `tools/bump-upstream` stops until it is.
- **New since `f100cb14`, bridge copies:** ashift now decides "portrait" from the pipe's final size
  (`_is_portrait`, upstream `4a72794`) instead of mapping two points through the preview pipe. `engine/src/perspective.c`
  still carries the old computation (lines 300-311): replace it, or the guide labels can disagree with desktop.
- **New since `f100cb14`, behaviour that follows by itself:** flip mirrors points and masks about the nearest whole pixel
  at reduced scale (`cab8420`, `abe716a`, `dad43d1`), overlay follows flipped pictures (`a710bcf`), presets are not
  re-applied when history end was set to 0 by the user (`5a25b45`), export scale strings are canonicalised in
  stored presets (`44b649d`, desktop's export module only), opposed highlight reconstruction sums on the GPU.
- **Retouch fill colour** (`c5f43d8`): the value is stored in the pipe's colour at retouch's place (camera RGB on raws).
  Desktop now converts it for display; the app's fill colour swatch should do the same, or a white looks tinted.
- Prototype and verbatim checks give the same answer as for `f100cb14` (sections 1 and 3.2): no public function changed;
  satcurvergb, colorharmonizer and toneequal blocks need their small refresh.

The must-fix list of section 8 is unchanged and still open on main (the pin has not moved): items 1, 2, 2b, 2c, 3, 4, 5,
6, 7, plus the patch refresh and the perspective.c change above.

## 10. The 5.8.0 release notes, item by item (21 Dec 2026, after PRs 148-154)

Source: `RELEASE_NOTES.md` of `release-5.8.0` (1593 lines), every item of "The Big Ones", "UI/UX Improvements", "Other
Changes" and "Bug Fixes" read against the phone app. Most of 5.8 reaches the phone by itself, because the bridge runs
upstream's pipeline, modules, history, copy/paste and XMP code: every pixel-pipe fix, every module fix, the new modules
(spektrafilm, saturation curve, contrast and texture), the DNG work, LibRaw for lossy RAF and HE NEF, white balance
copy rules, highlights auto-off, Canon HTP, the aspect-ratio crop of Canon and Olympus raws. The module panels follow
too: the old pin (`04477d32`) already had almost all 5.8 GUI changes, and between it and `release-5.8.0` only five
modules changed their widgets (spektrafilm film formats, satcurvergb curve action, colour calibration and white balance
temperature in mired steps, which on the phone has no effect: its sliders are dragged, not stepped).

What the app itself rebuilds (lighttable, history, snapshots, export, filters) had to be checked one by one:

| Release note | Phone app | Where |
| --- | --- | --- |
| History: compare icon on each step | **added now** (split view, no snapshot slot, ends when the step is discarded) | this PR |
| History: no on/off icon; marks for always-on, deprecated, off | **added now** | this PR |
| History: "commit to history" | not needed: the phone already starts a new item at every change | - |
| Snapshots leave the image editable; layout kept and shared | already so (split view over the live edit) | P3h |
| Collection filter: original image dimensions | **added now** (filters only, as desktop) | this PR |
| Collections back / forward navigation | not done | open |
| Recent collections single/double click | n/a (one tap on the phone) | - |
| Lighttable: reset star rating control | already there ("0" in the lighttable rating row; tapping the one star again clears it) | PR 109 |
| Copy/paste includes white balance between same camera | done | PR 148 |
| Selective copy: module order as a check box below the list | done | PR 86 |
| Whole copy no longer carries the selective dialog's module order | follows (bridge calls upstream) | - |
| Colour calibration "from the white balance module", WB "prepare data" | follows (schema has the toggle; engine decides) | - |
| Colour checker frame saved with the edit | follows (stored in the parameters) | - |
| Colour equalizer interactive mode and slider section | sliders follow; on-image wheel editing not on the phone | - |
| Masks panel (groups, operators, nesting) | follows for rendering; the phone's mask editor is per shape | earlier answer |
| AI object masks as pixels in `.dtdata` | bridge runs sidecars "never", so masks stay as paths (desktop does the same then) | PR 150 notes |
| External raster masks from `.dtdata` | done | PR 150 |
| AI: extra repositories, auto update check off switch | done | PR 121 |
| Neural restore: TIFF compression, output path | not done | open |
| Export: AVIF, JPEG XL, EXR, 16-bit float TIFF | done | PR 152 |
| Export: HEIF | not done (needs an HEVC encoder, x265) | open |
| Export: "copy to clipboard" storage | not done (the phone has share) | open |
| Export: PQ peak, HDR metadata | follows in the engine; no PQ peak control in the app yet | open |
| Export names: `$(FILE.BASE_NAME)`, `$(EXPORT.EXTENSION)`, no doubled extension, `$(CATEGORY_EACH[n,cat])` | in the export variables thread | other thread |
| Import names: `$(CONFLICT[n])` | done | P9l |
| Display profile from the system, soft proof intent / BPC | n/a (phone shows sRGB); soft proof not on the phone | - |
| OpenCL device list in preferences | n/a while OpenCL stays off | - |
| Lens correction warning for RW2/ORF shading | not shown on the phone | open |
| Workspaces, Windows printing, darktable-mcp, Wayland/macOS HDR, Lua | n/a | - |

Bug fixes: all those in modules, pipe, history, styles, XMP writing, white balance and copy/paste are upstream code
the bridge calls, so the phone has them since PR 148. Those in desktop-only widgets (filmstrip, tooltips, popovers,
tethering, splash, macOS/Windows) do not apply.
