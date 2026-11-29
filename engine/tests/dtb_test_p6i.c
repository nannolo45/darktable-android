// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Tests of brief P6i, part of the test driver: dtb_test.c includes this file
 * after dtb_test_p6h.c.
 *
 *   p6iliquify <raw> <xmp> <outdir>  C55: liquify's actions through the API:
 *                                    nodes, add_point, add_path (line,
 *                                    curve), move (every handle), warp_type,
 *                                    node_type, segment, add_node, delete
 *                                    (node, path): one history item each,
 *                                    answered points read back, the render
 *                                    changes, refusals leave nothing, one
 *                                    undo per gesture, the node limit (100),
 *                                    "image" and "processed" spaces agree,
 *                                    XMP round trip; XMP per case
 *                                    (p6i_<case>.xmp) for darktable-cli.
 *   p6ihand <raw> <xmp> <outdir>     C57: a liquify history written outside
 *                                    the bridge (tools/p6i-liquify-xmp.py,
 *                                    given as <xmp>): the nodes as the file
 *                                    holds them; the bridge's XMP of it
 *                                    (p6i_hand.xmp) for the byte comparison
 *                                    and darktable-cli.
 */

static void p6i_write(const char *outdir, const char *name)
{
  int w = 0, h = 0;
  uint8_t *px = render_full(&w, &h, NULL);
  gchar *f = g_strdup_printf("p6i_%s_bridge.ppm", name);
  write_ppm(path_join(outdir, f), px, w, h);
  g_free(f);
  free(px);
  f = g_strdup_printf("p6i_%s.xmp", name);
  MUST(dtb_xmp_write(path_join(outdir, f)));
  g_free(f);
}

static JsonObject *p6i_node(JsonNode *r, const int k)
{
  if(!r) return NULL;
  JsonArray *a = json_object_get_array_member(json_node_get_object(r), "nodes");
  return a && k >= 0 && k < (int)json_array_get_length(a) ? json_array_get_object_element(a, k) : NULL;
}

static int p6i_count(JsonNode *r, const char *k)
{
  return r ? (int)json_object_get_int_member(json_node_get_object(r), k) : -1;
}

static double p6i_xy(JsonObject *n, const char *k, const int i)
{
  if(!n || !json_object_has_member(n, k)) return NAN;
  return json_array_get_double_element(json_object_get_array_member(n, k), i);
}

/* an action that must write one history item; returns its answer */
static JsonNode *p6i_one(const char *what, const char *act, const char *args)
{
  MUST(dtb_history_seal());
  const int before = history_count(NULL);
  JsonNode *r = action("liquify", 0, act, args, DTB_OK);
  MUST(dtb_history_seal());
  const int after = history_count(NULL);
  CHECK(after == before + 1, "%s: %d history items before, %d after (one expected)", what, before, after);
  fprintf(stdout, "RESULT %s: history %d -> %d\n", what, before, after);
  return r;
}

/* an action that must be refused and leave nothing */
static void p6i_refused(const char *what, const char *act, const char *args, const int code)
{
  MUST(dtb_history_seal());
  const int before = history_count(NULL);
  JsonNode *r = action("liquify", 0, act, args, code);
  if(r) json_node_unref(r);
  const int after = history_count(NULL);
  CHECK(after == before, "%s: refused, but history %d -> %d", what, before, after);
}

static uint8_t *p6i_render(int *w, int *h)
{
  return render_full(w, h, NULL);
}

static int p6i_maxdiff(const uint8_t *a, const uint8_t *b, const int w, const int h)
{
  double mean = 0;
  return max_diff(a, b, (size_t)w * h * 4, &mean);
}

#define P6I_NEAR(a, b, tol) (fabs((double)(a) - (double)(b)) <= (tol))

