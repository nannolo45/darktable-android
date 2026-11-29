// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Tests of brief P6h, part of the test driver: dtb_test.c includes this file
 * after dtb_test_p6g.c.
 *
 *   p6hhistory <raw> <xmp> <outdir>  C50: one history item per action, as
 *                                    desktop: rgb levels and levels "auto",
 *                                    basic adjustments "auto", colour
 *                                    harmonizer "analyze" on a module that is
 *                                    off (the switch on and the change are
 *                                    one item and one undo step); an action
 *                                    inside the app's own history group is
 *                                    part of that group; graduated density's
 *                                    new line (desktop's right-button drag:
 *                                    both ends new) is one item; XMP per case
 *                                    (p6h_<case>.xmp) for darktable-cli.
 *   p6hchecker <raw> <xmp> <outdir>  C51: color calibration's colour checker:
 *                                    chart list, first box, calibrate (box
 *                                    kept: one item), accept (one item, the
 *                                    matrix and illuminant as answered),
 *                                    validate (no item); on the synthetic
 *                                    chart (DTB_P6H_IMAGES) calibrate lowers
 *                                    the dE and a box off the chart does
 *                                    worse.
 *   p6hnega <raw> <xmp> <outdir>     C52: negadoctor's seven pickers, one
 *                                    item each, values read back, render
 *                                    changes; on the synthetic negative the
 *                                    film base is the orange mask.
 */

/* p6h_<name>.xmp and the bridge's render of the same state p6h_<name>_bridge.ppm, for the darktable-cli parity */
static void p6h_write(const char *outdir, const char *name)
{
  int w = 0, h = 0;
  uint8_t *px = render_full(&w, &h, NULL);
  gchar *f = g_strdup_printf("p6h_%s_bridge.ppm", name);
  write_ppm(path_join(outdir, f), px, w, h);
  g_free(f);
  free(px);
  f = g_strdup_printf("p6h_%s.xmp", name);
  MUST(dtb_xmp_write(path_join(outdir, f)));
  g_free(f);
}

static void p6h_off_case(const char *name, const char *op, const char *act, const char *args, const char *raw,
                         const char *xmp, const char *outdir)
{
  MUST(dtb_open(raw, xmp));
  int en = -1;
  module_info(op, 0, NULL, NULL, 0, &en);
  if(en) MUST(dtb_set_enabled(op, 0, 0));
  MUST(dtb_history_seal());
  const int before = history_count(NULL);
  JsonNode *r = action(op, 0, act, args, DTB_OK);
  if(r) json_node_unref(r);
  MUST(dtb_history_seal());
  const int after = history_count(NULL);
  en = -1;
  module_info(op, 0, NULL, NULL, 0, &en);
  CHECK(after == before + 1, "%s: module off, %d history items before, %d after (one expected, as desktop)", name, before,
        after);
  CHECK(en == 1, "%s: the action did not switch %s on", name, op);
  p6h_write(outdir, name);
  // one undo step back to the module off
  MUST(dtb_undo());
  const int undone = history_count(NULL);
  en = -1;
  module_info(op, 0, NULL, NULL, 0, &en);
  CHECK(undone == before && en == 0, "%s: one undo gives %d items (%d before), module %s", name, undone, before,
        en ? "on" : "off");
  fprintf(stdout, "RESULT %s: module off, history %d -> %d, one undo -> %d (module %s)\n", name, before, after, undone,
          en ? "on" : "off");
  MUST(dtb_close());
}

