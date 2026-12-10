// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Engine bridge: a module's own "display mask" views for one render (P12d,
 * engine-api.md 6.8).
 *
 * Desktop has views a module draws itself, from a button in its panel: tone
 * equalizer's "display exposure mask", saturation curve's "display
 * saturation mask", filmic's "display highlight reconstruction mask", color
 * zones' "display selection", highlights' four "visualize" quads, demosaic's
 * three, color balance rgb's three mask quads and retouch's "display wavelet
 * scale" (with its auto levels). Each module draws them in its process()
 * only when the darkroom has a GUI (dev->gui_attached), on the full pipe
 * (dt_pipe_is_full), reading a flag in its interface data (self->gui_data),
 * which the bridge, having no GTK panel, does not have.
 *
 * For the one render the bridge gives the module what it reads, and nothing
 * else changes:
 * - interface data: a zeroed block shaped as the module's own gui_data
 *   struct (the head of each struct below is copied verbatim from the pinned
 *   module, so the fields sit where the module's code looks; the block is
 *   64 KiB larger than the copy, so a field behind it reads zero), with the
 *   flag set as the desktop's button callback sets it;
 * - dev->gui_attached, dev->gui_module and dev->full.pipe as for the mask
 *   overlay (maskdisplay.c), and, for that module's process() alone, the
 *   pipe's type is the darkroom's full pipe (DT_DEV_PIXELPIPE_FULL) and
 *   gui_attached stays on (times.c hides it from every other module);
 * - the module's gui_lock, a recursive lock as dt_iop_gui_init makes it;
 * - darktable.gui, when there is none, for color balance rgb (its checker
 *   size is DT_PIXEL_APPLY_DPI) and retouch (DT_IN_GUI_UPDATE): a zeroed
 *   dt_gui_gtk_t with desktop's 96 dpi, for that module's process() alone.
 *
 * Behind a module that asked for a view (pipe->mask_display set), the
 * darkroom's full pipe processes only distorting modules
 * (pixelpipe_hb.c dt_dev_pixelpipe_process_rec, visualize_mask): every
 * other module with the same input and output window and pixel size hands
 * its input on unchanged, labelled with its input's colour space. The
 * bridge's pipe is an export pipe, where that path is off, so times.c asks
 * dtb__module_view_process to do the same: copy the input, converted to the
 * colour space the module's output is labelled with (the pipe converts it
 * back for the next module as for any module). gamma then draws the view
 * as on desktop (its yellow overlay for DT_DEV_PIXELPIPE_DISPLAY_MASK).
 * Filmic and color balance rgb draw their view as their output and leave
 * mask_display alone, so the modules behind them run as on desktop.
 *
 * Retouch's auto levels: desktop's "auto levels" button sets
 * preview_auto_levels = 1; process() computes the levels of the shown scale,
 * uses them and leaves them in g->preview_levels with preview_auto_levels =
 * 2, which the GUI then writes into the parameters (rt_develop_ui_pipe_
 * finished_callback). The bridge's module action "auto_levels" does the same.
 */
#include "dtb_internal.h"

#include "common/imagebuf.h"
#include "common/iop_profile.h"
#include "develop/format.h"
#include "develop/preview_data.h"
#include "gui/draw.h"
#include "gui/gtk.h"

