# P6g: leftovers of P6a and follow-ups of P6f (pull request description)

Branch `p6g-p6a-leftovers` from main 79ed47e. Last code commit **c493d31** (later commits change this report only). Brief: `docs/briefs/P6g-p6a-leftovers.md`.

Measurements: **workspace** = build workspace, x86_64, 2 cores (a Linux build of the pinned darktable and the bridge was
made there; C48 and C49 ran there on the arw before CI); **CI** = GitHub runners, x86_64; **emulator** = CI's x86_64
Android emulator. None of them is a phone.

## 1. Failures, limits and shortfalls (read first)

1. **The graduated line needed three emulator rounds.** p2b 46248239016 and 46256572626 (t2) failed: a finger on the
   line's end did nothing on the emulator although the Robolectric drag test passed. The diagnosis run 46260009307
   showed the photo composable never saw the line as shown: it read the line's state only while drawing the line, so the
   line's arrival did not recompose it (Robolectric passed because something else recomposed). Fixed in c493d31 (the
   state is read in the composition); p2b 46263361924 then green. All other items worked first time on the emulator.

2. **colour harmonizer "import" is not built** (as the brief allowed): desktop's "set from vectorscope" reads the harmony
   guide of its histogram panel's vectorscope (`dt_lib_histogram_get_harmony`), which the app does not have. The button
   is hidden (override `hide`, with the reason). "analyze" is built.
