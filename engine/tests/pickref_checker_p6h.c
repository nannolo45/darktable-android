// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Engine test C53 (brief P6h): color calibration's colour checker as desktop runs it: its own process() (compiled
 * here from iop/channelmixerrgb.c, unmodified) with the interface data desktop's "calibrate" and "validate" buttons
 * leave (run_profile / run_validation, the chart, optimisation, safety margin and the box built by its
 * _init_bounding_box from the parameters), on the bridge's preview pipe input of the module. The bridge's actions
 * call the same module functions from p6h_actions.c, with their own matrices, buffers and box: what this compares.
 */
#include "common/darktable.h"
#include "develop/imageop.h"
#include "control/control.h"

#undef DT_GUARD_GUI_UPDATE
#define DT_GUARD_GUI_UPDATE(...) do { } while(0)
#define dt_iop_gui_enter_critical_section(m) ((void)(m))
#define dt_iop_gui_leave_critical_section(m) ((void)(m))
#define dt_control_queue_redraw_center() ((void)0)

/* other copies of these live in this program (the P6a and P6g extracts include common/illuminants.h) */
#pragma weak pair_min
#pragma weak get_f
/* common/colorchecker.h defines the charts (the P6a extract includes it too) */
#pragma weak xrite_24_2000
#pragma weak xrite_24_2014
#pragma weak spyder_24
#pragma weak spyder_48
#pragma weak spyder_photo
#pragma weak dt_get_color_checker

#include "chart/common.c"
#include "iop/channelmixerrgb.c"

#include "pickref.h"

int pickref_checker_p6h(dt_iop_module_t *self, dt_dev_pixelpipe_iop_t *piece, const float *in, const dt_iop_roi_t *roi,
                        const int chart, const int optimization, const float safety, const int validate, float mix[9],
                        float xy[2], char **label)
{
  dt_iop_channelmixer_rgb_gui_data_t g;
  memset(&g, 0, sizeof(g));
  g.checker = dt_get_color_checker(chart);
  g.optimization = optimization;
  g.safety_margin = safety;
  // desktop's box: _init_bounding_box from the parameters' checker_box, in the preview pipe's pixels
  // (dt_dev_get_preview_size: the preview pipe's processed size)
  _init_bounding_box(self->params, &g, piece->pipe->processed_width, piece->pipe->processed_height);
  if(validate) g.run_validation = TRUE;
  else g.run_profile = TRUE;
  dt_iop_module_t copy = *self;
  dt_develop_t dev = *self->dev;
  dev.gui_attached = TRUE;
  copy.dev = &dev;
  copy.gui_data = &g;
  // desktop runs both on its preview pipe (process(): dt_pipe_is_preview); the bridge's pipes are typed full: the
  // pipe typed preview for this call only. The piece itself, not a copy: since 5.8 the normalization values walk
  // the pipe's nodes up to this piece (_upstream_exposure compares node == piece)
  const dt_dev_pixelpipe_type_t type = piece->pipe->type;
  piece->pipe->type = DT_DEV_PIXELPIPE_PREVIEW;
  float *out = dt_alloc_align_float((size_t)4 * roi->width * roi->height);
  process(&copy, piece, in, out, roi, roi);
  piece->pipe->type = type;
  dt_free_align(out);
  const int ran = validate ? !g.run_validation : !g.run_profile;
  for(int i = 0; i < 9; i++) mix[i] = g.mix[i / 3][i % 3];
  xy[0] = g.colorchecker_xy[0];
  xy[1] = g.colorchecker_xy[1];
  *label = g.delta_E_label_text;  // the caller frees it
  dt_free_align(g.delta_E_in);
  return ran ? 0 : 1;
}
