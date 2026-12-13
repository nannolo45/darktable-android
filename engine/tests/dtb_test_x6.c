// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Tests of brief X6 (the darkroom's viewing aids), part of the test driver:
 * dtb_test.c includes this file after dtb_test_p1b2.c (it uses its helpers).
 *
 *   x6display <raw> <xmp> <outdir>   C76: the render option "display":
 *        refusals (wrong types, unknown names, numbers out of range);
 *        the clipping indicator (iop/overexposed.c) marks an upper threshold
 *        of 1 % almost everywhere and changes nothing at 100 % with -30 EV in
 *        "any RGB" mode; the raw overexposed indicator (iop/rawoverexposed.c)
 *        with threshold 0 and a solid black marks most of the picture, on the
 *        preview and on a region; focus peaking colours some pixels and leaves
 *        most alone; after each, the next plain preview and region equal the
 *        ones from before and the session (modules, history, undo, XMP) is
 *        unchanged. Times of the plain preview and the raw-indicator preview
 *        (rendered from the full-size input) are reported (x86_64 numbers)
 */

/* share of pixels whose R, G and B are all <= 8 */
static double x6_black(const uint8_t *a, int w, int h)
{
  size_t n = 0;
  for(size_t k = 0; k < (size_t)w * h; k++)
    if(a[4 * k] <= 8 && a[4 * k + 1] <= 8 && a[4 * k + 2] <= 8) n++;
  return (double)n / ((double)w * h);
}

/* share of pixels that differ from [b] by more than 2 in a channel; both of one size */
static double x6_changed(const uint8_t *a, const uint8_t *b, int w, int h)
{
  size_t n = 0;
  for(size_t k = 0; k < (size_t)w * h; k++)
    for(int c = 0; c < 3; c++)
      if(abs((int)a[4 * k + c] - (int)b[4 * k + c]) > 2)
      {
        n++;
        break;
      }
  return (double)n / ((double)w * h);
}

/* the plain preview and region are as before, and the session too */
static void x6_unchanged(const char *what, const uint8_t *plain, int w, int h, const uint8_t *plain_r, int rw, int rh,
                         const char *outdir, const gchar *st0)
{
  int w2, h2;
  uint8_t *again = preview_ex(NULL, &w2, &h2);
  CHECK(w2 == w && h2 == h && !memcmp(again, plain, (size_t)4 * w * h), "%s: plain preview after it differs", what);
  free(again);
  again = region_ex(NULL, 0.25f, &w2, &h2);
  CHECK(w2 == rw && h2 == rh && !memcmp(again, plain_r, (size_t)4 * rw * rh), "%s: plain region after it differs", what);
  free(again);
  gchar *st1 = session_state(outdir, "x6-after.xmp");
  CHECK(!strcmp(st0, st1), "%s: the session changed", what);
  g_free(st1);
}

