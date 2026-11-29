// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Brief P6i: liquify's on-photo nodes (iop/liquify.c).
 *
 * Like perspective.c with ashift.c and p6h_actions.c with channelmixerrgb.c,
 * this file compiles darktable's own iop/liquify.c (unmodified) and calls its
 * functions on the parameters: node_alloc / alloc_move_to / alloc_line_to /
 * alloc_curve_to / node_get / node_prev / node_next / node_insert_before,
 * node_delete and path_delete (with node_gc), smooth_paths_linsys (the
 * control points of autosmooth nodes, desktop's sync_pipe before every history
 * item), mix_warps, cmix, casteljau, find_nearest_on_line_t,
 * find_nearest_on_curve_t and _distort_paths_locked (the parameters' points
 * through the pipe, desktop's overlay transform).
 *
 * What desktop does in its mouse callbacks (button_pressed, mouse_moved,
 * button_released: GUI-bound, they read the tool buttons and the view) is
 * copied verbatim in marked blocks below; test C55 (dtb_pickref p6i) drives
 * desktop's own callbacks, compiled from the same source, through the same
 * gestures and compares the parameters.
 *
 * Coordinates: the parameters keep points in pixels of the full image (desktop's
 * "RAW" space: get_point_scale maps a view point back through every module but
 * liquify, DT_DEV_TRANSFORM_DIR_FORW_EXCL then _BACK_EXCL, to the pipe's input,
 * then scales to the full pipe's input size). The actions take and give points
 * as fractions of the processed picture ("space": "processed", the default) on
 * the bridge's full pipe, or as those full-image pixels ("space": "image",
 * what the parameters hold; used by the tests).
 */
#include "dtb_internal.h"
#include "control/control.h"

/* ------------------------------------------------------------------ */
/* what desktop's interface supplies                                  */

#define dt_iop_gui_enter_critical_section(m) ((void)(m))
#define dt_iop_gui_leave_critical_section(m) ((void)(m))
#define dt_control_queue_redraw_center() ((void)0)

/* the module's entry points: the module's own plugin has the originals and the bridge never calls these copies;
 * weak, so that they never take the place of another copy compiled into this library (ashift's, channelmixerrgb's) */
#pragma weak button_pressed
#pragma weak button_released
#pragma weak canvas_overlay_active
#pragma weak cleanup_global
#pragma weak default_colorspace
#pragma weak default_group
#pragma weak description
#pragma weak distort_backtransform
#pragma weak distort_mask
#pragma weak distort_transform
#pragma weak flags
#pragma weak gui_cleanup
#pragma weak gui_focus
#pragma weak gui_init
#pragma weak gui_post_expose
#pragma weak gui_reset
#pragma weak gui_update
#pragma weak init_global
#pragma weak modify_roi_in
#pragma weak modify_roi_out
#pragma weak mouse_moved
#pragma weak name
#pragma weak operation_tags
#pragma weak operation_tags_filter
#pragma weak process
#pragma weak process_cl
#pragma weak scrolled
#pragma weak dt_liquify_layers
#pragma weak dt_liquify_ui_widths
#pragma weak get_f
#pragma weak get_introspection
#pragma weak get_introspection_linear
#pragma weak get_p
#pragma weak introspection_init
#pragma weak dt_module_dt_version
#pragma weak dt_module_mod_version

#pragma GCC diagnostic push
#pragma GCC diagnostic ignored "-Wunused-function"
#pragma GCC diagnostic ignored "-Wunused-variable"
#include "iop/liquify.c"
#pragma GCC diagnostic pop

#include <math.h>
#include <string.h>

/* ------------------------------------------------------------------ */
/* arguments                                                          */

static int _num(JsonObject *a, const char *k, double *out)
{
  if(!a || !json_object_has_member(a, k)) return 0;
  JsonNode *n = json_object_get_member(a, k);
  if(!JSON_NODE_HOLDS_VALUE(n)) return -1;
  const GType t = json_node_get_value_type(n);
  if(t != G_TYPE_DOUBLE && t != G_TYPE_INT64) return -1;
  *out = json_node_get_double(n);
  return isfinite(*out) ? 1 : -1;
}

static int _xy(JsonNode *n, float xy[2])
{
  JsonArray *a = n && JSON_NODE_HOLDS_ARRAY(n) ? json_node_get_array(n) : NULL;
  if(!a || json_array_get_length(a) != 2) return -1;
  for(int k = 0; k < 2; k++)
  {
    JsonNode *v = json_array_get_element(a, k);
    if(!JSON_NODE_HOLDS_VALUE(v)
       || (json_node_get_value_type(v) != G_TYPE_DOUBLE && json_node_get_value_type(v) != G_TYPE_INT64))
      return -1;
    xy[k] = (float)json_node_get_double(v);
    if(!isfinite(xy[k])) return -1;
  }
  return 0;
}

/* a point member: 0 absent, 1 read, error code when malformed */
static int _point_arg(JsonObject *a, const char *k, float xy[2])
{
  if(!a || !json_object_has_member(a, k)) return 0;
  if(_xy(json_object_get_member(a, k), xy)) return dtb__err(DTB_E_ARG, "%s: [x, y] (two numbers)", k);
  return 1;
}

/* ------------------------------------------------------------------ */
/* coordinates                                                        */

typedef struct _space_t
{
  dt_iop_module_t *m;
  dtb_pipe_t *p;
  gboolean image;
  float pw, ph;   // processed size of the full pipe
  float iscale;   // full-image pixels per pipe input pixel
  float iw, ih;   // the full image's size (the pipe's input times iscale)
} _space_t;

static int _space(dt_iop_module_t *m, JsonObject *a, _space_t *s)
{
  memset(s, 0, sizeof(*s));
  s->m = m;
  if(a && json_object_has_member(a, "space"))
  {
    JsonNode *n = json_object_get_member(a, "space");
    const char *v = JSON_NODE_HOLDS_VALUE(n) && json_node_get_value_type(n) == G_TYPE_STRING ? json_node_get_string(n) : NULL;
    if(!v || (strcmp(v, "processed") && strcmp(v, "image")))
      return dtb__err(DTB_E_ARG, "space: \"processed\" (fractions of the picture) or \"image\" (full-image pixels)");
    s->image = !strcmp(v, "image");
  }
  const int r = dtb__pipe_ready(TRUE, &s->p);
  if(r) return r;
  s->pw = s->p->pipe.processed_width;
  s->ph = s->p->pipe.processed_height;
  s->iscale = s->p->pipe.iscale > 0.0f ? s->p->pipe.iscale : 1.0f;
  s->iw = s->p->pipe.iwidth * s->iscale;
  s->ih = s->p->pipe.iheight * s->iscale;
  if(s->pw < 1 || s->ph < 1) return dtb__err(DTB_E_ENGINE, "the pipe has no processed size");
  return DTB_OK;
}

/* a point of the processed picture back to the parameters' space: desktop's get_point_scale (every module but
 * liquify, forward modules excluded then backward ones) */
static float complex _to_raw(const _space_t *s, const float xy[2])
{
  if(s->image) return xy[0] + xy[1] * I;
  float pts[2] = { xy[0] * s->pw, xy[1] * s->ph };
  dt_dev_distort_backtransform_plus(&dtb_S.dev, &s->p->pipe, s->m->iop_order, DT_DEV_TRANSFORM_DIR_FORW_EXCL, pts, 1);
  dt_dev_distort_backtransform_plus(&dtb_S.dev, &s->p->pipe, s->m->iop_order, DT_DEV_TRANSFORM_DIR_BACK_EXCL, pts, 1);
  return pts[0] * s->iscale + pts[1] * s->iscale * I;
}

/* the parameters' points into the answer's space: desktop's gui_post_expose (_distort_paths_locked with
 * DT_DEV_TRANSFORM_DIR_ALL: every module but liquify), then fractions of the processed picture */
static void _to_view(const _space_t *s, dt_iop_liquify_params_t *p)
{
  if(s->image) return;
  const distort_params_t d = { &dtb_S.dev, &s->p->pipe, s->iscale, 1.0f, DT_DEV_TRANSFORM_DIR_ALL };
  _distort_paths_locked(s->m, &d, p);
  const float sx = 1.0f / s->pw, sy = 1.0f / s->ph;
#define V(z) (z) = crealf(z) * sx + cimagf(z) * sy * I
  for(int k = 0; k < MAX_NODES && p->nodes[k].header.type != DT_LIQUIFY_PATH_INVALIDATED; k++)
  {
    dt_liquify_path_data_t *n = &p->nodes[k];
    V(n->warp.point);
    V(n->warp.strength);
    V(n->warp.radius);
    if(n->header.type == DT_LIQUIFY_PATH_CURVE_TO_V1)
    {
      V(n->node.ctrl1);
      V(n->node.ctrl2);
    }
  }
#undef V
}

/* ------------------------------------------------------------------ */
/* answers                                                            */

static const char *_kind_name(const int t)
{
  return t == DT_LIQUIFY_PATH_MOVE_TO_V1 ? "move" : t == DT_LIQUIFY_PATH_LINE_TO_V1 ? "line"
       : t == DT_LIQUIFY_PATH_CURVE_TO_V1 ? "curve" : "invalidated";
}
static const char *const _warp_names[] = { "linear", "radial_grow", "radial_shrink" };
static const char *const _node_names[] = { "cusp", "smooth", "symmetrical", "autosmooth" };

static void _add_xy(JsonBuilder *b, const char *k, const float complex z)
{
  json_builder_set_member_name(b, k);
  json_builder_begin_array(b);
  json_builder_add_double_value(b, crealf(z));
  json_builder_add_double_value(b, cimagf(z));
  json_builder_end_array(b);
}

/* desktop's update_warp_count: warps (paths and points: move nodes) and nodes */
static void _counts(const dt_iop_liquify_params_t *p, int *warps, int *nodes)
{
  *warps = *nodes = 0;
  for(int k = 0; k < MAX_NODES; k++)
    if(p->nodes[k].header.type == DT_LIQUIFY_PATH_INVALIDATED)
      break;
    else
    {
      (*nodes)++;
      if(p->nodes[k].header.type == DT_LIQUIFY_PATH_MOVE_TO_V1) (*warps)++;
    }
}

static char *_answer(const _space_t *s, const dt_iop_liquify_params_t *params, const int index)
{
  dt_iop_liquify_params_t p;
  memcpy(&p, params, sizeof(p));
  // desktop smooths before it draws (gui_post_expose)
  smooth_paths_linsys(&p);
  dt_iop_liquify_params_t raw;
  memcpy(&raw, &p, sizeof(p));
  _to_view(s, &p);
  int warps, nodes;
  _counts(&p, &warps, &nodes);
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "space");
  json_builder_add_string_value(b, s->image ? "image" : "processed");
  json_builder_set_member_name(b, "warps");
  json_builder_add_int_value(b, warps);
  json_builder_set_member_name(b, "count");
  json_builder_add_int_value(b, nodes);
  json_builder_set_member_name(b, "max");
  json_builder_add_int_value(b, MAX_NODES);
  json_builder_set_member_name(b, "label");
  gchar *label = g_strdup_printf("%u | %u", (unsigned)warps, (unsigned)nodes);
  json_builder_add_string_value(b, label);
  g_free(label);
  json_builder_set_member_name(b, "image_size");
  json_builder_begin_array(b);
  json_builder_add_double_value(b, s->iw);
  json_builder_add_double_value(b, s->ih);
  json_builder_end_array(b);
  if(index >= 0)
  {
    json_builder_set_member_name(b, "index");
    json_builder_add_int_value(b, index);
  }
  json_builder_set_member_name(b, "nodes");
  json_builder_begin_array(b);
  for(int k = 0; k < nodes; k++)
  {
    const dt_liquify_path_data_t *n = &p.nodes[k];
    json_builder_begin_object(b);
    json_builder_set_member_name(b, "index");
    json_builder_add_int_value(b, k);
    json_builder_set_member_name(b, "kind");
    json_builder_add_string_value(b, _kind_name(n->header.type));
    json_builder_set_member_name(b, "prev");
    json_builder_add_int_value(b, n->header.prev);
    json_builder_set_member_name(b, "next");
    json_builder_add_int_value(b, n->header.next);
    json_builder_set_member_name(b, "node_type");
    json_builder_add_string_value(b, n->header.node_type >= 0 && n->header.node_type < DT_LIQUIFY_NODE_TYPE_LAST
                                         ? _node_names[n->header.node_type] : "?");
    json_builder_set_member_name(b, "warp_type");
    json_builder_add_string_value(b, n->warp.type >= 0 && n->warp.type < DT_LIQUIFY_WARP_TYPE_LAST
                                         ? _warp_names[n->warp.type] : "?");
    _add_xy(b, "center", n->warp.point);
    _add_xy(b, "radius", n->warp.radius);
    _add_xy(b, "strength", n->warp.strength);
    if(n->header.type == DT_LIQUIFY_PATH_CURVE_TO_V1)
    {
      _add_xy(b, "ctrl1", n->node.ctrl1);
      _add_xy(b, "ctrl2", n->node.ctrl2);
    }
    json_builder_set_member_name(b, "control1");
    json_builder_add_double_value(b, n->warp.control1);
    json_builder_set_member_name(b, "control2");
    json_builder_add_double_value(b, n->warp.control2);
    // lengths in full-image pixels (desktop's radius and strength)
    json_builder_set_member_name(b, "radius_px");
    json_builder_add_double_value(b, cabsf(raw.nodes[k].warp.radius - raw.nodes[k].warp.point));
    json_builder_set_member_name(b, "strength_px");
    json_builder_add_double_value(b, cabsf(raw.nodes[k].warp.strength - raw.nodes[k].warp.point));
    json_builder_end_object(b);
  }
  json_builder_end_array(b);
  json_builder_end_object(b);
  return dtb__json_finish(b);
}

