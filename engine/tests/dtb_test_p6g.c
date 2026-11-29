// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Tests of brief P6g, part of the test driver: dtb_test.c includes this file
 * after dtb_test_p6f.c.
 *
 *   p6gactions <raw> <xmp> <outdir>  C49: the actions of p6g_actions.c through
 *                                    the public API: levels auto, basic
 *                                    adjustments auto (whole picture and an
 *                                    area), colour harmonizer analyze, color
 *                                    balance's pickers and optimizers with the
 *                                    patches passed back, spektrafilm's two
 *                                    pickers (when the film simulation is
 *                                    there), graduated density's line (get,
 *                                    set by its ends, moved whole). Each: one
 *                                    history item (the module switched on
 *                                    before), the parameters it answers are
 *                                    the session's, a second identical call
 *                                    gives the same numbers, the render
 *                                    differs from before; XMP round trip
 *                                    (parameters and render identical); one
 *                                    XMP per case (p6g_<case>.xmp) for
 *                                    darktable-cli.
 */

static gchar *p6g_params_text(const char *op)
{
  JsonNode *mods = get_modules();
  JsonObject *o = find_mod(mods, op, 0);
  JsonNode *p = o ? json_object_get_member(o, "params") : NULL;
  gchar *s = p ? json_to_string(p, FALSE) : g_strdup("");
  json_node_unref(mods);
  return s;
}

static size_t p6g_changed(const uint8_t *a, const uint8_t *b, int w, int h)
{
  size_t n = 0;
  for(size_t i = 0; i < (size_t)w * h; i++)
    for(int c = 0; c < 3; c++)
      if(abs((int)a[4 * i + c] - (int)b[4 * i + c]) > 2) { n++; break; }
  return n;
}

/* one action on module [op] (switched on and sealed before): one item; the "values" it answers read back; the
 * render changes (unless [may_keep]); the XMP round trip; p6g_<name>.xmp for darktable-cli. Returns the answer. */
static JsonNode *p6g_case(const char *name, const char *op, const char *setup, const char *act, const char *args,
                          const gboolean may_keep, const char *raw, const char *xmp, const char *outdir)
{
  MUST(dtb_open(raw, xmp));
  MUST(dtb_set_enabled(op, 0, 1));
  if(setup) MUST(dtb_params_set(op, 0, setup));
  MUST(dtb_history_seal());
  int w0 = 0, h0 = 0;
  uint8_t *before_px = render_full(&w0, &h0, NULL);
  const int before = history_count(NULL);
  JsonNode *r = action(op, 0, act, args, DTB_OK);
  MUST(dtb_history_seal());
  const int after = history_count(NULL);
  CHECK(after == before + 1, "%s: %d history items before, %d after (one expected)", name, before, after);
  JsonObject *o = r ? json_node_get_object(r) : NULL;
  JsonObject *vals = o && json_object_has_member(o, "values") ? json_object_get_object_member(o, "values") : NULL;
  GString *vs = g_string_new(NULL);
  for(GList *l = vals ? json_object_get_members(vals) : NULL, *l0 = l; l; l = l->next)
  {
    const char *path = l->data;
    JsonNode *vn = json_object_get_member(vals, path);
    const double v = JSON_NODE_HOLDS_NULL(vn) ? NAN : json_node_get_double(vn);
    // the path in the driver's "/" form: a[1][2] -> a/1/2
    gchar *sp = g_strdup(path);
    GString *q = g_string_new(NULL);
    for(char *c = sp; *c; c++)
      if(*c == '[') g_string_append_c(q, '/');
      else if(*c != ']') g_string_append_c(q, *c);
    const double s = param_num(op, 0, q->str);
    CHECK(isfinite(v) && fabs(v - s) < 1e-6, "%s: answered %s = %g, the session has %g", name, path, v, s);
    g_string_append_printf(vs, " %s %.6g", path, v);
    g_string_free(q, TRUE);
    g_free(sp);
    if(!l->next) g_list_free(l0);
  }
  fprintf(stdout, "RESULT %s:%s\n", name, vs->str);
  g_string_free(vs, TRUE);
  int w1 = 0, h1 = 0;
  uint8_t *cur = render_full(&w1, &h1, NULL);
  const size_t ch = (w0 == w1 && h0 == h1) ? p6g_changed(before_px, cur, w0, h0) : 0;
  fprintf(stdout, "RESULT %s render: %zu of %d pixels differ by more than 2 (%.3f%%)\n", name, ch, w0 * h0,
          100.0 * ch / ((double)w0 * h0));
  if(!may_keep) CHECK(ch > 0, "%s: the render did not change", name);
  // XMP round trip
  gchar *ppm = g_strdup_printf("p6g_%s_bridge.ppm", name);
  gchar *xname = g_strdup_printf("p6g_%s.xmp", name);
  write_ppm(path_join(outdir, ppm), cur, w1, h1);
  gchar *p1 = p6g_params_text(op);
  MUST(dtb_xmp_write(path_join(outdir, xname)));
  MUST(dtb_close());
  MUST(dtb_open(raw, path_join(outdir, xname)));
  gchar *p2 = p6g_params_text(op);
  CHECK(!strcmp(p1, p2), "%s: the XMP round trip changed the parameters", name);
  int w2 = 0, h2 = 0;
  uint8_t *again = render_full(&w2, &h2, NULL);
  int md = 0;
  for(size_t i = 0; w1 == w2 && h1 == h2 && i < (size_t)w1 * h1 * 4; i++)
    if((i & 3) != 3) md = MAX(md, abs((int)again[i] - (int)cur[i]));
  CHECK(w1 == w2 && h1 == h2 && md == 0, "%s: the render after reopening the XMP differs (%d)", name, md);
  MUST(dtb_close());
  free(before_px); free(cur); free(again);
  g_free(p1); g_free(p2); g_free(ppm); g_free(xname);
  return r;
}