// ---- copied verbatim from src/iop/toneequal.c
#define UI_SAMPLES 256 // 128 is a bit small for 4K resolution
#define CHANNELS 9
#define PIXEL_CHAN 8
typedef struct dt_iop_toneequalizer_gui_data_t
{
  // Mem arrays 64-bytes aligned - contiguous memory
  float factors[PIXEL_CHAN] DT_ALIGNED_ARRAY;
  float gui_lut[UI_SAMPLES] DT_ALIGNED_ARRAY; // LUT for the UI graph
  float interpolation_matrix[CHANNELS * PIXEL_CHAN] DT_ALIGNED_ARRAY;
  int histogram[UI_SAMPLES] DT_ALIGNED_ARRAY; // histogram for the UI graph
  float temp_user_params[CHANNELS] DT_ALIGNED_ARRAY;
  float cursor_exposure; // store the exposure value at current cursor position
  float step; // scrolling step

  // 14 int to pack - contiguous memory
  gboolean mask_display;
  int max_histogram;
  int buf_width;
  int buf_height;
  int cursor_pos_x;
  int cursor_pos_y;
  int pipe_order;

  // 6 uint64 to pack - contiguous-ish memory
  dt_hash_t ui_preview_hash;
  size_t full_preview_buf_width, full_preview_buf_height;

  // shared preview pipe under-cursor data (buffer + freshness hash)
  dt_preview_data_t pd;

  // Misc stuff, contiguity, length and alignment unknown
  float scale;
  float sigma;
  float histogram_average;
  float histogram_first_decile;
  float histogram_last_decile;

  // Heap arrays, 64 bits-aligned, unknown length
  float *full_preview_buf;
// end of copy (the rest of the struct is GTK widgets and drawing caches)
} dt_iop_toneequalizer_gui_data_t;

// ---- copied verbatim from src/iop/satcurvergb.c
#define DT_IOP_SATCURVE_RES 256
#define DT_IOP_SATCURVE_HIST_RES 256
#define DT_IOP_SATCURVE_CHANNELS 2
typedef enum dt_iop_satcurve_channel_t
{
  DT_IOP_SATCURVE_CHANNEL_SATURATION = 0,
  DT_IOP_SATCURVE_CHANNEL_BRILLIANCE = 1
} dt_iop_satcurve_channel_t;
typedef struct dt_iop_satcurve_gui_channel_t
{
  dt_draw_curve_t *curve;
  int curve_num_nodes;
  int curve_type;
  float draw_ys[DT_IOP_SATCURVE_RES];
} dt_iop_satcurve_gui_channel_t;
typedef struct dt_iop_satcurve_gui_data_t
{
  GtkDrawingArea *area;
  GtkWidget *colorpicker;
  GtkWidget *formula;
  GtkWidget *show_saturation_mask;
  GtkNotebook *notebook;

  GtkWidget *use_guided_filter;
  GtkWidget *gf_radius;
  GtkWidget *gf_feathering;
  GtkWidget *gf_protect_center;
  GtkWidget *gf_protect_width;
  GtkWidget *noise_protection;
  dt_gui_collapsible_section_t gf_section;

  dt_iop_satcurve_gui_channel_t channel[DT_IOP_SATCURVE_CHANNELS];
  dt_iop_satcurve_channel_t active_channel;
  int selected;
  gboolean dragging;

  float histogram[DT_IOP_SATCURVE_HIST_RES];
  float histogram_max;
  dt_pthread_mutex_t histogram_lock;

  gboolean picker_valid;
  float picked_s;
  float picked_s_min;
  float picked_s_max;

  gboolean mask_display;
} dt_iop_satcurve_gui_data_t;
// end of copy