/* ------------------------------------------------------------------ */
/* the edit                                                           */

typedef struct _edit_t
{
  dt_iop_module_t *m;
  dt_iop_module_t self;  // a copy pointing at the working parameters and interface data below
  dt_iop_liquify_params_t p;
  dt_iop_liquify_gui_data_t g;
  _space_t s;
} _edit_t;

static int _edit_begin(dt_iop_module_t *m, JsonObject *a, _edit_t *e, const gboolean write)
{
  if(write && dtb_S.read_only) return dtb__err(DTB_E_READ_ONLY, "session is read-only: its XMP failed the version guard");
  if(m->params_size != sizeof(dt_iop_liquify_params_t))
    return dtb__err(DTB_E_ENGINE, "liquify's parameters are %d bytes, the compiled module's %d (upstream changed?)",
                    m->params_size, (int)sizeof(dt_iop_liquify_params_t));
  e->m = m;
  memcpy(&e->p, m->params, sizeof(e->p));
  memset(&e->g, 0, sizeof(e->g));
  e->self = *m;
  e->self.params = (dt_iop_params_t *)&e->p;
  e->self.gui_data = (dt_iop_gui_data_t *)&e->g;
  return _space(m, a, &e->s);
}

/* desktop's sync_pipe(self, TRUE): smooth_paths_linsys, then one history item (the module switched on) */
static int _edit_commit(_edit_t *e, const int index, char **res)
{
  dt_iop_liquify_params_t *p = &e->p;
  smooth_paths_linsys(p);
  dtb__change_begin(DTB_CHANGE_OTHER, e->m);
  memcpy(e->m->params, p, sizeof(*p));
  dtb__history_add(e->m, TRUE);
  dtb__change_end(DTB_CHANGE_OTHER, e->m);
  // the pipe follows the new parameters before the answer maps the points
  const int r = dtb__pipe_ready(TRUE, &e->s.p);
  if(r) return r;
  *res = _answer(&e->s, e->m->params, index);
  return DTB_OK;
}