static int cmd_p6hhistory(const char *raw, const char *xmp, const char *outdir)
{
  // ---- item 1.1: one history item per action
  p6h_off_case("rgblevels_auto", "rgblevels", "auto_levels", "{}", raw, xmp, outdir);
  p6h_off_case("levels_auto", "levels", "auto", "{}", raw, xmp, outdir);
  p6h_off_case("basicadj_auto", "basicadj", "auto", "{}", raw, xmp, outdir);
  p6h_off_case("colorharmonizer_analyze", "colorharmonizer", "analyze", "{}", raw, xmp, outdir);
  // inside the app's own group: the action is part of it (one item for the group, nothing sealed by the action)
  {
    MUST(dtb_open(raw, xmp));
    MUST(dtb_set_enabled("levels", 0, 0));
    MUST(dtb_history_seal());
    const int before = history_count(NULL);
    MUST(dtb_history_group_begin());
    JsonNode *r = action("levels", 0, "auto", "{}", DTB_OK);
    if(r) json_node_unref(r);
    MUST(dtb_params_set("levels", 0, "{\"levels[0]\": 0.05}"));
    MUST(dtb_history_group_end(1));
    const int after = history_count(NULL);
    CHECK(after == before + 1, "group: %d items for an action and a change of the same module in one group", after - before);
    CHECK(fabs(param_num("levels", 0, "levels/0") - 0.05) < 1e-6, "group: the change after the action was lost");
    fprintf(stdout, "RESULT action in the app's group: history %d -> %d\n", before, after);
    MUST(dtb_close());
  }
  // ---- item 1.2: graduated density's new line: both ends where the finger was held and lifted
  {
    MUST(dtb_open(raw, xmp));
    MUST(dtb_set_enabled("graduatednd", 0, 1));
    MUST(dtb_params_set("graduatednd", 0, "{\"density\": 2.0}"));
    MUST(dtb_history_seal());
    const int before = history_count(NULL);
    JsonNode *r = action("graduatednd", 0, "set_line", "{\"line\": [0.3, 0.2, 0.7, 0.7]}", DTB_OK);
    MUST(dtb_history_seal());
    const int after = history_count(NULL);
    const double rot = param_num("graduatednd", 0, "rotation"), off = param_num("graduatednd", 0, "offset");
    CHECK(after == before + 1, "new line: %d items", after - before);
    CHECK(rot < -1.0, "new line falling to the right: rotation %g", rot);
    fprintf(stdout, "RESULT graduatednd new line 0.3,0.2 - 0.7,0.7: history %d -> %d, rotation %.4f offset %.4f\n",
            before, after, rot, off);
    if(r) json_node_unref(r);
    p6h_write(outdir, "graduatednd_newline");
    MUST(dtb_close());
  }
  return g_fail;
}

/* ------------------------------------------------------------------ */
/* C51: color calibration's colour checker                            */

/* "<label>avg. %f" in desktop's report (the label after [label], first match) */
static double p6h_report_avg(const char *report, const char *label)
{
  const char *p = report ? strstr(report, label) : NULL;
  p = p ? strstr(p, "avg. ") : NULL;
  double v = NAN;
  if(p) sscanf(p + 5, "%lf", &v);
  return v;
}

static const char *p6h_str(JsonNode *n, const char *k)
{
  JsonObject *o = n ? json_node_get_object(n) : NULL;
  return o && json_object_has_member(o, k) ? json_object_get_string_member(o, k) : NULL;
}

