// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Engine test C25 (brief P3c deliverable 6): the arithmetic of the bridge's picker actions (engine-api.md 6.3;
 * engine/src/actions.c wb_from_area, engine/src/actions3.c spot, pick, set_nodes_from_area, illuminant_from_area)
 * against darktable's own callbacks, compiled verbatim (pickref_extract.py, pickref_<op>.c).
 *
 *   dtb_pickref <workdir> <raw> <xmp> <outdir>       (DT_PREFIX: darktable's install prefix)
 *   dtb_pickref <workdir> <raw> <xmp> <outdir> p6a   brief P6a (test C43): rgb levels' auto levels, levels, invert,
 *                                                    split-toning, colorize, unbreak input profile, basic adjustments,
 *                                                    color equalizer, AgX (pickers and buttons), white balance presets'
 *                                                    temperature and tint
 *   dtb_pickref <workdir> <raw> <xmp> <outdir> p6h   brief P6h (test C53): color calibration's colour checker
 *                                                    (calibrate, validate) against darktable's process(),
 *                                                    negadoctor's seven pickers against its callback
 *   dtb_pickref <workdir> <raw> <xmp> <outdir> p6i   brief P6i (test C56): liquify's actions against desktop's own
 *                                                    button_pressed / mouse_moved / button_released
 *   dtb_pickref <workdir> <raw> <xmp> <outdir> p6g   brief P6g (test C48): levels and basic adjustments auto, colour
 *                                                    harmonizer analyze, color balance's pickers with their patches,
 *                                                    spektrafilm's pickers, graduated density's line drags
 *
 * Each case: the module's parameters before; the bridge's action on an area or a point; then darktable's callback
 * on a copy of the module whose parameters are those from before and whose picked_color, picked_color_min and
 * picked_color_max are what the action picked (the "picked" input of its answer: the same numbers the bridge used);
 * the parameters compared field by field. Prints RESULT lines, FAIL lines for a difference above the bound, and
 * PICK lines (the values picked on the default edit for fixed areas, as the emulator test p3 writes them: the
 * workflow compares the two). Unlike dtb_test, this driver is compiled with darktable's headers and the bridge's
 * internal header: it needs the module's own structure and the pipe the bridge picks on.
 */
#include "dtb_internal.h"
#include "pickref.h"

#include "common/spektra_sim.h"

#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/stat.h>
#include <glib/gstdio.h>

static int failures = 0;

#define MUST(x)                                                                          \
  do {                                                                                   \
    const int _r = (x);                                                                  \
    if(_r) { fprintf(stdout, "FAIL %s: %d %s\n", #x, _r, dtb_last_error()); exit(1); }  \
  } while(0)

static void engine_start(const char *workdir)
{
  const char *prefix = getenv("DT_PREFIX");
  if(!prefix) { fprintf(stdout, "FAIL DT_PREFIX not set\n"); exit(1); }
  g_mkdir(workdir, 0700);
  gchar *library = g_build_filename(workdir, "library.db", NULL);
  g_unlink(library);
  gchar *configdir = g_build_filename(workdir, "config", NULL);
  gchar *cachedir = g_build_filename(workdir, "cache", NULL);
  gchar *tmpdir = g_build_filename(workdir, "tmp", NULL);
  gchar *datadir = g_build_filename(prefix, "share/darktable", NULL);
  gchar *moduledir = g_build_filename(prefix, "lib/darktable", NULL);
  g_mkdir(configdir, 0700);
  const char *level = getenv("DTB_TEST_RESOURCELEVEL");
  if(level)
  {
    gchar *rc = g_build_filename(configdir, "darktablerc", NULL);
    gchar *text = g_strdup_printf("resourcelevel=%s\n", level);
    g_file_set_contents(rc, text, -1, NULL);
    g_free(text);
    g_free(rc);
  }
  dtb_paths_t p = { configdir, cachedir, datadir, moduledir, tmpdir, library };
  MUST(dtb_init(&p, 0));
}

static JsonObject *parse(char *s, JsonNode **keep)
{
  GError *e = NULL;
  *keep = json_from_string(s, &e);
  dtb_free(s);
  if(!*keep || !JSON_NODE_HOLDS_OBJECT(*keep)) { fprintf(stdout, "FAIL invalid JSON\n"); exit(1); }
  return json_node_get_object(*keep);
}

static int history_end(void)
{
  char *s = NULL;
  MUST(dtb_history(&s));
  JsonNode *n;
  const int end = (int)json_object_get_int_member(parse(s, &n), "end");
  json_node_unref(n);
  return end;
}

static double field(dt_iop_module_t *m, void *blob, const char *path)
{
  dtb_field_ref_t r;
  if(dtb__field_resolve(m, blob, path, &r)) return NAN;
  switch(r.f->header.type)
  {
    case DT_INTROSPECTION_TYPE_FLOAT: return *(float *)r.p;
    case DT_INTROSPECTION_TYPE_DOUBLE: return *(double *)r.p;
    case DT_INTROSPECTION_TYPE_UINT: return *(unsigned int *)r.p;
    case DT_INTROSPECTION_TYPE_USHORT: return *(unsigned short *)r.p;
    case DT_INTROSPECTION_TYPE_INT8: return *(int8_t *)r.p;
    default: return *(int *)r.p;  // int, enum, bool (gboolean)
  }
}

static void vec4(JsonObject *side, const char *what, float out[4])
{
  JsonArray *a = json_object_get_array_member(side, what);
  for(int k = 0; k < 4; k++)
  {
    JsonNode *n = json_array_get_element(a, k);
    out[k] = JSON_NODE_HOLDS_NULL(n) ? NAN : (float)json_node_get_double(n);
  }
}

typedef int (*ref_fn)(dt_iop_module_t *, dt_dev_pixelpipe_t *, pickref_widgets_t *);

/*
 * One case: [action] with [args] on [op] instance 0; darktable's callback [ref] with widgets [w]; the parameters
 * [paths] compared (absolute difference, relative for values above 1). [result_field]: a number of the answer
 * compared with the target lightness the callback wrote back to its slider (exposure's "measure"). Returns the
 * largest difference.
 */
static double run_case(const char *name, const char *op, const char *action, const char *args, ref_fn ref,
                       pickref_widgets_t w, const char *const *paths, int npaths, const char *result_field, double bound)
{
  dt_iop_module_t *m = dtb__find(op, 0);
  if(!m) { fprintf(stdout, "FAIL %s: no %s\n", name, op); failures++; return INFINITY; }
  void *before = dtb__memdup(m->params, m->params_size);
  char *s = NULL;
  const int rc = dtb_module_action(op, 0, action, args, &s);
  if(rc) { fprintf(stdout, "FAIL %s: %s %s: %d %s\n", name, op, action, rc, dtb_last_error()); failures++; g_free(before); return INFINITY; }
  JsonNode *keep;
  JsonObject *res = parse(s, &keep);
  JsonObject *picked = json_object_get_object_member(res, "picked");
  JsonNode *in = picked ? json_object_get_member(picked, "input") : NULL;
  if(!in || !JSON_NODE_HOLDS_OBJECT(in)) { fprintf(stdout, "FAIL %s: no picked input\n", name); failures++; json_node_unref(keep); g_free(before); return INFINITY; }
  JsonObject *io = json_node_get_object(in);

  m = dtb__find(op, 0);
  dt_iop_module_t copy = *m;
  copy.params = dtb__memdup(before, m->params_size);
  vec4(io, "mean", copy.picked_color);
  vec4(io, "min", copy.picked_color_min);
  vec4(io, "max", copy.picked_color_max);
  dtb_pipe_t *pp = NULL;
  MUST(dtb__pipe_ready(FALSE, &pp));
  const int rr = ref(&copy, &pp->pipe, &w);
  if(rr) { fprintf(stdout, "FAIL %s: darktable's callback did not apply (%d)\n", name, rr); failures++; }

  double worst = 0.0;
  GString *diff = g_string_new(NULL);
  for(int i = 0; i < npaths; i++)
  {
    const double a = field(m, m->params, paths[i]), b = field(m, copy.params, paths[i]), b0 = field(m, before, paths[i]);
    const double d = isnan(a) && isnan(b) ? 0.0 : fabs(a - b) / fmax(1.0, fabs(b));
    worst = fmax(worst, isnan(d) ? INFINITY : d);
    if(d > 0.0 || i < 4)
      g_string_append_printf(diff, " %s %.9g%s%.9g (was %.9g)", paths[i], a, d > 0.0 ? " vs darktable " : " = ", b, b0);
  }
  if(result_field)
  {
    const double a = json_object_get_double_member(res, result_field), b = w.lightness;
    const double d = fabs(a - b) / fmax(1.0, fabs(b));
    worst = fmax(worst, d);
    g_string_append_printf(diff, " answer %s %.9g%s%.9g", result_field, a, d > 0.0 ? " vs darktable " : " = ", b);
  }
  fprintf(stdout, "RESULT %s: %s %s, picked mean %.6f %.6f %.6f, max difference %.3g:%s\n", name, op, action,
          copy.picked_color[0], copy.picked_color[1], copy.picked_color[2], worst, diff->str);
  if(!(worst <= bound))
  {
    fprintf(stdout, "FAIL %s: the bridge's %s %s differs from darktable's callback by %.3g (bound %.1g)\n", name, op, action, worst, bound);
    failures++;
  }
  g_string_free(diff, TRUE);
  g_free(copy.params);
  g_free(before);
  json_node_unref(keep);
  return worst;
}

static void picks_on_default_edit(const char *raw)
{
  // the values the emulator test p3 picks on the same photo without a sidecar (P3cScenarioTest)
  MUST(dtb_open(raw, NULL));
  static const struct { const char *name, *req; } reqs[] = {
    { "area", "{\"area\":[0.40,0.35,0.62,0.55]}" },
    { "corner", "{\"area\":[0.05,0.05,0.25,0.30]}" },
    { "point", "{\"point\":[0.5,0.5]}" },
  };
  const char *ops[] = { "temperature", "exposure", NULL };
  for(int i = 0; i < 3; i++)
    for(int k = 0; k < 3; k++)
    {
      char *s = NULL;
      MUST(dtb_color_pick(ops[k], 0, reqs[i].req, &s));
      JsonNode *keep;
      JsonObject *o = parse(s, &keep);
      JsonObject *side = json_object_get_object_member(o, ops[k] ? "input" : "output");
      float mean[4], mn[4], mx[4];
      vec4(side, "mean", mean);
      vec4(side, "min", mn);
      vec4(side, "max", mx);
      fprintf(stdout, "PICK %s %s %s mean %.6f %.6f %.6f min %.6f %.6f %.6f max %.6f %.6f %.6f\n", reqs[i].name,
              ops[k] ? ops[k] : "global", json_object_get_string_member(side, "colorspace"), mean[0], mean[1], mean[2],
              mn[0], mn[1], mn[2], mx[0], mx[1], mx[2]);
      json_node_unref(keep);
    }
  MUST(dtb_close());
}

/* ------------------------------------------------------------------ */
/* brief P6a (C43): the pickers and buttons of P6a against desktop's callbacks                         */

/* a module action without a pick (AgX's buttons): its parameters against darktable's callback on a copy */
static double run_button(const char *name, const char *op, const char *action, const char *args, ref_fn ref,
                         pickref_widgets_t w, const char *const *paths, int npaths, double bound)
{
  dt_iop_module_t *m = dtb__find(op, 0);
  if(!m) { fprintf(stdout, "FAIL %s: no %s\n", name, op); failures++; return INFINITY; }
  void *before = dtb__memdup(m->params, m->params_size);
  char *s = NULL;
  const int rc = dtb_module_action(op, 0, action, args, &s);
  dtb_free(s);
  if(rc) { fprintf(stdout, "FAIL %s: %s %s: %d %s\n", name, op, action, rc, dtb_last_error()); failures++; g_free(before); return INFINITY; }
  m = dtb__find(op, 0);
  dt_iop_module_t copy = *m;
  copy.params = dtb__memdup(before, m->params_size);
  dtb_pipe_t *pp = NULL;
  MUST(dtb__pipe_ready(FALSE, &pp));
  ref(&copy, &pp->pipe, &w);
  double worst = 0.0;
  GString *diff = g_string_new(NULL);
  for(int i = 0; i < npaths; i++)
  {
    const double a = field(m, m->params, paths[i]), b = field(m, copy.params, paths[i]), b0 = field(m, before, paths[i]);
    const double d = isnan(a) && isnan(b) ? 0.0 : fabs(a - b) / fmax(1.0, fabs(b));
    worst = fmax(worst, isnan(d) ? INFINITY : d);
    if(d > 0.0 || i < 4)
      g_string_append_printf(diff, " %s %.9g%s%.9g (was %.9g)", paths[i], a, d > 0.0 ? " vs darktable " : " = ", b, b0);
  }
  fprintf(stdout, "RESULT %s: %s %s, max difference %.3g:%s\n", name, op, action, worst, diff->str);
  if(!(worst <= bound))
  {
    fprintf(stdout, "FAIL %s: the bridge's %s %s differs from darktable's callback by %.3g (bound %.1g)\n", name, op, action, worst, bound);
    failures++;
  }
  g_string_free(diff, TRUE);
  g_free(copy.params);
  g_free(before);
  return worst;
}

typedef struct p6a_auto_t
{
  float box_cood[4];
  int channel;
  void *params;
} p6a_auto_t;

static void p6a_auto_ref(dt_iop_module_t *self, dt_dev_pixelpipe_iop_t *piece, const float *in, const dt_iop_roi_t *roi_in,
                         void *user)
{
  p6a_auto_t *a = user;
  pickref_rgblevels_auto(self, piece, in, roi_in, a->box_cood, a->channel, a->params);
}

/* rgb levels' auto levels: the bridge's action, then desktop's _get_selected_area and _auto_levels on the same
 * input buffer (a second render of the module's input) with the box desktop keeps for the area */
static double run_auto_levels(const char *name, const char *args, const float *area, const int channel, double bound)
{
  dt_iop_module_t *m = dtb__find("rgblevels", 0);
  void *before = dtb__memdup(m->params, m->params_size);
  char *s = NULL;
  const int rc = dtb_module_action("rgblevels", 0, "auto_levels", args, &s);
  dtb_free(s);
  if(rc) { fprintf(stdout, "FAIL %s: auto_levels: %d %s\n", name, rc, dtb_last_error()); failures++; g_free(before); return INFINITY; }
  m = dtb__find("rgblevels", 0);
  p6a_auto_t a = { { 0 }, channel, dtb__memdup(before, m->params_size) };
  if(area) dtb__area_to_input(area, a.box_cood);
  MUST(dtb__module_input(m, p6a_auto_ref, &a));
  static const char *const lv[9] = { "levels[0][0]", "levels[0][1]", "levels[0][2]", "levels[1][0]", "levels[1][1]",
                                     "levels[1][2]", "levels[2][0]", "levels[2][1]", "levels[2][2]" };
  double worst = 0.0;
  GString *diff = g_string_new(NULL);
  for(int i = 0; i < 9; i++)
  {
    const double x = field(m, m->params, lv[i]), y = field(m, a.params, lv[i]);
    const double d = fabs(x - y);
    worst = fmax(worst, d);
    if(d > 0.0 || i < 3) g_string_append_printf(diff, " %s %.9g%s%.9g", lv[i], x, d > 0.0 ? " vs darktable " : " = ", y);
  }
  fprintf(stdout, "RESULT %s: rgblevels auto_levels, max difference %.3g:%s\n", name, worst, diff->str);
  if(!(worst <= bound)) { fprintf(stdout, "FAIL %s: differs by %.3g\n", name, worst); failures++; }
  g_string_free(diff, TRUE);
  g_free(a.params);
  g_free(before);
  return worst;
}

static int run_p6a(const char *raw, const char *xmp)
{
  MUST(dtb_open(raw, xmp));
  static const char *const on[] = { "rgblevels", "levels", "invert", "splittoning", "colorize", "profile_gamma", "basicadj",
                                    "colorequal", "colorzones", "colorharmonizer", "agx" };
  for(size_t i = 0; i < G_N_ELEMENTS(on); i++) MUST(dtb_set_enabled(on[i], 0, 1));
  MUST(dtb_history_seal());
  const int end0 = history_end();
  const double bound = 1e-6;
  double worst = 0.0;
  const char *A = "\"area\":[0.40,0.35,0.62,0.55]", *B = "\"area\":[0.05,0.05,0.25,0.30]", *P = "\"point\":[0.5,0.5]";
  char args[512];

#define CASE6(name, op, action, argfmt, argval, ref, w, paths)                                               \
  do {                                                                                                      \
    snprintf(args, sizeof(args), argfmt, argval);                                                           \
    worst = fmax(worst, run_case(name, op, action, args, ref, w, paths, G_N_ELEMENTS(paths), NULL, bound));  \
    MUST(dtb_history_goto(end0));                                                                           \
  } while(0)

  // rgb levels: "auto" (the whole picture) and "auto region", linked channels; then independent channels, G
  {
    const float area[4] = { 0.40f, 0.35f, 0.62f, 0.55f };
    worst = fmax(worst, run_auto_levels("rgblevels_auto", "{}", NULL, 0, bound));
    MUST(dtb_history_goto(end0));
    worst = fmax(worst, run_auto_levels("rgblevels_auto_region", "{\"area\":[0.40,0.35,0.62,0.55]}", area, 0, bound));
    MUST(dtb_history_goto(end0));
    MUST(dtb_params_set("rgblevels", 0, "{\"autoscale\":\"DT_IOP_RGBLEVELS_INDEPENDENT_CHANNELS\"}"));
    MUST(dtb_history_seal());
    worst = fmax(worst, run_auto_levels("rgblevels_auto_independent_G", "{\"channel\":1}", NULL, 1, bound));
    MUST(dtb_history_goto(end0));
    MUST(dtb_params_set("rgblevels", 0, "{\"preserve_colors\":\"DT_RGB_NORM_NONE\"}"));
    MUST(dtb_history_seal());
    worst = fmax(worst, run_auto_levels("rgblevels_auto_region_no_norm", "{\"area\":[0.05,0.05,0.25,0.30]}",
                                        (const float[4]){ 0.05f, 0.05f, 0.25f, 0.30f }, 0, bound));
    MUST(dtb_history_goto(end0));
  }

  // levels (legacy): black, grey, white on a point
  static const char *const lev[] = { "levels[0]", "levels[1]", "levels[2]" };
  const char *which3[3] = { "black", "grey", "white" };
  for(int k = 0; k < 3; k++)
  {
    pickref_widgets_t wl = { 0 };
    wl.which = k;
    gchar *n = g_strdup_printf("levels_%s", which3[k]);
    gchar *f = g_strdup_printf("{\"which\":\"%s\",%%s}", which3[k]);
    CASE6(n, "levels", "pick", f, P, pickref_levels, wl, lev);
    g_free(n); g_free(f);
  }

  // invert: the film colour
  static const char *const inv[] = { "color[0]", "color[1]", "color[2]", "color[3]" };
  pickref_widgets_t w0 = { 0 };
  CASE6("invert_color", "invert", "pick", "{%s}", A, pickref_invert, w0, inv);

  // split-toning: shadows and highlights hue and saturation
  static const char *const sts[] = { "shadow_hue", "shadow_saturation", "highlight_hue", "highlight_saturation" };
  pickref_widgets_t ws = { 0 };
  ws.which = 0;
  CASE6("splittoning_shadows", "splittoning", "pick", "{\"which\":\"shadows\",%s}", P, pickref_splittoning, ws, sts);
  ws.which = 1;
  CASE6("splittoning_highlights", "splittoning", "pick", "{\"which\":\"highlights\",%s}", B, pickref_splittoning, ws, sts);

  // colorize
  static const char *const cz[] = { "hue", "saturation" };
  CASE6("colorize_hue", "colorize", "pick", "{%s}", P, pickref_colorize, w0, cz);

  // unbreak input profile: the four pickers (log mode, its default)
  static const char *const pg[] = { "grey_point", "shadows_range", "dynamic_range" };
  const char *pgw[4] = { "grey", "black", "dynamic_range", "auto" };
  for(int k = 0; k < 4; k++)
  {
    pickref_widgets_t wp = { 0 };
    wp.which = k;
    gchar *n = g_strdup_printf("profile_gamma_%s", pgw[k]);
    gchar *f = g_strdup_printf("{\"which\":\"%s\",%%s}", pgw[k]);
    CASE6(n, "profile_gamma", "pick", f, k % 2 ? B : A, pickref_profile_gamma, wp, pg);
    g_free(n); g_free(f);
  }

  // basic adjustments: middle grey
  static const char *const ba[] = { "middle_grey" };
  CASE6("basicadj_middle_grey", "basicadj", "pick_grey", "{%s}", A, pickref_basicadj, w0, ba);

  // color zones: "create a curve from an area", by hue (its default "select by") on the hue tab and the lightness tab,
  // then selected by lightness
  {
    const char *cz_names[3] = { "colorzones_curve_hue_tab", "colorzones_curve_lightness_tab", "colorzones_curve_by_lightness" };
    for(int k = 0; k < 3; k++)
    {
      if(k == 2)
      {
        MUST(dtb_params_set("colorzones", 0, "{\"channel\":\"DT_IOP_COLORZONES_L\"}"));
        MUST(dtb_history_seal());
      }
      const int ch = k == 0 ? 2 : 0;
      GPtrArray *paths = g_ptr_array_new_with_free_func(g_free);
      g_ptr_array_add(paths, g_strdup_printf("curve_num_nodes[%d]", ch));
      g_ptr_array_add(paths, g_strdup_printf("curve_type[%d]", ch));
      for(int n = 0; n < 20; n++)
      {
        g_ptr_array_add(paths, g_strdup_printf("curve[%d][%d].x", ch, n));
        g_ptr_array_add(paths, g_strdup_printf("curve[%d][%d].y", ch, n));
      }
      pickref_widgets_t wz = { 0 };
      wz.channel = ch;
      snprintf(args, sizeof(args), "{\"channel\":%d,%s}", ch, k == 1 ? B : A);
      worst = fmax(worst, run_case(cz_names[k], "colorzones", "set_curve_from_area", args, pickref_colorzones, wz,
                                   (const char *const *)paths->pdata, paths->len, NULL, bound));
      g_ptr_array_free(paths, TRUE);
      MUST(dtb_history_goto(end0));
    }
  }

  // color harmonizer: the anchor hue and custom node 2
  static const char *const ch_paths[] = { "anchor_hue", "custom_hue[0]", "custom_hue[1]", "custom_hue[2]", "custom_hue[3]" };
  pickref_widgets_t wh = { 0 };
  wh.which = 0;
  CASE6("colorharmonizer_anchor", "colorharmonizer", "pick_hue", "{\"which\":\"anchor\",%s}", A, pickref_colorharmonizer, wh, ch_paths);
  wh.which = 3;
  CASE6("colorharmonizer_custom_2", "colorharmonizer", "pick_hue", "{\"which\":2,%s}", P, pickref_colorharmonizer, wh, ch_paths);

  // color equalizer: white level
  static const char *const ce[] = { "white_level" };
  CASE6("colorequal_white_level", "colorequal", "white_level", "{%s}", A, pickref_colorequal, w0, ce);
  {
    // desktop's white level picker is dt_color_picker_new: the module's default colour space, not the JzCzhz of its
    // hue shift picker
    char *s = NULL;
    MUST(dtb_module_action("colorequal", 0, "white_level", "{\"area\":[0.40,0.35,0.62,0.55]}", &s));
    JsonNode *keep;
    JsonObject *o = parse(s, &keep);
    const char *cs = json_object_get_string_member(json_object_get_object_member(json_object_get_object_member(o, "picked"), "input"), "colorspace");
    fprintf(stdout, "RESULT colorequal white level picked in %s\n", cs);
    if(strcmp(cs, "rgb")) { fprintf(stdout, "FAIL colorequal white level picked in %s, desktop in rgb\n", cs); failures++; }
    json_node_unref(keep);
    MUST(dtb_history_goto(end0));
  }

  // AgX: the five pickers, then with "keep the pivot on the diagonal" off; the three buttons
  static const char *const ag[] = { "range_black_relative_ev", "range_white_relative_ev", "curve_pivot_x",
                                    "curve_pivot_y_linear_output", "curve_gamma", "red_inset", "red_outset",
                                    "green_rotation", "green_unrotation", "blue_inset", "blue_outset",
                                    "master_outset_ratio", "master_unrotation_ratio", "base_primaries" };
  const char *agw[5] = { "black", "white", "range", "pivot_x", "pivot_xy" };
  for(int pass = 0; pass < 2; pass++)
  {
    if(pass)
    {
      MUST(dtb_params_set("agx", 0, "{\"auto_gamma\":false,\"curve_gamma\":1.8}"));
      MUST(dtb_history_seal());
    }
    const int endp = history_end();
    for(int k = 0; k < 5; k++)
    {
      pickref_widgets_t wa = { 0 };
      wa.which = k;
      gchar *n = g_strdup_printf("agx_%s%s", agw[k], pass ? "_manual_gamma" : "");
      gchar *f = g_strdup_printf("{\"which\":\"%s\",%%s}", agw[k]);
      snprintf(args, sizeof(args), f, k == 1 ? B : A);
      worst = fmax(worst, run_case(n, "agx", "pick", args, pickref_agx, wa, ag, G_N_ELEMENTS(ag), NULL, bound));
      MUST(dtb_history_goto(endp));
      g_free(n); g_free(f);
    }
  }
  MUST(dtb_history_goto(end0));
  {
    // read exposure: the exposure the bridge finds (exposure's own parameters and the image's biases) is given to
    // desktop's callback in place of dt_dev_exposure_get_effective_exposure (only the darkroom view has it)
    dt_iop_module_t *ex = dtb__find("exposure", 0);
    double ev = ex && ex->enabled ? field(ex, ex->params, "exposure") : 0.0;
    const dt_image_t *img = &dtb_S.dev.image_storage;
    if(ex && ex->enabled && field(ex, ex->params, "compensate_exposure_bias") != 0.0 && img->exif_exposure_bias != DT_EXIF_TAG_UNINITIALIZED)
      ev -= CLAMP(img->exif_exposure_bias, -5.0f, 5.0f);
    if(ex && ex->enabled && field(ex, ex->params, "compensate_hilite_pres") != 0.0 && img->exif_highlight_preservation > 0.0f)
      ev += CLAMP(img->exif_highlight_preservation, -1.0f, 4.0f);
    pickref_widgets_t wa = { 0 };
    wa.which = 10;
    wa.lightness = (float)ev;
    fprintf(stdout, "RESULT agx read exposure: effective exposure %.6f EV\n", ev);
    worst = fmax(worst, run_button("agx_read_exposure", "agx", "read_exposure", NULL, pickref_agx, wa, ag, G_N_ELEMENTS(ag), bound));
    MUST(dtb_history_goto(end0));
    const char *pr[3] = { "blender", "smooth", "unmodified" };
    for(int k = 0; k < 3; k++)
    {
      wa.which = 11 + k;
      gchar *n = g_strdup_printf("agx_primaries_%s", pr[k]);
      gchar *a = g_strdup_printf("{\"preset\":\"%s\"}", pr[k]);
      worst = fmax(worst, run_button(n, "agx", "reset_primaries", a, pickref_agx, wa, ag, G_N_ELEMENTS(ag), bound));
      MUST(dtb_history_goto(end0));
      g_free(n); g_free(a);
    }
    MUST(dtb_params_set("agx", 0, "{\"red_inset\":0.2,\"green_rotation\":0.2,\"blue_inset\":0.1}"));
    MUST(dtb_history_seal());
    wa.which = 14;
    worst = fmax(worst, run_button("agx_primaries_from_above", "agx", "primaries_from_above", NULL, pickref_agx, wa, ag,
                                   G_N_ELEMENTS(ag), bound));
    MUST(dtb_history_goto(end0));
  }

  // white balance (item 1): every camera preset of this camera, temperature and tint against desktop's _mul2temp
  {
    char *s = NULL;
    MUST(dtb_module_action("temperature", 0, "list_settings", NULL, &s));
    JsonParser *jp = json_parser_new();
    json_parser_load_from_data(jp, s, -1, NULL);
    dtb_free(s);
    JsonArray *l = json_node_get_array(json_parser_get_root(jp));
    double wt = 0.0, wtint = 0.0;
    int n = 0;
    for(guint i = 0; i < json_array_get_length(l); i++)
    {
      JsonObject *o = json_array_get_object_element(l, i);
      if(strcmp(json_object_get_string_member(o, "kind"), "camera")) continue;
      const int tmin = (int)json_object_get_int_member(o, "tuning_min"), tmax = (int)json_object_get_int_member(o, "tuning_max");
      for(int t = tmin; t <= tmax; t++)
      {
        gchar *a = g_strdup_printf("{\"name\":\"%s\",\"tuning\":%d}", json_object_get_string_member(o, "name"), t);
        char *r = NULL;
        MUST(dtb_module_action("temperature", 0, "apply_preset", a, &r));
        dtb_free(r);
        g_free(a);
        MUST(dtb_module_action("temperature", 0, "get_wb", NULL, &r));
        JsonNode *keep;
        JsonObject *wb = parse(r, &keep);
        const double T = json_object_get_double_member(wb, "temperature"), tint = json_object_get_double_member(wb, "tint");
        json_node_unref(keep);
        dt_iop_module_t *m = dtb__find("temperature", 0);
        dt_iop_module_t copy = *m;
        float dT = 0.f, dtint = 0.f;
        pickref_temperature_mul2temp(&copy, &dT, &dtint);
        wt = fmax(wt, fabs(T - dT));
        wtint = fmax(wtint, fabs(tint - dtint));
        if(t == tmin) fprintf(stdout, "RESULT wb '%s' tuning %d: bridge %.2f K tint %.5f, darktable %.2f K tint %.5f\n",
                              json_object_get_string_member(o, "name"), t, T, tint, dT, dtint);
        n++;
      }
    }
    g_object_unref(jp);
    fprintf(stdout, "RESULT wb presets: %d preset tunings, temperature largest difference %.3g K, tint %.3g\n", n, wt, wtint);
    if(!(wt <= 1e-3 && wtint <= 1e-6)) { fprintf(stdout, "FAIL wb presets: temperature/tint differ from desktop's _mul2temp\n"); failures++; }
    MUST(dtb_history_goto(end0));
  }

  fprintf(stdout, "RESULT all P6a cases: largest difference %.3g (bound %.1g), %d failures\n", worst, bound, failures);
  dtb_close();
  return failures;
}

/* ================================================================== */
/* brief P6g (test C48): the P6g actions against darktable's own functions                                         */

typedef struct p6g_ref_t
{
  int kind;  // 0 levels, 1 basicadj, 2 colorharmonizer
  float box_cood[4];
  void *params;
} p6g_ref_t;

static void p6g_input_ref(dt_iop_module_t *self, dt_dev_pixelpipe_iop_t *piece, const float *in, const dt_iop_roi_t *roi_in,
                          void *user)
{
  p6g_ref_t *r = user;
  if(r->kind == 0) pickref_levels_auto(self, piece, in, roi_in, r->params);
  else if(r->kind == 1) pickref_basicadj_auto(self, piece, in, roi_in, r->box_cood, r->params);
  else pickref_colorharmonizer_analyze(self, piece, in, roi_in, r->params);
}

static double p6g_compare(const char *name, dt_iop_module_t *m, const void *a, const void *b, const void *before,
                          const char *const *paths, const int n, const double bound)
{
  double worst = 0.0;
  GString *diff = g_string_new(NULL);
  for(int i = 0; i < n; i++)
  {
    const double x = field(m, (void *)a, paths[i]), y = field(m, (void *)b, paths[i]), y0 = field(m, (void *)before, paths[i]);
    const double d = isnan(x) && isnan(y) ? 0.0 : fabs(x - y) / fmax(1.0, fabs(y));
    worst = fmax(worst, isnan(d) ? INFINITY : d);
    g_string_append_printf(diff, " %s %.9g%s%.9g (was %.9g)", paths[i], x, d > 0.0 ? " vs darktable " : " = ", y, y0);
  }
  fprintf(stdout, "RESULT %s: max difference %.3g:%s\n", name, worst, diff->str);
  if(!(worst <= bound)) { fprintf(stdout, "FAIL %s: differs from darktable's by %.3g\n", name, worst); failures++; }
  g_string_free(diff, TRUE);
  return worst;
}

/* an action computed from the module's input: the bridge's, then darktable's on the same input buffer */
static double p6g_input_case(const char *name, const char *op, const char *action, const char *args, const int kind,
                             const float *area, const char *const *paths, const int n, const double bound)
{
  dt_iop_module_t *m = dtb__find(op, 0);
  void *before = dtb__memdup(m->params, m->params_size);
  char *s = NULL;
  const int rc = dtb_module_action(op, 0, action, args, &s);
  dtb_free(s);
  if(rc) { fprintf(stdout, "FAIL %s: %s %s: %d %s\n", name, op, action, rc, dtb_last_error()); failures++; g_free(before); return INFINITY; }
  m = dtb__find(op, 0);
  p6g_ref_t r = { kind, { 0 }, dtb__memdup(before, m->params_size) };
  if(area) dtb__area_to_input(area, r.box_cood);
  MUST(dtb__module_input(m, p6g_input_ref, &r));
  const double w = p6g_compare(name, m, m->params, r.params, before, paths, n, bound);
  g_free(r.params);
  g_free(before);
  return w;
}

static void p6g_patches(JsonObject *res, float out[18])
{
  JsonObject *p = json_object_get_object_member(res, "patches");
  const char *k[6] = { "luma", "luma_flags", "color_lift", "color_gamma", "color_gain", "color_flags" };
  for(int i = 0; i < 6; i++)
  {
    JsonArray *a = json_object_get_array_member(p, k[i]);
    for(int j = 0; j < 3; j++) out[3 * i + j] = (float)json_array_get_double_element(a, j);
  }
}

/* color balance: one pick by the bridge (with the patches of its previous answer) and by darktable's
 * color_picker_apply (with its own panel, kept across picks); the parameters and the patches compared */
static double p6g_cb_step(const char *which, const int wi, const char *area, float patches[18], const double bound)
{
  dt_iop_module_t *m = dtb__find("colorbalance", 0);
  void *before = dtb__memdup(m->params, m->params_size);
  GString *ps = g_string_new("{");
  const char *k[6] = { "luma", "luma_flags", "color_lift", "color_gamma", "color_gain", "color_flags" };
  for(int i = 0; i < 6; i++)
    g_string_append_printf(ps, "%s\"%s\":[%.9g,%.9g,%.9g]", i ? "," : "", k[i], patches[3 * i], patches[3 * i + 1], patches[3 * i + 2]);
  g_string_append(ps, "}");
  gchar *args = g_strdup_printf("{\"which\":\"%s\",%s,\"patches\":%s}", which, area, ps->str);
  g_string_free(ps, TRUE);
  char *s = NULL;
  const int rc = dtb_module_action("colorbalance", 0, "pick", args, &s);
  g_free(args);
  gchar *name = g_strdup_printf("colorbalance_%s", which);
  if(rc) { fprintf(stdout, "FAIL %s: %d %s\n", name, rc, dtb_last_error()); failures++; g_free(before); g_free(name); return INFINITY; }
  JsonNode *keep;
  JsonObject *res = parse(s, &keep);
  JsonObject *io = json_object_get_object_member(json_object_get_object_member(res, "picked"), "input");
  m = dtb__find("colorbalance", 0);
  dt_iop_module_t copy = *m;
  copy.params = dtb__memdup(before, m->params_size);
  vec4(io, "mean", copy.picked_color);
  vec4(io, "min", copy.picked_color_min);
  vec4(io, "max", copy.picked_color_max);
  dtb_pipe_t *pp = NULL;
  MUST(dtb__pipe_ready(FALSE, &pp));
  float ref[18];
  pickref_colorbalance(&copy, &pp->pipe, wi, ref);
  static const char *const paths[13] = { "lift[0]", "lift[1]", "lift[2]", "lift[3]", "gamma[0]", "gamma[1]", "gamma[2]",
                                         "gamma[3]", "gain[0]", "gain[1]", "gain[2]", "gain[3]", "grey" };
  double w = p6g_compare(name, m, m->params, copy.params, before, paths, 13, bound);
  p6g_patches(res, patches);
  double pw = 0.0;
  for(int i = 0; i < 18; i++) pw = fmax(pw, fabs(patches[i] - ref[i]) / fmax(1.0, fabs(ref[i])));
  fprintf(stdout, "RESULT %s patches: max difference %.3g (flags luma %g %g %g, color %g %g %g)\n", name, pw, patches[3],
          patches[4], patches[5], patches[15], patches[16], patches[17]);
  if(!(pw <= bound)) { fprintf(stdout, "FAIL %s: patches differ by %.3g\n", name, pw); failures++; }
  json_node_unref(keep);
  g_free(copy.params);
  g_free(before);
  g_free(name);
  return fmax(w, pw);
}

static sf_sim_t *p6g_sf_sim(dt_iop_module_t *m, dtb_pipe_t *pp)
{
  // the module's d->sim after its parameters and lock (see p6g_actions.c, _act_spektrafilm_pick)
  for(GList *n = pp->pipe.nodes; n; n = g_list_next(n))
  {
    dt_dev_pixelpipe_iop_t *piece = n->data;
    if(piece->module != m || !piece->data) continue;
    typedef struct { dt_pthread_mutex_t lock; sf_sim_t *sim; } head_t;
    const size_t al = _Alignof(head_t);
    return ((head_t *)((char *)piece->data + (((size_t)m->params_size + al - 1) / al) * al))->sim;
  }
  return NULL;
}

static int p6g_sf_ref(dt_iop_module_t *self, dt_dev_pixelpipe_t *pipe, pickref_widgets_t *w)
{
  dtb_pipe_t *pp = NULL;
  MUST(dtb__pipe_ready(FALSE, &pp));
  sf_sim_t *sim = p6g_sf_sim(dtb__find("spektrafilm", 0), pp);
  if(!sim) return 1;
  return pickref_spektrafilm(self, pipe, w->which, sim);
}

static double p6g_grad(const char *name, const float grab[2], const float to[2], const double bound)
{
  // desktop: the line drawn for the parameters, grabbed at [grab], dragged to [to], released
  dt_iop_module_t *m = dtb__find("graduatednd", 0);
  void *before = dtb__memdup(m->params, m->params_size);
  dtb_pipe_t *pp = NULL;
  MUST(dtb__pipe_ready(FALSE, &pp));
  dt_dev_pixelpipe_t *old = m->dev->preview_pipe;
  m->dev->preview_pipe = &pp->pipe;
  // the module itself (its functions find its pipe piece by the module's address), with a copy of its parameters
  dt_iop_module_t copy = *m;
  copy.params = dtb__memdup(before, m->params_size);
  dt_iop_params_t *own = m->params;
  m->params = copy.params;
  float line[4] = { 0 };
  const int drawn = pickref_graduatednd_line(m, line);
  const int dragging = pickref_graduatednd_drag(m, line, grab, to);
  m->params = own;
  m->dev->preview_pipe = old;
  // the bridge: get_line gives the same line; set_line with the line as desktop's drag left it
  char *s = NULL;
  MUST(dtb_module_action("graduatednd", 0, "get_line", "{}", &s));
  JsonNode *keep;
  JsonArray *bl = json_object_get_array_member(parse(s, &keep), "line");
  double ld = 0.0;
  for(int k = 0; k < 4; k++) ld = fmax(ld, fabs(json_array_get_double_element(bl, k) - line[k]));
  json_node_unref(keep);
  float l2[4] = { line[0], line[1], line[2], line[3] };
  if(dragging == 1) { l2[0] = to[0]; l2[1] = to[1]; }
  else if(dragging == 2) { l2[2] = to[0]; l2[3] = to[1]; }
  else if(dragging == 3) for(int k = 0; k < 4; k += 2) { l2[k] += to[0] - grab[0]; l2[k + 1] += to[1] - grab[1]; }
  gchar *args = g_strdup_printf("{\"line\":[%.9g,%.9g,%.9g,%.9g],\"whole\":%s}", l2[0], l2[1], l2[2], l2[3],
                                dragging == 3 ? "true" : "false");
  MUST(dtb_module_action("graduatednd", 0, "set_line", args, &s));
  dtb_free(s);
  g_free(args);
  m = dtb__find("graduatednd", 0);
  fprintf(stdout, "RESULT %s: desktop's line drawn %d %.6f %.6f - %.6f %.6f, get_line differs by %.3g; grabbed %d\n", name,
          drawn, line[0], line[1], line[2], line[3], ld, dragging);
  if(!(ld <= 1e-6) || dragging == 0) { fprintf(stdout, "FAIL %s: line or grab (%g, %d)\n", name, ld, dragging); failures++; }
  static const char *const paths[2] = { "rotation", "offset" };
  const double w = p6g_compare(name, m, m->params, copy.params, before, paths, 2, bound);
  g_free(copy.params);
  g_free(before);
  return fmax(w, ld);
}

static int run_p6g(const char *raw, const char *xmp)
{
  MUST(dtb_open(raw, xmp));
  static const char *const on[] = { "levels", "basicadj", "colorharmonizer", "colorbalance", "graduatednd" };
  for(size_t i = 0; i < G_N_ELEMENTS(on); i++) MUST(dtb_set_enabled(on[i], 0, 1));
  MUST(dtb_history_seal());
  const int end0 = history_end();
  const double bound = 1e-6;
  double worst = 0.0;

  // levels "auto"
  static const char *const lv[] = { "levels[0]", "levels[1]", "levels[2]" };
  worst = fmax(worst, p6g_input_case("levels_auto", "levels", "auto", "{}", 0, NULL, lv, 3, bound));
  MUST(dtb_history_goto(end0));
  // basic adjustments "auto": the whole picture and two areas
  static const char *const ba[] = { "exposure", "brightness", "contrast", "black_point", "hlcompr", "hlcomprthresh" };
  worst = fmax(worst, p6g_input_case("basicadj_auto", "basicadj", "auto", "{}", 1, NULL, ba, 6, bound));
  MUST(dtb_history_goto(end0));
  worst = fmax(worst, p6g_input_case("basicadj_auto_area", "basicadj", "auto", "{\"area\":[0.40,0.35,0.62,0.55]}", 1,
                                     (const float[4]){ 0.40f, 0.35f, 0.62f, 0.55f }, ba, 6, bound));
  MUST(dtb_history_goto(end0));
  worst = fmax(worst, p6g_input_case("basicadj_auto_area2", "basicadj", "auto", "{\"area\":[0.05,0.05,0.25,0.30]}", 1,
                                     (const float[4]){ 0.05f, 0.05f, 0.25f, 0.30f }, ba, 6, bound));
  MUST(dtb_history_goto(end0));
  // colour harmonizer "analyze"
  static const char *const ch[] = { "rule", "anchor_hue" };
  worst = fmax(worst, p6g_input_case("colorharmonizer_analyze", "colorharmonizer", "analyze", "{}", 2, NULL, ch, 2, bound));
  MUST(dtb_history_goto(end0));

  // color balance: every picker, then the optimizers on the patches kept (slope, offset, power: its default mode)
  {
    pickref_colorbalance_reset();
    float patches[18] = { 0 };
    const char *A = "\"area\":[0.40,0.35,0.62,0.55]", *B = "\"area\":[0.05,0.05,0.25,0.30]", *W = "\"area\":[0.02,0.02,0.98,0.98]";
    worst = fmax(worst, p6g_cb_step("grey", 0, A, patches, bound));
    worst = fmax(worst, p6g_cb_step("gain_factor", 3, A, patches, bound));
    worst = fmax(worst, p6g_cb_step("lift_factor", 1, B, patches, bound));
    worst = fmax(worst, p6g_cb_step("gamma_factor", 2, A, patches, bound));
    worst = fmax(worst, p6g_cb_step("gamma_hue", 5, B, patches, bound));
    worst = fmax(worst, p6g_cb_step("optimize_luma", 7, W, patches, bound));
    worst = fmax(worst, p6g_cb_step("neutralize_colors", 8, W, patches, bound));
    worst = fmax(worst, p6g_cb_step("lift_hue", 4, B, patches, bound));
    worst = fmax(worst, p6g_cb_step("gain_hue", 6, A, patches, bound));
    // a fresh panel: the optimizers alone take every patch from their area
    MUST(dtb_history_goto(end0));
    pickref_colorbalance_reset();
    memset(patches, 0, sizeof(patches));
    worst = fmax(worst, p6g_cb_step("neutralize_colors", 8, A, patches, bound));
    worst = fmax(worst, p6g_cb_step("optimize_luma", 7, A, patches, bound));
    MUST(dtb_history_goto(end0));
  }

  // graduated density: an end dragged, the other end, the whole line
  worst = fmax(worst, p6g_grad("graduatednd_end_b", (const float[2]){ 0.9f, 0.5f }, (const float[2]){ 0.85f, 0.72f }, bound));
  worst = fmax(worst, p6g_grad("graduatednd_end_a", (const float[2]){ 0.1f, 0.5f }, (const float[2]){ 0.2f, 0.2f }, 2e-6));
  MUST(dtb_history_goto(end0));
  worst = fmax(worst, p6g_grad("graduatednd_whole", (const float[2]){ 0.5f, 0.5f }, (const float[2]){ 0.55f, 0.35f }, 2e-6));
  MUST(dtb_history_goto(end0));

  // spektrafilm's pickers, when its film simulation is there (the data pack)
  {
    MUST(dtb_set_enabled("spektrafilm", 0, 1));
    MUST(dtb_history_seal());
    char *s = NULL;
    const int rc = dtb_module_action("spektrafilm", 0, "pick", "{\"which\":\"boost\",\"area\":[0.40,0.35,0.62,0.55]}", &s);
    dtb_free(s);
    if(rc == DTB_E_STATE)
      fprintf(stdout, "RESULT spektrafilm: no film simulation on this image (%s): its pickers are not compared\n", dtb_last_error());
    else
    {
      static const char *const sb[] = { "output_luminance_boost", "output_scale" };
      const char *which[2] = { "boost", "scale" };
      const char *areas[2] = { "\"area\":[0.40,0.35,0.62,0.55]", "\"area\":[0.05,0.05,0.25,0.30]" };
      for(int k = 0; k < 2; k++)
        for(int a = 0; a < 2; a++)
        {
          pickref_widgets_t w = { 0 };
          w.which = k;
          char args[160];
          snprintf(args, sizeof(args), "{\"which\":\"%s\",%s}", which[k], areas[a]);
          gchar *n = g_strdup_printf("spektrafilm_%s_%d", which[k], a);
          worst = fmax(worst, run_case(n, "spektrafilm", "pick", args, p6g_sf_ref, w, sb, 2, NULL, bound));
          g_free(n);
        }
    }
  }
  fprintf(stdout, "RESULT all P6g cases: largest difference %.3g (bound %.1g), %d failures\n", worst, bound, failures);
  dtb_close();
  return failures;
}

/* ================================================================== */
/* brief P6h (test C53): color calibration's colour checker against desktop's process() with its "calibrate" and
 * "validate" interface data; negadoctor's seven pickers against its color_picker_apply */

/* the largest relative difference of a validation report's numbers (when the texts differ) */
static double p6h_report_worst = 0.0;

/* the numbers of a report, in order */
static int p6h_numbers(const char *t, double *out, const int max)
{
  int n = 0;
  while(t && *t && n < max)
  {
    if((*t == '-' || *t == '+') && t[1] >= '0' && t[1] <= '9') { char *e; out[n++] = strtod(t, &e); t = e; }
    else if(*t >= '0' && *t <= '9') { char *e; out[n++] = strtod(t, &e); t = e; }
    else t++;
  }
  return n;
}

typedef struct p6h_ref_t
{
  int chart, optimization, validate, rc;
  float safety;
  float mix[9], xy[2];
  char *label;
} p6h_ref_t;

static void p6h_checker_ref(dt_iop_module_t *self, dt_dev_pixelpipe_iop_t *piece, const float *in, const dt_iop_roi_t *roi,
                            void *user)
{
  p6h_ref_t *r = user;
  if(r->label) return;
  r->rc = pickref_checker_p6h(self, piece, in, roi, r->chart, r->optimization, r->safety, r->validate, r->mix, r->xy, &r->label);
}

static double p6h_checker_case(const char *name, const int chart, const int optimization, const float safety, const char *box)
{
  double worst = 0.0;
  for(int validate = 0; validate < 2; validate++)
  {
    gchar *args = g_strdup_printf("{\"chart\": %d, \"optimization\": %d, \"safety\": %g, \"box\": %s}", chart, optimization,
                                  safety, box);
    char *s = NULL;
    const int rc = dtb_module_action("channelmixerrgb", 0, validate ? "checker_validate" : "checker_calibrate", args, &s);
    g_free(args);
    if(rc) { fprintf(stdout, "FAIL %s: %d %s\n", name, rc, dtb_last_error()); failures++; return INFINITY; }
    JsonNode *keep;
    JsonObject *res = parse(s, &keep);
    const char *report = json_object_get_string_member(res, "report");
    p6h_ref_t r = { chart, optimization, validate, -1, safety, { 0 }, { 0 }, NULL };
    dt_iop_module_t *m = dtb__find("channelmixerrgb", 0);
    // desktop's process() on the module's input: it calibrates on that input, and validates its own output (the
    // bridge validates the module's output in the pipe)
    MUST(dtb__module_input(m, p6h_checker_ref, &r));
    double w = r.rc == 0 ? 0.0 : INFINITY;
    GString *diff = g_string_new(NULL);
    if(!validate)
    {
      JsonObject *pr = json_object_get_object_member(res, "profile");
      JsonArray *mix = json_object_get_array_member(pr, "mix");
      for(int i = 0; i < 9; i++)
      {
        const double a = json_array_get_double_element(mix, i), b = r.mix[i];
        w = fmax(w, fabs(a - b) / fmax(1.0, fabs(b)));
        g_string_append_printf(diff, " %.6f", a);
      }
      w = fmax(w, fabs(json_object_get_double_member(pr, "x") - r.xy[0]));
      w = fmax(w, fabs(json_object_get_double_member(pr, "y") - r.xy[1]));
      g_string_append_printf(diff, " xy %.6f %.6f", json_object_get_double_member(pr, "x"), json_object_get_double_member(pr, "y"));
    }
    gboolean same = report && r.label && !strcmp(report, r.label);
    if(!same && validate && report && r.label)
    {
      // validation: the bridge reads the module's output in the pipe, desktop's process() its own output buffer;
      // the report's numbers (printed to 2 and 4 decimals) are compared, relative 1e-3
      double a[32], b[32];
      const int na = p6h_numbers(report, a, 32), nb = p6h_numbers(r.label, b, 32);
      double d = na == nb ? 0.0 : INFINITY;
      for(int i = 0; i < na && i < nb; i++) d = fmax(d, fabs(a[i] - b[i]) / fmax(1.0, fabs(b[i])));
      g_string_append_printf(diff, " report numbers differ by %.3g (relative)", d);
      p6h_report_worst = fmax(p6h_report_worst, d);
      if(d <= 1e-3) same = TRUE;
    }
    if(!same) w = INFINITY;
    // the report's ΔE line, for the log
    const char *o = report ? strstr(report, "output ΔE") : NULL;
    gchar *line = o ? g_strndup(o, strcspn(o, "\n")) : g_strdup("(none)");
    fprintf(stdout, "RESULT %s %s: max difference %.3g, report %s; %s;%s\n", name, validate ? "validate" : "calibrate", w,
            same ? "identical" : "DIFFERS", line, diff->str);
    if(!same) fprintf(stdout, "RESULT %s darktable's report: %s\nRESULT %s the bridge's report: %s\n", name,
                      r.label ? r.label : "(none)", name, report ? report : "(none)");
    if(!(w <= 1e-6)) { fprintf(stdout, "FAIL %s %s: differs from darktable's process()\n", name, validate ? "validate" : "calibrate"); failures++; }
    g_free(line);
    g_string_free(diff, TRUE);
    g_free(r.label);
    json_node_unref(keep);
    worst = fmax(worst, w);
  }
  return worst;
}

static int run_p6h(const char *raw, const char *xmp)
{
  MUST(dtb_open(raw, xmp));
  MUST(dtb_set_enabled("channelmixerrgb", 0, 1));
  MUST(dtb_history_seal());
  double worst = 0.0;
  const char *B1 = "[0.2, 0.25, 0.8, 0.25, 0.8, 0.75, 0.2, 0.75]";
  const char *B2 = "[0.12, 0.2, 0.7, 0.15, 0.75, 0.8, 0.1, 0.7]";  // a turned, skewed frame
  worst = fmax(worst, p6h_checker_case("checker_2014_none", 1, 0, 0.5f, B1));
  worst = fmax(worst, p6h_checker_case("checker_2014_skin_skewed", 1, 3, 0.5f, B2));
  worst = fmax(worst, p6h_checker_case("checker_spyder48_avgdE", 3, 6, 0.3f, B1));
  worst = fmax(worst, p6h_checker_case("checker_2000_maxdE", 0, 7, 0.8f, B2));
  // negadoctor's pickers, in desktop's order of use (each on the parameters the previous one left)
  MUST(dtb_set_enabled("negadoctor", 0, 1));
  MUST(dtb_history_seal());
  static const char *const which[7] = { "film_material", "D_max", "offset", "shadows", "illuminant", "black", "exposure" };
  static const char *const areas[7] = { "[0.02,0.02,0.08,0.08]", "[0.1,0.1,0.9,0.9]", "[0.1,0.1,0.9,0.9]", "[0.40,0.35,0.62,0.55]",
                                        "[0.05,0.05,0.25,0.30]", "[0.1,0.1,0.9,0.9]", "[0.1,0.1,0.9,0.9]" };
  static const char *const np[] = { "Dmin[0]", "Dmin[1]", "Dmin[2]", "Dmin[3]", "wb_high[0]", "wb_high[1]", "wb_high[2]",
                                    "wb_low[0]", "wb_low[1]", "wb_low[2]", "D_max", "offset", "black", "exposure" };
  for(int k = 0; k < 7; k++)
  {
    pickref_widgets_t w = { 0 };
    w.which = k;
    gchar *n = g_strdup_printf("negadoctor_%s", which[k]);
    gchar *a = g_strdup_printf("{\"which\": \"%s\", \"area\": %s}", which[k], areas[k]);
    worst = fmax(worst, run_case(n, "negadoctor", "pick", a, pickref_negadoctor_p6h, w, np, 14, NULL, 1e-6));
    g_free(n);
    g_free(a);
  }
  MUST(dtb_close());
  fprintf(stdout, "RESULT p6h worst %.3g (validation reports: numbers within %.3g relative), failures %d\n", worst,
          p6h_report_worst, failures);
  return failures;
}

/* ================================================================== */
/* brief P6i (test C56): liquify's actions against desktop's callbacks */

/* the layout of liquify.c's dt_liquify_path_data_t (version 1), as tools/p6i-liquify-xmp.py packs it */
typedef struct p6i_node_t
{
  int32_t type, node_type, selected, hovered;
  int8_t prev, idx, next, pad;
  float point[2], strength[2], radius[2], control1, control2;
  int32_t warp_type, status;
  float ctrl1[2], ctrl2[2];
} p6i_node_t;
#define P6I_N 100

static double p6i_worst = 0.0;

/* compares two parameter sets; ignores the interface's selected / hovered flags (desktop's callbacks write them
 * into the parameters while the pointer moves) */
static double p6i_compare(const char *name, const p6i_node_t *a, const p6i_node_t *b)
{
  double worst = 0.0;
  int bad = 0;
  for(int k = 0; k < P6I_N; k++)
  {
    if(a[k].type != b[k].type) bad++;
    if(!a[k].type && !b[k].type) continue;
    if(a[k].node_type != b[k].node_type || a[k].prev != b[k].prev || a[k].idx != b[k].idx || a[k].next != b[k].next
       || a[k].warp_type != b[k].warp_type || a[k].status != b[k].status)
    {
      bad++;
      fprintf(stdout, "INFO %s node %d: type %d/%d node_type %d/%d prev %d/%d idx %d/%d next %d/%d warp %d/%d\n", name, k,
              a[k].type, b[k].type, a[k].node_type, b[k].node_type, a[k].prev, b[k].prev, a[k].idx, b[k].idx, a[k].next,
              b[k].next, a[k].warp_type, b[k].warp_type);
    }
    const float *fa = a[k].point, *fb = b[k].point;
    for(int i = 0; i < 8; i++) worst = fmax(worst, fabs(fa[i] - fb[i]));
    if(a[k].type == 3)
      for(int i = 0; i < 2; i++)
        worst = fmax(worst, fmax(fabs(a[k].ctrl1[i] - b[k].ctrl1[i]), fabs(a[k].ctrl2[i] - b[k].ctrl2[i])));
  }
  // full-image pixels; desktop's drags add the pointer's moves one by one, the bridge sets the end point
  const double bound = 2e-3;
  if(bad || worst > bound)
  {
    fprintf(stdout, "FAIL %s: %d structural differences, worst point %.3g px (bound %.3g)\n", name, bad, worst, bound);
    failures++;
  }
  return worst;
}

static p6i_node_t *p6i_params(void)
{
  dt_iop_module_t *m = dtb__find("liquify", 0);
  if(!m || m->params_size != (int)sizeof(p6i_node_t) * P6I_N)
  {
    fprintf(stdout, "FAIL liquify's parameters are %d bytes, %d expected\n", m ? m->params_size : -1,
            (int)sizeof(p6i_node_t) * P6I_N);
    exit(1);
  }
  return (p6i_node_t *)m->params;
}

/* one case: desktop's events on the parameters before, the bridge's action, both compared */
static void p6i_case(const char *name, const pickref_liq_ev_t *ev, const int n, const int items_expected, const char *act,
                     const char *args, const int W, const int H)
{
  const size_t size = sizeof(p6i_node_t) * P6I_N;
  p6i_node_t *ref = g_malloc(size), *at = g_malloc0(size);
  memcpy(ref, p6i_params(), size);
  const int items = pickref_liquify_p6i(ref, size, W, H, ev, n, at);
  if(items != items_expected)
  {
    fprintf(stdout, "FAIL %s: desktop wrote %d history items, %d expected\n", name, items, items_expected);
    failures++;
  }
  // the parameters desktop's history item holds (or, without one, the parameters desktop left)
  const p6i_node_t *want = items > 0 ? at : ref;
  char *res = NULL;
  const int r = dtb_module_action("liquify", 0, act, args, &res);
  dtb_free(res);
  if(r)
  {
    fprintf(stdout, "FAIL %s: the bridge's %s %s: %d %s\n", name, act, args, r, dtb_last_error());
    failures++;
  }
  else
  {
    const double w = p6i_compare(name, want, p6i_params());
    p6i_worst = fmax(p6i_worst, w);
    fprintf(stdout, "RESULT %s: desktop %d item(s), worst %.3g px\n", name, items, w);
  }
  g_free(ref);
  g_free(at);
}

#define EV_TOOL(t) { PICKREF_LIQ_TOOL, 0, 0, 0, 0, (t) }
#define EV_MOVE(x, y) { PICKREF_LIQ_MOVE, (x), (y), 0, 0, 0 }
#define EV_PRESS(x, y, b, s) { PICKREF_LIQ_PRESS, (x), (y), (b), (s), 0 }
#define EV_RELEASE(x, y, b, s) { PICKREF_LIQ_RELEASE, (x), (y), (b), (s), 0 }
#define EV_CLICK(x, y, b, s) EV_MOVE(x, y), EV_PRESS(x, y, b, s), EV_RELEASE(x, y, b, s)
#define EV_DRAG(fx, fy, tx, ty) EV_TOOL(4), EV_MOVE(fx, fy), EV_PRESS(fx, fy, 1, 0), EV_MOVE(tx, ty), EV_MOVE(tx, ty), \
                                EV_MOVE(tx, ty), EV_RELEASE(tx, ty, 1, 0)

static float p6i_bez(const float p0, const float c1, const float c2, const float p1, const float t)
{
  const float u = 1.0f - t;
  return u * u * u * p0 + 3 * u * u * t * c1 + 3 * u * t * t * c2 + t * t * t * p1;
}

static int run_p6i(const char *raw, const char *xmp)
{
  MUST(dtb_open(raw, xmp));
  char *res = NULL;
  MUST(dtb_module_action("liquify", 0, "nodes", "{\"space\": \"image\"}", &res));
  JsonNode *keep = NULL;
  JsonObject *o = parse(res, &keep);
  JsonArray *is = json_object_get_array_member(o, "image_size");
  const int W = (int)json_array_get_double_element(is, 0), H = (int)json_array_get_double_element(is, 1);
  json_node_unref(keep);
  fprintf(stdout, "RESULT p6i image %d x %d\n", W, H);
  // desktop's stamp: radius R, strength S at angle A (within get_stamp_params' limits for this view)
  const float R = 100.0f, S = 150.0f, A = 0.3f;
  pickref_liquify_conf(R, S, A);
  const float sx = S * cosf(A), sy = S * sinf(A);
  const int SEC = 3;
  const unsigned CTRL = GDK_CONTROL_MASK, CTRLALT = GDK_CONTROL_MASK | GDK_MOD1_MASK;
  char a[1024];

  // point: the tool, the pointer to the centre, a press, a drag of the strength handle, the release
  const float x0 = 0.5f * W, y0 = 0.5f * H, x1 = x0 + 120, y1 = y0 - 60;
  {
    const pickref_liq_ev_t ev[] = { EV_TOOL(1), EV_MOVE(x0, y0), EV_PRESS(x0, y0, 1, 0), EV_MOVE(x1, y1),
                                    EV_RELEASE(x1, y1, 1, 0) };
    snprintf(a, sizeof(a), "{\"space\": \"image\", \"point\": [%.3f, %.3f], \"strength\": [%.3f, %.3f], \"radius\": [%.3f, %.3f]}",
             x0, y0, x1, y1, x0 + R, y0);
    p6i_case("point", ev, G_N_ELEMENTS(ev), 1, "add_point", a, W, H);
  }
  // line and curve: a click per node, a right click to end
  const float lx = 0.2f * W, ly = 0.2f * H, cx = 0.7f * W, cy = 0.2f * H;
  for(int curve = 0; curve < 2; curve++)
  {
    // desktop keeps the last drag's strength and angle (CONF_STRENGTH, CONF_ANGLE): back to the stamp
    pickref_liquify_conf(R, S, A);
    const float X = curve ? cx : lx, Y = curve ? cy : ly;
    const float px[3] = { X, X, X + 300 }, py[3] = { Y, Y + 400, Y + (curve ? 800 : 700) };
    const pickref_liq_ev_t ev[] = { EV_TOOL(curve ? 3 : 2), EV_CLICK(px[0], py[0], 1, 0), EV_CLICK(px[1], py[1], 1, 0),
                                    EV_CLICK(px[2], py[2], 1, 0), EV_MOVE(px[2] + 50, py[2] + 50),
                                    EV_PRESS(px[2] + 50, py[2] + 50, SEC, 0), EV_RELEASE(px[2] + 50, py[2] + 50, SEC, 0) };
    snprintf(a, sizeof(a), "{\"space\": \"image\", \"kind\": \"%s\", \"points\": [[%.3f, %.3f], [%.3f, %.3f], [%.3f, %.3f]], "
             "\"radius\": [%.3f, %.3f], \"strength\": [%.3f, %.3f]}", curve ? "curve" : "line", px[0], py[0], px[1], py[1],
             px[2], py[2], px[0] + R, py[0], px[0] + sx, py[0] + sy);
    p6i_case(curve ? "curve" : "line", ev, G_N_ELEMENTS(ev), 1, "add_path", a, W, H);
  }
  // the handles, as the parameters hold them now
  p6i_node_t *p = p6i_params();
#define HX(k, f) p[k].f[0]
#define HY(k, f) p[k].f[1]
  {
    // the strength handle is hit 5 pixels from its tip, towards the centre (_hit_paths)
    const float dx = p[0].point[0] - p[0].strength[0], dy = p[0].point[1] - p[0].strength[1], l = hypotf(dx, dy);
    const float fx = HX(0, strength) + 5 * dx / l, fy = HY(0, strength) + 5 * dy / l, tx = x0 - 80, ty = y0 + 140;
    const pickref_liq_ev_t ev[] = { EV_DRAG(fx, fy, tx, ty) };
    snprintf(a, sizeof(a), "{\"space\": \"image\", \"index\": 0, \"handle\": \"strength\", \"to\": [%.3f, %.3f]}", tx, ty);
    p6i_case("drag strength", ev, G_N_ELEMENTS(ev), 1, "move", a, W, H);
  }
  {
    const float fx = HX(2, point), fy = HY(2, point), tx = fx + 90, ty = fy - 40;
    const pickref_liq_ev_t ev[] = { EV_DRAG(fx, fy, tx, ty) };
    snprintf(a, sizeof(a), "{\"space\": \"image\", \"index\": 2, \"handle\": \"center\", \"to\": [%.3f, %.3f]}", tx, ty);
    p6i_case("drag line centre", ev, G_N_ELEMENTS(ev), 1, "move", a, W, H);
  }
  {
    const float fx = HX(5, point), fy = HY(5, point), tx = fx - 70, ty = fy + 30;
    const pickref_liq_ev_t ev[] = { EV_DRAG(fx, fy, tx, ty) };
    snprintf(a, sizeof(a), "{\"space\": \"image\", \"index\": 5, \"handle\": \"center\", \"to\": [%.3f, %.3f]}", tx, ty);
    p6i_case("drag curve centre", ev, G_N_ELEMENTS(ev), 1, "move", a, W, H);
  }
  {
    const float fx = HX(0, radius), fy = HY(0, radius), tx = fx + 60, ty = fy + 20;
    const pickref_liq_ev_t ev[] = { EV_DRAG(fx, fy, tx, ty) };
    snprintf(a, sizeof(a), "{\"space\": \"image\", \"index\": 0, \"handle\": \"radius\", \"to\": [%.3f, %.3f]}", tx, ty);
    p6i_case("drag radius", ev, G_N_ELEMENTS(ev), 1, "move", a, W, H);
  }
  {
    const float dx = p[0].point[0] - p[0].strength[0], dy = p[0].point[1] - p[0].strength[1], l = hypotf(dx, dy);
    const float fx = HX(0, strength) + 5 * dx / l, fy = HY(0, strength) + 5 * dy / l;
    const pickref_liq_ev_t ev[] = { EV_TOOL(4), EV_CLICK(fx, fy, 1, CTRL) };
    p6i_case("ctrl+click strength (warp type)", ev, G_N_ELEMENTS(ev), 1, "warp_type", "{\"index\": 0}", W, H);
  }
  {
    const pickref_liq_ev_t ev[] = { EV_TOOL(4), EV_CLICK(HX(5, point), HY(5, point), 1, CTRL) };
    p6i_case("ctrl+click curve node (node type)", ev, G_N_ELEMENTS(ev), 1, "node_type", "{\"index\": 5}", W, H);
  }
  {
    // node 5 is a cusp now: its ctrl2 is a handle
    const float fx = HX(5, ctrl2), fy = HY(5, ctrl2), tx = fx - 40, ty = fy - 90;
    const pickref_liq_ev_t ev[] = { EV_DRAG(fx, fy, tx, ty) };
    snprintf(a, sizeof(a), "{\"space\": \"image\", \"index\": 5, \"handle\": \"ctrl2\", \"to\": [%.3f, %.3f]}", tx, ty);
    p6i_case("drag ctrl2 of a cusp node", ev, G_N_ELEMENTS(ev), 1, "move", a, W, H);
  }
  {
    // ctrl+alt+click on the line segment 1 -> 2 (its middle)
    const float mx = 0.5f * (HX(1, point) + HX(2, point)), my = 0.5f * (HY(1, point) + HY(2, point));
    const pickref_liq_ev_t ev[] = { EV_TOOL(4), EV_CLICK(mx, my, 1, CTRLALT) };
    p6i_case("ctrl+alt+click line (segment to curve)", ev, G_N_ELEMENTS(ev), 1, "segment", "{\"index\": 2}", W, H);
  }
  {
    // ctrl+click on the curve 1 -> 2 at t = 0.4: a node added
    const float t = 0.4f;
    const float mx = p6i_bez(HX(1, point), HX(2, ctrl1), HX(2, ctrl2), HX(2, point), t);
    const float my = p6i_bez(HY(1, point), HY(2, ctrl1), HY(2, ctrl2), HY(2, point), t);
    const pickref_liq_ev_t ev[] = { EV_TOOL(4), EV_CLICK(mx, my, 1, CTRL) };
    snprintf(a, sizeof(a), "{\"space\": \"image\", \"index\": 2, \"at\": [%.4f, %.4f]}", mx, my);
    p6i_case("ctrl+click curve (add node)", ev, G_N_ELEMENTS(ev), 1, "add_node", a, W, H);
  }
  {
    // ctrl+click on the line 2 -> 3 at a third: desktop adds the node without a history item (button_released's line
    // branch leaves handled at 0); the bridge writes one
    const float mx = HX(2, point) + (HX(3, point) - HX(2, point)) / 3, my = HY(2, point) + (HY(3, point) - HY(2, point)) / 3;
    const pickref_liq_ev_t ev[] = { EV_TOOL(4), EV_CLICK(mx, my, 1, CTRL) };
    snprintf(a, sizeof(a), "{\"space\": \"image\", \"index\": 3, \"at\": [%.4f, %.4f]}", mx, my);
    p6i_case("ctrl+click line (add node)", ev, G_N_ELEMENTS(ev), 0, "add_node", a, W, H);
  }
  {
    const pickref_liq_ev_t ev[] = { EV_TOOL(4), EV_CLICK(HX(3, point), HY(3, point), SEC, 0) };
    p6i_case("right click node (delete)", ev, G_N_ELEMENTS(ev), 1, "delete", "{\"index\": 3}", W, H);
  }
  {
    // right click on the curve 5 -> 6 (the path of nodes 4, 5, 6; slots compacted by the delete before)
    int k6 = -1;
    for(int k = 0; k < P6I_N && p[k].type; k++)
      if(p[k].type == 3 && p[k].prev >= 0 && p[p[k].prev].prev >= 0 && p[p[p[k].prev].prev].type == 1 && p[k].next == -1
         && p[p[k].prev].type == 3 && fabsf(p[k].point[0] - (cx + 300)) < 1)
        k6 = k;
    if(k6 < 0) { fprintf(stdout, "FAIL the curve's last node not found\n"); failures++; }
    else
    {
      const int k5 = p[k6].prev;
      const float mx = p6i_bez(HX(k5, point), HX(k6, ctrl1), HX(k6, ctrl2), HX(k6, point), 0.5f);
      const float my = p6i_bez(HY(k5, point), HY(k6, ctrl1), HY(k6, ctrl2), HY(k6, point), 0.5f);
      const pickref_liq_ev_t ev[] = { EV_TOOL(4), EV_CLICK(mx, my, SEC, 0) };
      snprintf(a, sizeof(a), "{\"index\": %d, \"path\": true}", k6);
      p6i_case("right click path (delete path)", ev, G_N_ELEMENTS(ev), 1, "delete", a, W, H);
    }
  }
#undef HX
#undef HY
  MUST(dtb_close());
  fprintf(stdout, "RESULT p6i worst %.3g px, failures %d\n", p6i_worst, failures);
  return failures;
}

int main(int argc, char **argv)
{
  if(argc != 5 && !(argc == 6 && (!strcmp(argv[5], "p6a") || !strcmp(argv[5], "p6g") || !strcmp(argv[5], "p6h") || !strcmp(argv[5], "p6i"))))
  {
    fprintf(stderr, "usage: dtb_pickref <workdir> <raw> <xmp> <outdir> [p6a|p6g|p6h|p6i]\n");
    return 2;
  }
  setvbuf(stdout, NULL, _IOLBF, 0);
  engine_start(argv[1]);
  const char *raw = argv[2], *xmp = argv[3];
  if(argc == 6 && !strcmp(argv[5], "p6i"))
  {
    // brief P6i (test C56)
    const int f = run_p6i(raw, xmp);
    dtb_shutdown();
    return f ? 1 : 0;
  }
  if(argc == 6 && !strcmp(argv[5], "p6h"))
  {
    // brief P6h (test C53)
    const int f = run_p6h(raw, xmp);
    dtb_shutdown();
    return f ? 1 : 0;
  }
  if(argc == 6 && !strcmp(argv[5], "p6g"))
  {
    // brief P6g (test C48)
    const int f = run_p6g(raw, xmp);
    dtb_shutdown();
    return f ? 1 : 0;
  }
  if(argc == 6)
  {
    // brief P6a (test C43)
    const int f = run_p6a(raw, xmp);
    dtb_shutdown();
    return f ? 1 : 0;
  }

  picks_on_default_edit(raw);

  MUST(dtb_open(raw, xmp));
  // the modules the actions need, on (a picker picks on modules that are on)
  MUST(dtb_set_enabled("rgblevels", 0, 1));
  MUST(dtb_set_enabled("rgbcurve", 0, 1));
  MUST(dtb_set_enabled("channelmixerrgb", 0, 1));
  MUST(dtb_history_seal());
  const int end0 = history_end();
  const double bound = 1e-6;
  double worst = 0.0;
  const char *A = "\"area\":[0.40,0.35,0.62,0.55]", *B = "\"area\":[0.05,0.05,0.25,0.30]", *P = "\"point\":[0.5,0.5]";
  char args[512];

#define CASE(name, op, action, argfmt, argval, ref, w, paths)                                               \
  do {                                                                                                      \
    snprintf(args, sizeof(args), argfmt, argval);                                                           \
    worst = fmax(worst, run_case(name, op, action, args, ref, w, paths, G_N_ELEMENTS(paths), NULL, bound));  \
    MUST(dtb_history_goto(end0));                                                                           \
  } while(0)

  // white balance: temperature.c color_picker_apply
  static const char *const wb[] = { "red", "green", "blue", "various" };
  pickref_widgets_t w0 = { 0 };
  CASE("wb_area", "temperature", "wb_from_area", "{%s}", A, pickref_temperature, w0, wb);
  CASE("wb_corner", "temperature", "wb_from_area", "{%s}", B, pickref_temperature, w0, wb);

  // exposure: exposure.c color_picker_apply -> _auto_set_exposure, correction to 50 % and 30 %, and measure
  static const char *const ex[] = { "exposure", "black" };
  pickref_widgets_t we = { 0 };
  we.mode = 0; we.lightness = 50.f;
  CASE("exposure_correction_50", "exposure", "spot", "{\"mode\":\"correction\",\"lightness\":50,%s}", A, pickref_exposure, we, ex);
  we.lightness = 30.f;
  CASE("exposure_correction_30", "exposure", "spot", "{\"mode\":\"correction\",\"lightness\":30,%s}", B, pickref_exposure, we, ex);
  {
    pickref_widgets_t wm = { 0 };
    wm.mode = 1; wm.lightness = 50.f;
    snprintf(args, sizeof(args), "{\"mode\":\"measure\",%s}", A);
    worst = fmax(worst, run_case("exposure_measure", "exposure", "spot", args, pickref_exposure, wm, ex, G_N_ELEMENTS(ex),
                                 "lightness", bound));
    MUST(dtb_history_goto(end0));
  }

  // rgb levels: rgblevels.c color_picker_apply, black / grey / white on a point and an area, linked channels
  static const char *const lv[] = { "levels[0][0]", "levels[0][1]", "levels[0][2]" };
  const char *which[3] = { "black", "grey", "white" };
  for(int k = 0; k < 3; k++)
  {
    pickref_widgets_t wl = { 0 };
    wl.which = k; wl.channel = 0;
    gchar *n1 = g_strdup_printf("levels_%s_point", which[k]), *n2 = g_strdup_printf("levels_%s_area", which[k]);
    gchar *f1 = g_strdup_printf("{\"which\":\"%s\",%%s}", which[k]);
    CASE(n1, "rgblevels", "pick", f1, P, pickref_rgblevels, wl, lv);
    CASE(n2, "rgblevels", "pick", f1, A, pickref_rgblevels, wl, lv);
    g_free(n1); g_free(n2); g_free(f1);
  }

  // rgb curve: rgbcurve.c color_picker_apply ("create curve"), linked channels, then independent channel G
  {
    const char *cn[2 + 2 * 20 + 1];
    gchar *own[2 + 2 * 20 + 1];
    int n = 0;
    for(int ch = 0; ch < 2; ch++)
    {
      n = 0;
      own[n] = g_strdup_printf("curve_num_nodes[%d]", ch); cn[n] = own[n]; n++;
      own[n] = g_strdup_printf("curve_type[%d]", ch); cn[n] = own[n]; n++;
      for(int k = 0; k < 20; k++)
      {
        own[n] = g_strdup_printf("curve_nodes[%d][%d].x", ch, k); cn[n] = own[n]; n++;
        own[n] = g_strdup_printf("curve_nodes[%d][%d].y", ch, k); cn[n] = own[n]; n++;
      }
      pickref_widgets_t wc = { 0 };
      wc.channel = ch;
      if(ch == 1)
      {
        MUST(dtb_params_set("rgbcurve", 0, "{\"curve_autoscale\":\"DT_S_SCALE_MANUAL_RGB\",\"compensate_middle_grey\":true}"));
        MUST(dtb_history_seal());
      }
      snprintf(args, sizeof(args), "{\"channel\":%d,%s}", ch, ch ? B : A);
      gchar *name = g_strdup_printf("rgbcurve_channel_%d%s", ch, ch ? "_independent_compensated" : "_linked");
      worst = fmax(worst, run_case(name, "rgbcurve", "set_nodes_from_area", args, pickref_rgbcurve, wc, cn, n, NULL, bound));
      g_free(name);
      for(int i = 0; i < n; i++) g_free(own[i]);
      MUST(dtb_history_goto(end0));
    }
  }

  // color calibration: channelmixerrgb.c color_picker_apply -> _auto_set_illuminant, "correction"
  static const char *const cm[] = { "x", "y", "illuminant", "temperature", "adaptation" };
  pickref_widgets_t wn = { 0 };
  wn.mode = 0; wn.lightness = 50.f; wn.hue = 0.f; wn.chroma = 0.f; wn.use_mixing = 1;
  CASE("calibration_neutral", "channelmixerrgb", "illuminant_from_area", "{\"use_mixing\":true,%s}", A, pickref_channelmixerrgb, wn, cm);
  pickref_widgets_t wt = { 0 };
  wt.mode = 0; wt.lightness = 60.f; wt.hue = 45.f; wt.chroma = 20.f; wt.use_mixing = 0;
  CASE("calibration_target", "channelmixerrgb", "spot",
       "{\"mode\":\"correction\",\"target\":{\"lightness\":60,\"hue\":45,\"chroma\":20},\"use_mixing\":false,%s}", B,
       pickref_channelmixerrgb, wt, cm);
  wt.use_mixing = 1;
  CASE("calibration_target_mixing", "channelmixerrgb", "spot",
       "{\"mode\":\"correction\",\"target\":{\"lightness\":60,\"hue\":45,\"chroma\":20},\"use_mixing\":true,%s}", A,
       pickref_channelmixerrgb, wt, cm);

  fprintf(stdout, "RESULT all cases: largest difference %.3g (bound %.1g), %d failures\n", worst, bound, failures);
  dtb_close();
  dtb_shutdown();
  (void)argv[4];
  return failures ? 1 : 0;
}
