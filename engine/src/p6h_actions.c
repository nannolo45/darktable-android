// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Brief P6h: color calibration's colour checker (channelmixerrgb.c) and
 * negadoctor's pickers (negadoctor.c).
 *
 * Negadoctor: its seven pickers' apply_auto_* functions copied verbatim (they
 * only touch the parameters and the panel), run on the picked statistics of
 * the module's input as desktop's color_picker_apply does.
 *
 * Colour checker. Like perspective.c with ashift.c, this file compiles
 * darktable's own iop/channelmixerrgb.c (unmodified, with its
 * ../chart/common.c, as the module's own build does) and calls its functions;
 * nothing of the solver is re-implemented or copied:
 *   - the chart's frame: _init_bounding_box / _update_bounding_box (the
 *     homography from the chart's ideal square to the four corners),
 *     _store_bounding_box (the corners kept in the parameters, checker_box);
 *   - "calibrate": _extract_color_checker on the module's input buffer of the
 *     bridge's preview pipe, with the matrices process() hands it (work
 *     profile in/out, input profile out) and the pipe's adaptation;
 *   - "validate": _validate_color_checker on the module's output buffer;
 *   - the report: desktop's label text (g->delta_E_label_text), as shown.
 * Desktop's "accept" (_commit_profile_callback) writes the solved profile into
 * the parameters and sets its widgets; its parameter part is copied verbatim
 * below (marked), the widgets left out.
 * Desktop keeps the solved profile in its interface data until "accept"; the
 * bridge hands it to the app (profile: x, y, mix) and takes it back.
 */
#include "dtb_internal.h"
#include "control/control.h"

/* ------------------------------------------------------------------ */
/* what desktop's interface supplies                                  */

#undef DT_GUARD_GUI_UPDATE
#define DT_GUARD_GUI_UPDATE(...) do { } while(0)
#undef DT_ENTER_GUI_UPDATE
#define DT_ENTER_GUI_UPDATE() do { } while(0)
#undef DT_LEAVE_GUI_UPDATE
#define DT_LEAVE_GUI_UPDATE() do { } while(0)
#define dt_iop_gui_enter_critical_section(m) ((void)(m))
#define dt_iop_gui_leave_critical_section(m) ((void)(m))
#define dt_control_queue_redraw_center() ((void)0)

/* the module's entry points: perspective.c already compiles ashift.c's into this library (and the module's own
 * plugin has the originals); here they are weak, so that ashift's stay the library's, and never called: the
 * checker functions this file calls use none of them */
#pragma weak aliases
#pragma weak button_pressed
#pragma weak button_released
#pragma weak canvas_overlay_active
#pragma weak cleanup_global
#pragma weak cleanup_pipe
#pragma weak color_picker_apply
#pragma weak commit_params
#pragma weak default_colorspace
#pragma weak default_group
#pragma weak description
#pragma weak flags
#pragma weak gui_changed
#pragma weak gui_cleanup
#pragma weak gui_focus
#pragma weak gui_init
#pragma weak gui_post_expose
#pragma weak gui_reset
#pragma weak gui_update
#pragma weak init
#pragma weak init_global
#pragma weak init_pipe
#pragma weak init_presets
#pragma weak legacy_params
#pragma weak mouse_moved
#pragma weak name
#pragma weak process
#pragma weak process_cl
#pragma weak reload_defaults
/* the introspection function the module's interface code calls (darktable's build makes it in the generated
 * introspection_channelmixerrgb.c, in the module's plugin): left undefined and weak, it is never called here */
#pragma weak get_f
/* common/illuminants.h defines it too (actions3.c includes that header already) */
#pragma weak pair_min
#pragma weak dt_module_dt_version
#pragma weak dt_module_mod_version

#include "chart/common.c"
#include "iop/channelmixerrgb.c"

#include <math.h>
#include <string.h>

/* ------------------------------------------------------------------ */
/* colour checker                                                     */

static int _arg_num(JsonObject *a, const char *k, double *out)
{
  if(!a || !json_object_has_member(a, k)) return 0;
  JsonNode *n = json_object_get_member(a, k);
  if(!JSON_NODE_HOLDS_VALUE(n)) return -1;
  const GType t = json_node_get_value_type(n);
  if(t != G_TYPE_DOUBLE && t != G_TYPE_INT64) return -1;
  *out = json_node_get_double(n);
  return 1;
}

/* the chart (index into darktable's list, desktop's "chart" combobox; default its preference) */
static int _chart(JsonObject *a, int *chart)
{
  double v = dt_conf_get_int("darkroom/modules/channelmixerrgb/colorchecker");
  const int r = _arg_num(a, "chart", &v);
  if(r < 0 || v < 0 || v >= COLOR_CHECKER_LAST || v != floor(v))
    return dtb__err(DTB_E_ARG, "chart: 0 .. %d (darktable's chart list)", COLOR_CHECKER_LAST - 1);
  *chart = (int)v;
  return DTB_OK;
}