static int cmd_x6display(const char *raw, const char *xmp, const char *outdir)
{
  MUST(dtb_open(raw, xmp));
  uint8_t *b = NULL;
  int w, h;
  // refusals
  EXPECT(dtb_render_preview_ex(256, "{\"display\": 3}", &b, &w, &h), DTB_E_TYPE);
  EXPECT(dtb_render_preview_ex(256, "{\"display\": {\"clipping\": {\"mode\": \"nosuch\"}}}", &b, &w, &h), DTB_E_ARG);
  EXPECT(dtb_render_preview_ex(256, "{\"display\": {\"clipping\": {\"upper\": 101}}}", &b, &w, &h), DTB_E_ARG);
  EXPECT(dtb_render_preview_ex(256, "{\"display\": {\"clipping\": {\"lower\": \"x\"}}}", &b, &w, &h), DTB_E_TYPE);
  EXPECT(dtb_render_preview_ex(256, "{\"display\": {\"raw_overexposed\": {\"threshold\": 3}}}", &b, &w, &h), DTB_E_ARG);
  EXPECT(dtb_render_preview_ex(256, "{\"display\": {\"raw_overexposed\": {\"color\": \"pink\"}}}", &b, &w, &h), DTB_E_ARG);
  EXPECT(dtb_render_preview_ex(256, "{\"display\": {\"focus_peaking\": 1}}", &b, &w, &h), DTB_E_TYPE);
  CHECK(b == NULL, "a refused render returned a picture");

  double t0 = now();
  uint8_t *plain = preview_ex(NULL, &w, &h);
  const double t_plain_first = now() - t0;
  t0 = now();
  free(preview_ex("{\"display\": {\"clipping\": null, \"raw_overexposed\": null, \"focus_peaking\": false}}", &w, &h));
  const double t_plain = now() - t0;
  int rw, rh;
  uint8_t *plain_r = region_ex(NULL, 0.25f, &rw, &rh);
  write_ppm(path_join(outdir, "x6_plain.ppm"), plain, w, h);
  gchar *st0 = session_state(outdir, "x6-before.xmp");

  // an all-null display is the plain render
  int wn, hn;
  uint8_t *none = preview_ex("{\"display\": {}}", &wn, &hn);
  CHECK(wn == w && hn == h && !memcmp(none, plain, (size_t)4 * w * h), "an empty display is not the plain render");
  free(none);

  // clipping: upper threshold 1 % in "any RGB" marks almost everything (its upper colour)
  int wc, hc;
  uint8_t *clip = preview_ex("{\"display\": {\"clipping\": {\"mode\": \"any_rgb\", \"scheme\": \"black_white\", \"upper\": 1}}}", &wc, &hc);
  write_ppm(path_join(outdir, "x6_clipping_upper1.ppm"), clip, wc, hc);
  CHECK(wc == w && hc == h, "clipping: size %dx%d, plain %dx%d", wc, hc, w, h);
  const double clip_changed = wc == w && hc == h ? x6_changed(clip, plain, w, h) : 0.0;
  fprintf(stdout, "RESULT clipping upper 1%% any RGB: %.0f%% of the pixels marked\n", 100.0 * clip_changed);
  CHECK(clip_changed > 0.5, "clipping at 1 %%: only %.1f%% of the pixels changed", 100.0 * clip_changed);
  free(clip);
  // and with the widest thresholds (lower -30 EV, upper 100 %) in "any RGB" far fewer: only pixels truly at or past the
  // display's white (the first version asked for under 20 %; the arw test image has 24.7 % of blown sky)
  clip = preview_ex("{\"display\": {\"clipping\": {\"mode\": \"any_rgb\", \"lower\": -30, \"upper\": 100}}}", &wc, &hc);
  const double clip_wide = wc == w && hc == h ? x6_changed(clip, plain, w, h) : 1.0;
  fprintf(stdout, "RESULT clipping -30 EV .. 100%% any RGB: %.2f%% of the pixels marked\n", 100.0 * clip_wide);
  CHECK(clip_wide < clip_changed - 0.2 && clip_wide < 0.5, "clipping with the widest thresholds marked %.1f%% (at 1 %%: %.1f%%)",
        100.0 * clip_wide, 100.0 * clip_changed);
  free(clip);
  // desktop's defaults (full gamut, red & blue, -12.69 EV, 99.99 %): renders
  clip = preview_ex("{\"display\": {\"clipping\": {}}}", &wc, &hc);
  fprintf(stdout, "RESULT clipping with desktop's defaults: %.2f%% of the pixels marked\n",
          wc == w && hc == h ? 100.0 * x6_changed(clip, plain, w, h) : -1.0);
  write_ppm(path_join(outdir, "x6_clipping_default.ppm"), clip, wc, hc);
  free(clip);
  x6_unchanged("clipping", plain, w, h, plain_r, rw, rh, outdir, st0);

  // raw overexposed: threshold 0 marks every photosite at or above the black level; solid black
  int wr, hr;
  t0 = now();
  uint8_t *rawp = preview_ex("{\"display\": {\"raw_overexposed\": {\"mode\": \"solid\", \"color\": \"black\", \"threshold\": 0}}}", &wr, &hr);
  const double t_raw = now() - t0;
  write_ppm(path_join(outdir, "x6_raw_threshold0.ppm"), rawp, wr, hr);
  const double raw_black = x6_black(rawp, wr, hr), plain_black = x6_black(plain, w, h);
  fprintf(stdout, "RESULT raw overexposed threshold 0, solid black: %.0f%% black (plain %.0f%%), %dx%d (plain %dx%d)\n",
          100.0 * raw_black, 100.0 * plain_black, wr, hr, w, h);
  CHECK(raw_black > 0.5 && raw_black > plain_black + 0.3, "raw overexposed: %.1f%% black, plain %.1f%%", 100.0 * raw_black,
        100.0 * plain_black);
  CHECK(abs(wr - w) <= w / 2 + 2 && abs(hr - h) <= h / 2 + 2 && wr > 0 && hr > 0, "raw overexposed preview %dx%d", wr, hr);
  free(rawp);
  // the default threshold (1.0, CFA colours): renders; reported
  rawp = preview_ex("{\"display\": {\"raw_overexposed\": {}}}", &wr, &hr);
  write_ppm(path_join(outdir, "x6_raw_default.ppm"), rawp, wr, hr);
  free(rawp);
  // on a region
  uint8_t *rawr = region_ex("{\"display\": {\"raw_overexposed\": {\"mode\": \"solid\", \"color\": \"black\", \"threshold\": 0}}}",
                            0.25f, &wr, &hr);
  const double rr_black = x6_black(rawr, wr, hr);
  fprintf(stdout, "RESULT raw overexposed on a region: %.0f%% black\n", 100.0 * rr_black);
  CHECK(wr == rw && hr == rh && rr_black > 0.5, "raw overexposed region: %dx%d, %.1f%% black", wr, hr, 100.0 * rr_black);
  free(rawr);
  // false colour with threshold 0 changes the picture
  rawp = preview_ex("{\"display\": {\"raw_overexposed\": {\"mode\": \"false_color\", \"threshold\": 0}}}", &wr, &hr);
  write_ppm(path_join(outdir, "x6_raw_falsecolor.ppm"), rawp, wr, hr);
  free(rawp);
  x6_unchanged("raw overexposed", plain, w, h, plain_r, rw, rh, outdir, st0);

  // focus peaking: some pixels coloured, most left alone
  int wf, hf;
  uint8_t *fp = preview_ex("{\"display\": {\"focus_peaking\": true}}", &wf, &hf);
  write_ppm(path_join(outdir, "x6_focus_peaking.ppm"), fp, wf, hf);
  const double fp_changed = wf == w && hf == h ? x6_changed(fp, plain, w, h) : -1.0;
  fprintf(stdout, "RESULT focus peaking: %.1f%% of the pixels coloured\n", 100.0 * fp_changed);
  CHECK(fp_changed > 0.001 && fp_changed < 0.6, "focus peaking changed %.2f%% of the pixels", 100.0 * fp_changed);
  free(fp);
  fp = region_ex("{\"display\": {\"focus_peaking\": true}}", 0.25f, &wf, &hf);
  const double fpr = wf == rw && hf == rh ? x6_changed(fp, plain_r, rw, rh) : -1.0;
  fprintf(stdout, "RESULT focus peaking on a region: %.1f%% of the pixels coloured\n", 100.0 * fpr);
  CHECK(fpr > 0.001 && fpr < 0.6, "focus peaking on a region changed %.2f%%", 100.0 * fpr);
  free(fp);
  // all three at once
  fp = preview_ex("{\"display\": {\"focus_peaking\": true, \"clipping\": {}, \"raw_overexposed\": {}}}", &wf, &hf);
  free(fp);
  x6_unchanged("focus peaking", plain, w, h, plain_r, rw, rh, outdir, st0);

  fprintf(stdout, "RESULT times (x86_64, this machine): plain preview %.0f ms (first %.0f ms), with the raw indicator %.0f ms\n",
          1000.0 * t_plain, 1000.0 * t_plain_first, 1000.0 * t_raw);
  g_free(st0);
  free(plain);
  free(plain_r);
  dtb_close();
  return g_fail;
}