3. **spektrafilm's pickers: built, by calling, not copying, the simulation.** The solvers' 30 lines
   (`_solve_boost_for_lightness`, `_solve_scale_for_lightness`) are copied; they run on the film simulation the module
   itself built for its piece of the bridge's pipe (`d->sim`, `_ensure_sim` in the compiled module), not on a copy of
   `_ensure_sim` and the pack loading behind it (about 650 lines with its helpers). The bridge finds `d->sim` by C's
   layout rules behind the parameters and the lock of `dt_iop_spektrafilm_data_t` (checked at run time: the piece's data
   starts with the module's parameters). C48 compares with desktop's `color_picker_apply` compiled from source, whose
   `_ensure_sim` is given the same piece sim: it checks the callback's arithmetic and targets, not the sim's
   construction. An independent check: the picked highlight reaches exactly the target lightness (0.9700 / 0.9950) on
   all three images (C49). No data pack: `DTB_E_STATE` "no film simulation".
4. **One more history item when the module is off.** levels, basic adjustments and colour harmonizer need the module's
   input in the pipe, so the action switches the module on first (its own item, as rgb levels' "auto" in P6a); desktop
   enables it in the same item. The tests switch the modules on first.
5. **C49 changed once on purpose** (3f27e95): color balance's contrast fulcrum picker moved `grey` 18 -> 17.39 (cr2) and
   20.74 (raf), which changes no 8-bit pixel by more than 2 (g0 46245587728); the case now checks that the parameter left
   its default instead of the picture. The comparison with desktop's callback for this picker is unchanged: C48
   `colorbalance_grey` 0 difference on cr2, raf, arw (and every other colour balance case, patches included).
6. **Graduated density: desktop's right-button drag (draw a new line from scratch) has no touch gesture.** Ends and
   the whole line are dragged as with the left button. Graduated density's hue picker (not in the brief) is still not
   built.
7. Changes outside `app/`, `schema/`, `engine/`: `tools/module-audit.py` (verdicts), `tools/app/emulator-p2b.sh`
   (P6gTapTest), `.github/workflows/g0-app.yml` (fetches the pinned spektrafilm pack, `DTA_SF_XDG`, for C48 and C49 only;
   cache key gains `dtb_test_p6g.c`), docs. No change under `upstream/`; the LPL contract and the layout are unchanged.
   One change in P6a's bridge code: `dtb__module_input` (pickers.c) renders again with the pipe cache dropped from the
   module on when the module's `process()` did not run (its output came from the cache after a history change): found
   when spektrafilm's second pick in one session saw no `process()`.

## 2. Item by item

| # | Item | State |
|---|---|---|
| 1.1 | levels "auto" | **done** |
| 1.2 | basic adjustments "auto" and its area tool | **done** |
| 1.3 | colour harmonizer "analyze" / "import" | analyze **done**; import **not built** (1.2) |
| 1.4 | color balance "optimize luma", "neutralize colors" (+ the seven pickers whose patches they use) | **done** |
| 1.5 | spektrafilm's two pickers | **done** (by calling the module's sim, 1.3) |
| 2 | graduated density on-photo line | **done**: line drawn on the photo, ends and whole line dragged, one item per drag, sliders follow (1.6: no right-button "new line") |
| 3.1 | rgb curve zoom reset | **done**: two two-finger taps (a one-finger double tap already resets the channel's curve on every curve graph, so it stays); the module's reset clears the zoom too (rgbcurve.c gui_reset) |
| 3.2 | stand-in `default_pos` | **done**: bauhaus' combobox `defpos` is the default *value* for a combobox from parameters (`dt_bauhaus_combobox_from_params`, reset by `dt_bauhaus_combobox_set_from_value`), read as such: denoise (profiled) starts in wavelets |
| 3.3 | raw denoise's "only works for raw images" | **done**: new override `raw_pages` shows the stack page desktop's `reload_defaults` chooses (`dt_image_is_raw`): the graph for raws, the sentence otherwise |
| 4 | tests | see 4 |

### 2.1 Bridge (`engine/src/p6g_actions.c`, `dtbridge.h`, `engine-api.md` 5.4)

| Module | Action | Desktop code (copied verbatim unless said) |
|---|---|---|
| levels | `auto` | `_histogram_collect` (pixelpipe_hb.c) with the module's histogram params (256 bins), `dt_iop_levels_compute_levels_manual`; manual mode only |
| basicadj | `auto {area?}` | process()'s `_auto_exposure` and helpers (basicadj.c 678-1212); `_get_selected_area` adapted to take the box (as rgb levels in P6a) |
| colorharmonizer | `analyze` | `_update_histogram` (adapted: histogram returned, not put in the panel), `_auto_detect_harmony`, `_score_harmony`, `get_harmony_nodes`, `_build_hue_luts` and the RYB helpers |
| colorbalance | `pick {which, area, patches?}` | the nine `apply_*` functions; their widget calls are no-ops; the panel's patches come in and go out as JSON |
| spektrafilm | `pick {which: boost|scale, area}` | the two solvers on the module's own `d->sim` |
| graduatednd | `get_line`, `set_line {line, whole?}` | `_set_points_from_grad`, `_set_grad_from_points` on the bridge's preview pipe; `whole` keeps the rotation as `button_released` |

### 2.2 App

- Overrides: `levels.json`, `basicadj.json` (`action_button` "auto", basicadj's area tool as a picker), `colorharmonizer.json`
  (`action_button` "analyze", import hidden), `spektrafilm.json` (two pickers), new `colorbalance.json` (nine pickers,
  `panel_state: "patches"`), new `rawdenoise.json` (`raw_pages`), `graduatednd.json` (note). README documents
  `panel_state` and `raw_pages`.
- `PickerAction.panelState` / `DarkroomState.panelState`: what desktop's panel remembers between picks, per instance,
  for the app's run, cleared by the module's reset. Color balance's hue pickers sit on the hue rows of desktop's HSL
  view, which the app shows disabled (the HSL sliders are still not built, audit).
- `GraduatedLine.kt` + `Photo.kt`: while the panel is open the line desktop draws (get_line) is drawn with the crop
  tool's line look and square ends; a finger within half a touch target of an end takes that end, near the segment the
  whole line; the line follows the finger; on lift `set_line` (one history item); the sliders follow the parameters.
  A second finger cancels the drag and pans/zooms as before.
- `CurveEditor.kt`: two-finger tap detection inside rgb curve's pinch (no movement beyond the touch slop).

## 3. How to reproduce

```
tools/fetch-darktable.sh /tmp/dt && tools/build-engine-linux.sh --deps-only
DTA_WORK=/tmp/dta-work tools/build-engine-linux.sh /tmp/dt /tmp/dt-linux
tools/engine-test/fetch-paths.sh /tmp/dtt images/mire1.cr2 images/xtransIV.raf images/hlrecovery.arw \
  0001-exposure/exposure.xmp 0146-lens-metadata-xtransIV-modversion-7/lens-metadata-xtransIV-modversion-7.xmp \
  0179-spektrafilm/spektrafilm.xmp
python3 -I schema/extractor/fetch_spektrafilm_pack.py /tmp/sfxdg b15cfe18fb35ec15084f78c986b0ebc730338e6e
DTA_SF_XDG=/tmp/sfxdg engine/tests/run_tests.sh /tmp/dt-linux/bridge-build /tmp/dt-linux /tmp/dtt /tmp/res C14 C43 C48 C49
python3 -I tools/module-audit.py /tmp/dt --report docs/experiments/P5a-module-audit.md
python3 -I tools/schema-unbound-controls.py "scene-referred (sigmoid)" "modules: all" --check docs/experiments/P2j-results/unbound-controls-modules-all.txt
gh workflow run g0-app.yml --ref p6g-p6a-leftovers -f tests="C14 C43 C48 C49"
gh workflow run p2a-app.yml --ref p6g-p6a-leftovers
gh workflow run p2b-real-engine.yml --ref p6g-p6a-leftovers
```
Logs: branch `ci-logs`, `runs/<id>-a1/` (g0: `g0-linux/bridge-tests-summary.txt`, `<image>/C48.log`, `C49.log`; p2b:
`p2b-emulator/p2b-test/p6g-results.txt`; p2a: `p2a-app/screenshots/*p6g*`).

## 4. Results

| Workflow | Run | Result |
|---|---|---|
| g0-app `tests=C14 C43 C48 C49` | 46249888988 (3f27e95) | bridge suite on cr2, raf, arw: **0 FAIL** (C14, C43, C48, C49 and their parity rows PASS); its apk job failed on a Maven Central 429 (dependency download, not the code) |
| g0-app | 46245587728 (e72a0be) | C49 failed on cr2 and raf (the contrast fulcrum, 1.5); everything else PASS |
| g0-app `tests=C14 C43 C48 C49` | 46256574738 (740de54) | **success**: bridge suite 0 FAIL on 3 images; Android engines, APK and its emulator job green |
| p2a-app | 46254909055 (740de54) | **success**: 750 JVM and screenshot tests, 0 failed (P6gLeftoversTest 7, P6g screenshots 4 x 3 skins incl. a real drag on the photo in Robolectric); rule check; unbound-controls list unchanged |
| p2a-app | 46245034157 (03dcd43) | failed: the stand-in's analyze wrote the rule as a number (fixed 8dc21cb) |
| p2b-real-engine | 46263361924 (c493d31) | **success**: emulator 143 tests, 0 failed. P6gTapTest t1 levels "auto" by tap: history 12 -> 13, levels [0, 0.5, 1] -> [0.0039, 0.4902, 0.9766], preview changed; t2 graduated line, a finger on end b (0.9, 0.5) dragged 0.2 down: history 13 -> 14, rotation 0 -> -14.03, offset 59.70, drawn line now (0.09, 0.4975)-(0.9, 0.6999), preview changed |
| p2b-real-engine | 46267041257 (c493d31) | **success**: 143 tests, 0 failed; the same P6g numbers |
| p2a-app | 46267077590 (c493d31) | **success** (the final code commit; 46263312694 on it failed on a Maven Central 429 before any test) |
| p2b-real-engine | 46248239016, 46256572626, 46260009307 | failed / diagnosis: graduated line t2 (1.1); 46256572626 also t1 "Failed to inject touch input" (emulator flake, green in all other runs) |

C48 (desktop's own functions compiled from the pinned source, bound 1e-6 relative): largest difference **0** on raf,
**8.6e-08** on cr2 and arw (graduated density's offset after an end drag, 44.367321 vs 44.3673248: one float ulp; the two
copies are compiled with different flags). Cases: levels auto; basic adjustments auto (whole, two areas); colour
harmonizer analyze; color balance's nine pickers in a chain with the patches kept, then the optimizers on a fresh panel
(parameters and patches); graduated density: end b, end a, whole line (desktop's mouse_moved / button_pressed /
button_released against get_line + set_line); spektrafilm boost and scale on two areas.

C49 (through the API; every case one history item, values read back, repeatable, XMP round trip identical,
darktable-cli parity max 0 / PSNR inf for every XMP):

| | cr2 | raf | arw |
|---|---|---|---|
| levels auto | 0.0117 / 0.5039 / 0.9961 | 0.0664 / 0.3555 / 0.6445 | 0.0117 / 0.5020 / 0.9922 |
| basicadj auto (exposure, contrast) | -0.424, 0.094 | 0.528, 0.148 | -0.497, 0.080 |
| basicadj area (exposure, hlcompr) | 0.051, 0.079 | 0.733, 0 | 0.479, 0.428 |
| harmonizer analyze (rule, anchor) | 7 tetrad, 0.0194 | 3 complementary, 0.3639 | 3, 0.2083 |
| spektrafilm boost / scale | 1.167 / 1.429 | 3.143 / 3.392 | 2.091 / 2.263 |
| reached lightness | 0.9700 / 0.9950 | same | same |
| graduated: end dragged (rotation, offset) | -14.03, 59.70 | same | same |
| drawn line vs set line | 0.06 px | 0.10 px | 0.09 px |

Audit: works 61 -> 62, partly 19 -> 18 (colour harmonizer to works; spektrafilm, basic adjustments, graduated density
stay works with their gaps closed; color balance stays partly: its HSL sliders; levels stays partly: its graph).

## 5. Surprises in upstream

- `levels.c dt_iop_levels_autoadjust_callback` reads `self->histogram`, which exists only when desktop's preview pipe
  collected it (`_collect_histogram_on_CPU`: GUI attached, preview pipe); with the module off it keeps an old histogram.
- `graduatednd.c button_released` ignores `_set_grad_from_points`' failure code and writes rotation 0, offset 0 then
  (degenerate line); the bridge does the same.
- `graduatednd.c _set_grad_from_points` works in the module's input normalised by its size, so the rotation depends on
  the picture's aspect (a 45 degree line on the screen is not rotation 45).
- `colorharmonizer.c _update_histogram` runs only on desktop's preview pipe and with the panel open; "analyze" before
  the first preview waits for it (`auto_detect_pending`).
- `spektrafilm.c color_picker_apply` builds a whole new sim per pick (`_ensure_sim` on a zeroed data struct): about the
  cost of a module change; the bridge reuses the pipe's.
- The bridge's pipe cache can hand back a module's output after a history change without running `process()` (the hash
  set by `dtb__module_input` is recomputed when the pipe syncs): fixed in `dtb__module_input`.

## 6. Open questions for the reviewer

1. spektrafilm: the bridge reads `d->sim` through the layout of a private struct (parameters, lock, sim). Acceptable,
   or should a patch export an accessor (patches/, would need your agreement)?
2. color balance's patches live for the app's run per instance (desktop: until the module is reset or darkroom is left).
   Keep them across app restarts?
3. The extra "switch on" history item when levels, basic adjustments or colour harmonizer is off (1.4): fold it into one
   item (a history group) as desktop does?
4. Graduated density: a gesture for desktop's right-button "draw a new line" (for example a long press, then drag)?

🤖 Generated with [Claude Code](https://claude.com/claude-code)

https://claude.ai/code/session_01SnXMKqNhozxmWSxx7MLwm2
