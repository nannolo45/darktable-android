# P9c report: histograms behind the graphs, the tone equalizer's cursor and auto-adjust wands, precise dragging

Brief: `docs/briefs/P9c-graph-histograms-pickers.md`. Branch `p9c-graph-histograms-pickers`.

## 1. Asked and delivered

| Item | State |
|---|---|
| Tone equalizer: mask histogram behind the advanced tab's curve | done. Engine action `toneequal: mask_histogram` (toneequal.c `compute_luminance_mask` + `compute_log_histogram_and_stats`, copied verbatim, on the module's input); drawn as desktop: filled from the bottom, `count / max * 0.96`, over -8..0 EV |
| its low/high bounds marks | done: desktop draws a warning sign (orange) when the 95 % point is above -0.1 EV or the 5 % point under -7.9 EV; the app draws an orange diamond with an exclamation mark in the same corner (screen rules forbid paths) |
| Cursor on the photo + graph line | done. A finger resting on the photo (tone equalizer open, photo at fit) reads the exposure of the module's mask there (the module's own picker on its input, as the existing drag; nothing written) and shows `%+.1f EV` at the finger (desktop's text) and a vertical line on the graph (thicker, orange, at the edge outside -8..0 EV, as desktop); the nearest node is highlighted; the line under the graph says "under the finger: x EV, correction y EV". The drag on the photo sets the same cursor. |
| Masking tab: histogram/spread display and the two auto-adjust buttons | partly, by desktop's layout: at the pinned upstream the masking tab draws no histogram and the wands of "mask exposure compensation" / "mask contrast compensation" sit on the **advanced** tab (gui_init: both sliders are added to the advanced page). Built there: engine action `toneequal: auto {which}` (auto_adjust_exposure_boost / auto_adjust_contrast_boost), override `action_button` with `quad: true`, a wand icon (`ui-icons/svg/wand.svg`) at the slider's right. On a module that is off the wand switches it on and does nothing else, as desktop. |
| Overlapping readout text | done: the editor's graph, band labels and readout are in one Column (they were emitted one after the other into whatever Box the panel had, so the l1/modern panel stacked them on each other). Screenshots in both skins, dark and light. |
| Engine action through bridge + engine-api + JniEngine + FakeEngine + contract test | done. The actions are module actions (engine-api.md 6.3), so they travel through the existing `dtb_module_action` / `moduleAction` path: no new bridge function and no JniEngine change were needed. FakeEngine stand-in (`FakeGraphHistograms`), contract test `graphHistogramsAndToneEqualizerAuto` (runs on FakeEngine in p2a and on JniEngine in p2b's emulator), bridge test C61, engine-api.md 6.3. |
| Audit of the other graph modules | done, table below; built: saturation curve's histogram, colour zones' histogram |
| Precise dragging (coordinator's addition) | done on curves (tone, rgb, base, saturation), rgb levels' handles, the tone equalizer graph and its drag on the photo, the band editors (contrast equalizer, colour zones, colour equalizer, lowlight, raw denoise, denoise). Gain 0.4, counted from where the finger crossed the touch slop (dead zone = the slop, no jump). Not a setting (see 5). Unit tests of the mapping. |
| Full panel width for the curve graphs in the modern skin | done: in the l1 (modern phone) layout the panel's height (`size.l1PanelMaxHeight` 300 dp minus the tabs) made the square graph about 204 dp, 55 % of a 374 dp panel; the curve graphs now take the whole width at that height (desktop's curve graphs may be wider than tall: their aspect is a setting). Darktable skin unchanged (square). |

### Audit (desktop at the pinned upstream vs the app)

| Module | Desktop draws behind the graph | Desktop's picker / cursor on the graph | App before | P9c |
|---|---|---|---|---|
| tone curve | the module's input histogram (Lab) | picker band + mean line + "in → out" | picture's output histogram; picker marks | unchanged (see 5: module histogram) |
| rgb curve | the module's input histogram (RGB) | picker band + line | picture's output histogram; picker marks | unchanged (see 5) |
| rgb levels | input histogram | black/grey/white pickers set the levels, no mark on the graph | histogram; pickers (P6a) | unchanged, nothing missing but the histogram's source |
| base curve | nothing | nothing | nothing | nothing to build |
| saturation curve | its saturation histogram (`_update_sat_histogram`, log1p) | picked saturation band + line | picker marks; histogram skipped in P6f | **built**: `satcurvergb: histogram`, drawn as desktop (log1p / max) |
| colour zones | the module's LCh histogram on the "select by" axis (hidden while its picker is on) | picker marks | picker marks | **built**: `colorzones: histogram` (the pipe's `_histogram_collect`, LCh, 256 bins), the select-by channel, log scale, not while its picker is armed |
| colour equalizer | nothing behind | picker hue band + line; a hover line at the hue under the mouse on the image (`mouse_moved`, `cursor_hue`) | neither | not built (see 5) |
| contrast equalizer | nothing | hover brush only | brush | nothing to build |
| lowlight | nothing | hover brush only | brush | nothing to build |
| raw denoise, denoise (profiled) | nothing | hover brush only | brush | nothing to build |

## 2. How to reproduce

```
# JVM and screenshot tests (stand-in engine)
cd app && gradle :engine-api:test :schema:test :darkroom:testDebugUnitTest --tests '*P9c*'
# bridge test (Linux build of darktable and the bridge, as g0's linux job)
engine/tests/run_tests.sh C61
```

New tests: `app/darkroom/src/test/.../P9cGraphsTest.kt` (gain mapping, mask histogram heights and warnings, cursor
axis, colour zones channel; on the stand-in: histogram only while on, cursor writes nothing, the wands one item each,
the photo drag's gain), `app/darkroom/src/screenshotTest/.../P9cScreenshotTest.kt` (tone equalizer histogram and
cursor in both skins dark/light, the wands pressed, saturation curve and colour zones histograms, tone curve's width in
the modern skin and a precise drag), contract `graphHistogramsAndToneEqualizerAuto`, bridge `C61 p9cgraphs`.
Existing touch tests that dragged a node to the finger now drag with `preciseDrag` (the finger travels 1 / 0.4 of the
node's way): P3e curves and levels, P3e bands, P6f base curve. Their expectations (where the node ends) are unchanged.

## 3. Results

- p2a run 47438165847 (commit a023b10): 938 JVM and screenshot tests, 0 failed (P9cGraphsTest 8, P9c screenshots
  4 x 5, the adapted P3e/P6f touch tests green; FakeEngineContractTest 37 including the new contract test). Screenshots
  in release `app-preview-a023b10ec0bb` (`phone-*-p9c-*.png`): the mask histogram with the cursor's line (orange at
  the 0 EV edge for a +0.5 EV point) and `+0.5 EV` at the finger, the labels and the readout on separate lines, the
  wand beside "mask exposure compensation", the modern skin's tone curve at the panel's width.
- g0 run 47435044149: the bridge builds for arm64-v8a and x86_64 (the first attempt failed on the missing
  `dt_control_log` declaration, see 4); bridge test C61: see the pull request.

## 4. Upstream notes

- `src/common/fast_guided_filter.h` and `eigf.h` call `dt_control_log` without including `control/control.h`;
  toneequal.c gets it from its own includes. `engine/src/p9c_actions.c` includes it first.
- toneequal.c keeps the mask histogram only in its GUI data (`g->histogram`, from the preview pipe's cached mask);
  headless there is none, so the bridge recomputes the mask on the module's input in its preview pipe (same
  functions, same piece data: `d->scale` and `d->radius` are those `modify_roi_in` set for that run).
- The wands are on the advanced tab, not the masking tab, and the masking tab draws no histogram at this pin.

## 5. Not built, and open questions

- **Precise-drag gain as a setting**: not added. It would need a new app setting, its settings row and plumbing into
  every graph's gesture code; the constant `PreciseDrag.GAIN` (0.4) is one line to change. Why 0.4: on a 330..390 dp
  graph a fingertip's ~1 mm jitter becomes ~2.5 dp on the node; a quarter of the range (a typical correction) is 0.6
  graph widths of travel, the whole range 2.5 widths (the finger may leave the graph; the drag goes on). 0.3 makes
  mid-sized moves longer than the graph; 0.5 keeps more of the overshoot the owner reported. A node dragged off the
  graph is still removed when the **node** (not the finger) leaves it; long press still removes a node.
- **Tone curve / rgb curve / rgb levels histogram source**: desktop draws the module's own input histogram; the app
  still draws the final picture's (engine-api 6.4). The colour zones action (`_histogram_collect`) would serve them
  too (one line per module in C), but tone curve's Lab scaling, rgb curve's log x axis and the zoom need their own
  drawing checks: a follow-up.
- **Colour equalizer**: its picker's hue band and its hover line need the module's UCS hue of the picked colour
  (`_pipe_RGB_to_Ych`, the ANGLE_SHIFT mapping) on the app side or a new action; not cheap here.
- The cursor is read when the finger touches the photo (one picker run per touch while the tone equalizer is open at
  fit; an answer older than the newest touch is dropped); a pinch also triggers one read. Is that acceptable on the phone, or should the read
  wait for a short hold?