static int cmd_p6iliquify(const char *raw, const char *xmp, const char *outdir)
{
  MUST(dtb_open(raw, xmp));
  int en = -1;
  module_info("liquify", 0, NULL, NULL, 0, &en);
  CHECK(en == 0, "liquify is on in the test edit");
  JsonNode *r = action("liquify", 0, "nodes", "{}", DTB_OK);
  CHECK(p6i_count(r, "count") == 0 && p6i_count(r, "warps") == 0 && p6i_count(r, "max") == 100,
        "empty liquify: count %d warps %d max %d", p6i_count(r, "count"), p6i_count(r, "warps"), p6i_count(r, "max"));
  CHECK(r && !strcmp(json_object_get_string_member(json_node_get_object(r), "label"), "0 | 0"), "label of no nodes");
  if(r) json_node_unref(r);
  int w0, h0;
  uint8_t *base = p6i_render(&w0, &h0);

  // ---- point: desktop's point tool (a press at the centre, the strength handle dragged)
  p6i_refused("point outside the arguments", "add_point", "{\"point\": [0.5]}", DTB_E_ARG);
  p6i_refused("unknown space", "add_point", "{\"point\": [0.5, 0.5], \"space\": \"view\"}", DTB_E_ARG);
  r = p6i_one("add_point", "add_point", "{\"point\": [0.5, 0.5], \"strength\": [0.57, 0.52], \"radius\": [0.6, 0.5]}");
  JsonObject *n = p6i_node(r, 0);
  CHECK(p6i_count(r, "count") == 1 && p6i_count(r, "warps") == 1, "one point: count %d warps %d", p6i_count(r, "count"),
        p6i_count(r, "warps"));
  CHECK(n && P6I_NEAR(p6i_xy(n, "center", 0), 0.5, 1e-3) && P6I_NEAR(p6i_xy(n, "center", 1), 0.5, 1e-3)
          && P6I_NEAR(p6i_xy(n, "strength", 0), 0.57, 1e-3) && P6I_NEAR(p6i_xy(n, "strength", 1), 0.52, 1e-3)
          && P6I_NEAR(p6i_xy(n, "radius", 0), 0.6, 1e-3),
        "the point's handles read back: centre %.5f %.5f strength %.5f %.5f radius %.5f", p6i_xy(n, "center", 0),
        p6i_xy(n, "center", 1), p6i_xy(n, "strength", 0), p6i_xy(n, "strength", 1), p6i_xy(n, "radius", 0));
  CHECK(n && !strcmp(json_object_get_string_member(n, "kind"), "move")
          && !strcmp(json_object_get_string_member(n, "warp_type"), "linear"),
        "a point is a move node, linear");
  fprintf(stdout, "RESULT point: centre %.4f %.4f, radius %.1f px, strength %.1f px\n", p6i_xy(n, "center", 0),
          p6i_xy(n, "center", 1), n ? json_object_get_double_member(n, "radius_px") : -1,
          n ? json_object_get_double_member(n, "strength_px") : -1);
  if(r) json_node_unref(r);
  module_info("liquify", 0, NULL, NULL, 0, &en);
  CHECK(en == 1, "add_point did not switch liquify on");
  int w, h;
  uint8_t *px = p6i_render(&w, &h);
  int d = w == w0 && h == h0 ? p6i_maxdiff(base, px, w, h) : 999;
  CHECK(d > 0, "the point changes nothing in the render (max %d)", d);
  fprintf(stdout, "RESULT point render vs no liquify: max %d\n", d);
  free(px);
  p6i_write(outdir, "point");
  // one undo: no nodes, module off
  MUST(dtb_undo());
  r = action("liquify", 0, "nodes", "{}", DTB_OK);
  module_info("liquify", 0, NULL, NULL, 0, &en);
  CHECK(p6i_count(r, "count") == 0 && en == 0, "one undo after add_point: count %d, module %s", p6i_count(r, "count"),
        en ? "on" : "off");
  if(r) json_node_unref(r);
  MUST(dtb_redo());

  // ---- line and curve: desktop's line and curve tools (a click per node, the right click ends)
  p6i_refused("a line of one node", "add_path", "{\"kind\": \"line\", \"points\": [[0.2, 0.3]]}", DTB_E_ARG);
  p6i_refused("unknown kind", "add_path", "{\"kind\": \"spline\", \"points\": [[0.2, 0.3], [0.3, 0.3]]}", DTB_E_ARG);
  r = p6i_one("add_path line", "add_path",
              "{\"kind\": \"line\", \"points\": [[0.2, 0.3], [0.32, 0.34], [0.42, 0.26]], \"strength\": [0.2, 0.36]}");
  CHECK(p6i_count(r, "count") == 4 && p6i_count(r, "warps") == 2 && p6i_count(r, "index") == 1,
        "line: count %d warps %d index %d", p6i_count(r, "count"), p6i_count(r, "warps"), p6i_count(r, "index"));
  n = p6i_node(r, 2);
  CHECK(n && !strcmp(json_object_get_string_member(n, "kind"), "line") && json_object_get_int_member(n, "prev") == 1
          && P6I_NEAR(p6i_xy(n, "center", 0), 0.32, 1e-3),
        "line's second node");
  // the strength vector is the first node's, at every node (button_released)
  JsonObject *n1 = p6i_node(r, 1), *n3 = p6i_node(r, 3);
  CHECK(n1 && n3 && P6I_NEAR(json_object_get_double_member(n1, "strength_px"), json_object_get_double_member(n3, "strength_px"), 1e-2),
        "line: strength differs between nodes");
  if(r) json_node_unref(r);
  p6i_write(outdir, "line");
  r = p6i_one("add_path curve", "add_path",
              "{\"kind\": \"curve\", \"points\": [[0.62, 0.7], [0.72, 0.62], [0.84, 0.72]], \"radius\": [0.66, 0.7]}");
  CHECK(p6i_count(r, "count") == 7 && p6i_count(r, "warps") == 3, "curve: count %d warps %d", p6i_count(r, "count"),
        p6i_count(r, "warps"));
  n = p6i_node(r, 5);
  CHECK(n && !strcmp(json_object_get_string_member(n, "kind"), "curve")
          && !strcmp(json_object_get_string_member(n, "node_type"), "autosmooth")
          && isfinite(p6i_xy(n, "ctrl1", 0)) && !P6I_NEAR(p6i_xy(n, "ctrl1", 0), 0.0, 1e-3),
        "curve: smoothed control points (smooth_paths_linsys)");
  fprintf(stdout, "RESULT curve node 5: ctrl1 %.4f %.4f ctrl2 %.4f %.4f; label %s\n", p6i_xy(n, "ctrl1", 0),
          p6i_xy(n, "ctrl1", 1), p6i_xy(n, "ctrl2", 0), p6i_xy(n, "ctrl2", 1),
          r ? json_object_get_string_member(json_node_get_object(r), "label") : "?");
  if(r) json_node_unref(r);
  p6i_write(outdir, "curve");

  // ---- handles
  px = p6i_render(&w, &h);
  r = p6i_one("move strength", "move", "{\"index\": 0, \"handle\": \"strength\", \"to\": [0.5, 0.58]}");
  n = p6i_node(r, 0);
  CHECK(n && P6I_NEAR(p6i_xy(n, "strength", 0), 0.5, 1e-3) && P6I_NEAR(p6i_xy(n, "strength", 1), 0.58, 1e-3),
        "strength reads back %.5f %.5f", p6i_xy(n, "strength", 0), p6i_xy(n, "strength", 1));
  if(r) json_node_unref(r);
  uint8_t *px2 = p6i_render(&w, &h);
  d = p6i_maxdiff(px, px2, w, h);
  CHECK(d > 0, "moving the strength handle changes nothing (max %d)", d);
  fprintf(stdout, "RESULT strength moved: render max %d\n", d);
  free(px2);
  MUST(dtb_undo());
  px2 = p6i_render(&w, &h);
  d = p6i_maxdiff(px, px2, w, h);
  CHECK(d == 0, "one undo after the strength drag: render max %d from before", d);
  free(px2);
  free(px);
  MUST(dtb_redo());
  r = p6i_one("move center", "move", "{\"index\": 2, \"handle\": \"center\", \"to\": [0.3, 0.4]}");
  n = p6i_node(r, 2);
  CHECK(n && P6I_NEAR(p6i_xy(n, "center", 0), 0.3, 1e-3) && P6I_NEAR(p6i_xy(n, "center", 1), 0.4, 1e-3), "centre moved");
  if(r) json_node_unref(r);
  r = p6i_one("move radius", "move", "{\"index\": 0, \"handle\": \"radius\", \"to\": [0.55, 0.5]}");
  n = p6i_node(r, 0);
  CHECK(n && P6I_NEAR(p6i_xy(n, "radius", 0), 0.55, 1e-3), "radius moved");
  if(r) json_node_unref(r);
  r = p6i_one("move hardness1", "move", "{\"index\": 0, \"handle\": \"hardness1\", \"to\": [0.52, 0.5]}");
  n = p6i_node(r, 0);
  CHECK(n && P6I_NEAR(json_object_get_double_member(n, "control1"), 0.4, 0.02), "hardness 1: control1 %.4f (0.4 expected)",
        n ? json_object_get_double_member(n, "control1") : -1);
  if(r) json_node_unref(r);
  r = p6i_one("move hardness2 beyond the radius", "move", "{\"index\": 0, \"handle\": \"hardness2\", \"to\": [0.7, 0.5]}");
  n = p6i_node(r, 0);
  CHECK(n && P6I_NEAR(json_object_get_double_member(n, "control2"), 1.0, 1e-6), "hardness 2 clamps at 1");
  if(r) json_node_unref(r);
  p6i_refused("unknown handle", "move", "{\"index\": 0, \"handle\": \"edge\", \"to\": [0.5, 0.5]}", DTB_E_ARG);
  p6i_refused("no such node", "move", "{\"index\": 40, \"handle\": \"center\", \"to\": [0.5, 0.5]}", DTB_E_ARG);

  // ---- warp and node types, segments
  r = p6i_one("warp_type cycle", "warp_type", "{\"index\": 0}");
  n = p6i_node(r, 0);
  CHECK(n && !strcmp(json_object_get_string_member(n, "warp_type"), "radial_grow"), "linear -> radial grow");
  if(r) json_node_unref(r);
  r = p6i_one("warp_type set", "warp_type", "{\"index\": 4, \"type\": \"radial_shrink\"}");
  n = p6i_node(r, 4);
  CHECK(n && !strcmp(json_object_get_string_member(n, "warp_type"), "radial_shrink"), "set radial shrink");
  if(r) json_node_unref(r);
  p6i_refused("warp type of a line node", "warp_type", "{\"index\": 2}", DTB_E_ARG);
  p6i_refused("node type of a line node", "node_type", "{\"index\": 2}", DTB_E_ARG);
  r = p6i_one("node_type cycle", "node_type", "{\"index\": 5}");
  n = p6i_node(r, 5);
  CHECK(n && !strcmp(json_object_get_string_member(n, "node_type"), "cusp"), "autosmooth -> cusp (%s)",
        n ? json_object_get_string_member(n, "node_type") : "?");
  if(r) json_node_unref(r);
  // a cusp node's control point keeps where it is dragged (smooth_paths_linsys "keep")
  r = p6i_one("move ctrl2 of a cusp node", "move", "{\"index\": 5, \"handle\": \"ctrl2\", \"to\": [0.7, 0.55]}");
  n = p6i_node(r, 5);
  CHECK(n && P6I_NEAR(p6i_xy(n, "ctrl2", 0), 0.7, 1e-3) && P6I_NEAR(p6i_xy(n, "ctrl2", 1), 0.55, 1e-3),
        "ctrl2 of the cusp node read back %.5f %.5f", p6i_xy(n, "ctrl2", 0), p6i_xy(n, "ctrl2", 1));
  if(r) json_node_unref(r);
  p6i_write(outdir, "handles");
  r = p6i_one("segment line -> curve", "segment", "{\"index\": 2}");
  n = p6i_node(r, 2);
  CHECK(n && !strcmp(json_object_get_string_member(n, "kind"), "curve"), "segment 2 is a curve");
  if(r) json_node_unref(r);
  r = p6i_one("segment curve -> line", "segment", "{\"index\": 2}");
  n = p6i_node(r, 2);
  CHECK(n && !strcmp(json_object_get_string_member(n, "kind"), "line"), "segment 2 is a line again");
  if(r) json_node_unref(r);
  p6i_refused("segment on a path's first node", "segment", "{\"index\": 1}", DTB_E_ARG);
  r = p6i_one("add_node on a line", "add_node", "{\"index\": 2, \"at\": [0.25, 0.35]}");
  CHECK(p6i_count(r, "count") == 8, "add_node on the line: count %d", p6i_count(r, "count"));
  n = p6i_node(r, 2);
  CHECK(n && json_object_get_int_member(n, "prev") == 7, "the new node 7 is before node 2 (prev %d)",
        n ? (int)json_object_get_int_member(n, "prev") : -9);
  if(r) json_node_unref(r);
  r = p6i_one("add_node on a curve", "add_node", "{\"index\": 6, \"at\": [0.78, 0.66]}");
  CHECK(p6i_count(r, "count") == 9, "add_node on the curve: count %d", p6i_count(r, "count"));
  if(r) json_node_unref(r);
  p6i_write(outdir, "nodes_added");

  // ---- the spaces agree: a point written in full-image pixels where "nodes" answers it
  r = action("liquify", 0, "nodes", "{\"space\": \"image\"}", DTB_OK);
  n = p6i_node(r, 3);
  gchar *args = n ? g_strdup_printf("{\"space\": \"image\", \"index\": 3, \"handle\": \"center\", \"to\": [%.6f, %.6f]}",
                                    p6i_xy(n, "center", 0), p6i_xy(n, "center", 1))
                  : g_strdup("{}");
  JsonNode *before = action("liquify", 0, "nodes", "{}", DTB_OK);
  if(r) json_node_unref(r);
  // (the same parameters: the bridge writes no new item for them)
  r = action("liquify", 0, "move", args, DTB_OK);
  if(r) json_node_unref(r);
  g_free(args);
  r = action("liquify", 0, "nodes", "{}", DTB_OK);
  double worst = 0;
  for(int k = 0; k < 9; k++)
    for(int i = 0; i < 2; i++)
      worst = MAX(worst, fabs(p6i_xy(p6i_node(r, k), "center", i) - p6i_xy(p6i_node(before, k), "center", i)));
  CHECK(worst < 1e-4, "processed -> image -> processed: centres moved by %.2e", worst);
  fprintf(stdout, "RESULT spaces: centres after an image-space write %.2e from before\n", worst);
  if(r) json_node_unref(r);
  if(before) json_node_unref(before);

  // ---- deleting
  r = p6i_one("delete node", "delete", "{\"index\": 7}");
  CHECK(p6i_count(r, "count") == 8, "delete node: count %d", p6i_count(r, "count"));
  if(r) json_node_unref(r);
  r = p6i_one("delete path", "delete", "{\"index\": 1, \"path\": true}");
  CHECK(p6i_count(r, "count") == 5 && p6i_count(r, "warps") == 2, "delete path: count %d warps %d", p6i_count(r, "count"),
        p6i_count(r, "warps"));
  if(r) json_node_unref(r);
  p6i_write(outdir, "deleted");

  // ---- XMP round trip: the nodes as written
  JsonNode *a = action("liquify", 0, "nodes", "{\"space\": \"image\"}", DTB_OK);
  char *x = path_join(outdir, "p6i_roundtrip.xmp");
  MUST(dtb_xmp_write(x));
  MUST(dtb_close());
  MUST(dtb_open(raw, x));
  JsonNode *b = action("liquify", 0, "nodes", "{\"space\": \"image\"}", DTB_OK);
  char *sa = a ? json_to_string(a, FALSE) : NULL, *sb = b ? json_to_string(b, FALSE) : NULL;
  CHECK(sa && sb && !strcmp(sa, sb), "the nodes after the XMP round trip differ");
  fprintf(stdout, "RESULT XMP round trip: nodes %s\n", sa && sb && !strcmp(sa, sb) ? "identical" : "differ");
  g_free(sa);
  g_free(sb);
  if(a) json_node_unref(a);
  if(b) json_node_unref(b);

  // ---- the limit: 100 nodes
  MUST(dtb_history_seal());
  int added = 5;
  for(int i = 0; i < 40 && added + 3 <= 100; i++, added += 3)
  {
    gchar *s = g_strdup_printf("{\"kind\": \"line\", \"points\": [[0.1, %.3f], [0.2, %.3f], [0.3, %.3f]]}", 0.05 + i * 0.02,
                               0.06 + i * 0.02, 0.05 + i * 0.02);
    r = action("liquify", 0, "add_path", s, DTB_OK);
    g_free(s);
    if(r) json_node_unref(r);
  }
  // 98 now: three more do not fit, two do
  p6i_refused("past 100 nodes", "add_path", "{\"kind\": \"line\", \"points\": [[0.1, 0.9], [0.2, 0.9], [0.3, 0.9]]}",
              DTB_E_RANGE);
  r = p6i_one("the last two nodes", "add_path", "{\"kind\": \"line\", \"points\": [[0.1, 0.9], [0.2, 0.9]]}");
  CHECK(p6i_count(r, "count") == 100, "full: count %d", p6i_count(r, "count"));
  if(r) json_node_unref(r);
  p6i_refused("a point past 100 nodes", "add_point", "{\"point\": [0.5, 0.5]}", DTB_E_RANGE);
  MUST(dtb_close());
  free(base);
  return g_fail;
}