// ---- copied verbatim from src/iop/filmicrgb.c
typedef enum dt_iop_filmicrgb_curve_type_t
{
  DT_FILMIC_CURVE_POLY_4 = 0, // $DESCRIPTION: "hard"
  DT_FILMIC_CURVE_POLY_3 = 1,  // $DESCRIPTION: "soft"
  DT_FILMIC_CURVE_RATIONAL = 2, // $DESCRIPTION: "safe"
} dt_iop_filmicrgb_curve_type_t;
typedef struct dt_iop_filmic_rgb_spline_t
{
  dt_aligned_pixel_t M1, M2, M3, M4, M5;                    // factors for the interpolation polynom
  float latitude_min, latitude_max;                         // bounds of the latitude == linear part by design
  float y[5];                                               // controls nodes
  float x[5];                                               // controls nodes
  dt_iop_filmicrgb_curve_type_t type[2];
} dt_iop_filmic_rgb_spline_t;
typedef struct dt_iop_filmicrgb_gui_data_t
{
  GtkWidget *white_point_source;
  GtkWidget *grey_point_source;
  GtkWidget *black_point_source;
  GtkWidget *reconstruct_threshold, *reconstruct_bloom_vs_details, *reconstruct_grey_vs_color,
      *reconstruct_structure_vs_texture, *reconstruct_feather;
  GtkWidget *show_highlight_mask;
  GtkWidget *security_factor;
  GtkWidget *auto_button;
  GtkWidget *grey_point_target;
  GtkWidget *white_point_target;
  GtkWidget *black_point_target;
  GtkWidget *output_power;
  GtkWidget *latitude;
  GtkWidget *contrast;
  GtkWidget *saturation;
  GtkWidget *balance;
  GtkWidget *preserve_color;
  GtkWidget *autoset_display_gamma;
  GtkWidget *shadows, *highlights;
  GtkWidget *version;
  GtkWidget *auto_hardness;
  GtkWidget *custom_grey;
  GtkWidget *high_quality_reconstruction;
  GtkWidget *noise_level, *noise_distribution;
  GtkWidget *compensate_icc_black;
  GtkWidget *enable_highlight_reconstruction;
  GtkNotebook *notebook;
  GtkDrawingArea *area;
  struct dt_iop_filmic_rgb_spline_t spline DT_ALIGNED_ARRAY;
  gint show_mask;
// end of copy (the rest is the graph's state)
} dt_iop_filmicrgb_gui_data_t;

// ---- copied verbatim from src/iop/colorzones.c
#define DT_IOP_COLORZONES_RES 256
typedef enum dt_iop_colorzones_channel_t
{
  DT_IOP_COLORZONES_L = 0, // $DESCRIPTION: "lightness"
  DT_IOP_COLORZONES_C = 1, // $DESCRIPTION: "chroma"
  DT_IOP_COLORZONES_h = 2, // $DESCRIPTION: "hue"
  DT_IOP_COLORZONES_MAX_CHANNELS = 3
} dt_iop_colorzones_channel_t;
typedef struct dt_iop_colorzones_gui_data_t
{
  dt_draw_curve_t *minmax_curve[DT_IOP_COLORZONES_MAX_CHANNELS]; // curve for gui to draw
  int minmax_curve_nodes[DT_IOP_COLORZONES_MAX_CHANNELS];
  int minmax_curve_type[DT_IOP_COLORZONES_MAX_CHANNELS];
  GtkBox *hbox;
  GtkDrawingArea *area;
  GtkWidget *bottom_area;
  GtkNotebook *channel_tabs;
  GtkWidget *select_by;
  GtkWidget *strength;
  GtkWidget *interpolator; // curve type
  GtkWidget *mode;
  GtkWidget *bt_showmask;
  double mouse_x, mouse_y;
  float mouse_radius;
  int selected;
  int dragging;
  int x_move;
  GtkWidget *colorpicker;
  GtkWidget *colorpicker_set_values;
  GtkWidget *chk_edit_by_area;
  dt_iop_colorzones_channel_t channel;
  float draw_ys[DT_IOP_COLORZONES_MAX_CHANNELS][DT_IOP_COLORZONES_RES];
  float draw_min_ys[DT_IOP_COLORZONES_RES];
  float draw_max_ys[DT_IOP_COLORZONES_RES];
  float zoom_factor;
  float offset_x, offset_y;
  int edit_by_area;
  gboolean display_mask;
} dt_iop_colorzones_gui_data_t;
// end of copy

