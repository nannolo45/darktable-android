// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Engine test C48 (brief P6g): levels' "auto" (dt_iop_levels_autoadjust_callback, dt_iop_levels_compute_levels_manual)
 * on the histogram the pipe collects for the module (pixelpipe_hb.c _histogram_collect), copied verbatim by
 * pickref_extract.py and run on a copy of the module (dtb_pickref.c, P6g cases).
 */
#include "pickref_up_levels_p6g_types.inc"
#include "common/histogram.h"
#include "pickref_stubs.h"
#include "pickref.h"

#define dt_iop_color_picker_reset(...) do {} while(0)
#include "pickref_up_levels_p6g_funcs.inc"

void pickref_levels_auto(dt_iop_module_t *self, dt_dev_pixelpipe_iop_t *piece, const float *in,
                         const dt_iop_roi_t *roi_in, void *params)
{
  // _collect_histogram_on_CPU: the preview pipe's histogram, copied to self->histogram
  uint32_t *histogram = NULL;
  uint32_t histogram_max[4] = { 0 };
  const dt_dev_histogram_stats_t saved = piece->histogram_stats;
  _histogram_collect(piece, in, roi_in, &histogram, histogram_max);
  piece->histogram_stats = saved;
  dt_iop_module_t copy = *self;
  copy.histogram = histogram;
  copy.params = params;
  dt_iop_levels_gui_data_t g;
  memset(&g, 0, sizeof(g));
  copy.gui_data = &g;
  dt_iop_levels_autoadjust_callback(NULL, &copy);
  dt_free_align(histogram);
}
