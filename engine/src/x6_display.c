// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Engine bridge: the darkroom's viewing aids for one render (brief X6,
 * render option "display", engine-api.md 6.1).
 *
 * Desktop's clipping indicator and raw overexposed indicator are two hidden
 * processing modules, iop/overexposed.c and iop/rawoverexposed.c, near the
 * end of the pipe (after finalscale, before gamma). They read their settings
 * from the develop object (dev->overexposed, dev->rawoverexposed, set by the
 * popovers of views/darkroom.c) and switch themselves on in commit_params()
 * only on the darkroom's full pipe with a GUI ("dt_pipe_is_full(pipe) &&
 * dev->gui_attached"). The bridge's pipes are export pipes, so the two
 * pieces are always off after a synchronisation.
 *
 * For the one render the bridge does what commit_params() would do on the
 * darkroom's full pipe with the indicator on, and nothing else changes:
 * - the settings go into dtb_S.dev.overexposed / .rawoverexposed (put back
 *   afterwards; dt_dev_cleanup writes them to darktablerc);
 * - the piece is switched on, with a hash changed by the settings, as for
 *   the bypass (render.c): the pipe cache keys a line by the hashes of the
 *   pieces before it, so the plain render's lines are not reused;
 * - for the raw indicator dev->full.pipe is the pipe that renders: its
 *   process() finds each output pixel's raw photosite with
 *   dt_dev_distort_backtransform_plus(dev, dev->full.pipe, ...), and the
 *   raw buffer it reads is DT_MIPMAP_FULL. That works only on a pipe whose
 *   input is the full raw, so a preview with the raw indicator is rendered
 *   on the bridge's full pipe at the preview's scale (render.c).
 *   rawoverexposed's commit_params() also requires a raw (uint16 with CFA
 *   filters, not 4Bayer); the bridge keeps those conditions, so on other
 *   images the option does nothing.
 *
 * Focus peaking: desktop draws it over the darkroom's picture with
 * dt_focuspeaking() (common/focus_peaking.h, a static inline function that
 * takes the displayed 8-bit buffer and a cairo context). The bridge calls
 * the same function on the 8-bit picture it returns, drawing into it through
 * a cairo image surface (cairo's ARGB32 is B, G, R, A in memory, so R and B
 * are swapped around the call; the sharpness measure is the same for any
 * channel order). darktable.gui->filter_image is the only GUI field it
 * reads: a zeroed stand-in with CAIRO_FILTER_GOOD while it runs.
 */
#include "dtb_internal.h"

#include "common/math.h"
#include "control/control.h"
#include "gui/gtk.h"
// after the three above: it uses their functions without including them
#include "common/focus_peaking.h"

#include <cairo.h>
#include <math.h>
#include <string.h>

static const char *const _clip_modes[] = { "gamut", "any_rgb", "luminance", "saturation" };
static const char *const _clip_schemes[] = { "black_white", "red_blue", "purple_green" };
static const char *const _raw_modes[] = { "cfa", "solid", "false_color" };
static const char *const _raw_colors[] = { "red", "green", "blue", "black" };

static int _pick(JsonObject *o, const char *member, const char *const *names, const int n, int *out)
{
  if(!json_object_has_member(o, member)) return DTB_OK;
  JsonNode *v = json_object_get_member(o, member);
  if(!JSON_NODE_HOLDS_VALUE(v) || json_node_get_value_type(v) != G_TYPE_STRING)
    return dtb__err(DTB_E_TYPE, "display: %s must be a string", member);
  const char *s = json_node_get_string(v);
  for(int k = 0; k < n; k++)
    if(!strcmp(s, names[k]))
    {
      *out = k;
      return DTB_OK;
    }
  return dtb__err(DTB_E_ARG, "display: unknown %s \"%s\"", member, s);
}

static int _number(JsonObject *o, const char *member, const double lo, const double hi, float *out)
{
  if(!json_object_has_member(o, member)) return DTB_OK;
  JsonNode *v = json_object_get_member(o, member);
  const GType t = JSON_NODE_HOLDS_VALUE(v) ? json_node_get_value_type(v) : G_TYPE_INVALID;
  if(t != G_TYPE_DOUBLE && t != G_TYPE_INT64) return dtb__err(DTB_E_TYPE, "display: %s must be a number", member);
  const double d = json_node_get_double(v);
  if(!(d >= lo && d <= hi)) return dtb__err(DTB_E_ARG, "display: %s %g outside %g..%g", member, d, lo, hi);
  *out = (float)d;
  return DTB_OK;
}