static int _index(JsonObject *a, const dt_iop_liquify_params_t *p, int *k)
{
  double v = -1;
  if(_num(a, "index", &v) != 1 || v != floor(v) || v < 0 || v >= MAX_NODES
     || p->nodes[(int)v].header.type == DT_LIQUIFY_PATH_INVALIDATED)
    return dtb__err(DTB_E_ARG, "index: a node of the list (nodes)");
  *k = (int)v;
  return DTB_OK;
}

static int _free_slots(const dt_iop_liquify_params_t *p)
{
  int n = 0;
  for(int k = 0; k < MAX_NODES; k++)
    if(p->nodes[k].header.type == DT_LIQUIFY_PATH_INVALIDATED) n++;
  return n;
}

/* the first node's radius and strength points: given, else desktop's stamp at the "fit" view (get_stamp_params with
 * the picture filling the window: radius 0.09 of the shorter side, strength 1.5 radius at angle 0) */
static int _stamp(_edit_t *e, JsonObject *a, const float complex pt, float complex *radius, float complex *strength)
{
  float xy[2];
  int r = _point_arg(a, "radius", xy);
  if(r < 0 || r > 1) return r;
  const float rad = 0.09f * MIN(e->s.iw, e->s.ih);
  *radius = r == 1 ? _to_raw(&e->s, xy) : pt + rad;
  r = _point_arg(a, "strength", xy);
  if(r < 0 || r > 1) return r;
  *strength = r == 1 ? _to_raw(&e->s, xy) : pt + 1.5f * rad;
  if(cabsf(*radius - pt) <= 0.0f) return dtb__err(DTB_E_ARG, "radius: the radius point is on the centre");
  return DTB_OK;
}