/* the same action twice on the same state gives the same parameters (desktop's computations are deterministic) */
static void p6g_twice(const char *name, const char *op, const char *setup, const char *act, const char *args,
                      const char *raw, const char *xmp)
{
  gchar *p[2];
  for(int k = 0; k < 2; k++)
  {
    MUST(dtb_open(raw, xmp));
    MUST(dtb_set_enabled(op, 0, 1));
    if(setup) MUST(dtb_params_set(op, 0, setup));
    MUST(dtb_history_seal());
    JsonNode *r = action(op, 0, act, args, DTB_OK);
    if(r) json_node_unref(r);
    p[k] = p6g_params_text(op);
    MUST(dtb_close());
  }
  CHECK(!strcmp(p[0], p[1]), "%s: two runs gave different parameters", name);
  fprintf(stdout, "RESULT %s twice: %s\n", name, strcmp(p[0], p[1]) ? "differ" : "identical");
  g_free(p[0]); g_free(p[1]);
}

static int cmd_p6gactions(const char *raw, const char *xmp, const char *outdir)
{
  JsonNode *r;
  // ---- item 1.1: levels "auto" (manual mode)
  r = p6g_case("levels_auto", "levels", NULL, "auto", "{}", FALSE, raw, xmp, outdir);
  if(r) json_node_unref(r);
  p6g_twice("levels_auto", "levels", NULL, "auto", "{}", raw, xmp);
  // refused in automatic mode (desktop shows the button in the manual mode only)
  MUST(dtb_open(raw, xmp));
  MUST(dtb_set_enabled("levels", 0, 1));
  MUST(dtb_params_set("levels", 0, "{\"mode\": \"LEVELS_MODE_AUTOMATIC\"}"));
  r = action("levels", 0, "auto", "{}", DTB_E_ARG);
  if(r) json_node_unref(r);
  MUST(dtb_close());

  // ---- item 1.2: basic adjustments "auto", the whole picture and an area
  r = p6g_case("basicadj_auto", "basicadj", NULL, "auto", "{}", FALSE, raw, xmp, outdir);
  if(r) json_node_unref(r);
  r = p6g_case("basicadj_auto_area", "basicadj", NULL, "auto", "{\"area\": [0.40, 0.35, 0.62, 0.55]}", FALSE, raw, xmp, outdir);
  if(r) json_node_unref(r);
  p6g_twice("basicadj_auto_area", "basicadj", NULL, "auto", "{\"area\": [0.40, 0.35, 0.62, 0.55]}", raw, xmp);

  // ---- item 1.3: colour harmonizer "analyze" (rule and anchor hue; may leave the picture if the default fits)
  r = p6g_case("colorharmonizer_analyze", "colorharmonizer", "{\"pull_strength\": 0.8}", "analyze", "{}", TRUE, raw, xmp, outdir);
  if(r)
  {
    JsonObject *o = json_node_get_object(r);
    fprintf(stdout, "RESULT colorharmonizer_analyze: rule %d, anchor hue %.4f, histogram %.1f\n",
            (int)json_object_get_int_member(o, "rule"), json_object_get_double_member(o, "anchor_hue"),
            json_object_get_double_member(o, "histogram_total"));
    CHECK(json_object_get_double_member(o, "histogram_total") > 0, "the hue histogram is empty");
    json_node_unref(r);
  }
  p6g_twice("colorharmonizer_analyze", "colorharmonizer", NULL, "analyze", "{}", raw, xmp);

  // ---- item 1.4: color balance (slope, offset, power: the optimizers' mode): a factor and a hue picker keep their
  // patches, which "optimize luma" and "neutralize colors" then use; the answer's patches go into the next call
  {
    MUST(dtb_open(raw, xmp));
    MUST(dtb_set_enabled("colorbalance", 0, 1));
    MUST(dtb_history_seal());
    const int h0 = history_count(NULL);
    JsonNode *a1 = action("colorbalance", 0, "pick", "{\"which\": \"gain_factor\", \"area\": [0.40, 0.35, 0.62, 0.55]}", DTB_OK);
    JsonObject *pa = a1 ? json_object_get_object_member(json_node_get_object(a1), "patches") : NULL;
    gchar *ps = pa ? json_to_string(json_object_get_member(json_node_get_object(a1), "patches"), FALSE) : g_strdup("null");
    fprintf(stdout, "RESULT colorbalance gain_factor patches %s\n", ps);
    CHECK(pa && json_array_get_int_element(json_object_get_array_member(pa, "luma_flags"), 2) == 1, "gain patch not kept");
    gchar *args = g_strdup_printf("{\"which\": \"gamma_hue\", \"area\": [0.05, 0.05, 0.25, 0.30], \"patches\": %s}", ps);
    JsonNode *a2 = action("colorbalance", 0, "pick", args, DTB_OK);
    g_free(args); g_free(ps);
    JsonObject *pb = a2 ? json_object_get_object_member(json_node_get_object(a2), "patches") : NULL;
    ps = pb ? json_to_string(json_object_get_member(json_node_get_object(a2), "patches"), FALSE) : g_strdup("null");
    CHECK(pb && json_array_get_int_element(json_object_get_array_member(pb, "color_flags"), 1) == 1
             && json_array_get_int_element(json_object_get_array_member(pb, "luma_flags"), 2) == 1, "patches lost");
    args = g_strdup_printf("{\"which\": \"optimize_luma\", \"area\": [0.02, 0.02, 0.98, 0.98], \"patches\": %s}", ps);
    JsonNode *a3 = action("colorbalance", 0, "pick", args, DTB_OK);
    g_free(args); g_free(ps);
    JsonObject *pc = a3 ? json_object_get_object_member(json_node_get_object(a3), "patches") : NULL;
    ps = pc ? json_to_string(json_object_get_member(json_node_get_object(a3), "patches"), FALSE) : g_strdup("null");
    CHECK(pc && json_array_get_int_element(json_object_get_array_member(pc, "luma_flags"), 0) == 2
             && json_array_get_int_element(json_object_get_array_member(pc, "luma_flags"), 2) == 1,
          "optimize luma: the unpicked patches are not taken from the area, or the picked one was replaced");
    args = g_strdup_printf("{\"which\": \"neutralize_colors\", \"area\": [0.02, 0.02, 0.98, 0.98], \"patches\": %s}", ps);
    JsonNode *a4 = action("colorbalance", 0, "pick", args, DTB_OK);
    g_free(args); g_free(ps);
    MUST(dtb_history_seal());
    const int h1 = history_count(NULL);
    CHECK(h1 == h0 + 4, "colorbalance: %d items for four picks", h1 - h0);
    fprintf(stdout, "RESULT colorbalance four picks: history %d -> %d; lift %.5f %.5f %.5f %.5f gamma %.5f %.5f %.5f %.5f gain %.5f %.5f %.5f %.5f\n",
            h0, h1, param_num("colorbalance", 0, "lift/0"), param_num("colorbalance", 0, "lift/1"),
            param_num("colorbalance", 0, "lift/2"), param_num("colorbalance", 0, "lift/3"),
            param_num("colorbalance", 0, "gamma/0"), param_num("colorbalance", 0, "gamma/1"),
            param_num("colorbalance", 0, "gamma/2"), param_num("colorbalance", 0, "gamma/3"),
            param_num("colorbalance", 0, "gain/0"), param_num("colorbalance", 0, "gain/1"),
            param_num("colorbalance", 0, "gain/2"), param_num("colorbalance", 0, "gain/3"));
    // a bad patch is refused
    JsonNode *bad = action("colorbalance", 0, "pick", "{\"which\": \"neutralize_colors\", \"point\": [0.5, 0.5], \"patches\": {\"luma\": [1, 2]}}", DTB_E_ARG);
    if(bad) json_node_unref(bad);
    int w, h;
    uint8_t *buf = render_full(&w, &h, NULL);
    write_ppm(path_join(outdir, "p6g_colorbalance_bridge.ppm"), buf, w, h);
    free(buf);
    MUST(dtb_xmp_write(path_join(outdir, "p6g_colorbalance.xmp")));
    MUST(dtb_close());
    for(JsonNode **n = (JsonNode *[]){ a1, a2, a3, a4 }, **e = n + 4; n < e; n++)
      if(*n) json_node_unref(*n);
  }
  // the contrast fulcrum alone may move the picture by less than the 8-bit threshold (cr2 and raf: 18 -> 17.4, g0
  // 46245587728): the parameter must leave its default, the picture need not change
  r = p6g_case("colorbalance_grey", "colorbalance", "{\"contrast\": 1.3}", "pick", "{\"which\": \"grey\", \"area\": [0.40, 0.35, 0.62, 0.55]}", TRUE, raw, xmp, outdir);
  if(r)
  {
    const double grey = json_object_get_double_member(json_object_get_object_member(json_node_get_object(r), "values"), "grey");
    CHECK(fabs(grey - 18.0) > 1e-4, "the contrast fulcrum stayed at its default (%g)", grey);
    json_node_unref(r);
  }

  // ---- item 1.5: spektrafilm's pickers (on the XMP's film; the simulation needs the data pack)
  {
    MUST(dtb_open(raw, xmp));
    MUST(dtb_set_enabled("spektrafilm", 0, 1));
    MUST(dtb_history_seal());
    char *s = NULL;
    const int rc = dtb_module_action("spektrafilm", 0, "pick", "{\"which\": \"boost\", \"area\": [0.40, 0.35, 0.62, 0.55]}", &s);
    dtb_free(s);
    MUST(dtb_close());
    if(rc == DTB_E_STATE)
      fprintf(stdout, "RESULT spektrafilm: no film simulation here (%s); its pickers are not tested on this image\n", dtb_last_error());
    else
    {
      const char *which[2] = { "boost", "scale" };
      for(int k = 0; k < 2; k++)
      {
        gchar *n = g_strdup_printf("spektrafilm_%s", which[k]);
        gchar *a = g_strdup_printf("{\"which\": \"%s\", \"area\": [0.40, 0.35, 0.62, 0.55]}", which[k]);
        r = p6g_case(n, "spektrafilm", NULL, "pick", a, TRUE, raw, xmp, outdir);
        if(r)
        {
          JsonObject *o = json_node_get_object(r);
          const double t = json_object_get_double_member(o, "target_lightness");
          const double got = json_object_get_double_member(o, "reached_lightness");
          fprintf(stdout, "RESULT %s: target lightness %.4f, reached %.4f\n", n, t, got);
          json_node_unref(r);
        }
        g_free(n); g_free(a);
      }
    }
  }

  // ---- item 2: graduated density's line: its ends as desktop draws them, a turned line set by its ends, then moved
  {
    MUST(dtb_open(raw, xmp));
    MUST(dtb_set_enabled("graduatednd", 0, 1));
    MUST(dtb_params_set("graduatednd", 0, "{\"density\": 2.0}"));
    MUST(dtb_history_seal());
    JsonNode *g0 = action("graduatednd", 0, "get_line", "{}", DTB_OK);
    JsonArray *l0 = g0 ? json_object_get_array_member(json_node_get_object(g0), "line") : NULL;
    // desktop's horizontal line through the centre: 10 % .. 90 % of the width at half the height
    CHECK(l0 && fabs(json_array_get_double_element(l0, 0) - 0.1) < 0.01 && fabs(json_array_get_double_element(l0, 1) - 0.5) < 0.01
             && fabs(json_array_get_double_element(l0, 2) - 0.9) < 0.01 && fabs(json_array_get_double_element(l0, 3) - 0.5) < 0.01,
          "default line not 0.1,0.5 - 0.9,0.5");
    if(l0)
      fprintf(stdout, "RESULT graduatednd default line %.4f %.4f - %.4f %.4f\n", json_array_get_double_element(l0, 0),
              json_array_get_double_element(l0, 1), json_array_get_double_element(l0, 2), json_array_get_double_element(l0, 3));
    if(g0) json_node_unref(g0);
    MUST(dtb_close());
    // an end dragged down: 0.1,0.5 - 0.9,0.7
    r = p6g_case("graduatednd_ends", "graduatednd", "{\"density\": 2.0}", "set_line", "{\"line\": [0.1, 0.5, 0.9, 0.7]}", FALSE, raw, xmp, outdir);
    if(r)
    {
      JsonObject *o = json_node_get_object(r);
      JsonObject *v = json_object_get_object_member(o, "values");
      fprintf(stdout, "RESULT graduatednd_ends: rotation %.4f offset %.4f\n", json_object_get_double_member(v, "rotation"),
              json_object_get_double_member(v, "offset"));
      CHECK(json_object_get_double_member(v, "rotation") < -1.0, "the line turned the wrong way (rotation %g)", json_object_get_double_member(v, "rotation"));
      json_node_unref(r);
    }
    // the turned line moved as a whole: the rotation is kept
    r = p6g_case("graduatednd_whole", "graduatednd", "{\"density\": 2.0, \"rotation\": 15.0}", "set_line",
                 "{\"line\": [0.1, 0.3, 0.9, 0.3], \"whole\": true}", FALSE, raw, xmp, outdir);
    if(r)
    {
      JsonObject *v = json_object_get_object_member(json_node_get_object(r), "values");
      fprintf(stdout, "RESULT graduatednd_whole: rotation %.4f offset %.4f\n", json_object_get_double_member(v, "rotation"),
              json_object_get_double_member(v, "offset"));
      CHECK(fabs(json_object_get_double_member(v, "rotation") - 15.0) < 1e-6, "moving the whole line changed the rotation");
      json_node_unref(r);
    }
    // set_line then get_line: the ends desktop draws for the written rotation and offset lie on the set line
    MUST(dtb_open(raw, xmp));
    MUST(dtb_set_enabled("graduatednd", 0, 1));
    MUST(dtb_history_seal());
    r = action("graduatednd", 0, "set_line", "{\"line\": [0.2, 0.2, 0.8, 0.6]}", DTB_OK);
    JsonArray *l1 = r ? json_object_get_array_member(json_node_get_object(r), "line") : NULL;
    if(l1)
    {
      // the drawn ends on the line through (0.2,0.2)-(0.8,0.6), in the picture's pixels
      int pw = 0, ph = 0;
      uint8_t *b = render_full(&pw, &ph, NULL);
      free(b);
      double worst = 0.0;
      for(int k = 0; k < 2; k++)
      {
        const double x = json_array_get_double_element(l1, 2 * k) * pw, y = json_array_get_double_element(l1, 2 * k + 1) * ph;
        const double ax = 0.2 * pw, ay = 0.2 * ph, bx = 0.8 * pw, by = 0.6 * ph;
        const double d = fabs((bx - ax) * (ay - y) - (ax - x) * (by - ay)) / hypot(bx - ax, by - ay);
        worst = fmax(worst, d);
      }
      fprintf(stdout, "RESULT graduatednd set then drawn: ends %.4f %.4f - %.4f %.4f, %.2f px off the set line\n",
              json_array_get_double_element(l1, 0), json_array_get_double_element(l1, 1),
              json_array_get_double_element(l1, 2), json_array_get_double_element(l1, 3), worst);
      CHECK(worst < 1.5, "the drawn line is %.2f px off the line set", worst);
    }
    else CHECK(FALSE, "set_line answered no line");
    if(r) json_node_unref(r);
    MUST(dtb_close());
  }
  return g_fail;
}