// ---- copied verbatim from src/iop/highlights.c
typedef enum dt_highlights_mask_t
{
  DT_HIGHLIGHTS_MASK_OFF,
  DT_HIGHLIGHTS_MASK_COMBINE,
  DT_HIGHLIGHTS_MASK_CANDIDATING,
  DT_HIGHLIGHTS_MASK_STRENGTH,
  DT_HIGHLIGHTS_MASK_CLIPPED
} dt_highlights_mask_t;
typedef struct dt_iop_highlights_gui_data_t
{
  GtkWidget *clip;
  GtkWidget *mode;
  GtkWidget *noise_level;
  GtkWidget *iterations;
  GtkWidget *scales;
  GtkWidget *solid_color;
  GtkWidget *candidating;
  GtkWidget *combine;
  GtkWidget *recovery;
  GtkWidget *strength;
  dt_highlights_mask_t hlr_mask_mode;
  dt_aligned_pixel_t oppchroma;
  gboolean oppclipped;
  dt_hash_t opphash;
  gboolean oppresult;
  gboolean opprequest;
} dt_iop_highlights_gui_data_t;
// end of copy

// ---- copied verbatim from src/iop/demosaic.c
typedef struct dt_iop_demosaic_gui_data_t
{
  GtkWidget *median_thrs;
  GtkWidget *greeneq;
  GtkWidget *color_smoothing;
  GtkWidget *demosaic_method_bayer;
  GtkWidget *demosaic_method_xtrans;
  GtkWidget *demosaic_method_bayerfour;
  GtkWidget *demosaic_method_mono;
  GtkWidget *dual_thrs;
  GtkWidget *lmmse_refine;
  GtkWidget *cs_thrs;
  GtkWidget *cs_radius;
  GtkWidget *cs_boost;
  GtkWidget *cs_iter;
  GtkWidget *cs_center;
  GtkWidget *cs_enabled;
  dt_gui_collapsible_section_t capture;
  gboolean cs_mask;
  gboolean dual_mask;
  gboolean cs_boost_mask;
  gboolean autotune_request;
  gboolean autotune_result;
  float new_radius;
  float new_thrs;
} dt_iop_demosaic_gui_data_t;
// end of copy

// ---- copied verbatim from src/iop/colorbalancergb.c
typedef enum dt_iop_colorbalancergb_mask_data_t
{
  MASK_SHADOWS = 0,
  MASK_MIDTONES = 1,
  MASK_HIGHLIGHTS = 2,
  MASK_NONE
} dt_iop_colorbalancergb_mask_data_t;
typedef struct dt_iop_colorbalancergb_gui_data_t
{
  GtkWidget *shadows_H, *midtones_H, *highlights_H, *global_H;
  GtkWidget *shadows_C, *midtones_C, *highlights_C, *global_C;
  GtkWidget *shadows_Y, *midtones_Y, *highlights_Y, *global_Y;
  GtkWidget *shadows_weight, *mask_grey_fulcrum, *highlights_weight;
  GtkWidget *chroma_highlights, *chroma_global, *chroma_shadows, *chroma_midtones, *vibrance;
  GtkWidget *contrast, *grey_fulcrum, *white_fulcrum;
  GtkWidget *saturation_global, *saturation_highlights, *saturation_midtones, *saturation_shadows;
  GtkWidget *brilliance_global, *brilliance_highlights, *brilliance_midtones, *brilliance_shadows;
  GtkWidget *saturation_formula;
  GtkWidget *hue_angle;
  GtkDrawingArea *area;
  GtkNotebook *notebook;
  GtkWidget *checker_color_1_picker, *checker_color_2_picker, *checker_size;
  gboolean mask_display;
  dt_iop_colorbalancergb_mask_data_t mask_type;
  const dt_iop_order_iccprofile_info_t *sliders_output_profile;
} dt_iop_colorbalancergb_gui_data_t;
// end of copy

