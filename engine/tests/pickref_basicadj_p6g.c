// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Engine test C48 (brief P6g): basic adjustments' "auto" as process() does it on the preview pipe (_get_selected_area
 * with the panel's box_cood, _auto_exposure into the panel's params), copied verbatim by pickref_extract.py.
 */
#include "pickref_up_basicadj_p6g_types.inc"
#include "pickref_stubs.h"
#include "pickref.h"

#include "pickref_up_basicadj_p6g_funcs.inc"

void pickref_basicadj_auto(dt_iop_module_t *self, dt_dev_pixelpipe_iop_t *piece, const float *ivoid,
                           const dt_iop_roi_t *roi_in, const float box_cood[4], void *params)
{
  dt_iop_basicadj_gui_data_t *g = g_malloc0(sizeof(dt_iop_basicadj_gui_data_t));
  for(int k = 0; k < 4; k++) g->box_cood[k] = box_cood[k];
  // process(): memcpy(&g->params, p, ...), _get_selected_area, _auto_exposure; then the pipe-finished callback
  // copies g->params to the module's parameters
  memcpy(&g->params, params, sizeof(dt_iop_basicadj_params_t));
  int box[4] = { 0 };
  _get_selected_area(self, piece, g, roi_in, box);
  _auto_exposure((const float *const)ivoid, roi_in->width, roi_in->height, box, g->params.clip, g->params.middle_grey / 100.f,
                 &g->params.exposure, &g->params.brightness, &g->params.contrast, &g->params.black_point,
                 &g->params.hlcompr, &g->params.hlcomprthresh);
  memcpy(params, &g->params, sizeof(dt_iop_basicadj_params_t));
  g_free(g);
}
