// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Engine test C48 (brief P6g): spektrafilm's color_picker_apply (the boost and the output scale solved for the
 * picked highlight: _solve_boost_for_lightness, _solve_scale_for_lightness), copied verbatim by pickref_extract.py.
 * Its _ensure_sim (the film simulation built from the parameters and the pack) is given the sim the module built for
 * the bridge's pipe piece, which is what the bridge uses: the test checks the callback's arithmetic and targets on
 * the same sim, not the sim's construction.
 */
#include "pickref_up_spektrafilm_p6g_types.inc"
#include "pickref_stubs.h"
#include "pickref.h"

static sf_sim_t *g_sf_sim = NULL;
#define _ensure_sim(d, wp) ((void)(d), (void)(wp), g_sf_sim)
#define color_picker_apply up_spektrafilm_color_picker_apply
#include "pickref_up_spektrafilm_p6g_funcs.inc"
#undef color_picker_apply

int pickref_spektrafilm(dt_iop_module_t *self, dt_dev_pixelpipe_t *pipe, const int is_scale, void *sim)
{
  dt_iop_spektrafilm_gui_data_t *g = g_malloc0(sizeof(dt_iop_spektrafilm_gui_data_t));
  float sl[2] = { 0.f, 0.f };
  g->output_boost = (GtkWidget *)&sl[0];
  g->output_scale = (GtkWidget *)&sl[1];
  g_sf_sim = sim;
  self->gui_data = g;
  up_spektrafilm_color_picker_apply(self, is_scale ? g->output_scale : g->output_boost, pipe);
  self->gui_data = NULL;
  g_sf_sim = NULL;
  g_free(g);
  return 0;
}
