// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Engine test C25 (brief P3c deliverable 6): darktable's own picker callbacks, copied verbatim
 * (pickref_extract.py), run on a copy of the module with the values the bridge's action picked.
 */
#pragma once

/* the values of the module's interface the callback reads, and what it writes back to them */
typedef struct pickref_widgets_t
{
  int mode;            /* exposure, color calibration: area mode, 0 correction, 1 measure */
  float lightness;     /* the area mapping's target lightness (and exposure's measured one, written back) */
  float hue, chroma;   /* color calibration's target */
  int use_mixing;      /* color calibration: take channel mixing into account */
  int channel;         /* rgblevels, rgbcurve: the channel tab */
  int which;           /* rgblevels, levels: 0 black, 1 grey, 2 white; P6a: the picker or button of the module */
} pickref_widgets_t;

/* run the module's callback on [self] (a copy of the session's module whose params point to the parameters to
 * change) with its picked_color, picked_color_min and picked_color_max set, on [pipe]; 0 = done */
struct dt_iop_module_t;
struct dt_dev_pixelpipe_t;
int pickref_temperature(struct dt_iop_module_t *self, struct dt_dev_pixelpipe_t *pipe, pickref_widgets_t *w);
int pickref_exposure(struct dt_iop_module_t *self, struct dt_dev_pixelpipe_t *pipe, pickref_widgets_t *w);
int pickref_rgblevels(struct dt_iop_module_t *self, struct dt_dev_pixelpipe_t *pipe, pickref_widgets_t *w);
int pickref_rgbcurve(struct dt_iop_module_t *self, struct dt_dev_pixelpipe_t *pipe, pickref_widgets_t *w);
int pickref_channelmixerrgb(struct dt_iop_module_t *self, struct dt_dev_pixelpipe_t *pipe, pickref_widgets_t *w);

/* brief P6a (C43) */
int pickref_levels(struct dt_iop_module_t *self, struct dt_dev_pixelpipe_t *pipe, pickref_widgets_t *w);
int pickref_invert(struct dt_iop_module_t *self, struct dt_dev_pixelpipe_t *pipe, pickref_widgets_t *w);
int pickref_splittoning(struct dt_iop_module_t *self, struct dt_dev_pixelpipe_t *pipe, pickref_widgets_t *w);
int pickref_colorize(struct dt_iop_module_t *self, struct dt_dev_pixelpipe_t *pipe, pickref_widgets_t *w);
int pickref_profile_gamma(struct dt_iop_module_t *self, struct dt_dev_pixelpipe_t *pipe, pickref_widgets_t *w);
int pickref_basicadj(struct dt_iop_module_t *self, struct dt_dev_pixelpipe_t *pipe, pickref_widgets_t *w);
int pickref_colorzones(struct dt_iop_module_t *self, struct dt_dev_pixelpipe_t *pipe, pickref_widgets_t *w);
/* which: 0 the anchor hue, 1..4 custom node 0..3 */
int pickref_colorharmonizer(struct dt_iop_module_t *self, struct dt_dev_pixelpipe_t *pipe, pickref_widgets_t *w);
int pickref_colorequal(struct dt_iop_module_t *self, struct dt_dev_pixelpipe_t *pipe, pickref_widgets_t *w);
/* which: 0 black, 1 white, 2 auto tune levels, 3 pivot x, 4 pivot x and y; 10 read exposure (lightness = the
 * effective exposure), 11..13 primaries blender / smooth / unmodified, 14 post-curve primaries from above */
int pickref_agx(struct dt_iop_module_t *self, struct dt_dev_pixelpipe_t *pipe, pickref_widgets_t *w);
struct dt_dev_pixelpipe_iop_t;
struct dt_iop_roi_t;
void pickref_rgblevels_auto(struct dt_iop_module_t *self, struct dt_dev_pixelpipe_iop_t *piece, const float *in,
                            const struct dt_iop_roi_t *roi_in, const float box_cood[4], int channel, void *params);
void pickref_temperature_mul2temp(struct dt_iop_module_t *self, float *temp, float *tint);

/* brief P6g (C48) */
void pickref_levels_auto(struct dt_iop_module_t *self, struct dt_dev_pixelpipe_iop_t *piece, const float *in,
                         const struct dt_iop_roi_t *roi_in, void *params);
void pickref_basicadj_auto(struct dt_iop_module_t *self, struct dt_dev_pixelpipe_iop_t *piece, const float *in,
                           const struct dt_iop_roi_t *roi_in, const float box_cood[4], void *params);
void pickref_colorharmonizer_analyze(struct dt_iop_module_t *self, struct dt_dev_pixelpipe_iop_t *piece, const float *in,
                                     const struct dt_iop_roi_t *roi_in, void *params);
void pickref_colorbalance_reset(void);
int pickref_colorbalance(struct dt_iop_module_t *self, struct dt_dev_pixelpipe_t *pipe, int which, float patches[18]);
int pickref_spektrafilm(struct dt_iop_module_t *self, struct dt_dev_pixelpipe_t *pipe, int is_scale, void *sim);
int pickref_graduatednd_line(struct dt_iop_module_t *self, float line[4]);
int pickref_graduatednd_drag(struct dt_iop_module_t *self, const float line[4], const float grab[2], const float to[2]);
/* brief P6h (C53) */
int pickref_negadoctor_p6h(struct dt_iop_module_t *self, struct dt_dev_pixelpipe_t *pipe, pickref_widgets_t *w);
struct dt_dev_pixelpipe_iop_t;
struct dt_iop_roi_t;
int pickref_checker_p6h(struct dt_iop_module_t *self, struct dt_dev_pixelpipe_iop_t *piece, const float *in,
                        const struct dt_iop_roi_t *roi, int chart, int optimization, float safety, int validate,
                        float mix[9], float xy[2], char **label);
/* brief P6i (C56): liquify's mouse callbacks (pickref_liquify_p6i.c) */
enum { PICKREF_LIQ_TOOL, PICKREF_LIQ_MOVE, PICKREF_LIQ_PRESS, PICKREF_LIQ_RELEASE };
typedef struct pickref_liq_ev_t
{
  int kind;        // PICKREF_LIQ_*
  float x, y;      // the point, in the parameters' space (full-image pixels)
  int which;       // mouse button (1 primary, 3 secondary)
  unsigned state;  // GDK modifier mask
  int tool;        // PICKREF_LIQ_TOOL: 0 none, 1 point, 2 line, 3 curve, 4 node
} pickref_liq_ev_t;
void pickref_liquify_conf(float radius, float strength, float angle);
/* runs the events on the parameters (in place); returns the number of history items desktop wrote (the parameters
 * at the last one in at_item, if given), -1 on error */
int pickref_liquify_p6i(void *params, size_t size, int width, int height, const pickref_liq_ev_t *ev, int n,
                        void *at_item);