// ---- copied verbatim from src/iop/retouch.c
typedef struct dt_iop_retouch_gui_data_t
{
  int copied_scale; // scale to be copied to another scale
  gboolean mask_display; // should we expose masks?
  gboolean suppress_mask;    // do not process masks
  gboolean display_wavelet_scale; // display current wavelet scale
  int displayed_wavelet_scale; // was display wavelet scale already used?
  int preview_auto_levels;   // should we calculate levels automatically?
  float preview_levels[3];   // values for the levels
  int first_scale_visible;   // 1st scale visible at current zoom level
// end of copy (the rest is GTK widgets)
} dt_iop_retouch_gui_data_t;

#define _SLACK (64 * 1024)

typedef struct _view_t
{
  const char *op;
  const char *view;
  size_t size;          // of the copied struct
  gboolean fake_gui;    // darktable.gui for its process()
  void (*set)(void *g, dt_iop_module_t *m);
} _view_t;

static void _toneeq(void *g, dt_iop_module_t *m)
{
  dt_iop_toneequalizer_gui_data_t *t = g;
  t->mask_display = TRUE;
  // toneequal.c process: another order invalidates the preview pipe's cache (dt_preview_data_invalidate)
  t->pipe_order = m->iop_order;
  t->ui_preview_hash = DT_INVALID_HASH;
}
static void _satcurve(void *g, dt_iop_module_t *m) { ((dt_iop_satcurve_gui_data_t *)g)->mask_display = TRUE; }
static void _filmic(void *g, dt_iop_module_t *m) { ((dt_iop_filmicrgb_gui_data_t *)g)->show_mask = TRUE; }
static void _colorzones(void *g, dt_iop_module_t *m) { ((dt_iop_colorzones_gui_data_t *)g)->display_mask = TRUE; }
static void _hl_clipped(void *g, dt_iop_module_t *m) { ((dt_iop_highlights_gui_data_t *)g)->hlr_mask_mode = DT_HIGHLIGHTS_MASK_CLIPPED; }
static void _hl_combine(void *g, dt_iop_module_t *m) { ((dt_iop_highlights_gui_data_t *)g)->hlr_mask_mode = DT_HIGHLIGHTS_MASK_COMBINE; }
static void _hl_candidating(void *g, dt_iop_module_t *m) { ((dt_iop_highlights_gui_data_t *)g)->hlr_mask_mode = DT_HIGHLIGHTS_MASK_CANDIDATING; }
static void _hl_strength(void *g, dt_iop_module_t *m) { ((dt_iop_highlights_gui_data_t *)g)->hlr_mask_mode = DT_HIGHLIGHTS_MASK_STRENGTH; }
static void _dm_dual(void *g, dt_iop_module_t *m) { ((dt_iop_demosaic_gui_data_t *)g)->dual_mask = TRUE; }
static void _dm_sharpened(void *g, dt_iop_module_t *m) { ((dt_iop_demosaic_gui_data_t *)g)->cs_mask = TRUE; }
static void _dm_radius(void *g, dt_iop_module_t *m) { ((dt_iop_demosaic_gui_data_t *)g)->cs_boost_mask = TRUE; }
static void _cb(void *g, dt_iop_colorbalancergb_mask_data_t t)
{
  ((dt_iop_colorbalancergb_gui_data_t *)g)->mask_display = TRUE;
  ((dt_iop_colorbalancergb_gui_data_t *)g)->mask_type = t;
}
static void _cb_shadows(void *g, dt_iop_module_t *m) { _cb(g, MASK_SHADOWS); }
static void _cb_midtones(void *g, dt_iop_module_t *m) { _cb(g, MASK_MIDTONES); }
static void _cb_highlights(void *g, dt_iop_module_t *m) { _cb(g, MASK_HIGHLIGHTS); }
static void _rt_scale(void *g, dt_iop_module_t *m) { ((dt_iop_retouch_gui_data_t *)g)->display_wavelet_scale = TRUE; }
static void _rt_auto(void *g, dt_iop_module_t *m)
{
  ((dt_iop_retouch_gui_data_t *)g)->display_wavelet_scale = TRUE;
  ((dt_iop_retouch_gui_data_t *)g)->preview_auto_levels = 1;
}