/* "box": the four corners (top left, top right, bottom right, bottom left) as [x0, y0, .. x3, y3], fractions of the
 * processed picture, as the parameters keep them (checker_box); none: the parameters' box, else desktop's first box
 * (10 preview pixels in from the edges) */
static int _box(JsonObject *a, const dt_iop_channelmixer_rgb_params_t *p, const float wd, const float ht, float box[8],
                gboolean *given)
{
  *given = FALSE;
  if(a && json_object_has_member(a, "box"))
  {
    JsonNode *n = json_object_get_member(a, "box");
    JsonArray *arr = JSON_NODE_HOLDS_ARRAY(n) ? json_node_get_array(n) : NULL;
    if(!arr || json_array_get_length(arr) != 8) return dtb__err(DTB_E_ARG, "box: eight numbers, four corners");
    for(int k = 0; k < 8; k++)
    {
      JsonNode *e = json_array_get_element(arr, k);
      if(!JSON_NODE_HOLDS_VALUE(e)) return dtb__err(DTB_E_ARG, "box: eight numbers");
      box[k] = json_node_get_double(e);
      if(!isfinite(box[k])) return dtb__err(DTB_E_ARG, "box: eight numbers");
    }
    *given = TRUE;
    return DTB_OK;
  }
  if(p->checker_box_set)
  {
    memcpy(box, p->checker_box, sizeof(float) * 8);
    return DTB_OK;
  }
  const float o = 10.0f;  // _init_bounding_box's handle_offset
  const float x1 = o / wd, y1 = o / ht, x2 = (wd - o) / wd, y2 = (ht - o) / ht;
  const float d[8] = { x1, y1, x2, y1, x2, y2, x1, y2 };
  memcpy(box, d, sizeof(d));
  return DTB_OK;
}

/* the interface data desktop's checker code reads: the chart, optimisation, safety margin and the corners in
 * preview pixels (wd x ht, dt_dev_get_preview_size), homography built by desktop's _init_bounding_box */
static void _gui_setup(dt_iop_channelmixer_rgb_gui_data_t *g, const int chart, const int optimization, const float safety,
                       const float box[8], const float wd, const float ht)
{
  memset(g, 0, sizeof(*g));
  g->checker = dt_get_color_checker(chart);
  g->optimization = optimization;
  g->safety_margin = safety;
  dt_iop_channelmixer_rgb_params_t p = { 0 };
  memcpy(p.checker_box, box, sizeof(p.checker_box));
  p.checker_box_set = TRUE;
  _init_bounding_box(&p, g, wd, ht);
}

static void _gui_free(dt_iop_channelmixer_rgb_gui_data_t *g)
{
  dt_free_align(g->delta_E_in);
  g_free(g->delta_E_label_text);
  g->delta_E_in = NULL;
  g->delta_E_label_text = NULL;
}

typedef struct _checker_run_t
{
  dt_iop_channelmixer_rgb_gui_data_t *g;
  gboolean validate;
  gboolean done;
} _checker_run_t;

/* process()'s matrices and desktop's two calls on the preview pipe (channelmixerrgb.c process: run_profile on its
 * input, run_validation on its output) */
static void _checker_fn(dt_iop_module_t *self, dt_dev_pixelpipe_iop_t *piece, const float *buf, const dt_iop_roi_t *roi,
                        void *user)
{
  _checker_run_t *r = user;
  if(r->done) return;
  const dt_iop_channelmixer_rbg_data_t *data = piece->data;
  dt_dev_pixelpipe_t *pipe = piece->pipe;
  const dt_iop_order_iccprofile_info_t *const work_profile = dt_ioppr_get_pipe_current_profile_info(self, pipe);
  const dt_iop_order_iccprofile_info_t *const input_profile = dt_ioppr_get_pipe_input_profile_info(pipe);
  dt_colormatrix_t RGB_to_XYZ, XYZ_to_RGB, XYZ_to_CAM;
  if(!work_profile || !input_profile) return;
  memcpy(RGB_to_XYZ, work_profile->matrix_in, sizeof(RGB_to_XYZ));
  memcpy(XYZ_to_RGB, work_profile->matrix_out, sizeof(XYZ_to_RGB));
  memcpy(XYZ_to_CAM, input_profile->matrix_out, sizeof(XYZ_to_CAM));
  if(r->validate)
    _validate_color_checker(buf, roi, r->g, RGB_to_XYZ, XYZ_to_RGB, XYZ_to_CAM, piece);
  else
  {
    // _extract_color_checker writes its out buffer (a copy of the input); a scratch one here
    float *out = dt_alloc_align_float((size_t)4 * roi->width * roi->height);
    if(!out) return;
    _extract_color_checker(buf, out, roi, r->g, RGB_to_XYZ, XYZ_to_RGB, XYZ_to_CAM, data->adaptation, piece);
    dt_free_align(out);
  }
  r->done = TRUE;
}

