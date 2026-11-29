// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Engine test C56 (brief P6i): liquify's mouse callbacks as desktop runs them: button_pressed, mouse_moved,
 * button_released and the tool buttons' _btn_make_radio_cb, compiled here from iop/liquify.c (unmodified), driven
 * through gestures in the parameters' own space. The bridge's actions (p6i_liquify.c) call liquify.c's node functions
 * and copies of these callbacks' parameter code: what this compares.
 *
 * The view desktop gives the callbacks is stood in for: the tool buttons are flags; the view point maps 1:1 to the
 * parameters' space (dt_dev_get_preview_size gives 1 x 1, the backtransforms are identities, the preview pipe's input
 * is the full image's size: get_point_scale answers the point itself, scale 1); the window is 1000 x 1000 pixels
 * (get_stamp_params); interface sizes are unscaled (DT_PIXEL_APPLY_DPI); every dt_dev_add_history_item is counted
 * and the parameters at that moment kept.
 */
#include "common/darktable.h"
#include "common/gdk_event_utils.h"
#include "bauhaus/bauhaus.h"
#include "common/imagebuf.h"
#include "common/interpolation.h"
#include "common/opencl.h"
#include "common/math.h"
#include "common/collection.h"
#include "control/conf.h"
#include "control/control.h"
#include "develop/develop.h"
#include "develop/imageop.h"
#include "develop/imageop_gui.h"
#include "gui/accelerators.h"
#include "gui/gtk.h"
#include "iop/iop_api.h"
#include <gtk/gtk.h>

#include "pickref.h"

typedef struct ref_btn_t
{
  int active;
} ref_btn_t;

static darktable_t ref_darktable;
static dt_develop_t ref_dev;
static dt_dev_pixelpipe_t ref_preview, ref_full;
static dt_gui_gtk_t ref_gui;
static int ref_items = 0;
static void *ref_params_at_item = NULL;
static size_t ref_params_size = 0;

static void ref_history(dt_iop_module_t *self)
{
  ref_items++;
  if(ref_params_at_item) memcpy(ref_params_at_item, self->params, ref_params_size);
}

#undef GTK_TOGGLE_BUTTON
#define GTK_TOGGLE_BUTTON(x) ((GtkToggleButton *)(x))
#define gtk_toggle_button_get_active(b) (((ref_btn_t *)(b))->active)
#define gtk_toggle_button_set_active(b, v) (((ref_btn_t *)(b))->active = (v))
#define gtk_label_get_text(l) ""
#define gtk_label_set_text(l, s) ((void)0)
#define dt_iop_gui_enter_critical_section(m) ((void)(m))
#define dt_iop_gui_leave_critical_section(m) ((void)(m))
#define dt_control_queue_redraw_center() ((void)0)
#define dt_control_hinter_message(...) ((void)0)
#define dt_iop_request_focus(m) ((void)(m))
#define dt_dev_add_history_item(dev, self, enable) ref_history(self)
#define dt_dev_get_preview_size(dev, w, h) (*(w) = 1.0f, *(h) = 1.0f)
#define dt_dev_distort_backtransform_plus(...) TRUE
#define dt_dev_get_zoom_scale_full() 1.0f
#define dt_ui_main_window(ui) NULL
#define gtk_widget_get_allocation(w, a) ((a)->width = 1000, (a)->height = 1000)
#undef DT_PIXEL_APPLY_DPI
#define DT_PIXEL_APPLY_DPI(value) (value)
#define darktable ref_darktable

/* other copies of these live in this program (the bridge library's are hidden; the P6h extract's are weak) */
#pragma weak get_f
#pragma weak dt_module_dt_version
#pragma weak dt_module_mod_version
#pragma weak dt_liquify_layers
#pragma weak dt_liquify_ui_widths

/* the module's entry points: this program has others (channelmixerrgb's, from the P6h extract, strong): renamed here
 * so that the calls below reach liquify's */