#define V(op, view, type, fake, fn) { op, view, sizeof(type), fake, fn }
static const _view_t _views[] = {
  V("toneequal", "mask", dt_iop_toneequalizer_gui_data_t, FALSE, _toneeq),
  V("satcurvergb", "mask", dt_iop_satcurve_gui_data_t, FALSE, _satcurve),
  V("filmicrgb", "mask", dt_iop_filmicrgb_gui_data_t, FALSE, _filmic),
  V("colorzones", "mask", dt_iop_colorzones_gui_data_t, FALSE, _colorzones),
  V("highlights", "clipped", dt_iop_highlights_gui_data_t, FALSE, _hl_clipped),
  V("highlights", "combine", dt_iop_highlights_gui_data_t, FALSE, _hl_combine),
  V("highlights", "candidating", dt_iop_highlights_gui_data_t, FALSE, _hl_candidating),
  V("highlights", "strength", dt_iop_highlights_gui_data_t, FALSE, _hl_strength),
  V("demosaic", "dual", dt_iop_demosaic_gui_data_t, FALSE, _dm_dual),
  V("demosaic", "sharpened", dt_iop_demosaic_gui_data_t, FALSE, _dm_sharpened),
  V("demosaic", "radius", dt_iop_demosaic_gui_data_t, FALSE, _dm_radius),
  V("colorbalancergb", "shadows", dt_iop_colorbalancergb_gui_data_t, TRUE, _cb_shadows),
  V("colorbalancergb", "midtones", dt_iop_colorbalancergb_gui_data_t, TRUE, _cb_midtones),
  V("colorbalancergb", "highlights", dt_iop_colorbalancergb_gui_data_t, TRUE, _cb_highlights),
  V("retouch", "wavelet scale", dt_iop_retouch_gui_data_t, TRUE, _rt_scale),
  V("retouch", "auto levels", dt_iop_retouch_gui_data_t, TRUE, _rt_auto),
};
#undef V

dt_iop_module_t *dtb__module_view = NULL;
static const _view_t *g_view = NULL;
static void *g_gui = NULL;          // the zeroed interface data
static dt_iop_gui_data_t *g_saved_gui = NULL;
static dt_gui_gtk_t g_fake_gtk;
static dt_pthread_mutex_t g_saved_lock;
static gboolean g_levels_valid = FALSE;
static float g_levels[3];

int dtb__module_view_find(const char *op, const char *view)
{
  for(size_t k = 0; k < G_N_ELEMENTS(_views); k++)
    if(!strcmp(_views[k].op, op) && !strcmp(_views[k].view, view)) return (int)k;
  return -1;
}