static int cmd_p6ihand(const char *raw, const char *xmp, const char *outdir)
{
  MUST(dtb_open(raw, xmp));
  int en = -1;
  module_info("liquify", 0, NULL, NULL, 0, &en);
  CHECK(en == 1, "liquify is off in the hand-written XMP");
  JsonNode *r = action("liquify", 0, "nodes", "{\"space\": \"image\"}", DTB_OK);
  CHECK(p6i_count(r, "count") == 7 && p6i_count(r, "warps") == 3, "hand-written: count %d warps %d (7, 3 expected)",
        p6i_count(r, "count"), p6i_count(r, "warps"));
  // what tools/p6i-liquify-xmp.py writes (its NODES table)
  JsonObject *n = p6i_node(r, 0);
  CHECK(n && P6I_NEAR(p6i_xy(n, "center", 0), 600, 1e-3) && P6I_NEAR(p6i_xy(n, "center", 1), 500, 1e-3)
          && P6I_NEAR(json_object_get_double_member(n, "radius_px"), 150, 1e-3)
          && !strcmp(json_object_get_string_member(n, "warp_type"), "radial_grow"),
        "the point as written");
  n = p6i_node(r, 6);
  CHECK(n && !strcmp(json_object_get_string_member(n, "kind"), "curve") && json_object_get_int_member(n, "prev") == 5,
        "the curve's last node as written");
  fprintf(stdout, "RESULT hand-written XMP: label %s\n", r ? json_object_get_string_member(json_node_get_object(r), "label") : "?");
  if(r) json_node_unref(r);
  p6i_write(outdir, "hand");
  MUST(dtb_close());
  return g_fail;
}
