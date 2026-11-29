// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Engine test C48 (brief P6g): colour harmonizer's "analyze": the hue histogram process() collects
 * (_update_histogram), then _auto_detect_callback with it (_apply_auto_detect_harmony, _auto_detect_harmony,
 * _score_harmony, get_harmony_nodes and the RYB tables of _build_hue_luts), copied verbatim by pickref_extract.py.
 */
#include "pickref_up_colorharmonizer_p6g_types.inc"
#include "pickref_stubs.h"
#include "pickref.h"

static float s_ucs_to_ryb_lut[COLORHARMONIZER_RYB_INVERSE_STEPS];
static float s_ryb_to_ucs_lut[COLORHARMONIZER_RYB_INVERSE_STEPS];
/* the module's gui_changed: for the rule and the anchor it shows and hides rows only */
static void gui_changed(dt_iop_module_t *self, GtkWidget *w, void *previous) { (void)self; (void)w; (void)previous; }
/* desktop's vectorscope and button state: not in the test */
#define _push_to_vectorscope(...) do {} while(0)
#define _set_auto_detect_button_state(...) do {} while(0)
#define g_idle_add(...) 0

#include "pickref_up_colorharmonizer_p6g_funcs.inc"

void pickref_colorharmonizer_analyze(dt_iop_module_t *self, dt_dev_pixelpipe_iop_t *piece, const float *ivoid,
                                     const dt_iop_roi_t *roi_in, void *params)
{
  static int luts = 0;
  if(!luts) { _build_hue_luts(); luts = 1; }
  dt_iop_colorharmonizer_gui_data_t *g = g_malloc0(sizeof(dt_iop_colorharmonizer_gui_data_t));
  int rule = 0;
  float anchor = 0.f;
  g->rule = (GtkWidget *)&rule;
  g->anchor_hue = (GtkWidget *)&anchor;
  dt_iop_module_t copy = *self;
  copy.gui_data = g;
  copy.params = params;
  // _update_histogram runs on desktop's preview pipe only: the bridge's pipe is an export pipe
  const dt_dev_pixelpipe_type_t t = piece->pipe->type;
  piece->pipe->type = DT_DEV_PIXELPIPE_PREVIEW;
  _update_histogram(&copy, piece, ivoid, roi_in);
  piece->pipe->type = t;
  _auto_detect_callback(NULL, &copy);
  g_free(g);
}
