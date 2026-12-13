# X7: masks and module gaps (pull request description)

Branch `x7-masks-module-gaps`. The build workspace cannot open pull requests, so this file is the description. CI run ids are in section 3.

**Not done, first:** filmic rgb's curve graph, colour harmonizer's vectorscope, colour mapping (acquire from another image), composite (choose another library image) and external raster masks (file chooser). They are explained in section 1, items 9 to 13. Everything else in the brief is done or partly done, as marked.

## 1. Asked and delivered

| # | Brief item | State |
|---|---|---|
| 1 | Raster masks: use another instance's mask, with invert, through the engine | **done**, but as a mask element, not as blend parameters (see below) |
| 2 | Blend fulcrum for scene-referred modes; other blending options desktop shows and the phone lacks | **done**: fulcrum, reverse blend order, mask lock |
| 3 | Colour correction: 2D a/b grid with two draggable points | **done** |
| 4 | Monochrome: a/b filter graph (point + size) | **done** |
| 5 | Colour balance: HSL view | **done** |
| 6 | Vignette: on-photo handles | **done** |
| 7 | AgX: read-only curve graph | **done** |
| 8 | User ICC files in input / output colour profile (Android picker, copy into the engine's folder, list them) | **done** for the input list and the export list; the working profile list is unchanged (see below) |
| 9 | Filmic rgb: read-only curve graph | **not done** |
| 10 | Colour harmonizer: vectorscope | **not done**: X6's scope code is not on main yet |
| 11 | Colour mapping: acquire source / target from a chosen image | **not done** |
| 12 | Composite: choose another library image | **not done** |
| 13 | External raster masks: file chooser | **not done** |

Details:

1. **Raster masks.** At the pinned upstream (04477d32), desktop has no "raster mask" combobox any more. Raster masks are `DT_MASKS_RASTER` elements of the module's mask group: blend_gui.c `_add_raster_mask` and `_raster_sources_collect`, and the menu "add raster mask". A legacy `DEVELOP_MASK_RASTER` mask is migrated to such an element when loaded (`migrate_legacy.c`). So the app follows desktop at this commit: the brief's "through blend params" would write a mode desktop no longer offers.
   - Engine: `dtb_blend_get` adds `raster_sources`. These are the instances whose mask is on, in pipe order, with `usable` (false for instances after this one, as desktop greys them) and `enabled`. Advertisements are refreshed with `dt_iop_advertise_rastermask` before listing.
   - `dtb_mask_add` accepts type `raster` with `{source, priority, id}`. It refuses the module's own mask, a later instance and a mask that is not offered (ARG), and an unknown instance (NOT_FOUND). darktable registers the source itself at commit (`_reconcile_raster_form_users`).
   - `dtb_masks` reads the element back with `source`, `priority`, `id`, `source_found`.
   - Invert is the element's own `inverse` member flag: the existing invert icon in the mask tree.
   - App: in the masks tab's drawn-shapes section there is a new "add raster mask…" button, after "add parametric". It opens a sheet listing the usable sources; switched-off sources are marked "module off"; later instances are listed greyed under "after this module in the pipe (not available)". The element appears in the tree named "raster mask · <module name>". As with the shape buttons, the mode becomes "drawn" when it was off or uniform. The masks page layout is unchanged; only a button and a sheet were added.
2. **Blending options.**
   - **Fulcrum**: a slider from −18 to 18 EV, finest steps within −3 to 3, as blend_gui.c. It is shown only when desktop shows it (`_blendif_blend_parameter_enabled`): scene-referred RGB with addition, multiply, subtract, divide (and their deprecated inverses), or RGB red / green / blue.
     - `dtb_blend_get` adds `parameter_used`.
     - `dtb_blend_set` sets the fulcrum back to 0 EV when the new mode does not use it, as desktop does.
   - **Reverse blend order**: a toggle.
   - **Mask lock**: a toggle with a short note. A locked mask's controls are greyed out (desktop's `_mask_lock_sync`: masks and refinement insensitive). Blend mode and opacity stay editable.
   - I found no other option that desktop shows and the phone lacks. Boost factor and polarity were already on the phone (parametric mask, P3d).
3. **Colour correction grid** (colorcorrection.c): a square pad over a and b from −40 to 40, coloured as desktop's grid at the module's saturation. It has a dark point (shadows: `loa`, `lob`) and a bright point (highlights: `hia`, `hib`).
   - Drag a point to move it. A drag is one history step (controller `curveDrag` / `curveEnd`).
   - Double-tap a point to reset it; double-tap elsewhere resets everything to the defaults, as desktop's double click.
4. **Monochrome filter** (monochrome.c): a pad over a and b from −128 to 128. Cells are darkened by `_color_filter`, squared as desktop draws them, and a ring shows the filter size.
   - Tap or drag moves the filter (`a`, `b`); double-tap resets.
   - A "filter size" slider (0.5 to 3) stands in for desktop's mouse wheel.
