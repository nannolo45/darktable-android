// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Engine bridge: brief X8 (preferences). A small, whitelisted way to set the
 * darktablerc keys of desktop's preferences dialog that change what the
 * engine computes or writes: pixel interpolators, LittleCMS 2 for the output
 * profile, per-camera base curves, monochrome detection, automatic module
 * names, compressed XMP tags and the simple tag list. Every key is read by
 * upstream at the moment it is used (common/interpolation.c
 * dt_interpolation_new, iop/colorout.c commit_params, iop/basecurve.c
 * reload_defaults, common/exif.cc, common/presets.c / develop/develop.c,
 * common/exif.cc dt_exif_xmp_attach_export / xmp write, common/tags.c), so
 * setting the key is all desktop's dialog does too. Keys that change a render
 * have the open image's pipes made again (as dtb_lut_folder_set does): their
 * cached outputs were computed with the old value.
 *
 * Brief X8b adds desktop's OpenCL scheduling profile and OpenCL fast mode.
 * The profile is applied as desktop's preferences dialog applies it
 * (gui/preferences.c: dt_conf_set_string, then dt_opencl_update_settings,
 * which runs common/opencl.c _opencl_apply_scheduling_profile when OpenCL
 * is up). Fast mode is read by dt_opencl_init when it builds the kernels
 * (common/opencl.c dt_opencl_init: cl->fastcl picks the compile options), so, as on
 * desktop ("restart required"), it counts from the next start of OpenCL.
 *
 * Brief ai-tab-parity adds two keys of desktop's preferences › AI:
 * - plugins/ai/models/active/<task> (mask, denoise, rawdenoise, upscale):
 *   desktop's per-model "enabled" column (gui/preferences_ai.c
 *   _on_enabled_toggled -> common/ai_models.c dt_ai_models_set_active_for_task:
 *   one model per task, or none). The value is a model id or "" (no model for
 *   the task: the feature is off); darktable's own loaders read the key
 *   (common/ai/restore.c, develop/masks/object.c via
 *   dt_ai_models_get_active_for_task), so setting it is all desktop does.
 * - plugins/ai/provider: desktop's "AI acceleration", restricted to the two
 *   entries desktop's combo shows on this platform (ai/backend_common.c
 *   dt_ai_providers_bundled: auto and CPU; the others are not compiled for
 *   Android). Desktop also tells the registry (dt_ai_registry_set_provider).
 */
#include "dtb_internal.h"

#include "control/conf.h"
#include "develop/pixelpipe_cache.h"

#include <string.h>

#ifdef HAVE_OPENCL
#include "common/opencl.h"
#endif

#ifdef HAVE_AI
#include "ai/backend.h"
#include "common/ai_models.h"
#endif

typedef enum x8_type_t { X8_BOOL, X8_ENUM, X8_MODEL } x8_type_t;

typedef struct x8_key_t
{
  const char *key;
  x8_type_t type;
  const char *const *values; /* X8_ENUM: the choices of darktableconfig.xml.in, NULL-terminated */
  int render;                /* 1: an open image's pipes are made again */
  int opencl;                /* 1: dt_opencl_update_settings afterwards */
} x8_key_t;

static const char *const x8_warp[] = { "bilinear", "bicubic", "lanczos2", NULL };
static const char *const x8_scaling[] = { "bilinear", "bicubic", "lanczos2", "lanczos3", NULL };
static const char *const x8_compress[] = { "never", "always", "only large entries", NULL };
static const char *const x8_cl_profile[] = { "default", "multiple GPUs", "very fast GPU", NULL };
static const char *const x8_ai_provider[] = { "auto", "CPU", NULL };

/* rotate and perspective's "automatic cropping" (dt_iop_ashift_crop_t: off, largest area, original format) */
static const char *const x8_autocrop[] = { "0", "1", "2", NULL };