int dtb__display_opts_from(JsonNode *n, dtb_render_opts_t *out)
{
  // desktop's defaults (views/darkroom.c, darktableconfig.xml.in): full gamut, red & blue, -12.69 EV, 99.99 %;
  // mark with CFA colour, red, threshold 1.0
  out->clip_on = FALSE;
  out->clip_mode = DT_CLIPPING_PREVIEW_GAMUT;
  out->clip_scheme = DT_DEV_OVEREXPOSED_REDBLUE;
  out->clip_lower = -12.69f;
  out->clip_upper = 99.99f;
  out->raw_on = FALSE;
  out->raw_mode = DT_DEV_RAWOVEREXPOSED_MODE_MARK_CFA;
  out->raw_color = DT_DEV_RAWOVEREXPOSED_RED;
  out->raw_threshold = 1.0f;
  out->focus_peaking = FALSE;
  if(!n || JSON_NODE_HOLDS_NULL(n)) return DTB_OK;
  if(!JSON_NODE_HOLDS_OBJECT(n)) return dtb__err(DTB_E_TYPE, "display must be an object");
  JsonObject *o = json_node_get_object(n);
  int r = DTB_OK;
  if(json_object_has_member(o, "clipping") && !JSON_NODE_HOLDS_NULL(json_object_get_member(o, "clipping")))
  {
    JsonNode *c = json_object_get_member(o, "clipping");
    if(!JSON_NODE_HOLDS_OBJECT(c)) return dtb__err(DTB_E_TYPE, "display: clipping must be an object or null");
    JsonObject *co = json_node_get_object(c);
    out->clip_on = TRUE;
    if(!r) r = _pick(co, "mode", _clip_modes, G_N_ELEMENTS(_clip_modes), &out->clip_mode);
    if(!r) r = _pick(co, "scheme", _clip_schemes, G_N_ELEMENTS(_clip_schemes), &out->clip_scheme);
    if(!r) r = _number(co, "lower", -30.0, 0.0, &out->clip_lower);
    if(!r) r = _number(co, "upper", 0.0, 100.0, &out->clip_upper);
  }
  if(!r && json_object_has_member(o, "raw_overexposed")
     && !JSON_NODE_HOLDS_NULL(json_object_get_member(o, "raw_overexposed")))
  {
    JsonNode *c = json_object_get_member(o, "raw_overexposed");
    if(!JSON_NODE_HOLDS_OBJECT(c)) return dtb__err(DTB_E_TYPE, "display: raw_overexposed must be an object or null");
    JsonObject *co = json_node_get_object(c);
    out->raw_on = TRUE;
    if(!r) r = _pick(co, "mode", _raw_modes, G_N_ELEMENTS(_raw_modes), &out->raw_mode);
    if(!r) r = _pick(co, "color", _raw_colors, G_N_ELEMENTS(_raw_colors), &out->raw_color);
    if(!r) r = _number(co, "threshold", 0.0, 2.0, &out->raw_threshold);
  }
  if(!r && json_object_has_member(o, "focus_peaking"))
  {
    JsonNode *f = json_object_get_member(o, "focus_peaking");
    if(!JSON_NODE_HOLDS_VALUE(f) || json_node_get_value_type(f) != G_TYPE_BOOLEAN)
      return dtb__err(DTB_E_TYPE, "display: focus_peaking must be true or false");
    out->focus_peaking = json_node_get_boolean(f);
  }
  return r;
}

gboolean dtb__display_raw_possible(void)
{
  const dt_image_t *img = &dtb_S.dev.image_storage;
  // rawoverexposed.c commit_params: uint16 raw data with CFA filters, not 4Bayer
  return (img->flags & DT_IMAGE_4BAYER) == 0 && img->buf_dsc.datatype == TYPE_UINT16 && img->buf_dsc.filters != 0;
}