static void _report(JsonBuilder *b, const dt_iop_channelmixer_rgb_gui_data_t *g)
{
  json_builder_set_member_name(b, "report");
  json_builder_add_string_value(b, g->delta_E_label_text ? g->delta_E_label_text : "");
}

static void _box_json(JsonBuilder *b, const char *name, const float box[8])
{
  json_builder_set_member_name(b, name);
  json_builder_begin_array(b);
  for(int k = 0; k < 8; k++) json_builder_add_double_value(b, box[k]);
  json_builder_end_array(b);
}

/* the patches' sampling squares as desktop draws them (gui_post_expose): each patch's four corners through the
 * homography, fractions of the picture; and the chart's own description */
static void _patches_json(JsonBuilder *b, const dt_iop_channelmixer_rgb_gui_data_t *g, const float wd, const float ht)
{
  const float radius_x = g->checker->radius * hypotf(1.f, g->checker->ratio) * g->safety_margin;
  const float radius_y = radius_x / g->checker->ratio;
  json_builder_set_member_name(b, "patches");
  json_builder_begin_array(b);
  for(size_t k = 0; k < g->checker->patches; k++)
  {
    const point_t center = { g->checker->values[k].x, g->checker->values[k].y };
    const point_t corners[4] = { { center.x - radius_x, center.y - radius_y },
                                 { center.x + radius_x, center.y - radius_y },
                                 { center.x + radius_x, center.y + radius_y },
                                 { center.x - radius_x, center.y + radius_y } };
    json_builder_begin_array(b);
    for(int c = 0; c < 4; c++)
    {
      const point_t q = apply_homography(corners[c], g->homography);
      json_builder_add_double_value(b, q.x / wd);
      json_builder_add_double_value(b, q.y / ht);
    }
    json_builder_end_array(b);
  }
  json_builder_end_array(b);
}

static void _chart_json(JsonBuilder *b, const int chart)
{
  const dt_color_checker_t *c = dt_get_color_checker(chart);
  json_builder_set_member_name(b, "chart");
  json_builder_add_int_value(b, chart);
  json_builder_set_member_name(b, "chart_name");
  json_builder_add_string_value(b, c->name);
}

static int _preview_size(float *wd, float *ht)
{
  dtb_pipe_t *pp = NULL;
  const int r = dtb__pipe_ready(FALSE, &pp);
  if(r) return r;
  *wd = pp->pipe.processed_width;
  *ht = pp->pipe.processed_height;
  if(*wd < 1.f || *ht < 1.f) return dtb__err(DTB_E_ENGINE, "no preview picture");
  return DTB_OK;
}

/* checker_list: darktable's charts (desktop's "chart" list), the optimisations and desktop's defaults */
static int _act_checker_list(char **res)
{
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "charts");
  json_builder_begin_array(b);
  for(int i = 0; i < COLOR_CHECKER_LAST; i++)
  {
    const dt_color_checker_t *c = dt_get_color_checker(i);
    json_builder_begin_object(b);
    json_builder_set_member_name(b, "name");
    json_builder_add_string_value(b, c->name);
    json_builder_set_member_name(b, "patches");
    json_builder_add_int_value(b, c->patches);
    json_builder_end_object(b);
  }
  json_builder_end_array(b);
  json_builder_set_member_name(b, "chart");
  json_builder_add_int_value(b, dt_conf_get_int("darkroom/modules/channelmixerrgb/colorchecker"));
  json_builder_set_member_name(b, "optimization");
  json_builder_add_int_value(b, dt_conf_get_int("darkroom/modules/channelmixerrgb/optimization"));
  json_builder_set_member_name(b, "safety");
  json_builder_add_double_value(b, dt_conf_get_float("darkroom/modules/channelmixerrgb/safety"));
  json_builder_end_object(b);
  *res = dtb__json_finish(b);
  return DTB_OK;
}

typedef struct _checker_args_t
{
  int chart, optimization;
  float safety;
  float box[8];
  gboolean box_given;
  float wd, ht;
} _checker_args_t;

static int _checker_args(dt_iop_module_t *m, JsonObject *a, _checker_args_t *c)
{
  int r = _chart(a, &c->chart);
  if(r) return r;
  double v = dt_conf_get_int("darkroom/modules/channelmixerrgb/optimization");
  if(_arg_num(a, "optimization", &v) < 0 || v < 0 || v > DT_SOLVE_OPTIMIZE_MAX_DELTA_E || v != floor(v))
    return dtb__err(DTB_E_ARG, "optimization: 0 .. %d (desktop's \"optimize for\" list)", DT_SOLVE_OPTIMIZE_MAX_DELTA_E);
  c->optimization = (int)v;
  // desktop's safety margin slider: 0 .. 1, default 0.5 (gui_init: dt_bauhaus_slider_new_with_range 0, 1)
  double s = dt_conf_get_float("darkroom/modules/channelmixerrgb/safety");
  if(_arg_num(a, "safety", &s) < 0 || !(s >= 0.0 && s <= 1.0)) return dtb__err(DTB_E_ARG, "safety: 0 .. 1");
  c->safety = s;
  r = _preview_size(&c->wd, &c->ht);
  if(r) return r;
  return _box(a, m->params, c->wd, c->ht, c->box, &c->box_given);
}