/* checker_calibrate, then checker_accept with the profile it answered; returns the calibrate answer */
static JsonNode *p6h_calibrate_accept(const char *args, int *items_calibrate, int *items_accept)
{
  MUST(dtb_history_seal());
  const int h0 = history_count(NULL);
  JsonNode *cal = action("channelmixerrgb", 0, "checker_calibrate", args, DTB_OK);
  MUST(dtb_history_seal());
  const int h1 = history_count(NULL);
  JsonObject *pr = cal ? json_object_get_object_member(json_node_get_object(cal), "profile") : NULL;
  CHECK(pr && json_object_get_boolean_member(pr, "ready"), "calibrate: no profile");
  if(pr)
  {
    gchar *pj = json_to_string(json_object_get_member(json_node_get_object(cal), "profile"), FALSE);
    gchar *a = g_strdup_printf("{\"profile\": %s}", pj);
    JsonNode *acc = action("channelmixerrgb", 0, "checker_accept", a, DTB_OK);
    if(acc) json_node_unref(acc);
    g_free(a);
    g_free(pj);
    // the matrix written as desktop's _commit_profile_callback writes it
    JsonArray *mix = json_object_get_array_member(pr, "mix");
    static const char *const rows[3] = { "red", "green", "blue" };
    double worst = 0.0;
    for(int i = 0; i < 9; i++)
    {
      gchar *path = g_strdup_printf("%s/%d", rows[i / 3], i % 3);
      worst = fmax(worst, fabs(param_num("channelmixerrgb", 0, path) - (float)json_array_get_double_element(mix, i)));
      g_free(path);
    }
    CHECK(worst < 1e-6, "accept: the matrix written differs from the profile by %g", worst);
    CHECK(fabs(param_num("channelmixerrgb", 0, "x") - (float)json_object_get_double_member(pr, "x")) < 1e-6
             && fabs(param_num("channelmixerrgb", 0, "y") - (float)json_object_get_double_member(pr, "y")) < 1e-6,
          "accept: the illuminant x, y differ from the profile");
  }
  MUST(dtb_history_seal());
  *items_calibrate = h1 - h0;
  *items_accept = history_count(NULL) - h1;
  return cal;
}