#define button_pressed liquify_button_pressed
#define button_released liquify_button_released
#define canvas_overlay_active liquify_canvas_overlay_active
#define cleanup_global liquify_cleanup_global
#define default_colorspace liquify_default_colorspace
#define default_group liquify_default_group
#define description liquify_description
#define distort_backtransform liquify_distort_backtransform
#define distort_mask liquify_distort_mask
#define distort_transform liquify_distort_transform
#define flags liquify_flags
#define gui_cleanup liquify_gui_cleanup
#define gui_focus liquify_gui_focus
#define gui_init liquify_gui_init
#define gui_post_expose liquify_gui_post_expose
#define gui_reset liquify_gui_reset
#define gui_update liquify_gui_update
#define init_global liquify_init_global
#define modify_roi_in liquify_modify_roi_in
#define mouse_moved liquify_mouse_moved
#define name liquify_name
#define operation_tags liquify_operation_tags
#define operation_tags_filter liquify_operation_tags_filter
#define process liquify_process
#define process_cl liquify_process_cl
#define scrolled liquify_scrolled

#pragma GCC diagnostic push
#pragma GCC diagnostic ignored "-Wunused-function"
#pragma GCC diagnostic ignored "-Wunused-variable"
#include "iop/liquify.c"
#pragma GCC diagnostic pop

/* desktop's stamp preferences, as get_stamp_params reads them */
void pickref_liquify_conf(const float radius, const float strength, const float angle)
{
  dt_conf_set_float(CONF_RADIUS, radius);
  dt_conf_set_float(CONF_STRENGTH, strength);
  dt_conf_set_float(CONF_ANGLE, angle);
}

int pickref_liquify_p6i(void *params, const size_t size, const int width, const int height, const pickref_liq_ev_t *ev,
                        const int n, void *at_item)
{
  if(size != sizeof(dt_iop_liquify_params_t)) return -1;
  memset(&ref_dev, 0, sizeof(ref_dev));
  memset(&ref_preview, 0, sizeof(ref_preview));
  memset(&ref_full, 0, sizeof(ref_full));
  memset(&ref_gui, 0, sizeof(ref_gui));
  ref_gui.dpi_factor = 1.0;
  // the view: preview pipe input = processed = the full image, iscale 1
  ref_preview.iwidth = ref_preview.processed_width = ref_full.iwidth = width;
  ref_preview.iheight = ref_preview.processed_height = ref_full.iheight = height;
  ref_preview.iscale = ref_full.iscale = 1.0f;
  ref_dev.preview_pipe = &ref_preview;
  ref_dev.full.pipe = &ref_full;
  ref_dev.full.width = width;
  ref_dev.full.height = height;
  ref_darktable.develop = &ref_dev;
  ref_darktable.gui = &ref_gui;

  ref_btn_t point = { 0 }, line = { 0 }, curve = { 0 }, node = { 0 };
  dt_iop_liquify_gui_data_t g;
  memset(&g, 0, sizeof(g));
  g.btn_point_tool = (GtkToggleButton *)&point;
  g.btn_line_tool = (GtkToggleButton *)&line;
  g.btn_curve_tool = (GtkToggleButton *)&curve;
  g.btn_node_tool = (GtkToggleButton *)&node;
  // gui_init's state
  g.dragging = NOWHERE;
  g.last_hit = NOWHERE;
  g.last_mouse_pos = g.last_button1_pressed_pos = -1;
  g.temp = NULL;
  g.status = 0;
  g.node_index = 0;

  dt_iop_module_t self;
  memset(&self, 0, sizeof(self));
  self.params = params;
  self.gui_data = (dt_iop_gui_data_t *)&g;
  self.dev = &ref_dev;
  self.enabled = TRUE;

  ref_items = 0;
  ref_params_at_item = at_item;
  ref_params_size = size;
  ref_btn_t *tools[5] = { NULL, &point, &line, &curve, &node };
  for(int i = 0; i < n; i++)
  {
    const pickref_liq_ev_t *e = &ev[i];
    switch(e->kind)
    {
      case PICKREF_LIQ_TOOL:
        _btn_make_radio_cb(e->tool ? (GtkToggleButton *)tools[e->tool] : NULL, FALSE, &self);
        break;
      case PICKREF_LIQ_MOVE:
        mouse_moved(&self, e->x, e->y, 1.0, 0, 1.0f);
        break;
      case PICKREF_LIQ_PRESS:
        button_pressed(&self, e->x, e->y, 1.0, e->which, GDK_BUTTON_PRESS, e->state, 1.0f);
        break;
      case PICKREF_LIQ_RELEASE:
        button_released(&self, e->x, e->y, e->which, e->state, 1.0f);
        break;
      default:
        return -1;
    }
  }
  ref_params_at_item = NULL;
  return ref_items;
}