/* add_point {point, radius?, strength?}: desktop's point tool (_start_new_shape, then a press at the point and a
 * drag of the strength handle to `strength`, button_released); one item */
static int _act_add_point(dt_iop_module_t *m, JsonObject *a, char **res)
{
  _edit_t *e = g_new0(_edit_t, 1);
  int r = _edit_begin(m, a, e, TRUE);
  float xy[2];
  if(!r && _point_arg(a, "point", xy) != 1) r = dtb__err(DTB_E_ARG, "point: [x, y]");
  float complex pt = 0, radius = 0, strength = 0;
  if(!r) pt = _to_raw(&e->s, xy);
  if(!r) r = _stamp(e, a, pt, &radius, &strength);
  if(!r && _free_slots(&e->p) < 1) r = dtb__err(DTB_E_RANGE, "liquify holds %d nodes at most", MAX_NODES);
  if(!r)
  {
    dt_iop_module_t *self = &e->self;
    dt_iop_liquify_gui_data_t *g = &e->g;
    /* ---- from src/iop/liquify.c _start_new_shape (the stamp's radius and strength as given) ---- */
    g->temp = alloc_move_to(self, pt);
    g->temp->warp.radius = radius;
    g->temp->warp.strength = strength;
    /* ---- end ---- */
    r = _edit_commit(e, g->node_index, res);
  }
  g_free(e);
  return r;
}

/* add_path {kind: line | curve, points: [[x, y], ...] (two or more), radius?, strength?}: desktop's line and curve
 * tools: a click per node (button_released), the right click that ends the path (deletes the node that follows the
 * pointer); one item */