5. **Colour balance HSL** (colorbalance.c `set_HSL_sliders` / `HSL_CALLBACK`).
   - Hue and saturation of lift, gamma and gain are computed controls. The value is the hue and saturation of the RGB factors halved. A write sets `hsl2rgb(h, s, 0.5) * 2` into red, green and blue; the factor is untouched.
   - The "color control sliders" list (HSL / RGBL / both) is stored where desktop keeps it (`plugins/darkroom/colorbalance/controls`, default HSL). The schema's visibility rules now read that setting (`ParamRuleInputs.settings`), so the HSL or RGB sliders show as on desktop.
6. **Vignette handles** (vignette.c `gui_post_expose`, `mouse_moved`, `_get_grab`): on the photo while vignette is expanded. Centre, width, height and the two fall-off handles are drawn and dragged with desktop's arithmetic, including the width/height ratio and the "automatic ratio" case. A drag is one history step.
7. **AgX graph**: a new read-only module action `agx` `curve`. It returns `_agx_draw_curve`'s 201 points. The curve arithmetic is copied verbatim from agx.c `_calculate_tone_mapping_params` and `_apply_curve`. The answer also has the pivot, the EV range and the toe / shoulder warning positions. The app draws it under "show curve", with the pivot marked.
8. **User ICC files.** The engine reads ICC files from `<configdir>/color/in` and `/out` only at start (colorspaces.c `load_profile_from_dir`).
   - New action `user_profiles` (colorin and colorout). It lists the files of both folders and adds the ones the lists lack, with the positions `dt_colorspaces_init` would give them. So a new file is usable at once, without restarting the app.
   - Grey profiles are an exception: darktable converts them at start, so they are listed with "listed after the app restarts". Non-ICC files are listed with a reason.
   - New action `colorout` `list_profiles`. The export profile list in the app now comes from it, as colorin's input list already did (P3c). Before, it was a fixed list of the built-in profiles, which cannot show the user's files. `P2jComputedTest.colourProfilesBuiltInEntries` now checks the new list model instead of the fixed entries; this is a design change, not a weakened test.
   - App: under the controls of input and output colour profile there are "your ICC profiles" and "add ICC profile…". The button uses Android's picker; up to 32 MB per file; only .icc / .icm files with an ICC header (`acsp`) are copied. The lists are then read again; adding a file makes no history step.
   - Not changed: colorin's **working profile** list is still the fixed built-in list (P2j). The engine adds matrix output profiles as working profiles, but the app list does not show them. Changing that list to the engine's would be the same small override change as for colorout; I left it because the brief names only input and output.
