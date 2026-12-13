# X6: darkroom viewing aids (pull request description)

Branch `x6-darkroom-view-aids`. `gh` cannot open pull requests on the build workspace, so this file is the PR
description. The reviewer merges.

## Read this first: what is not done or only partly done

- **Soft proofing and gamut check (item 5): not done.** The bridge renders on `DT_DEV_PIXELPIPE_EXPORT` pipes.
  colorout's `_request_output` / `commit_params` only applies the proof profile and the gamut check to FULL and PREVIEW
  pipes (`dev->gui_attached` and the pipe type). Supporting them would mean bridge pipes that pretend to be GUI pipes,
  or a patch to upstream. Both are deeper than this package. The view sheet says "soft proofing and gamut check are not
  available yet". Colour assessment (the ISO 12646 frame) is done.
- **Scopes (item 1) are computed by the app**, from the 8-bit sRGB preview, not from darktable's float pipe output in
  the histogram profile. This means:
  - The binning follows libs/scopes: histogram with 256 bins and log1p scaling; waveform with 160 tones, at most 360
    bins, and white at 8/9 of the height; vectorscope in u*v* (D50), JzAzBz (D65) or RYB with the Gossett hue table.
  - Values above 1.0 and below 0 are lost, as they are in any 8-bit picture.
  - The waveform's brightness uses a square root in place of desktop's HLG curve.
  - The vectorscope's radius is scaled so the farthest sRGB primary or secondary reaches the edge.
- **Global colour picker (item 6): done, with a difference.** Values come from the 8-bit display preview (display
  RGB, Lab/LCh D50 from sRGB). Desktop reads the pipe's float output in the histogram profile. Saved samples last for
  the session only. Desktop keeps them for the session too, but has "restrict scope to selection", which is not here.
- **Assessment border size**: the border is `size.assessmentBorder` 40 dp of grey with a 10 dp white frame. Desktop
  takes it from a preference (it is not hard-coded). The values are tokens; the reviewer may want other numbers.
- **Zoom chips (item 7)**: fit, fill, 50 %, 100 % and 200 % of the photo's pixels. A chip below fit (50 % of a small
  photo) shows fit.
- I could not look at the CI screenshots on the build workspace: the artifact host is blocked by its network proxy.
  The screenshot tests run and pass. **Please look at `phone-x6-*.png` in the p2a preview release.**

## Item by item