static int _act_add_path(dt_iop_module_t *m, JsonObject *a, char **res)
{
  _edit_t *e = g_new0(_edit_t, 1);
  int r = _edit_begin(m, a, e, TRUE);
  const char *kind = NULL;
  if(!r && json_object_has_member(a, "kind") && JSON_NODE_HOLDS_VALUE(json_object_get_member(a, "kind")))
    kind = json_object_get_string_member(a, "kind");
  const gboolean curve = kind && !strcmp(kind, "curve");
  if(!r && (!kind || (strcmp(kind, "line") && !curve))) r = dtb__err(DTB_E_ARG, "kind: line or curve");
  JsonArray *pts = !r && json_object_has_member(a, "points") && JSON_NODE_HOLDS_ARRAY(json_object_get_member(a, "points"))
                       ? json_object_get_array_member(a, "points") : NULL;
  const guint n = pts ? json_array_get_length(pts) : 0;
  if(!r && n < 2) r = dtb__err(DTB_E_ARG, "points: two or more [x, y]");
  if(!r && (int)n > _free_slots(&e->p)) r = dtb__err(DTB_E_RANGE, "liquify holds %d nodes at most", MAX_NODES);
  float complex *raw = g_new0(float complex, MAX(1u, n));
  for(guint i = 0; !r && i < n; i++)
  {
    float xy[2];
    if(_xy(json_array_get_element(pts, i), xy)) r = dtb__err(DTB_E_ARG, "points[%u]: [x, y]", i);
    else raw[i] = _to_raw(&e->s, xy);
  }
  float complex radius = 0, strength = 0;
  if(!r) r = _stamp(e, a, raw[0], &radius, &strength);
  if(!r)
  {
    dt_iop_module_t *self = &e->self;
    dt_iop_liquify_gui_data_t *g = &e->g;
    dt_iop_liquify_params_t *p = &e->p;
    g->temp = alloc_move_to(self, raw[0]);
    g->temp->warp.radius = radius;
    g->temp->warp.strength = strength;
    const int first = g->node_index;
    for(guint i = 1; i < n; i++)
    {
      const float complex pt = raw[i];
      /* ---- copied verbatim from src/iop/liquify.c button_released (line tool, then curve tool) ---- */
      if(!curve)
      {
        const int prev_index = g->node_index;
        const float complex strength = (g->temp->warp.strength - g->temp->warp.point);
        const float radius = cabsf(g->temp->warp.radius - g->temp->warp.point);
        g->temp = alloc_line_to(self, pt);
        if(!g->temp) goto done;
        g->temp->warp.radius = pt + radius;
        g->temp->warp.strength = pt + strength;
        // links
        g->temp->header.prev = prev_index;
        node_get(p, prev_index)->header.next = g->node_index;
      }
      else
      {
        const int prev_index = g->node_index;
        const float complex strength = (g->temp->warp.strength - g->temp->warp.point);
        const float radius = cabsf(g->temp->warp.radius - g->temp->warp.point);
        g->temp = alloc_curve_to(self, pt);
        if(!g->temp) goto done;
        g->temp->warp.radius = pt + radius;
        g->temp->warp.strength = pt + strength;
        // links
        g->temp->header.prev = prev_index;
        node_get(p, prev_index)->header.next = g->node_index;
      }
      /* ---- end of the copy ---- */
    }
  done:
    if(!g->temp) r = dtb__err(DTB_E_RANGE, "liquify holds %d nodes at most", MAX_NODES);
    else r = _edit_commit(e, first, res);
  }
  g_free(raw);
  g_free(e);
  return r;
}

static int _handle(JsonObject *a, dt_liquify_layer_enum_t *layer)
{
  static const struct { const char *name; dt_liquify_layer_enum_t layer; } h[] = {
    { "center", DT_LIQUIFY_LAYER_CENTERPOINT },     { "radius", DT_LIQUIFY_LAYER_RADIUSPOINT },
    { "strength", DT_LIQUIFY_LAYER_STRENGTHPOINT }, { "ctrl1", DT_LIQUIFY_LAYER_CTRLPOINT1 },
    { "ctrl2", DT_LIQUIFY_LAYER_CTRLPOINT2 },       { "hardness1", DT_LIQUIFY_LAYER_HARDNESSPOINT1 },
    { "hardness2", DT_LIQUIFY_LAYER_HARDNESSPOINT2 },
  };
  const char *v = a && json_object_has_member(a, "handle") && JSON_NODE_HOLDS_VALUE(json_object_get_member(a, "handle"))
                      ? json_object_get_string_member(a, "handle") : NULL;
  for(int i = 0; v && i < (int)G_N_ELEMENTS(h); i++)
    if(!strcmp(v, h[i].name))
    {
      *layer = h[i].layer;
      return DTB_OK;
    }
  return dtb__err(DTB_E_ARG, "handle: center, radius, strength, ctrl1, ctrl2, hardness1 or hardness2");
}

/* move {index, handle, to}: one finished drag of a node's handle (desktop's mouse_moved while dragging, then
 * button_released); one item */
