// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Engine test C53 (brief P6h): negadoctor's picker callback (color_picker_apply and its seven apply_auto_*), copied
 * verbatim by pickref_extract.py and run on a copy of the module with the values the bridge's action picked.
 */
#include "pickref_up_negadoctor_p6h_types.inc"
#include "pickref_stubs.h"
#include "pickref.h"

#ifndef THRESHOLD
#define THRESHOLD 2.3283064365386963e-10f // as negadoctor.c
#endif
/* the colour swatches of desktop's panel */
#define Dmin_picker_update(m) ((void)(m))
#define WB_low_picker_update(m) ((void)(m))
#define WB_high_picker_update(m) ((void)(m))

#define color_picker_apply up_negadoctor_color_picker_apply
#include "pickref_up_negadoctor_p6h_funcs.inc"
#undef color_picker_apply

/* w->which: 0 film material, 1 D max, 2 offset, 3 shadows, 4 illuminant, 5 black, 6 exposure */
int pickref_negadoctor_p6h(dt_iop_module_t *self, dt_dev_pixelpipe_t *pipe, pickref_widgets_t *w)
{
  dt_iop_negadoctor_gui_data_t g;
  float scratch[32] = { 0 };
  GtkWidget **wp = (GtkWidget **)&g;
  // every widget of the panel a float the copied code may write (pickref_stubs.h)
  for(size_t k = 0; k < sizeof(g) / sizeof(GtkWidget *); k++) wp[k] = (GtkWidget *)(void *)&scratch[k % 32];
  GtkWidget *pickers[7] = { g.Dmin_sampler, g.D_max, g.offset, g.WB_low_sampler, g.WB_high_sampler, g.black, g.exposure };
  // distinct pointers for the seven pickers (color_picker_apply compares them)
  static char tokens[7];
  g.Dmin_sampler = (GtkWidget *)(void *)&tokens[0];
  g.WB_high_sampler = (GtkWidget *)(void *)&tokens[4];
  g.WB_low_sampler = (GtkWidget *)(void *)&tokens[3];
  (void)pickers;
  GtkWidget *which = w->which == 0 ? g.Dmin_sampler : w->which == 1 ? g.D_max : w->which == 2 ? g.offset
                     : w->which == 3 ? g.WB_low_sampler : w->which == 4 ? g.WB_high_sampler : w->which == 5 ? g.black
                     : g.exposure;
  self->gui_data = &g;
  up_negadoctor_color_picker_apply(self, which, pipe);
  self->gui_data = NULL;
  return 0;
}