void dtb__display_begin(dtb_pipe_t *p, const dtb_render_opts_t *o, dtb_display_t *d)
{
  memset(d, 0, sizeof(*d));
  if(!o || (!o->clip_on && !o->raw_on)) return;
  dt_develop_t *dev = &dtb_S.dev;
  d->active = TRUE;
  d->saved_full_pipe = dev->full.pipe;
  d->clip[0] = dev->overexposed.enabled;
  d->clip[1] = dev->overexposed.colorscheme;
  d->clip[2] = dev->overexposed.mode;
  d->clipf[0] = dev->overexposed.lower;
  d->clipf[1] = dev->overexposed.upper;
  d->raw[0] = dev->rawoverexposed.enabled;
  d->raw[1] = dev->rawoverexposed.mode;
  d->raw[2] = dev->rawoverexposed.colorscheme;
  d->rawf = dev->rawoverexposed.threshold;

  dev->overexposed.enabled = o->clip_on;
  dev->overexposed.colorscheme = o->clip_scheme;
  dev->overexposed.mode = o->clip_mode;
  dev->overexposed.lower = o->clip_lower;
  dev->overexposed.upper = o->clip_upper;
  const gboolean raw = o->raw_on && dtb__display_raw_possible();
  dev->rawoverexposed.enabled = raw;
  dev->rawoverexposed.mode = o->raw_mode;
  dev->rawoverexposed.colorscheme = o->raw_color;
  dev->rawoverexposed.threshold = o->raw_threshold;
  if(raw) dev->full.pipe = &p->pipe;

  for(GList *n = p->pipe.nodes; n; n = g_list_next(n))
  {
    dt_dev_pixelpipe_iop_t *piece = n->data;
    const gboolean clip = o->clip_on && dt_iop_module_is(piece->module, "overexposed");
    const gboolean rawp = raw && dt_iop_module_is(piece->module, "rawoverexposed");
    if((!clip && !rawp) || d->n >= 2 || piece->enabled) continue;
    d->piece[d->n] = piece;
    d->hash[d->n] = piece->hash;
    d->n++;
    piece->enabled = TRUE;
    static const char tag[] = "dtbridge display";
    dt_hash_t h = dt_hash(piece->hash, tag, sizeof(tag));
    if(clip)
    {
      const float v[4] = { (float)o->clip_mode, (float)o->clip_scheme, o->clip_lower, o->clip_upper };
      h = dt_hash(h, v, sizeof(v));
    }
    else
    {
      const float v[3] = { (float)o->raw_mode, (float)o->raw_color, o->raw_threshold };
      h = dt_hash(h, v, sizeof(v));
    }
    piece->hash = h;
  }
}

void dtb__display_end(dtb_display_t *d)
{
  if(!d->active) return;
  for(int k = 0; k < d->n; k++)
  {
    d->piece[k]->enabled = FALSE;
    d->piece[k]->hash = d->hash[k];
  }
  dt_develop_t *dev = &dtb_S.dev;
  dev->full.pipe = d->saved_full_pipe;
  dev->overexposed.enabled = d->clip[0];
  dev->overexposed.colorscheme = d->clip[1];
  dev->overexposed.mode = d->clip[2];
  dev->overexposed.lower = d->clipf[0];
  dev->overexposed.upper = d->clipf[1];
  dev->rawoverexposed.enabled = d->raw[0];
  dev->rawoverexposed.mode = d->raw[1];
  dev->rawoverexposed.colorscheme = d->raw[2];
  dev->rawoverexposed.threshold = d->rawf;
  memset(d, 0, sizeof(*d));
}

static dt_gui_gtk_t g_peak_gui;

void dtb__focus_peaking(uint8_t *rgba, const int w, const int h)
{
  // dt_focuspeaking reads two pixels on every side; smaller pictures have nothing to mark
  if(!rgba || w < 8 || h < 8) return;
  const size_t n = (size_t)w * h;
  const int stride = cairo_format_stride_for_width(CAIRO_FORMAT_ARGB32, w);
  if(stride != 4 * w) return;
  for(size_t k = 0; k < n; k++)
  {
    const uint8_t r = rgba[4 * k];
    rgba[4 * k] = rgba[4 * k + 2];
    rgba[4 * k + 2] = r;
  }
  cairo_surface_t *s = cairo_image_surface_create_for_data(rgba, CAIRO_FORMAT_ARGB32, w, h, stride);
  cairo_t *cr = cairo_create(s);
  dt_gui_gtk_t *gui = darktable.gui;
  if(!gui)
  {
    memset(&g_peak_gui, 0, sizeof(g_peak_gui));
    g_peak_gui.filter_image = CAIRO_FILTER_GOOD;
    darktable.gui = &g_peak_gui;
  }
  dt_focuspeaking(cr, w, h, rgba);
  darktable.gui = gui;
  cairo_surface_flush(s);
  cairo_destroy(cr);
  cairo_surface_destroy(s);
  for(size_t k = 0; k < n; k++)
  {
    const uint8_t b = rgba[4 * k];
    rgba[4 * k] = rgba[4 * k + 2];
    rgba[4 * k + 2] = b;
    rgba[4 * k + 3] = 255;
  }
}