| # | Brief item | Status |
|---|---|---|
| 2 | Raw overexposed indicator (mode CFA/solid/false colour, colour, threshold) and clipping indicator (full gamut / any RGB / luminance / saturation, three schemes, lower EV, upper %), using darktable's own `iop/rawoverexposed.c` and `iop/overexposed.c` | done (engine + sheet) |
| 3 | Guides: grid (h/v lines, subdivisions), rules of thirds, metering, perspective, diagonal, harmonious triangles, golden sections / spiral / spiral sections / mean; flip (where desktop allows it); overlay colour; contrast | done (app, port of gui/guides.c) |
| 1 | Scopes box on the photo: histogram (linear/log), waveform (horizontal/vertical), RGB parade, vectorscope (u*v* / AzBz / RYB, linear/log) with harmony guides (ten harmonies, width, rotation) on RYB. A tap cycles the mode, a drag moves the box, a switch turns it on and off | done (app maths, see above) |
| 6 | Global colour picker: tap a point or drag an area on the photo; mode RGB/Lab/LCh/HSL/HSV/Hex/none; statistic mean/min/max; add/remove samples; show samples on the photo | done (8-bit values, see above) |
| 4 | Focus peaking (darktable's `common/focus_peaking.h`, run by the bridge on the rendered picture) | done |
| 5 | Soft proofing, gamut check | **not done** (see above) |
| 5 | Colour assessment (ISO 12646 grey surround and white frame) | done |
| 7 | Zoom chips fit / fill / 50 / 100 / 200 % | done |
| – | Reached from the ⋮ photo menu ("view…", "colour picker…"), also from the l1 file menu; gestures "open the view sheet" and "show or hide the scope" can be assigned in settings › gestures | done |

The owner's rules were kept:
- No before/done buttons were added to the top bar.
- "show original" stays in the ⋮ menu.
- Every aid is off by default, so the picked-colour readout stays off. The global picker shows values only once the
  user arms it.
- The draggable split was not touched, and simplified slider mode was not changed.

## How it works

- **Engine.**
  - **The new render option.** `dtbridge.h` documents a new render option, `"display": {"clipping": {...} | null,
    "raw_overexposed": {...} | null, "focus_peaking": bool}`. It is parsed in `engine/src/x6_display.c`. The JSON
    shape is in the `dtbridge.h` comment. The LPL contract is not affected.
  - **Enabling the hidden iops.** For each render, the bridge sets `dev->overexposed` / `dev->rawoverexposed` and
    enables the hidden iops' pieces, with a hash that changes with the settings. Afterwards it restores everything.
  - **Raw indicator on the preview.** It renders on the bridge's full pipe (`dev->full.pipe`) at preview scale,
    because rawoverexposed looks up the full-resolution raw. This costs time (numbers below), and only while the
    indicator is on.
- **App.**
  - `RenderOptions.display` carries the settings (`engine-api/X6Display.kt`).
  - `DarkroomController.maskRenderOptions()` adds them when no mask or module view is shown.
  - When an aid is on and a scope or the picker needs pixels, the controller keeps a second, clean preview
    (`cleanPreview`, rendered without `display`). The scopes and the picker never read indicator marks. Pictures with
    marks are not sent to the filmstrip.
  - The choices are kept in `files/settings/view-aids.json`.
  - Expensive work runs only while it is switched on. Scope images and picker statistics are computed on
    `Dispatchers.Default`.

## How to reproduce

```
# screen rules and strings
python3 tools/app/check-screen-rules.py
python3 -I tools/l10n/check-strings.py
bash engine/tests/check_test_ids.sh
# bridge test C76 (Linux build, as CI does)
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/g0-app.yml/dispatches -f ref=x6-darkroom-view-aids -f 'inputs[tests]=C76'
# JVM unit tests and Robolectric screenshots (X6ViewAidsTest, X6ViewAidsScreenshotTest)
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/p2a-app.yml/dispatches -f ref=x6-darkroom-view-aids
```

## Results

CI runs:
- engine 49090908372: success.
- p2a-app 49093369218: success. `X6ViewAidsTest` ran 18 tests, 0 failed; `X6ViewAidsScreenshotTest` ran 6 tests,
  0 failed; no other test class failed.
- g0-app 49092558063, first C76 run: cr2 and raf passed. **arw failed** on my first assumption, that the widest
  clipping thresholds (-30 EV .. 100 %) would mark under 20 % of the pixels: the arw has 24.7 % of blown highlights,
  which darktable rightly marks. The check now asks for far fewer pixels than at 1 % (at least 20 points fewer) and
  under half the picture. Final runs are listed below.

C76 numbers. These are x86_64 numbers from the CI runner (2 cores), not phone numbers:

| image | clipping 1 % any RGB | clipping -30 EV..100 % | clipping desktop defaults | raw threshold 0 solid black (preview / region) | focus peaking (preview / region) | plain preview / with raw indicator |
|---|---|---|---|---|---|---|
| cr2 | 100 % marked | 2.22 % | 8.43 % | 100 % / 100 % black | 6.9 % / 6.5 % | 1 ms (first 135 ms) / 401 ms |
| raf | 100 % | 0.00 % | 0.00 % | 100 % / 100 % | 0.7 % / 5.3 % | 1 ms (first 292 ms) / 1542 ms |
| arw | 100 % | 24.70 % | 24.73 % | 100 % / 100 % | 6.4 % / 5.0 % | 1 ms (first 151 ms) / 862 ms |

After every case, the plain preview and region and the session's XMP are byte-identical to before. The safety test
"RAW files unchanged" passed.

Final runs on commit bd9f630:
- g0-app 49095425998: linux job success, with C76 passing on cr2, raf and arw (cr2 and raf numbers matched the first run within a few ms); engine and apk jobs success.
- apk-only 49095427505: success.

The raw indicator's cost on the preview, measured on the runner, is 0.4 to 1.5 s, because it renders the full-size input at preview scale. Expect that while the indicator is on; the phone is not measured.

## Upstream surprises

- `iop/colorout.c` (`commit_params` / `_request_output`): soft proof and gamut check apply only to
  `DT_DEV_PIXELPIPE_FULL` / `PREVIEW`, never to export pipes, which the bridge uses.
- `iop/rawoverexposed.c` `process`: it backtransforms through `dev->full.pipe` and reads the `DT_MIPMAP_FULL` raw
  buffer. The bridge must point `dev->full.pipe` at the pipe it renders, and use its full pipe for a preview.
- `iop/overexposed.c` and `iop/rawoverexposed.c` `commit_params`: both enable their piece only on a GUI-attached FULL
  pipe. The bridge enables the piece itself, as it does for bypass.
- `common/focus_peaking.h` `dt_focuspeaking`: it takes a cairo context and reads `darktable.gui->filter_image`. The
  bridge gives it a cairo image surface over the rendered buffer and a minimal `darktable.gui` stand-in.

## Open questions for the reviewer

1. Soft proofing: is a later package with a bridge "proof" pipe acceptable, or should it be a `patches/` change to
   colorout?
2. Scopes from the 8-bit preview versus a bridge call that returns darktable's own scope data (float, histogram
   profile). The latter is more faithful but costs a JNI round trip per preview.
3. Assessment border sizes (tokens `size.assessmentBorder` / `size.assessmentFrame`).

🤖 Generated with [Claude Code](https://claude.com/claude-code)

https://claude.ai/code/session_01SnXMKstpMJq1CUbyorpqL9
