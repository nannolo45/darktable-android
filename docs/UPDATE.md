# Updating to a new darktable version

The steps are in PLAN.md section 5 ("Updating to a new darktable version"): `tools/bump-upstream`, CI rebuild, Linux
engine tests against that version's darktable-cli, `schema-diff`, bridge compile errors fixed inside `engine/`, APK and
device checklist. Checks that belong to particular bridge files:

- `engine/src/actions.c` and the other files that re-implement desktop callbacks: compare with upstream (list in
  `docs/experiments/P1a-engine-core.md`).
- `engine/src/p6a_actions.c` and `engine/src/p6a_agx.c` (brief P6a) carry blocks marked "copied verbatim from
  src/iop/<module>.c" (rgblevels, colorequal, colorzones, colorharmonizer, agx). On every bump: diff those modules
  against the previous pin and refresh each marked block from the new source; test C43 compiles desktop's own picker
  and button callbacks from the new source and compares them field by field with the bridge's actions (bound 1e-6), so
  a stale copy fails there.
- `engine/src/p6g_actions.c` (brief P6g) carries verbatim blocks from levels, basicadj, colorharmonizer, colorbalance,
  graduatednd and the pipe's histogram code, refreshed the same way and guarded by test C48. It also reads spektrafilm's
  private data struct (`d->sim`) by its layout: on every bump, diff `spektrafilm.c`'s data struct against the previous
  pin and update the mirror in `p6g_actions.c` before running C48 (a silent layout change would read garbage).
- `engine/src/perspective.c` (brief P3n) compiles `upstream/darktable/src/iop/ashift.c` unmodified and answers its
  GUI calls with macros defined before the include (widgets and toggles, click button and modifiers,
  `dt_dev_add_history_item`, `dt_control_log`, `dt_toast_log`, `dt_conf_get_float` for `near_delta`,
  `DT_PIXEL_APPLY_DPI`, `DT_GUARD_GUI_UPDATE` and friends, critical sections) and copies `gui_init`'s non-widget values
  and `process()`'s preview-buffer capture. On every bump: diff `ashift.c` (and `ashift_lsd.c`, `ashift_nmsimplex.c`)
  against the previous pin; every GUI call reachable from the functions perspective.c calls (structure and fit button
  handlers, `mouse_moved`, `button_pressed`, `button_released`, `gui_focus`, `gui_changed`,
  `_event_process_after_preview_callback`, `_get_points`) must still be covered by a macro, and the struct fields it
  sets in `pv_g_new` must still exist. A missed GUI call crashes (GTK is never initialised); test C33 runs all of them.
- Any bridge file that compiles an upstream module source itself (`p6h_actions.c` with `channelmixerrgb.c`,
  `p6i_liquify.c` with `liquify.c`, `perspective.c` with `ashift.c`) calls that module's *static* functions, which the
  prototype check cannot see: a changed signature shows up only as a compile error. It must also carry the module's
  per-target flags from `src/iop/CMakeLists.txt` (`target_compile_options`, for example channelmixerrgb's
  `-fno-fast-math -ffp-contract=off` since master `5efe83d`), so its numbers match desktop's.
- Two checks to run between the old and the new darktable tree (both need the trees unpacked, see their headers):
  `tools/upstream-verbatim-check.py` (every "copied verbatim" block, line by line) and
  `tools/upstream-prototype-check.py` (every `dt_*` function the bridge calls). The 5.8 assessment
  (`docs/experiments/DT58-upstream-assessment.md`) shows their output and what to do with it.