static const x8_key_t x8_keys[] = {
  { "plugins/lighttable/export/pixel_interpolator_warp", X8_ENUM, x8_warp, 1 },
  { "plugins/lighttable/export/pixel_interpolator", X8_ENUM, x8_scaling, 1 },
  { "plugins/lighttable/export/force_lcms2", X8_BOOL, NULL, 1 },
  { "plugins/darkroom/basecurve/auto_apply_percamera_presets", X8_BOOL, NULL, 0 },
  { "ui/detect_mono_exif", X8_BOOL, NULL, 0 },
  { "darkroom/ui/auto_module_name_update", X8_BOOL, NULL, 0 },
  { "compress_xmp_tags", X8_ENUM, x8_compress, 0 },
  { "omit_tag_hierarchy", X8_BOOL, NULL, 0 },
  { "opencl_scheduling_profile", X8_ENUM, x8_cl_profile, 0, 1 },
  { "opencl_fast", X8_BOOL, NULL, 0 },
  { "plugins/ai/models/active/mask", X8_MODEL, NULL, 0 },
  { "plugins/ai/models/active/denoise", X8_MODEL, NULL, 0 },
  { "plugins/ai/models/active/rawdenoise", X8_MODEL, NULL, 0 },
  { "plugins/ai/models/active/upscale", X8_MODEL, NULL, 0 },
  { "plugins/ai/provider", X8_ENUM, x8_ai_provider, 0 },
  /* the default of the next photo's module (iop/ashift.c reload_defaults); desktop's cropmode_callback keeps it */
  { "plugins/darkroom/ashift/autocrop_value", X8_ENUM, x8_autocrop, 0 },
};

/* a model id as common/ai_models.c _valid_model_id takes it (it names a folder and a conf key); "" = none */
static int x8_model_id_ok(const char *v)
{
  if(!v[0]) return 1;
  if(strchr(v, '/') || strchr(v, '\\') || !strcmp(v, ".") || !strcmp(v, "..")) return 0;
  for(const char *p = v; *p; p++)
    if((unsigned char)*p < 0x20 || *p == ',') return 0;
  return 1;
}

static const x8_key_t *x8_find(const char *key)
{
  for(size_t i = 0; key && i < G_N_ELEMENTS(x8_keys); i++)
    if(!strcmp(key, x8_keys[i].key)) return &x8_keys[i];
  return NULL;
}

int dtb_conf_set(const char *key, const char *value)
{
  NEED_INIT();
  const x8_key_t *k = x8_find(key);
  if(!k) return dtb__err(DTB_E_ARG, "not a key the bridge sets: %s", key ? key : "(null)");
  if(!value) return dtb__err(DTB_E_ARG, "no value for %s", key);
  if(k->type == X8_BOOL)
  {
    gboolean on;
    if(!g_ascii_strcasecmp(value, "true")) on = TRUE;
    else if(!g_ascii_strcasecmp(value, "false")) on = FALSE;
    else return dtb__err(DTB_E_ARG, "%s takes true or false, not \"%s\"", key, value);
    dt_conf_set_bool(key, on);
  }
  else if(k->type == X8_MODEL)
  {
    if(!x8_model_id_ok(value)) return dtb__err(DTB_E_ARG, "\"%s\" is not a model id (%s)", value, key);
    dt_conf_set_string(key, value);
  }
  else
  {
    int found = 0;
    for(int i = 0; k->values[i]; i++)
      if(!strcmp(value, k->values[i])) found = 1;
    if(!found) return dtb__err(DTB_E_ARG, "\"%s\" is not one of darktable's choices for %s", value, key);
    dt_conf_set_string(key, value);
#ifdef HAVE_AI
    if(!strcmp(key, DT_AI_CONF_PROVIDER)) dt_ai_registry_set_provider(dt_ai_provider_from_string(value));
#endif
  }
#ifdef HAVE_OPENCL
  if(k->opencl) dt_opencl_update_settings();
#endif
  if(k->render && dtb_S.open)
  {
    dtb_pipe_t *ps[2] = { &dtb_S.full, &dtb_S.preview };
    for(int i = 0; i < 2; i++)
      if(ps[i]->ready) dt_dev_pixelpipe_cache_flush(&ps[i]->pipe);
    dtb__pipes_dirty(DT_DEV_PIPE_REMOVE | DT_DEV_PIPE_SYNCH);
  }
  return DTB_OK;
}

int dtb_conf_get(const char *key, char **value)
{
  NEED_INIT();
  if(!value) return dtb__err(DTB_E_ARG, "value is NULL");
  *value = NULL;
  const x8_key_t *k = x8_find(key);
  if(!k) return dtb__err(DTB_E_ARG, "not a key the bridge reads: %s", key ? key : "(null)");
  if(k->type == X8_BOOL) *value = g_strdup(dt_conf_get_bool(key) ? "true" : "false");
  else *value = g_strdup(dt_conf_get_string_const(key));
  return DTB_OK;
}