static int cmd_p6hchecker(const char *raw, const char *xmp, const char *outdir)
{
  // ---- the chart list and the first box
  MUST(dtb_open(raw, xmp));
  JsonNode *l = action("channelmixerrgb", 0, "checker_list", "{}", DTB_OK);
  JsonArray *charts = l ? json_object_get_array_member(json_node_get_object(l), "charts") : NULL;
  CHECK(charts && json_array_get_length(charts) == 5, "checker_list: %d charts (darktable has 5)", charts ? (int)json_array_get_length(charts) : -1);
  if(l) json_node_unref(l);
  JsonNode *bx = action("channelmixerrgb", 0, "checker_box", "{\"chart\": 1}", DTB_OK);
  JsonObject *bo = bx ? json_node_get_object(bx) : NULL;
  CHECK(bo && !json_object_get_boolean_member(bo, "stored") && json_array_get_length(json_object_get_array_member(bo, "patches")) == 24,
        "checker_box: a first box with 24 patches expected");
  if(bx) json_node_unref(bx);
  // bad arguments
  JsonNode *bad = action("channelmixerrgb", 0, "checker_calibrate", "{\"chart\": 9}", DTB_E_ARG);
  if(bad) json_node_unref(bad);
  bad = action("channelmixerrgb", 0, "checker_calibrate", "{\"box\": [0.1, 0.1]}", DTB_E_ARG);
  if(bad) json_node_unref(bad);
  bad = action("channelmixerrgb", 0, "checker_accept", "{}", DTB_E_ARG);
  if(bad) json_node_unref(bad);
  // ---- calibrate on a box inside the picture (no chart there: the numbers are only compared, C53), accept
  const char *box = "{\"chart\": 1, \"box\": [0.2, 0.25, 0.8, 0.25, 0.8, 0.75, 0.2, 0.75], \"optimization\": 0, \"safety\": 0.5}";
  int ic = 0, ia = 0;
  JsonNode *cal = p6h_calibrate_accept(box, &ic, &ia);
  CHECK(ic == 1, "calibrate: %d history items (one: the box kept, the module on)", ic);
  CHECK(ia == 1, "accept: %d history items", ia);
  const char *rep = p6h_str(cal, "report");
  CHECK(rep && strstr(rep, "output ΔE"), "calibrate: no report");
  fprintf(stdout, "RESULT raw calibrate: items %d + %d; input dE avg %.2f, output dE avg %.2f\n", ic, ia,
          p6h_report_avg(rep, "input ΔE"), p6h_report_avg(rep, "output ΔE"));
  if(cal) json_node_unref(cal);
  // the box kept: checker_box answers it, the same calibrate adds no item
  bx = action("channelmixerrgb", 0, "checker_box", "{\"chart\": 1}", DTB_OK);
  bo = bx ? json_node_get_object(bx) : NULL;
  CHECK(bo && json_object_get_boolean_member(bo, "stored")
           && fabs(json_array_get_double_element(json_object_get_array_member(bo, "box"), 2) - 0.8) < 1e-6,
        "the box is not kept in the parameters");
  if(bx) json_node_unref(bx);
  MUST(dtb_history_seal());
  int h0 = history_count(NULL);
  JsonNode *v = action("channelmixerrgb", 0, "checker_validate", box, DTB_OK);
  MUST(dtb_history_seal());
  CHECK(history_count(NULL) == h0, "validate wrote history");
  CHECK(p6h_str(v, "report") && strstr(p6h_str(v, "report"), "output ΔE"), "validate: no report");
  if(v) json_node_unref(v);
  p6h_write(outdir, "checker_accept");
  MUST(dtb_close());

  // ---- the synthetic chart (tools/p6h-synthetic-images.py): calibrate on its guide frame
  const char *dir = g_getenv("DTB_P6H_IMAGES");
  if(!dir) { fprintf(stdout, "RESULT synthetic chart: DTB_P6H_IMAGES not set, not tested\n"); return g_fail; }
  gchar *chart = g_build_filename(dir, "p6h_chart.png", NULL);
  gchar *cf = g_build_filename(dir, "corners.txt", NULL);
  gchar *corners = NULL;
  CHECK(g_file_get_contents(cf, &corners, NULL, NULL), "no %s", cf);
  float c[8] = { 0 };
  if(corners) sscanf(corners, "corners %f %f %f %f %f %f %f %f", c, c + 1, c + 2, c + 3, c + 4, c + 5, c + 6, c + 7);
  MUST(dtb_open(chart, NULL));
  gchar *args = g_strdup_printf("{\"chart\": 1, \"box\": [%f, %f, %f, %f, %f, %f, %f, %f], \"optimization\": 0, \"safety\": 0.5}",
                                c[0], c[1], c[2], c[3], c[4], c[5], c[6], c[7]);
  cal = p6h_calibrate_accept(args, &ic, &ia);
  rep = p6h_str(cal, "report");
  const double in_avg = p6h_report_avg(rep, "input ΔE"), out_avg = p6h_report_avg(rep, "output ΔE");
  // after accept, desktop's validation on the module's output
  v = action("channelmixerrgb", 0, "checker_validate", args, DTB_OK);
  const double val_avg = p6h_report_avg(p6h_str(v, "report"), "output ΔE");
  fprintf(stdout, "RESULT synthetic chart: input dE avg %.2f -> output dE avg %.2f; validate after accept avg %.2f\n",
          in_avg, out_avg, val_avg);
  CHECK(isfinite(in_avg) && isfinite(out_avg) && out_avg < in_avg, "calibrate did not lower the chart's dE (%.2f -> %.2f)", in_avg, out_avg);
  // validation compares without desktop's exposure normalisation (_extract_patches(..., FALSE)): the synthetic chart
  // is not exposed to the reference's levels, so its number is reported, not bounded
  CHECK(isfinite(val_avg), "validation after accept: no dE");
  // a wrong box (the chart's left half) calibrates worse
  JsonNode *w = action("channelmixerrgb", 0, "checker_calibrate",
                       "{\"chart\": 1, \"box\": [0.1, 0.1, 0.5, 0.1, 0.5, 0.5, 0.1, 0.5]}", DTB_OK);
  const double wrong = p6h_report_avg(p6h_str(w, "report"), "output ΔE");
  fprintf(stdout, "RESULT synthetic chart, box off the chart: output dE avg %.2f\n", wrong);
  CHECK(!(wrong <= out_avg), "a box off the chart calibrates as well (%.2f vs %.2f)", wrong, out_avg);
  if(w) json_node_unref(w);
  if(v) json_node_unref(v);
  if(cal) json_node_unref(cal);
  MUST(dtb_close());
  g_free(args);
  g_free(corners);
  g_free(cf);
  g_free(chart);
  return g_fail;
}