static int _act_move(dt_iop_module_t *m, JsonObject *a, char **res)
{
  _edit_t *e = g_new0(_edit_t, 1);
  int r = _edit_begin(m, a, e, TRUE);
  int k = -1;
  dt_liquify_layer_enum_t layer = DT_LIQUIFY_LAYER_BACKGROUND;
  float xy[2];
  if(!r) r = _index(a, &e->p, &k);
  if(!r) r = _handle(a, &layer);
  if(!r && _point_arg(a, "to", xy) != 1) r = dtb__err(DTB_E_ARG, "to: [x, y]");
  if(!r)
  {
    dt_iop_liquify_params_t *pa = &e->p;
    const float complex pt = _to_raw(&e->s, xy);
    struct { dt_liquify_layer_enum_t layer; dt_liquify_path_data_t *elem; } dragging = { layer, &pa->nodes[k] };
    struct { __typeof__(dragging) dragging; } gg = { dragging }, *g = &gg;
    /* ---- copied verbatim from src/iop/liquify.c mouse_moved (the drag; the two dt_conf_set_float lines that keep
     * desktop's stamp preferences are left out) ---- */
    dt_liquify_path_data_t *d = g->dragging.elem;
    dt_liquify_path_data_t *n = node_next(pa, d);
    dt_liquify_path_data_t *p = node_prev(pa, d);

    const float complex *start_pt = &d->warp.point;

    switch(g->dragging.layer)
    {
       case DT_LIQUIFY_LAYER_CENTERPOINT:
         switch(d->header.type)
         {
            case DT_LIQUIFY_PATH_CURVE_TO_V1:
              d->node.ctrl2 += pt - d->warp.point;
              // fall thru
            case DT_LIQUIFY_PATH_MOVE_TO_V1:
            case DT_LIQUIFY_PATH_LINE_TO_V1:
              if(n && n->header.type == DT_LIQUIFY_PATH_CURVE_TO_V1)
                n->node.ctrl1 += pt - d->warp.point;
              if(p && p->header.type == DT_LIQUIFY_PATH_CURVE_TO_V1)
                p->node.ctrl2 += pt - d->warp.point;
              d->warp.radius   += pt - d->warp.point;
              d->warp.strength += pt - d->warp.point;
              d->warp.point = pt;
              break;
            default:
              break;
         }
         break;

       case DT_LIQUIFY_LAYER_CTRLPOINT1:
         switch(d->header.type)
         {
            case DT_LIQUIFY_PATH_CURVE_TO_V1:
              d->node.ctrl1 = pt;
              if(p && p->header.type == DT_LIQUIFY_PATH_CURVE_TO_V1)
              {
                switch(p->header.node_type)
                {
                   case DT_LIQUIFY_NODE_TYPE_SMOOTH:
                     p->node.ctrl2 = p->warp.point +
                       cabsf(p->warp.point - p->node.ctrl2) *
                       cexpf(cargf(p->warp.point - pt) * I);
                     break;
                case DT_LIQUIFY_NODE_TYPE_SYMMETRICAL:
                  p->node.ctrl2 = 2 * p->warp.point - pt;
                  break;
                default:
                  break;
                }
              }
              break;
            default:
              break;
         }
         break;

       case DT_LIQUIFY_LAYER_CTRLPOINT2:
         switch(d->header.type)
         {
            case DT_LIQUIFY_PATH_CURVE_TO_V1:
              d->node.ctrl2 = pt;
              if(n && n->header.type == DT_LIQUIFY_PATH_CURVE_TO_V1)
              {
                switch(d->header.node_type)
                {
                   case DT_LIQUIFY_NODE_TYPE_SMOOTH:
                     n->node.ctrl1 = d->warp.point +
                       cabsf(d->warp.point - n->node.ctrl1) *
                       cexpf(cargf(d->warp.point - pt) * I);
                     break;
                   case DT_LIQUIFY_NODE_TYPE_SYMMETRICAL:
                     n->node.ctrl1 = 2 * d->warp.point - pt;
                     break;
                   default:
                     break;
                }
              }
              break;
            default:
              break;
         }
         break;

       case DT_LIQUIFY_LAYER_RADIUSPOINT:
         d->warp.radius = pt;
         break;

       case DT_LIQUIFY_LAYER_STRENGTHPOINT:
         d->warp.strength = pt;
         break;

       case DT_LIQUIFY_LAYER_HARDNESSPOINT1:
         d->warp.control1 = MIN(1.0, cabsf(pt - *start_pt)
                                / cabsf(d->warp.radius - *start_pt));
         break;

       case DT_LIQUIFY_LAYER_HARDNESSPOINT2:
         d->warp.control2 = MIN(1.0, cabsf(pt - *start_pt)
                                / cabsf(d->warp.radius - *start_pt));
         break;

       default:
         break;
    }
    /* ---- end of the copy ---- */
    r = _edit_commit(e, k, res);
  }
  g_free(e);
  return r;
}

/* the value of an enum argument by name, or -1 when absent; -2 when unknown */
static int _enum_arg(JsonObject *a, const char *k, const char *const *names, const int n)
{
  if(!a || !json_object_has_member(a, k)) return -1;
  JsonNode *v = json_object_get_member(a, k);
  const char *s = JSON_NODE_HOLDS_VALUE(v) && json_node_get_value_type(v) == G_TYPE_STRING ? json_node_get_string(v) : NULL;
  for(int i = 0; s && i < n; i++)
    if(!strcmp(s, names[i])) return i;
  return -2;
}

/* warp_type {index, type?}: desktop's ctrl+click on the strength handle of a path's first node (or a point) cycles
 * linear -> radial grow -> radial shrink; `type` sets one directly; one item */
static int _act_warp_type(dt_iop_module_t *m, JsonObject *a, char **res)
{
  _edit_t *e = g_new0(_edit_t, 1);
  int r = _edit_begin(m, a, e, TRUE);
  int k = -1;
  if(!r) r = _index(a, &e->p, &k);
  const int t = r ? -1 : _enum_arg(a, "type", _warp_names, DT_LIQUIFY_WARP_TYPE_LAST);
  if(!r && t == -2) r = dtb__err(DTB_E_ARG, "type: linear, radial_grow or radial_shrink");
  if(!r && e->p.nodes[k].header.type != DT_LIQUIFY_PATH_MOVE_TO_V1)
    r = dtb__err(DTB_E_ARG, "the warp type belongs to a path's first node (desktop: ctrl+click on its strength handle)");
  if(!r)
  {
    dt_liquify_path_data_t *e2 = &e->p.nodes[k];
    if(t >= 0)
      e2->warp.type = t;
    else
    {
      /* ---- copied verbatim from src/iop/liquify.c button_released (ctrl+click on the strength handle) ---- */
      dt_liquify_path_data_t *e = e2;
      if(e->header.type == DT_LIQUIFY_PATH_MOVE_TO_V1)
      {
        dt_liquify_warp_t *warp = &e->warp;
        warp->type = (warp->type + 1) % DT_LIQUIFY_WARP_TYPE_LAST;
      }
      /* ---- end of the copy ---- */
    }
    r = _edit_commit(e, k, res);
  }
  g_free(e);
  return r;
}

