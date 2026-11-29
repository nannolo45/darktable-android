// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Engine test C48 (brief P6g item 2): graduated density's mouse handlers (mouse_moved, button_pressed,
 * button_released with _set_grad_from_points, _set_points_from_grad, _dist_seg), copied verbatim by
 * pickref_extract.py: a drag of one end, or of the whole line, as desktop handles it.
 */
#include "pickref_up_graduatednd_p6g_types.inc"
#include "pickref_stubs.h"
#include "pickref.h"

#undef DT_PIXEL_APPLY_DPI
#define DT_PIXEL_APPLY_DPI(value) (value)
#define dt_control_queue_redraw_center() do {} while(0)
#define mouse_moved up_graduatednd_mouse_moved
#define button_pressed up_graduatednd_button_pressed
#define button_released up_graduatednd_button_released
#include "pickref_up_graduatednd_p6g_funcs.inc"
#undef mouse_moved
#undef button_pressed
#undef button_released

/* the line desktop draws for the module's parameters (gui_post_expose: _set_points_from_grad); 1 = drawn */
int pickref_graduatednd_line(dt_iop_module_t *self, float line[4])
{
  return _set_points_from_grad(self, &line[0], &line[1], &line[2], &line[3],
                               ((dt_iop_graduatednd_params_t *)self->params)->rotation,
                               ((dt_iop_graduatednd_params_t *)self->params)->offset);
}

/* grab [grab] (x, y: near an end or on the line), drag to [to], release; returns desktop's g->dragging at the grab
 * (1, 2 an end, 3 the line, 0 nothing) */
int pickref_graduatednd_drag(dt_iop_module_t *self, const float line[4], const float grab[2], const float to[2])
{
  dt_iop_graduatednd_gui_data_t g;
  memset(&g, 0, sizeof(g));
  float rot = 0.f;
  g.rotation = (GtkWidget *)&rot;
  g.xa = line[0]; g.ya = line[1]; g.xb = line[2]; g.yb = line[3];
  self->gui_data = &g;
  up_graduatednd_mouse_moved(self, grab[0], grab[1], 1.0, 0, 1.0f);
  up_graduatednd_button_pressed(self, grab[0], grab[1], 1.0, GDK_BUTTON_PRIMARY, GDK_BUTTON_PRESS, 0, 1.0f);
  const int dragging = g.dragging;
  up_graduatednd_mouse_moved(self, to[0], to[1], 1.0, 0, 1.0f);
  up_graduatednd_button_released(self, to[0], to[1], GDK_BUTTON_PRIMARY, 0, 1.0f);
  self->gui_data = NULL;
  return dragging;
}