int dtb__module_view_begin(dtb_pipe_t *p, dt_iop_module_t *m, int view, dtb_mask_display_t *md)
{
  if(view < 0 || view >= (int)G_N_ELEMENTS(_views) || strcmp(_views[view].op, m->op))
    return dtb__err(DTB_E_ARG, "%s has no such view", m->op);
  dt_dev_pixelpipe_iop_t *piece = NULL;
  for(GList *n = p->pipe.nodes; n; n = g_list_next(n))
    if(((dt_dev_pixelpipe_iop_t *)n->data)->module == m) piece = n->data;
  if(!piece || !piece->enabled) return dtb__err(DTB_E_ARG, "%s %d is switched off", m->op, m->multi_priority);
  void *g = g_try_malloc0(_views[view].size + _SLACK);
  if(!g) return dtb__err(DTB_E_ENGINE, "out of memory");
  _views[view].set(g, m);
  // the module runs again for the view, as for the mask overlay (maskdisplay.c)
  static guint64 serial = 0;
  serial++;
  md->piece = piece;
  md->hash = piece->hash;
  piece->hash = dt_hash(piece->hash, &serial, sizeof(serial));
  md->active = TRUE;
  md->pipe = p;
  md->module = m;
  md->saved[0] = dtb_S.dev.gui_module;
  md->saved[1] = dtb_S.dev.full.pipe;
  md->saved_int[0] = dtb_S.dev.gui_attached;
  md->saved_int[1] = m->request_mask_display;
  md->saved_int[2] = p->pipe.store_all_raster_masks;
  md->saved_int[3] = darktable.opencl ? darktable.opencl->enabled : FALSE;
  md->saved_int[4] = 1;  // a module view (dtb__mask_display_end)
  dtb_S.dev.gui_module = m;
  dtb_S.dev.full.pipe = &p->pipe;
  dtb_S.dev.gui_attached = TRUE;
  if(darktable.opencl) darktable.opencl->enabled = FALSE;
  g_saved_gui = m->gui_data;
  m->gui_data = g;
  // the module's gui_lock is made in dt_iop_gui_init (imageop.c), which the bridge never runs: as there, a recursive
  // lock (toneequal.c process takes it again inside its critical section, hash_set_get)
  memcpy(&g_saved_lock, &m->gui_lock, sizeof(g_saved_lock));
  dt_pthread_recursive_mutex_init(&m->gui_lock);
  g_gui = g;
  g_view = &_views[view];
  g_levels_valid = FALSE;
  dtb__module_view = m;
  dtb__mask_display_active = TRUE;
  return DTB_OK;
}

void dtb__module_view_end(dtb_mask_display_t *md)
{
  dt_iop_module_t *m = md->module;
  if(g_view && !strcmp(g_view->op, "toneequal"))
    dt_free_align(((dt_iop_toneequalizer_gui_data_t *)g_gui)->full_preview_buf);
  if(g_view && !strcmp(g_view->op, "retouch"))
  {
    const dt_iop_retouch_gui_data_t *r = g_gui;
    if(r->preview_auto_levels == 2)
    {
      for(int k = 0; k < 3; k++) g_levels[k] = r->preview_levels[k];
      g_levels_valid = TRUE;
    }
  }
  m->gui_data = g_saved_gui;
  dt_pthread_mutex_destroy(&m->gui_lock);
  memcpy(&m->gui_lock, &g_saved_lock, sizeof(g_saved_lock));
  g_free(g_gui);
  g_gui = NULL;
  g_saved_gui = NULL;
  g_view = NULL;
  dtb__module_view = NULL;
}

gboolean dtb__module_view_process(dt_iop_module_t *self, dt_dev_pixelpipe_iop_t *piece, dtb__plain_f f,
                                  const void *const i, void *const o, const dt_iop_roi_t *const roi_in,
                                  const dt_iop_roi_t *const roi_out)
{
  if(!dtb__module_view) return FALSE;
  dt_dev_pixelpipe_t *pipe = piece->pipe;
  if(self == dtb__module_view)
  {
    // the view's module runs as in the darkroom's full pipe with its panel open
    const dt_dev_pixelpipe_type_t type = pipe->type;
    pipe->type = (type & ~DT_DEV_PIXELPIPE_ANY) | DT_DEV_PIXELPIPE_FULL;
    dt_gui_gtk_t *gtk = darktable.gui;
    if(!gtk && g_view && g_view->fake_gui)
    {
      memset(&g_fake_gtk, 0, sizeof(g_fake_gtk));
      g_fake_gtk.dpi = 96.0;
      g_fake_gtk.dpi_factor = 1.0;
      g_fake_gtk.ppd = g_fake_gtk.ppd_thb = 1.0;
      darktable.gui = &g_fake_gtk;
    }
    f(self, piece, i, o, roi_in, roi_out);
    darktable.gui = gtk;
    pipe->type = type;
    return TRUE;
  }
  // behind the view: as pixelpipe_hb.c's visualize_mask on the full pipe
  if(pipe->mask_display == DT_DEV_PIXELPIPE_DISPLAY_NONE || dt_iop_module_is_gamma(self)) return FALSE;
  if(self->operation_tags() & IOP_TAG_DISTORT) return FALSE;
  if(memcmp(roi_in, roi_out, sizeof(dt_iop_roi_t))) return FALSE;
  const size_t bpp = dt_iop_buffer_dsc_to_bpp(&piece->dsc_in);
  if(bpp != dt_iop_buffer_dsc_to_bpp(&piece->dsc_out)) return FALSE;
  const int ch = (int)(bpp / sizeof(float));
  const dt_iop_colorspace_type_t from = piece->dsc_in.cst, to = piece->dsc_out.cst;
  if(ch == 4 && from != to && from != IOP_CS_RAW && to != IOP_CS_RAW)
  {
    dt_iop_colorspace_type_t converted = from;
    dt_ioppr_transform_image_colorspace(self, i, o, roi_out->width, roi_out->height, from, to, &converted,
                                        dt_ioppr_get_pipe_work_profile_info(pipe));
    if(converted == to) return TRUE;
  }
  dt_iop_image_copy_by_size(o, i, roi_out->width, roi_out->height, ch);
  return TRUE;
}