/* node_type {index, type?}: desktop's ctrl+click on a curve node cycles cusp -> smooth -> symmetrical ->
 * autosmooth; `type` sets one; one item */
static int _act_node_type(dt_iop_module_t *m, JsonObject *a, char **res)
{
  _edit_t *e = g_new0(_edit_t, 1);
  int r = _edit_begin(m, a, e, TRUE);
  int k = -1;
  if(!r) r = _index(a, &e->p, &k);
  const int t = r ? -1 : _enum_arg(a, "type", _node_names, DT_LIQUIFY_NODE_TYPE_LAST);
  if(!r && t == -2) r = dtb__err(DTB_E_ARG, "type: cusp, smooth, symmetrical or autosmooth");
  if(!r && e->p.nodes[k].header.type != DT_LIQUIFY_PATH_CURVE_TO_V1)
    r = dtb__err(DTB_E_ARG, "the node type belongs to a curve node (desktop: ctrl+click on it)");
  if(!r)
  {
    dt_liquify_path_data_t *e2 = &e->p.nodes[k];
    if(t >= 0)
      e2->header.node_type = t;
    else
    {
      /* ---- copied verbatim from src/iop/liquify.c button_released (ctrl+click on a curve node) ---- */
      dt_liquify_path_data_t *e = e2;
      e->header.node_type = (e->header.node_type + 1) % DT_LIQUIFY_NODE_TYPE_LAST;
      /* ---- end of the copy ---- */
    }
    r = _edit_commit(e, k, res);
  }
  g_free(e);
  return r;
}

/* delete {index, path?}: desktop's right click on a node (node_delete) or on a path's segment (path_delete: the
 * whole path); one item */
static int _act_delete(dt_iop_module_t *m, JsonObject *a, char **res)
{
  _edit_t *e = g_new0(_edit_t, 1);
  int r = _edit_begin(m, a, e, TRUE);
  int k = -1;
  if(!r) r = _index(a, &e->p, &k);
  gboolean path = FALSE;
  if(!r && json_object_has_member(a, "path"))
  {
    JsonNode *v = json_object_get_member(a, "path");
    if(!JSON_NODE_HOLDS_VALUE(v) || json_node_get_value_type(v) != G_TYPE_BOOLEAN) r = dtb__err(DTB_E_ARG, "path: true or false");
    else path = json_node_get_boolean(v);
  }
  if(!r)
  {
    if(path) path_delete(&e->p, &e->p.nodes[k]);
    else node_delete(&e->p, &e->p.nodes[k]);
    r = _edit_commit(e, -1, res);
  }
  g_free(e);
  return r;
}

/* segment {index}: desktop's ctrl+alt+click on a path's segment that ends at the node: line <-> curve; one item */
static int _act_segment(dt_iop_module_t *m, JsonObject *a, char **res)
{
  _edit_t *e = g_new0(_edit_t, 1);
  int r = _edit_begin(m, a, e, TRUE);
  int k = -1;
  if(!r) r = _index(a, &e->p, &k);
  if(!r && !node_prev(&e->p, &e->p.nodes[k])) r = dtb__err(DTB_E_ARG, "index: a node that ends a segment (not a path's first)");
  if(!r)
  {
    dt_iop_liquify_params_t *p = &e->p;
    int handled = 0;
    {
    /* ---- copied verbatim from src/iop/liquify.c button_released (ctrl+alt+click on a path) ---- */
        dt_liquify_path_data_t *e = &p->nodes[k];
        const dt_liquify_path_data_t *prev = node_prev(p, e);
        if(prev && e->header.type == DT_LIQUIFY_PATH_CURVE_TO_V1)
        {
          // curve -> line
          e->header.type = DT_LIQUIFY_PATH_LINE_TO_V1;
          e->header.node_type = DT_LIQUIFY_NODE_TYPE_AUTOSMOOTH;
          e->header.selected = e->header.hovered = 0;
          handled = 2;
          goto done;
        }
        if(prev && e->header.type == DT_LIQUIFY_PATH_LINE_TO_V1)
        {
          // line -> curve
          const float complex p0 = prev->warp.point;
          const float complex p1 = e->warp.point;
          dt_liquify_path_data_t *c = (dt_liquify_path_data_t *)e;
          e->header.type = DT_LIQUIFY_PATH_CURVE_TO_V1;
          e->header.node_type = DT_LIQUIFY_NODE_TYPE_AUTOSMOOTH;
          c->node.ctrl1 = (2 * p0 +     p1) / 3.0;
          c->node.ctrl2 = (    p0 + 2 * p1) / 3.0;

          handled = 2;
          goto done;
        }
    /* ---- end of the copy ---- */
    }
  done:
    r = handled ? _edit_commit(e, k, res) : dtb__err(DTB_E_ARG, "index: not a line or curve segment");
  }
  g_free(e);
  return r;
}