/* ------------------------------------------------------------------ */
/* C52: negadoctor's pickers                                          */

static double p6h_nega_pick(const char *which, const char *area, const char *path)
{
  MUST(dtb_history_seal());
  const int h0 = history_count(NULL);
  gchar *a = g_strdup_printf("{\"which\": \"%s\", \"area\": %s}", which, area);
  JsonNode *r = action("negadoctor", 0, "pick", a, DTB_OK);
  g_free(a);
  MUST(dtb_history_seal());
  CHECK(history_count(NULL) == h0 + 1, "negadoctor %s: %d items", which, history_count(NULL) - h0);
  JsonObject *vals = r ? json_object_get_object_member(json_node_get_object(r), "values") : NULL;
  const double v = vals && json_object_has_member(vals, path) ? json_object_get_double_member(vals, path) : NAN;
  gchar *sp = g_strdup(path);
  for(char *q = sp; *q; q++) if(*q == '[' || *q == ']') *q = *q == '[' ? '/' : '\0';
  const double s = param_num("negadoctor", 0, sp);
  CHECK(isfinite(v) && fabs(v - s) < 1e-6, "negadoctor %s: answered %s = %g, the session has %g", which, path, v, s);
  g_free(sp);
  if(r) json_node_unref(r);
  return v;
}

/* the seven pickers in desktop's order of use (film material, D max, offset, shadows, illuminant, black, exposure) */
static void p6h_nega_all(const char *name, const char *border, const char *frame, const char *dark, const char *bright,
                         const char *outdir)
{
  MUST(dtb_set_enabled("negadoctor", 0, 1));
  MUST(dtb_history_seal());
  int w0 = 0, h0 = 0;
  uint8_t *before = render_full(&w0, &h0, NULL);
  const double dmin_r = p6h_nega_pick("film_material", border, "Dmin[0]");
  const double dmin_b = param_num("negadoctor", 0, "Dmin/2");
  const double dmax = p6h_nega_pick("D_max", frame, "D_max");
  const double off = p6h_nega_pick("offset", frame, "offset");
  const double wbl = p6h_nega_pick("shadows", dark, "wb_low[0]");
  const double wbh = p6h_nega_pick("illuminant", bright, "wb_high[0]");
  const double blk = p6h_nega_pick("black", frame, "black");
  const double exp = p6h_nega_pick("exposure", frame, "exposure");
  fprintf(stdout, "RESULT %s: Dmin R %.4f B %.4f, D max %.4f, offset %.4f, wb_low R %.4f, wb_high R %.4f, black %.4f, exposure %.4f\n",
          name, dmin_r, dmin_b, dmax, off, wbl, wbh, blk, exp);
  int w1 = 0, h1 = 0;
  uint8_t *after = render_full(&w1, &h1, NULL);
  size_t changed = 0;
  if(w0 == w1 && h0 == h1)
    for(size_t i = 0; i < (size_t)w0 * h0; i++)
      for(int c = 0; c < 3; c++)
        if(abs((int)before[4 * i + c] - (int)after[4 * i + c]) > 2) { changed++; break; }
  CHECK(changed > 0, "%s: the picks left the picture as it was", name);
  free(before);
  free(after);
  p6h_write(outdir, name);
}

