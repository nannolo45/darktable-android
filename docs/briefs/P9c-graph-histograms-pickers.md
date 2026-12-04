# Brief P9c: histograms behind the graphs, the tone equalizer's cursor and auto-adjust buttons, precise dragging

Owner's report (phone, modern skin, tone equalizer › advanced tab): "Tone equalizer doesn't have a picker (like in the
desktop version) nor shows the graph with the tones. I suspect the same can be said for other curve modules." In his
screenshot the readout ("-6 EV: -0,13 EV") is drawn over the band labels above the graph. Added the same day: "it's
super easy to overshoot a correction right now" (tone curve graph about 60 % of the panel's width, nodes close
together).

Reference: desktop darktable at the pinned upstream, `src/iop/toneequal.c` (`area_draw`, `gui_post_expose`,
`compute_log_histogram_and_stats`, `auto_adjust_exposure_boost`, `auto_adjust_contrast_boost`), and the manual page
of the tone equalizer.

1. **Tone equalizer, as on desktop:**
   - advanced tab: the module's luminance-mask histogram (EV, -8..0) behind the curve, with desktop's warnings where
     the mask runs past the first or last node;
   - the cursor: a finger resting on (or dragging) the photo shows the exposure under it on the photo and as a vertical
     line on the graph (orange at the edge when outside -8..0 EV), the nearest node highlighted; the existing drag on
     the photo (`toneEqStart/Move/End`, `ToneEqMath.exposureOf`) is reused;
   - the "auto-adjust" wands (desktop's quad buttons) of "mask exposure compensation" and "mask contrast compensation";
     desktop puts them, and the sliders, on the advanced tab (the masking tab draws no histogram at this pin);
   - the readout no longer drawn over the band labels (both skins, light and dark).
   Engine: module actions `toneequal: mask_histogram`, `toneequal: auto {which}` (engine/, engine-api.md 6.3,
   FakeEngine stand-in, contract test, bridge test C61).
2. **Audit of the other graph modules** (histogram behind the graph; picker / on-image readout marking the graph):
   build every gap that is cheap after item 1, list the rest with reasons in the report.
3. **Precise dragging** on every graph editor (curves, levels, tone equalizer graph and its drag on the photo, band
   editors): relative drag with a reduced gain (the node keeps its place and moves a fraction of the finger's travel),
   a dead zone of the touch slop before any change; in the modern skin the curve graphs take the panel's whole width.
   Unit-test the gain mapping.

Tests: JVM unit tests and screenshot tests for the new drawing, the contract test for the engine actions; short CI
(p2a, g0 bridge tests). Branch `p9c-graph-histograms-pickers`, report in
`docs/experiments/P9c-graph-histograms-pickers-REPORT.md`.