/* checker_box {chart?, box?, safety?}: the box (given, the parameters' or desktop's first) and its patches' squares;
 * nothing written */
static int _act_checker_box(dt_iop_module_t *m, JsonObject *a, char **res)
{
  _checker_args_t c;
  const int r = _checker_args(m, a, &c);
  if(r) return r;
  dt_iop_channelmixer_rgb_gui_data_t g;
  _gui_setup(&g, c.chart, c.optimization, c.safety, c.box, c.wd, c.ht);
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  _chart_json(b, c.chart);
  _box_json(b, "box", c.box);
  json_builder_set_member_name(b, "stored");
  json_builder_add_boolean_value(b, ((dt_iop_channelmixer_rgb_params_t *)m->params)->checker_box_set);
  _patches_json(b, &g, c.wd, c.ht);
  json_builder_end_object(b);
  _gui_free(&g);
  *res = dtb__json_finish(b);
  return DTB_OK;
}

/* checker_calibrate / checker_validate {chart?, box?, optimization?, safety?}: desktop's "calibrate" (the box kept in
 * the parameters, _save_bounding_box: one history item when it changed, the module switched on as
 * _start_profiling_callback does; then _extract_color_checker on the module's input) and "validate" (the same box
 * kept, then _validate_color_checker on its output). The answer: desktop's report, and for calibrate the profile
 * "accept" writes. */
static int _act_checker_run(dt_iop_module_t *m, JsonObject *a, const gboolean validate, char **res)
{
  if(dtb_S.read_only) return dtb__err(DTB_E_READ_ONLY, "session is read-only: its XMP failed the version guard");
  if(m->params_size != sizeof(dt_iop_channelmixer_rgb_params_t))
    return dtb__err(DTB_E_ENGINE, "channelmixerrgb's parameters are %d bytes, the module's %d", m->params_size,
                    (int)sizeof(dt_iop_channelmixer_rgb_params_t));
  _checker_args_t c;
  int r = _checker_args(m, a, &c);
  if(r) return r;
  // _store_bounding_box (as _save_bounding_box: an item only when the box changed); the module on
  dt_iop_channelmixer_rgb_params_t np;
  memcpy(&np, m->params, sizeof(np));
  dt_iop_channelmixer_rgb_gui_data_t g;
  _gui_setup(&g, c.chart, c.optimization, c.safety, c.box, c.wd, c.ht);
  const gboolean changed = _store_bounding_box(&np, &g, c.wd, c.ht);
  if(changed || !m->enabled)
  {
    dtb__change_begin(DTB_CHANGE_OTHER, m);
    memcpy(m->params, &np, sizeof(np));
    dtb__history_add(m, TRUE);
    dtb__change_end(DTB_CHANGE_OTHER, m);
  }
  _checker_run_t run = { &g, validate, FALSE };
  r = validate ? dtb__module_output(m, _checker_fn, &run) : dtb__module_input(m, _checker_fn, &run);
  if(!r && !run.done) r = dtb__err(DTB_E_ENGINE, "color calibration did not run");
  if(r) { _gui_free(&g); return r; }
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  _chart_json(b, c.chart);
  _box_json(b, "box", c.box);
  _report(b, &g);
  if(!validate)
  {
    json_builder_set_member_name(b, "profile");
    json_builder_begin_object(b);
    json_builder_set_member_name(b, "ready");
    json_builder_add_boolean_value(b, g.profile_ready);
    json_builder_set_member_name(b, "x");
    json_builder_add_double_value(b, g.colorchecker_xy[0]);
    json_builder_set_member_name(b, "y");
    json_builder_add_double_value(b, g.colorchecker_xy[1]);
    json_builder_set_member_name(b, "mix");
    json_builder_begin_array(b);
    for(int i = 0; i < 3; i++)
      for(int j = 0; j < 3; j++) json_builder_add_double_value(b, g.mix[i][j]);
    json_builder_end_array(b);
    json_builder_end_object(b);
  }
  json_builder_end_object(b);
  _gui_free(&g);
  *res = dtb__json_finish(b);
  return DTB_OK;
}