/* retouch's "auto levels" (retouch.c rt_auto_levels_callback): one preview render with the wavelet scale shown and
 * preview_auto_levels = 1, then the levels it computed go into the params as desktop's
 * rt_develop_ui_pipe_finished_callback writes them; one history item. Answers {"preview_levels": [a, b, c]}. */
static int _act_auto_levels(dt_iop_module_t *m, JsonObject *a, char **res)
{
  if(dtb_S.read_only) return dtb__err(DTB_E_READ_ONLY, "session is read-only: its XMP failed the version guard");
  if(!m->enabled) return dtb__err(DTB_E_ARG, "retouch %d is switched off", m->multi_priority);
  gint64 size = 1024;
  if(a && json_object_has_member(a, "max_size")) size = json_object_get_int_member(a, "max_size");
  if(size < 16 || size > 8192) return dtb__err(DTB_E_ARG, "max_size outside 16..8192");
  char *opts = g_strdup_printf("{\"module_view\": {\"op\": \"%s\", \"priority\": %d, \"view\": \"auto levels\"}}",
                               m->op, m->multi_priority);
  uint8_t *buf = NULL;
  int w = 0, h = 0;
  int r = dtb_render_preview_ex((int)size, opts, &buf, &w, &h);
  g_free(opts);
  g_free(buf);
  if(r) return r;
  if(!g_levels_valid) return dtb__err(DTB_E_ENGINE, "retouch computed no levels");
  void *params = dtb__memdup(m->params, m->params_size);
  for(int k = 0; k < 3; k++)
  {
    char path[32];
    g_snprintf(path, sizeof(path), "preview_levels[%d]", k);
    dtb_field_ref_t f;
    if(dtb__field_resolve(m, params, path, &f) || f.f->header.type != DT_INTROSPECTION_TYPE_FLOAT)
    {
      g_free(params);
      return dtb__err(DTB_E_ENGINE, "retouch has no %s (upstream changed?)", path);
    }
    *(float *)f.p = g_levels[k];
  }
  dtb__change_begin(DTB_CHANGE_OTHER, m);
  memcpy(m->params, params, m->params_size);
  dtb__history_add(m, TRUE);
  dtb__change_end(DTB_CHANGE_OTHER, m);
  g_free(params);
  *res = g_strdup_printf("{\"preview_levels\": [%.9g, %.9g, %.9g]}", g_levels[0], g_levels[1], g_levels[2]);
  return DTB_OK;
}

int dtb__module_action_p12d(dt_iop_module_t *m, const char *action, JsonObject *args, char **result)
{
  if(dt_iop_module_is(m, "retouch") && !strcmp(action, "auto_levels")) return _act_auto_levels(m, args, result);
  return 1;
}