9. **Filmic rgb graph: not done.** The graph needs filmic's spline (`compute_spline`, `filmic_spline`, in filmicrgb.c, which is long). It would be a second engine action like AgX's. I ran out of time before porting it.
10. **Harmonizer vectorscope: not done.** The brief makes it conditional on X6's scope code being on main. X6 (`x6-darkroom-view-aids`) has not landed, so there is nothing to reuse.
11. **Colour mapping: not done.** Acquiring needs a second image's pipe to run headless (`colormapping.c` reads the source from the preview pipe of the image open at the time). The bridge has one session. This needs a design decision; see question 3.
12. **Composite: not done.** overlay.c renders another image through its own pipe and keeps a cache. Choosing an image means a library id, and the bridge has no call that maps the app's library to darktable's image ids for another photo. See question 3.
13. **External raster masks: not done.** At the pinned commit rasterfile.c has two modes (`_import_clicked`):
    - with `.dtdata` sidecars on, it imports the file into the image's sidecar (`dt_dtdata_write_gray`);
    - with them off, it takes a file inside a root folder (`plugins/darkroom/segments/def_path`) and stores the absolute folder in the XMP.
    Both write outside the XMP and need a decision on where such files live on a phone (next to the photo in a SAF folder, or in the app's storage, which desktop would not find). See question 4.

## 2. How to reproduce

```sh
# static checks (repository root)
python3 -I tools/l10n/check-strings.py          # 1249 strings checked, 0 problem(s)
python3 -I tools/app/check-screen-rules.py      # 173 files, 0 violations
bash engine/tests/check_test_ids.sh             # 87 ids, registry and run_tests.sh agree
python3 -I tools/schema-unbound-controls.py "scene-referred (sigmoid)" "modules: all" \
  --check docs/experiments/P2j-results/unbound-controls-modules-all.txt

# CI (gh api only)
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/engine.yml/dispatches -f ref=x7-masks-module-gaps
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/g0-app.yml/dispatches -f ref=x7-masks-module-gaps -f 'inputs[tests]=C78 C79 C80'
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/p2a-app.yml/dispatches -f ref=x7-masks-module-gaps
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/apk-only.yml/dispatches -f ref=x7-masks-module-gaps
```

New tests:
- Bridge (Linux, x86_64, 2 cores; not phone numbers):
  - C78 `x7raster`: raster sources, raster element, render inside / outside the source mask, inverse, refusals, undo / redo, XMP round trip, fulcrum `parameter_used` and reset.
  - C79 `x7curve`: AgX curve, 201 points, non-decreasing in 0..1, pivot on the curve, EV range, no history, contrast 2 → 4 steeper.
  - C80 `x7icc`: user ICC files added without restart, non-ICC file refused with a reason, second call adds nothing, listed once in colorin input / work and colorout output, chosen as export profile = one history item.
- JVM: `X7MasksModulesTest` (7 tests) and `X7ColorBalanceHslTest` (4 tests).
- Screenshots: `X7MasksModulesScreenshotTest` (6 screens, phone):
  - `phone-x7-01-raster-mask-fulcrum`
  - `phone-x7-02-add-raster-sheet`
  - `phone-x7-03-colour-correction-grid`
  - `phone-x7-04-monochrome-filter`
  - `phone-x7-05-agx-curve`
  - `phone-x7-06-output-profile-user-icc`

## 3. Results

CI on this branch (gh api run ids). The rebase on main b924c6c changed no engine file, so the engine runs stand:

| Run | Workflow | Commit | Result |
|---|---|---|---|
| 49100754350 | engine.yml | e7b9ac2 | success (android x86_64, arm64-v8a) |
| 49101591920 | g0-app.yml, tests C78 C79 C80 | e7b9ac2 | success: linux, apk, emulator |
| 49103046385 | p2a-app.yml | test fix, before the rebase on main b924c6c | success: TOTAL tests 1133, failed 0; screenshots built |
| 49105008824 | p2a-app.yml | 0856b5c (rebased on main b924c6c) | success: TOTAL tests 1165, failed 0 |
| 49105011141 | apk-only.yml | 0856b5c | success |
| 49101184854 | p2a-app.yml | e7b9ac2 | **failure**: 2 of 4 `X7ColorBalanceHslTest` tests (NPE). The test built flat `"lift[1]"` keys instead of the engine's array; the test was corrected, the formula was not changed |

Bridge tests: Linux x86_64 on 2 cores, not phone numbers. Log in `docs/experiments/X7-results/bridge-tests-g0-49101591920.txt`. All 9 runs pass: C78, C79 and C80, each on cr2, raf and arw. "RAW files unchanged" passes too.

C78 (cr2):
- Raster sources:
  - exposure 0 with its mask off is not offered;
  - with a circle, it is offered to exposure 1;
  - exposure 1 is offered to exposure 0 only as not usable.
- Element: type raster, source exposure 0 id 0, found.
- Patch means (centre inside the source circle / corner outside):

  | Case | Centre | Corner |
  |---|---|---|
  | no mask | 36.6 | 65.5 |
  | raster | 36.6 | 149.6 |
  | instance off | 90.3 | 149.6 |
  | inverted | 90.3 | 65.5 |

- XMP reopen: masks equal, render max difference 0.
- Fulcrum: multiply (scene) used, 1.50 kept; normal not used, 0.00; rgb red used; multiply in Lab not used, 0.00.

C79:
- 201 points, non-decreasing, all inside 0..1.
- Pivot (0.606, 0.459), off the curve by 0.0021.
- EV range −10.00 .. 6.50.
- Rise around the pivot: 0.0990 at contrast 2, 0.1935 at contrast 4.

C80:
- 3 files listed, 2 added; the bad file is not loaded ("not an ICC profile").
- Second call: 0 added.
- Listed once each in input, working and export (13 export entries).
- Chosen as export profile: current, history 9 → 10.

## 4. Upstream surprises

- `src/develop/blend_gui.c`, `src/develop/masks/migrate_legacy.c`: at 04477d32 the raster mask mode is gone from desktop's blending UI. Raster masks are flexi-group elements (`DT_MASKS_RASTER`, `_add_raster_mask`), and a legacy `DEVELOP_MASK_RASTER` is migrated on load. The brief (and PLAN.md's older wording) assumed the blend-params route.
- `src/develop/blend_gui.c` `_blendop_blend_mode_callback`: a mode without a fulcrum resets `blend_parameter` to 0. The bridge did not do this before, so a fulcrum could survive in the XMP where desktop would have cleared it.
- `src/common/colorspaces.c` `load_profile_from_dir`: if `<configdir>/color/in` exists, `<datadir>/color/in` is **not** read at all (same for `out`). The pinned data dir has no `color/` folder, so nothing is hidden today. If the APK ever ships profiles there, the first user file will hide them at the next start.
- `src/iop/rasterfile.c` `_import_clicked`: the same button imports into a `.dtdata` sidecar or picks from a root folder, depending on `dt_dtdata_enabled()`.

## 5. Open questions for the reviewer

1. Raster masks as flexi elements (desktop at the pinned commit) instead of blend params: agreed? PLAN.md section 2 still speaks of the "raster mask mode".
2. The export profile list now comes from the engine (`colorout` `list_profiles`). Should the working profile list follow (same override change), so that matrix ICC files can be working profiles as on desktop?
3. Colour mapping and composite need a second image in the engine (a pipe for another photo, and a mapping from the app's library to darktable's image ids). Is a second bridge session wanted, or should these stay desktop-only?
4. External raster masks: `.dtdata` sidecars next to the photo (writes a new file next to the RAW, never into it), or a raster folder in app storage (desktop would not find it)?

🤖 Generated with [Claude Code](https://claude.com/claude-code)

https://claude.ai/code/session_01SnXMKstpMJq1CUbyorpqL9