/* add_node {index, at}: desktop's ctrl+click on the segment that ends at node `index` (at: the clicked point, mapped
 * to the nearest point of the segment): a node inserted before it; one item */
static int _act_add_node(dt_iop_module_t *m, JsonObject *a, char **res)
{
  _edit_t *e = g_new0(_edit_t, 1);
  int r = _edit_begin(m, a, e, TRUE);
  int k = -1;
  float xy[2];
  if(!r) r = _index(a, &e->p, &k);
  if(!r && _point_arg(a, "at", xy) != 1) r = dtb__err(DTB_E_ARG, "at: [x, y]");
  if(!r && !node_prev(&e->p, &e->p.nodes[k])) r = dtb__err(DTB_E_ARG, "index: a node that ends a segment (not a path's first)");
  if(!r && _free_slots(&e->p) < 1) r = dtb__err(DTB_E_RANGE, "liquify holds %d nodes at most", MAX_NODES);
  if(!r)
  {
    dt_iop_module_t *self = &e->self;
    dt_iop_liquify_params_t *p = &e->p;
    // smoothed as desktop's view shows them (the hit test runs on the parameters smoothed by the last expose)
    smooth_paths_linsys(p);
    const float complex pt = _to_raw(&e->s, xy);
    int handled = 0;
    {
    /* ---- copied verbatim from src/iop/liquify.c button_released (ctrl+click on a path: add node) ---- */
        dt_liquify_path_data_t *e = &p->nodes[k];
        const dt_liquify_path_data_t *prev = node_prev(p, e);
        if(prev && e->header.type == DT_LIQUIFY_PATH_CURVE_TO_V1)
        {
          // add node to curve
          dt_liquify_path_data_t *curve1 = (dt_liquify_path_data_t *) e;

          dt_liquify_path_data_t *curve2 = alloc_curve_to(self, 0);
          if(!curve2) goto done;

          curve2->node.ctrl1 = curve1->node.ctrl1;
          curve2->node.ctrl2 = curve1->node.ctrl2;

          const dt_liquify_warp_t *warp1 = &prev->warp;
          dt_liquify_warp_t *warp2 = &curve2->warp;
          const dt_liquify_warp_t *warp3 = &e->warp;

          const float t = find_nearest_on_curve_t(warp1->point,
                                                  curve1->node.ctrl1, curve1->node.ctrl2,
                                                  warp3->point, pt, INTERPOLATION_POINTS);

          float complex midpoint = warp3->point;
          casteljau(&warp1->point, &curve1->node.ctrl1,
                    &curve1->node.ctrl2, &midpoint, t);
          midpoint = warp1->point;
          casteljau(&warp3->point, &curve2->node.ctrl2,
                    &curve2->node.ctrl1, &midpoint, 1.0 - t);

          mix_warps(warp2, warp1, warp3, midpoint, t);

          node_insert_before(p, e, (dt_liquify_path_data_t *)curve2);

          handled = 2;
          goto done;
        }
        if(prev && e->header.type == DT_LIQUIFY_PATH_LINE_TO_V1)
        {
          // add node to line
          const dt_liquify_warp_t *warp1 = &prev->warp;
          const dt_liquify_warp_t *warp3 = &e->warp;
          const float t = find_nearest_on_line_t(warp1->point, warp3->point, pt);

          dt_liquify_path_data_t *tmp = alloc_line_to(self, e->warp.point);
          if(!tmp) goto done;

          dt_liquify_warp_t *warp2 = &tmp->warp;
          const float complex midpoint = cmix(warp1->point, warp3->point, t);

          mix_warps(warp2, warp1, warp3, midpoint, t);
          node_insert_before(p, e, tmp);
        }
    /* ---- end of the copy ---- */
    }
    // desktop: the line case falls through to the end of button_released with handled 0 (no history item there;
    // the node is written with the next item); the bridge writes it now
    handled = 2;
  done:
    r = handled ? _edit_commit(e, e->g.node_index, res) : dtb__err(DTB_E_RANGE, "liquify holds %d nodes at most", MAX_NODES);
  }
  g_free(e);
  return r;
}

static int _act_nodes(dt_iop_module_t *m, JsonObject *a, char **res)
{
  _edit_t *e = g_new0(_edit_t, 1);
  const int r = _edit_begin(m, a, e, FALSE);
  if(!r) *res = _answer(&e->s, &e->p, -1);
  g_free(e);
  return r;
}

int dtb__module_action_p6i(dt_iop_module_t *m, const char *action, JsonObject *args, char **result)
{
  if(!dt_iop_module_is(m, "liquify")) return 1;
  if(!strcmp(action, "nodes")) return _act_nodes(m, args, result);
  if(!strcmp(action, "add_point")) return _act_add_point(m, args, result);
  if(!strcmp(action, "add_path")) return _act_add_path(m, args, result);
  if(!strcmp(action, "move")) return _act_move(m, args, result);
  if(!strcmp(action, "warp_type")) return _act_warp_type(m, args, result);
  if(!strcmp(action, "node_type")) return _act_node_type(m, args, result);
  if(!strcmp(action, "delete")) return _act_delete(m, args, result);
  if(!strcmp(action, "segment")) return _act_segment(m, args, result);
  if(!strcmp(action, "add_node")) return _act_add_node(m, args, result);
  return 1;
}