static int cmd_p6hnega(const char *raw, const char *xmp, const char *outdir)
{
  MUST(dtb_open(raw, xmp));
  JsonNode *bad = action("negadoctor", 0, "pick", "{\"which\": \"gamma\", \"area\": [0.1, 0.1, 0.2, 0.2]}", DTB_E_ARG);
  if(bad) json_node_unref(bad);
  // a camera picture is no negative: the pickers still compute and write (as desktop's)
  p6h_nega_all("nega_raw", "[0.02, 0.02, 0.08, 0.08]", "[0.1, 0.1, 0.9, 0.9]", "[0.40, 0.35, 0.62, 0.55]",
               "[0.05, 0.05, 0.25, 0.30]", outdir);
  MUST(dtb_close());
  const char *dir = g_getenv("DTB_P6H_IMAGES");
  if(!dir) { fprintf(stdout, "RESULT synthetic negative: DTB_P6H_IMAGES not set, not tested\n"); return g_fail; }
  gchar *neg = g_build_filename(dir, "p6h_negative.png", NULL);
  MUST(dtb_open(neg, NULL));
  // border: the unexposed film; frame: the picture; the densest grey (scene white) and the thinnest (scene black)
  p6h_nega_all("nega_synthetic", "[0.005, 0.005, 0.04, 0.04]", "[0.06, 0.08, 0.94, 0.92]", "[0.06, 0.1, 0.1, 0.45]",
               "[0.9, 0.1, 0.94, 0.45]", outdir);
  // the film base picked from the border is the generator's orange mask: red > green > blue
  const double r = param_num("negadoctor", 0, "Dmin/0"), g = param_num("negadoctor", 0, "Dmin/1"), b = param_num("negadoctor", 0, "Dmin/2");
  CHECK(r > g && g > b, "film base not orange: %g %g %g", r, g, b);
  MUST(dtb_close());
  g_free(neg);
  return g_fail;
}

/* ------------------------------------------------------------------ */
/* C54: diffuse with the engine's threads and with 8 (brief P6h item 6, a measurement for the owner's phone: on the  */
/* build workspace the thread count is clamped to its cores, so the numbers there are x86_64, 2 cores)              */

static double p6h_diffuse_ms(const int round)
{
  int w = 0, h = 0;
  MUST(dtb_render_size(0.25f, &w, &h));
  uint8_t *buf = malloc((size_t)4 * w * h);
  double best = INFINITY;
  for(int run = 0; run < 3; run++)
  {
    // a small exposure change before each render: the pipe recomputes from exposure on (diffuse included)
    char *e = g_strdup_printf("{\"exposure\": %g}", 0.5 + 0.1 * round + 0.02 * run);  // never a cached state
    MUST(dtb_params_set("exposure", 0, e));
    g_free(e);
    MUST(dtb_history_seal());
    const double t0 = now();
    MUST(dtb_render_region(0, 0, w, h, 0.25f, buf));
    best = fmin(best, (now() - t0) * 1000.0);
  }
  free(buf);
  return best;
}

static int cmd_p6hdiffuse(const char *raw, const char *xmp, const char *outdir)
{
  (void)outdir;
  MUST(dtb_open(raw, xmp));
  if(dtb_preset_apply("diffuse", 0, "_builtin_lens deblur | medium") != DTB_OK)
    MUST(dtb_preset_apply("diffuse", 0, "lens deblur | medium"));
  MUST(dtb_set_enabled("diffuse", 0, 1));
  MUST(dtb_history_seal());
  JsonNode *info = jparse_owned(({ char *s = NULL; MUST(dtb_engine_info(&s)); s; }));
  const int start = (int)json_object_get_int_member(json_node_get_object(info), "threads");
  json_node_unref(info);
  const int asked[2] = { 4, 8 };
  for(int k = 0; k < 2; k++)
  {
    MUST(dtb_set_threads(asked[k]));
    char *s = NULL;
    MUST(dtb_engine_info(&s));
    JsonNode *n = jparse_owned(s);
    const int eff = (int)json_object_get_int_member(json_node_get_object(n), "threads");
    json_node_unref(n);
    const double ms = p6h_diffuse_ms(k);
    fprintf(stdout, "RESULT diffuse (lens deblur | medium) at scale 0.25, best of 3 after an exposure change: %d threads asked, %d used: %.0f ms (this machine, not a phone)\n",
            asked[k], eff, ms);
    CHECK(isfinite(ms) && ms > 0, "no time");
  }
  MUST(dtb_set_threads(0));
  fprintf(stdout, "RESULT engine started with %d threads\n", start);
  MUST(dtb_close());
  return g_fail;
}