/* checker_accept {profile: {x, y, mix[9]}}: desktop's "accept" (_commit_profile_callback), one history item */
static int _act_checker_accept(dt_iop_module_t *m, JsonObject *a, char **res)
{
  if(dtb_S.read_only) return dtb__err(DTB_E_READ_ONLY, "session is read-only: its XMP failed the version guard");
  JsonObject *pr = a && json_object_has_member(a, "profile") && JSON_NODE_HOLDS_OBJECT(json_object_get_member(a, "profile"))
                       ? json_object_get_object_member(a, "profile") : NULL;
  double x = NAN, y = NAN;
  JsonArray *mix = pr && json_object_has_member(pr, "mix") && JSON_NODE_HOLDS_ARRAY(json_object_get_member(pr, "mix"))
                       ? json_object_get_array_member(pr, "mix") : NULL;
  if(!pr || _arg_num(pr, "x", &x) != 1 || _arg_num(pr, "y", &y) != 1 || !mix || json_array_get_length(mix) != 9)
    return dtb__err(DTB_E_ARG, "profile: {x, y, mix: nine numbers} as checker_calibrate answers it");
  dt_iop_channelmixer_rgb_gui_data_t gd = { 0 };
  const dt_iop_channelmixer_rgb_gui_data_t *g = &gd;
  gd.profile_ready = TRUE;
  gd.colorchecker_xy[0] = x;
  gd.colorchecker_xy[1] = y;
  for(int i = 0; i < 3; i++)
    for(int j = 0; j < 3; j++) gd.mix[i][j] = json_array_get_double_element(mix, 3 * i + j);
  dt_iop_channelmixer_rgb_params_t pd;
  memcpy(&pd, m->params, sizeof(pd));
  dt_iop_channelmixer_rgb_params_t *p = &pd;
  dt_iop_module_t *self = m;
  (void)self;
  /* ---- copied verbatim from src/iop/channelmixerrgb.c _commit_profile_callback (the parameters; the widgets
   * after it are desktop's panel) ---- */
  if(!g->profile_ready) return 0;

  dt_iop_gui_enter_critical_section(self);

  p->x = g->colorchecker_xy[0];
  p->y = g->colorchecker_xy[1];
  p->illuminant = DT_ILLUMINANT_CUSTOM;
  _check_if_close_to_daylight(p->x, p->y, &p->temperature, NULL, NULL);

  p->red[0] = g->mix[0][0];
  p->red[1] = g->mix[0][1];
  p->red[2] = g->mix[0][2];

  p->green[0] = g->mix[1][0];
  p->green[1] = g->mix[1][1];
  p->green[2] = g->mix[1][2];

  p->blue[0] = g->mix[2][0];
  p->blue[1] = g->mix[2][1];
  p->blue[2] = g->mix[2][2];

  dt_iop_gui_leave_critical_section(self);
  /* ---- end of the copy ---- */
  dtb__change_begin(DTB_CHANGE_OTHER, m);
  memcpy(m->params, &pd, sizeof(pd));
  dtb__history_add(m, TRUE);
  dtb__change_end(DTB_CHANGE_OTHER, m);
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "temperature");
  json_builder_add_double_value(b, pd.temperature);
  json_builder_end_object(b);
  *res = dtb__json_finish(b);
  return DTB_OK;
}

/* ================================================================== */
/* negadoctor's pickers (iop/negadoctor.c color_picker_apply: one       */
/* apply_auto_* function per picker on the picked mean, min and max of  */
/* the module's input over the area)                                    */

/* what desktop's interface supplies to the copy: the sliders and the colour swatches are its panel, the history item
 * is the bridge's (written after the copy ran on a copy of the parameters) */
#undef THRESHOLD
#define dt_bauhaus_slider_set(w, v) ((void)(w), (void)(v))
#define dt_control_queue_redraw_widget(w) ((void)(w))
#define dt_dev_add_history_item(d, m, e) ((void)(d), (void)(m), (void)(e))
#define Dmin_picker_update(m) ((void)(m))
#define WB_low_picker_update(m) ((void)(m))
#define WB_high_picker_update(m) ((void)(m))

/* ---- copied verbatim from src/iop/negadoctor.c ---- */

#define THRESHOLD 2.3283064365386963e-10f // -32 EV

typedef enum dt_iop_negadoctor_filmstock_t
{
  // What kind of emulsion are we working on ?
  DT_FILMSTOCK_NB = 0,   // $DESCRIPTION: "black and white film"
  DT_FILMSTOCK_COLOR = 1 // $DESCRIPTION: "color film"
} dt_iop_negadoctor_filmstock_t;

