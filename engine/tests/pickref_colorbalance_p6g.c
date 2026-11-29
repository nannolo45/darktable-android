// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Engine test C48 (brief P6g): color balance's color_picker_apply (the seven pickers, "optimize luma", "neutralize
 * colors") with its panel's patches, copied verbatim by pickref_extract.py; the panel (gui data) lives across picks
 * as on desktop.
 */
#include "pickref_up_colorbalance_p6g_types.inc"
#include "pickref_stubs.h"
#include "pickref.h"

#define set_HSL_sliders(...) do {} while(0)
#define _check_tuner_picker_labels(...) do {} while(0)
#define dt_iop_color_picker_reset(...) do {} while(0)
#define color_picker_apply up_colorbalance_color_picker_apply
#include "pickref_up_colorbalance_p6g_funcs.inc"
#undef color_picker_apply

static dt_iop_colorbalance_gui_data_t *g_cb = NULL;
static float g_cb_widgets[64];

void pickref_colorbalance_reset(void)
{
  g_free(g_cb);
  g_cb = g_malloc0(sizeof(dt_iop_colorbalance_gui_data_t));
  // gui_init: every patch invalid; every widget a float of its own
  GtkWidget **w = (GtkWidget **)g_cb;
  const size_t nw = offsetof(dt_iop_colorbalance_gui_data_t, color_patches_lift) / sizeof(GtkWidget *);
  for(size_t i = 0; i < nw && i < 64; i++) w[i] = (GtkWidget *)&g_cb_widgets[i];
  for(int k = 0; k < LEVELS; k++)
  {
    g_cb->color_patches_flags[k] = INVALID;
    g_cb->luma_patches_flags[k] = INVALID;
  }
}

/* which: 0 grey, 1..3 lift, gamma, gain factor, 4..6 lift, gamma, gain hue, 7 optimize luma, 8 neutralize colors;
 * patches: luma[3], luma_flags[3], color_lift[3], color_gamma[3], color_gain[3], color_flags[3] after the pick */
int pickref_colorbalance(dt_iop_module_t *self, dt_dev_pixelpipe_t *pipe, const int which, float patches[18])
{
  if(!g_cb) pickref_colorbalance_reset();
  dt_iop_colorbalance_gui_data_t *g = g_cb;
  GtkWidget *pickers[9] = { g->grey, g->lift_factor, g->gamma_factor, g->gain_factor, g->hue_lift, g->hue_gamma,
                            g->hue_gain, g->auto_luma, g->auto_color };
  self->gui_data = g;
  up_colorbalance_color_picker_apply(self, pickers[which], pipe);
  self->gui_data = NULL;
  for(int k = 0; k < 3; k++)
  {
    patches[k] = g->luma_patches[k];
    patches[3 + k] = (float)g->luma_patches_flags[k];
    patches[6 + k] = g->color_patches_lift[k];
    patches[9 + k] = g->color_patches_gamma[k];
    patches[12 + k] = g->color_patches_gain[k];
    patches[15 + k] = (float)g->color_patches_flags[k];
  }
  return 0;
}
