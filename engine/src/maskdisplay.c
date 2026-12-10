// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Engine bridge: desktop's "show mask" overlay for one render (P1b part 2,
 * engine-api.md 6.8).
 *
 * Desktop shows an instance's mask when its "display mask" button is on:
 * the module's blend (develop/blend.c dt_develop_blend_process) writes the
 * mask into the pipe and sets pipe->mask_display, and gamma (iop/gamma.c
 * _mask_display) draws the picture in grey with the mask in yellow. blend.c
 * honours the request only for the module with the focus on the darkroom's
 * full pipe ("dt_iop_has_focus(self) && piece->pipe == self->dev->full.pipe",
 * and dt_iop_has_focus wants dev->gui_attached and dev->gui_module). For the
 * one render the bridge sets exactly those on its develop object and the
 * module (request_mask_display = DT_DEV_PIXELPIPE_DISPLAY_MASK), runs the
 * pipe with gamma (render.c), and puts them back. The module must run for
 * its blend to write the mask, so its piece hash is changed for the render
 * (a cache line of the plain render would otherwise be reused), as for the
 * pickers; the lines after it are not kept by the pipe while a mask is shown
 * (pixelpipe_hb.c invalidates them).
 *
 * The mask travels to gamma in the pixels' fourth channel; desktop's modules
 * copy it when a mask is shown (dt_iop_alpha_copy). Two modules the bridge's
 * pipe runs and the darkroom's does not, or not that way, set it to 0:
 * colorout (the darkroom's presented pipe leaves colorout out, its
 * commit_params) and colorin's blue-mapping path (colorin.c
 * _process_cmatrix_bm, "cam[3] = 0.0f"). So while a mask is shown, after
 * every module behind the shown one whose input and output windows are the
 * same, the bridge copies the fourth channel from input to output, as
 * dt_iop_alpha_copy does (dtb__mask_display_hook, called from times.c).
 *
 * A mask that is the same everywhere (P12: the owner's ask, 10 Dec 2026):
 * uniform mode, and a drawn mask with no shape yet (blend.c fills it with
 * the opacity), is shown too, all yellow at the opacity's strength, where
 * the pinned blend.c draws no overlay (its mask_is_uniform_fallback, with
 * request_mask_display only for drawn, parametric or details masks). The
 * bridge keeps every module's final blend mask for the render
 * (pipe->store_all_raster_masks, as export does), and just before gamma
 * runs, if no module asked for the overlay, writes the shown module's mask
 * (dt_dev_get_raster_mask, distorted like a raster mask to gamma's input)
 * or, in uniform mode, the opacity into the mask channel and asks gamma for
 * the overlay (dtb__mask_display_pre_hook).
 *
 * P12c: dev->gui_attached is for blend.c alone. Modules whose own code reads
 * their interface data under it (toneequal.c process: g->mask_display) would
 * read a NULL gui_data, so times.c runs every module's pixel code with it
 * off, and the render runs on the CPU (darktable.opencl->enabled off for it),
 * where that wrapper and the mask channel copy below are.
 */
#include "dtb_internal.h"

#include "develop/blend.h"

gboolean dtb__mask_display_active = FALSE;
static dt_iop_module_t *g_shown = NULL;

int dtb__mask_display_begin(dtb_pipe_t *p, const dtb_render_opts_t *o, dtb_mask_display_t *md)
{
  memset(md, 0, sizeof(*md));
  // P12d: a module's own view (moduleview.c); the render options allow one of the two
  if(o && o->view_module) return dtb__module_view_begin(p, o->view_module, o->view, md);
  if(!o || !o->show_mask) return DTB_OK;
  dt_iop_module_t *m = o->show_mask;
  if(!(m->flags() & IOP_FLAGS_SUPPORTS_BLENDING) || !m->blend_params)
    return dtb__err(DTB_E_ARG, "%s has no blending, so no mask to show", m->op);
  const dt_develop_blend_params_t *bp = m->blend_params;
  // desktop shows a mask for drawn, parametric, raster and flexi masks, and
  // for the details threshold (blend.c: mode_parametric || mode_drawn ||
  // details != 0, and raster)
  // and (P12) uniform masks, all of the picture at the opacity's strength
  const gboolean has_mask = (bp->mask_mode & DEVELOP_MASK_ENABLED);
  if(!has_mask) return dtb__err(DTB_E_ARG, "%s %d has no mask to show (mask mode off)", m->op, m->multi_priority);
  dt_dev_pixelpipe_iop_t *piece = NULL;
  for(GList *n = p->pipe.nodes; n; n = g_list_next(n))
    if(((dt_dev_pixelpipe_iop_t *)n->data)->module == m) piece = n->data;
  if(!piece || !piece->enabled) return dtb__err(DTB_E_ARG, "%s %d is switched off", m->op, m->multi_priority);
  static guint64 serial = 0;
  serial++;
  md->piece = piece;
  md->hash = piece->hash;
  piece->hash = dt_hash(piece->hash, &serial, sizeof(serial));
  md->active = TRUE;
  md->pipe = p;
  md->module = m;
  md->saved[0] = dtb_S.dev.gui_module;
  md->saved[1] = dtb_S.dev.full.pipe;
  md->saved_int[0] = dtb_S.dev.gui_attached;
  md->saved_int[1] = m->request_mask_display;
  dtb_S.dev.gui_module = m;
  dtb_S.dev.full.pipe = &p->pipe;
  dtb_S.dev.gui_attached = TRUE;
  md->saved_int[2] = p->pipe.store_all_raster_masks;
  md->saved_int[3] = darktable.opencl ? darktable.opencl->enabled : FALSE;
  if(darktable.opencl) darktable.opencl->enabled = FALSE;
  m->request_mask_display = DT_DEV_PIXELPIPE_DISPLAY_MASK;
  p->pipe.store_all_raster_masks = TRUE;
  g_shown = m;
  dtb__mask_display_active = TRUE;
  return DTB_OK;
}

void dtb__mask_display_hook(dt_iop_module_t *self, dt_dev_pixelpipe_iop_t *piece, const void *const i,
                            void *const o, const dt_iop_roi_t *const roi_in, const dt_iop_roi_t *const roi_out)
{
  if(!dtb__mask_display_active || !(piece->pipe->mask_display & DT_DEV_PIXELPIPE_DISPLAY_MASK)) return;
  if(piece->colors != 4 || dt_iop_module_is_gamma(self)) return;
  if(roi_in->width != roi_out->width || roi_in->height != roi_out->height || roi_in->x != roi_out->x
     || roi_in->y != roi_out->y)
    return;
  const float *const in = i;
  float *const out = o;
  const size_t n = (size_t)roi_out->width * roi_out->height;
  for(size_t k = 0; k < n; k++) out[4 * k + 3] = in[4 * k + 3];
}

void dtb__mask_display_pre_hook(dt_iop_module_t *self, dt_dev_pixelpipe_iop_t *piece, const void *const i,
                                const dt_iop_roi_t *const roi_in, const dt_iop_roi_t *const roi_out)
{
  if(!dtb__mask_display_active || !g_shown || !dt_iop_module_is_gamma(self)) return;
  dt_dev_pixelpipe_t *pipe = piece->pipe;
  // a module asked for the overlay or a channel view: gamma draws it as desktop does
  if(pipe->mask_display & (DT_DEV_PIXELPIPE_DISPLAY_MASK | DT_DEV_PIXELPIPE_DISPLAY_CHANNEL)) return;
  if(piece->colors != 4 || roi_in->width != roi_out->width || roi_in->height != roi_out->height) return;
  dt_dev_pixelpipe_iop_t *shown = NULL;
  for(GList *n = pipe->nodes; n; n = g_list_next(n))
    if(((dt_dev_pixelpipe_iop_t *)n->data)->module == g_shown) shown = n->data;
  if(!shown || !shown->enabled || !shown->blendop_data) return;
  const dt_develop_blend_params_t *bp = shown->blendop_data;
  if(!(bp->mask_mode & DEVELOP_MASK_ENABLED)) return;
  float *const px = (float *)i;  // gamma drops its input line after a mask display (gamma.c)
  const size_t n = (size_t)roi_in->width * roi_in->height;
  if(bp->mask_mode == DEVELOP_MASK_ENABLED)
  {
    // uniform: blend.c fills the mask with the opacity (the details threshold
    // makes blend.c ask for the overlay itself, so it does not get here)
    const float v = CLAMP(bp->opacity / 100.0f, 0.0f, 1.0f);
    for(size_t k = 0; k < n; k++) px[4 * k + 3] = v;
  }
  else
  {
    // a mask blend.c computed but did not show (an empty drawn mask)
    gboolean free_mask = FALSE;
    float *mask = dt_dev_get_raster_mask(piece, g_shown, BLEND_RASTER_ID, self, &free_mask);
    if(!mask) return;
    for(size_t k = 0; k < n; k++) px[4 * k + 3] = mask[k];
    if(free_mask) dt_free_align(mask);
  }
  pipe->mask_display = DT_DEV_PIXELPIPE_DISPLAY_MASK;
}

void dtb__mask_display_end(dtb_mask_display_t *md)
{
  if(!md->active) return;
  if(md->saved_int[4]) dtb__module_view_end(md);
  dtb_S.dev.gui_module = md->saved[0];
  dtb_S.dev.full.pipe = md->saved[1];
  dtb_S.dev.gui_attached = md->saved_int[0];
  md->module->request_mask_display = md->saved_int[1];
  md->pipe->pipe.store_all_raster_masks = md->saved_int[2];
  if(darktable.opencl) darktable.opencl->enabled = md->saved_int[3];
  g_shown = NULL;
  dtb__mask_display_active = FALSE;
  md->pipe->pipe.mask_display = DT_DEV_PIXELPIPE_DISPLAY_NONE;
  ((dt_dev_pixelpipe_iop_t *)md->piece)->hash = md->hash;
  md->active = FALSE;
}