typedef struct dt_iop_negadoctor_params_t
{
  dt_iop_negadoctor_filmstock_t film_stock; /* $DEFAULT: DT_FILMSTOCK_COLOR $DESCRIPTION: "film stock" */
  float Dmin[4];                            /* color of film substrate
                                               $MIN: 0.00001 $MAX: 1.5 $DEFAULT: 1.0 */
  float wb_high[4];                         /* white balance RGB coeffs (illuminant)
                                               $MIN: 0.25 $MAX: 2 $DEFAULT: 1.0 */
  float wb_low[4];                          /* white balance RGB offsets (base light)
                                               $MIN: 0.25 $MAX: 2 $DEFAULT: 1.0 */
  float D_max;                              /* max density of film
                                               $MIN: 0.1 $MAX: 6 $DEFAULT: 2.046 */
  float offset;                             /* inversion offset
                                               $MIN: -1.0 $MAX: 1.0 $DEFAULT: -0.05 $DESCRIPTION: "scan exposure bias" */
  float black;                              /* display black level
                                               $MIN: -0.5 $MAX: 0.5 $DEFAULT: 0.0755 $DESCRIPTION: "paper black (density correction)" */
  float gamma;                              /* display gamma
                                               $MIN: 1.0 $MAX: 8.0 $DEFAULT: 4.0 $DESCRIPTION: "paper grade (gamma)" */
  float soft_clip;                          /* highlights roll-off
                                               $MIN: 0.0001 $MAX: 1.0 $DEFAULT: 0.75 $DESCRIPTION: "paper gloss (specular highlights)" */
  float exposure;                           /* extra exposure
                                               $MIN: 0.5 $MAX: 2.0 $DEFAULT: 0.9245 $DESCRIPTION: "print exposure adjustment" */
} dt_iop_negadoctor_params_t;

typedef struct dt_iop_negadoctor_gui_data_t
{
  GtkNotebook *notebook;
  GtkWidget *film_stock;
  GtkWidget *Dmin_R, *Dmin_G, *Dmin_B;
  GtkWidget *wb_high_R, *wb_high_G, *wb_high_B;
  GtkWidget *wb_low_R, *wb_low_G, *wb_low_B;
  GtkWidget *D_max;
  GtkWidget *offset;
  GtkWidget *black, *gamma, *soft_clip, *exposure;
  GtkWidget *Dmin_picker, *Dmin_sampler;
  GtkWidget *WB_high_picker, *WB_high_sampler;
  GtkWidget *WB_low_picker, *WB_low_sampler;
} dt_iop_negadoctor_gui_data_t;

static void apply_auto_Dmin(dt_iop_module_t *self)
{
  DT_GUARD_GUI_UPDATE();
  dt_iop_negadoctor_gui_data_t *g = self->gui_data;
  dt_iop_negadoctor_params_t *p = self->params;

  for(int k = 0; k < 4; k++) p->Dmin[k] = self->picked_color[k];

  DT_ENTER_GUI_UPDATE();
  dt_bauhaus_slider_set(g->Dmin_R, p->Dmin[0]);
  dt_bauhaus_slider_set(g->Dmin_G, p->Dmin[1]);
  dt_bauhaus_slider_set(g->Dmin_B, p->Dmin[2]);
  DT_LEAVE_GUI_UPDATE();

  Dmin_picker_update(self);
  dt_control_queue_redraw_widget(self->widget);
  dt_dev_add_history_item(darktable.develop, self, TRUE);
}

static void apply_auto_Dmax(dt_iop_module_t *self)
{
  DT_GUARD_GUI_UPDATE();
  dt_iop_negadoctor_gui_data_t *g = self->gui_data;
  dt_iop_negadoctor_params_t *p = self->params;

  dt_aligned_pixel_t RGB;
  for(int c = 0; c < 3; c++)
  {
    RGB[c] = log10f(p->Dmin[c] / fmaxf(self->picked_color_min[c], THRESHOLD));
  }

  // Take the max(RGB) for safety. Big values unclip whites
  p->D_max = v_maxf(RGB);

  DT_ENTER_GUI_UPDATE();
  dt_bauhaus_slider_set(g->D_max, p->D_max);
  DT_LEAVE_GUI_UPDATE();

  dt_control_queue_redraw_widget(self->widget);
  dt_dev_add_history_item(darktable.develop, self, TRUE);
}

static void apply_auto_offset(dt_iop_module_t *self)
{
  DT_GUARD_GUI_UPDATE();
  dt_iop_negadoctor_gui_data_t *g = self->gui_data;
  dt_iop_negadoctor_params_t *p = self->params;

  dt_aligned_pixel_t RGB;
  for(int c = 0; c < 3; c++)
    RGB[c] = log10f(p->Dmin[c] / fmaxf(self->picked_color_max[c], THRESHOLD)) / p->D_max;

  // Take the min(RGB) for safety. Negative values unclip blacks
  p->offset = v_minf(RGB);

  DT_ENTER_GUI_UPDATE();
  dt_bauhaus_slider_set(g->offset, p->offset);
  DT_LEAVE_GUI_UPDATE();

  dt_control_queue_redraw_widget(self->widget);
  dt_dev_add_history_item(darktable.develop, self, TRUE);
}

static void apply_auto_WB_low(dt_iop_module_t *self)
{
  DT_GUARD_GUI_UPDATE();
  dt_iop_negadoctor_gui_data_t *g = self->gui_data;
  dt_iop_negadoctor_params_t *p = self->params;

  dt_aligned_pixel_t RGB_min;
  for(int c = 0; c < 3; c++)
    RGB_min[c] = log10f(p->Dmin[c] / fmaxf(self->picked_color[c], THRESHOLD)) / p->D_max;

  const float RGB_v_min = v_minf(RGB_min); // warning: can be negative
  for(int c = 0; c < 3; c++) p->wb_low[c] =  RGB_v_min / RGB_min[c];
  p->wb_low[3] = 1.0f;

  DT_ENTER_GUI_UPDATE();
  dt_bauhaus_slider_set(g->wb_low_R, p->wb_low[0]);
  dt_bauhaus_slider_set(g->wb_low_G, p->wb_low[1]);
  dt_bauhaus_slider_set(g->wb_low_B, p->wb_low[2]);
  DT_LEAVE_GUI_UPDATE();

  WB_low_picker_update(self);
  dt_control_queue_redraw_widget(self->widget);
  dt_dev_add_history_item(darktable.develop, self, TRUE);
}

static void apply_auto_WB_high(dt_iop_module_t *self)
{
  DT_GUARD_GUI_UPDATE();
  dt_iop_negadoctor_gui_data_t *g = self->gui_data;
  dt_iop_negadoctor_params_t *p = self->params;

  dt_aligned_pixel_t RGB_min;
  for(int c = 0; c < 3; c++)
    RGB_min[c] = fabsf(-1.0f / (p->offset * p->wb_low[c] - log10f(p->Dmin[c] / fmaxf(self->picked_color[c], THRESHOLD)) / p->D_max));

  const float RGB_v_min = v_minf(RGB_min); // warning : must be positive
  for(int c = 0; c < 3; c++) p->wb_high[c] = RGB_min[c] / RGB_v_min;
  p->wb_high[3] = 1.0f;

  DT_ENTER_GUI_UPDATE();
  dt_bauhaus_slider_set(g->wb_high_R, p->wb_high[0]);
  dt_bauhaus_slider_set(g->wb_high_G, p->wb_high[1]);
  dt_bauhaus_slider_set(g->wb_high_B, p->wb_high[2]);
  DT_LEAVE_GUI_UPDATE();

  WB_high_picker_update(self);
  dt_control_queue_redraw_widget(self->widget);
  dt_dev_add_history_item(darktable.develop, self, TRUE);
}

static void apply_auto_black(dt_iop_module_t *self)
{
  DT_GUARD_GUI_UPDATE();
  dt_iop_negadoctor_gui_data_t *g = self->gui_data;
  dt_iop_negadoctor_params_t *p = self->params;

  dt_aligned_pixel_t RGB;
  for(int c = 0; c < 3; c++)
  {
    RGB[c] = -log10f(p->Dmin[c] / fmaxf(self->picked_color_max[c], THRESHOLD));
    RGB[c] *= p->wb_high[c] / p->D_max;
    RGB[c] += p->wb_low[c] * p->offset * p->wb_high[c];
    RGB[c] = 0.1f - (1.0f - fast_exp10f(RGB[c])); // actually, remap between -3.32 EV and infinity for safety because gamma comes later
  }
  p->black = v_maxf(RGB);

  DT_ENTER_GUI_UPDATE();
  dt_bauhaus_slider_set(g->black, p->black);
  DT_LEAVE_GUI_UPDATE();

  dt_control_queue_redraw_widget(self->widget);
  dt_dev_add_history_item(darktable.develop, self, TRUE);
}

static void apply_auto_exposure(dt_iop_module_t *self)
{
  DT_GUARD_GUI_UPDATE();
  dt_iop_negadoctor_gui_data_t *g = self->gui_data;
  dt_iop_negadoctor_params_t *p = self->params;

  dt_aligned_pixel_t RGB;
  for(int c = 0; c < 3; c++)
  {
    RGB[c] = -log10f(p->Dmin[c] / fmaxf(self->picked_color_min[c], THRESHOLD));
    RGB[c] *= p->wb_high[c] / p->D_max;
    RGB[c] += p->wb_low[c] * p->offset;
    RGB[c] = 0.96f / (1.0f - fast_exp10f(RGB[c]) + p->black); // actually, remap in [0; 0.96] for safety
  }
  p->exposure = v_minf(RGB);

  DT_ENTER_GUI_UPDATE();
  dt_bauhaus_slider_set(g->exposure, log2f(p->exposure));
  DT_LEAVE_GUI_UPDATE();

  dt_control_queue_redraw_widget(self->widget);
  dt_dev_add_history_item(darktable.develop, self, TRUE);
}

/* ---- end of the copy ---- */


#undef dt_bauhaus_slider_set
#undef dt_control_queue_redraw_widget
#undef dt_dev_add_history_item
#undef Dmin_picker_update
#undef WB_low_picker_update
#undef WB_high_picker_update

/* pick {which, area | point}: desktop's pickers by their names in the panel: film_material (D min), D_max ("D max"),
 * offset ("scan exposure bias"), shadows (shadows colour cast, wb_low), illuminant (highlights white balance,
 * wb_high), black ("paper black"), exposure ("print exposure adjustment"). The picked statistics as desktop's
 * dt_color_picker on the module's input (mean, min, max); one history item */
static const struct { const char *which; void (*fn)(dt_iop_module_t *); const char *paths[4]; int n; } _nega[] = {
  { "film_material", apply_auto_Dmin, { "Dmin[0]", "Dmin[1]", "Dmin[2]", "Dmin[3]" }, 4 },
  { "D_max", apply_auto_Dmax, { "D_max" }, 1 },
  { "offset", apply_auto_offset, { "offset" }, 1 },
  { "shadows", apply_auto_WB_low, { "wb_low[0]", "wb_low[1]", "wb_low[2]", "wb_low[3]" }, 4 },
  { "illuminant", apply_auto_WB_high, { "wb_high[0]", "wb_high[1]", "wb_high[2]", "wb_high[3]" }, 4 },
  { "black", apply_auto_black, { "black" }, 1 },
  { "exposure", apply_auto_exposure, { "exposure" }, 1 },
};

static int _act_negadoctor_pick(dt_iop_module_t *m, JsonObject *a, char **res)
{
  if(dtb_S.read_only) return dtb__err(DTB_E_READ_ONLY, "session is read-only: its XMP failed the version guard");
  if(m->params_size != sizeof(dt_iop_negadoctor_params_t))
    return dtb__err(DTB_E_ENGINE, "negadoctor's parameters are %d bytes, the copy's %d (upstream changed?)", m->params_size,
                    (int)sizeof(dt_iop_negadoctor_params_t));
  const char *which = NULL;
  if(a && json_object_has_member(a, "which") && JSON_NODE_HOLDS_VALUE(json_object_get_member(a, "which")))
    which = json_object_get_string_member(a, "which");
  int k = -1;
  for(int i = 0; which && i < (int)G_N_ELEMENTS(_nega); i++)
    if(!strcmp(which, _nega[i].which)) k = i;
  if(k < 0)
    return dtb__err(DTB_E_ARG, "which: film_material, D_max, offset, shadows, illuminant, black or exposure");
  float area[4];
  int r = dtb__read_area(a, area);
  if(r) return r;
  dtb_pick_result_t pk;
  r = dtb__pick(m, area, FALSE, FALSE, NULL, &pk);
  if(r) return r;
  // desktop (color_picker_proxy.c): no callback when the picker has no sample
  if(!pk.have[0] || pk.max[0][0] < pk.min[0][0]) return dtb__err(DTB_E_ARG, "the area gives no sample in negadoctor's input");
  dt_iop_negadoctor_params_t np;
  memcpy(&np, m->params, sizeof(np));
  dt_iop_negadoctor_gui_data_t g;
  memset(&g, 0, sizeof(g));
  dt_iop_module_t copy = *m;
  copy.params = &np;
  copy.gui_data = &g;
  for(int c = 0; c < 4; c++)
  {
    copy.picked_color[c] = pk.mean[0][c];
    copy.picked_color_min[c] = pk.min[0][c];
    copy.picked_color_max[c] = pk.max[0][c];
  }
  _nega[k].fn(&copy);
  // desktop adds the history item in every case
  dtb__change_begin(DTB_CHANGE_OTHER, m);
  memcpy(m->params, &np, sizeof(np));
  dtb__history_add(m, TRUE);
  dtb__change_end(DTB_CHANGE_OTHER, m);
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "picked");
  dtb__pick_json(b, &pk);
  json_builder_set_member_name(b, "values");
  json_builder_begin_object(b);
  for(int i = 0; i < _nega[k].n; i++)
  {
    dtb_field_ref_t fr;
    json_builder_set_member_name(b, _nega[k].paths[i]);
    if(!dtb__field_resolve(m, m->params, _nega[k].paths[i], &fr) && fr.f->header.type == DT_INTROSPECTION_TYPE_FLOAT
       && isfinite(*(float *)fr.p))
      json_builder_add_double_value(b, *(float *)fr.p);
    else
      json_builder_add_null_value(b);
  }
  json_builder_end_object(b);
  json_builder_end_object(b);
  *res = dtb__json_finish(b);
  return DTB_OK;
}

/* ================================================================== */

int dtb__module_action_p6h(dt_iop_module_t *m, const char *action, JsonObject *args, char **result)
{
  if(dt_iop_module_is(m, "channelmixerrgb"))
  {
    if(!strcmp(action, "checker_list")) return _act_checker_list(result);
    if(!strcmp(action, "checker_box")) return _act_checker_box(m, args, result);
    if(!strcmp(action, "checker_calibrate")) return _act_checker_run(m, args, FALSE, result);
    if(!strcmp(action, "checker_validate")) return _act_checker_run(m, args, TRUE, result);
    if(!strcmp(action, "checker_accept")) return _act_checker_accept(m, args, result);
  }
  if(dt_iop_module_is(m, "negadoctor") && !strcmp(action, "pick")) return _act_negadoctor_pick(m, args, result);
  return 1;
}
