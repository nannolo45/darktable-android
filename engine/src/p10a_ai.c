// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * darktable's AI subsystem through the bridge (brief P10a, feasibility).
 *
 * Built only when darktable was configured with USE_AI (the bridge then sees
 * HAVE_AI among darktable's compile definitions); otherwise every call says
 * so. Nothing here changes an edit: the calls install models, run one task
 * on the open image or on a synthetic one, and time it.
 *
 * - dtb_ai_info: what was built, where models live, which are installed;
 * - dtb_ai_model_install: a .dtmodel archive the app downloaded, installed
 *   with darktable's own installer (dt_ai_models_install_local);
 * - dtb_ai_run: one task through darktable's own code, as desktop calls it:
 *   "mask" (common/ai/segmentation.c, as develop/masks/object.c does: the
 *   image rendered by dt_masks_pixel_render, encoded once, one point decoded),
 *   "denoise" and "upscale" (common/ai/restore_rgb.c dt_restore_process_tiled,
 *   as libs/neural_restore.c does), "rawdenoise" (common/ai/restore_raw_bayer.c
 *   dt_restore_raw_bayer on a crop of the sensor data);
 * - dtb_ai_ort_bench: one model file run directly on ONNX Runtime with an
 *   execution provider darktable does not offer (XNNPACK, NNAPI), to see
 *   whether they work at all and how fast: darktable's provider list
 *   (ai/backend.h) has CPU, CoreML, CUDA, MIGraphX, OpenVINO, DirectML only.
 */
#include "dtb_internal.h"

#include <stdio.h>
#include <stdlib.h>
#include <unistd.h>
#include <math.h>
#include <sys/utsname.h>
#include <sys/wait.h>
#include <glib/gstdio.h>

#ifdef HAVE_AI
#include "ai/backend.h"
#include "common/ai_models.h"
#include "common/ai/segmentation.h"
#include "common/ai/restore.h"
#include "common/ai/restore_rgb.h"
#include "common/ai/restore_raw_bayer.h"
#include "develop/masks.h"
#include "common/image_cache.h"
#include <dlfcn.h>
#ifdef DTB_HAVE_ORT_HEADERS
#include <onnxruntime_c_api.h>
#endif
#endif

/* ---- memory: resident set now and its peak since the last reset -------- */

G_GNUC_UNUSED static long _status_kb(const char *key)
{
  gchar *text = NULL;
  if(!g_file_get_contents("/proc/self/status", &text, NULL, NULL)) return -1;
  long v = -1;
  const char *p = strstr(text, key);
  if(p) sscanf(p + strlen(key), ":%ld", &v);
  g_free(text);
  return v;
}

/* the kernel resets VmHWM to the current RSS on "5" (Linux 4.0+); FALSE if refused */
G_GNUC_UNUSED static gboolean _peak_reset(void)
{
  FILE *f = g_fopen("/proc/self/clear_refs", "w");
  if(!f) return FALSE;
  const gboolean ok = fputs("5", f) >= 0;
  return (fclose(f) == 0) && ok;
}

G_GNUC_UNUSED static void _mem_members(JsonBuilder *b, const long rss0_kb, const gboolean reset_ok)
{
  json_builder_set_member_name(b, "rss_before_mb");
  json_builder_add_double_value(b, rss0_kb / 1024.0);
  json_builder_set_member_name(b, "rss_after_mb");
  json_builder_add_double_value(b, _status_kb("VmRSS") / 1024.0);
  json_builder_set_member_name(b, "peak_rss_mb");
  json_builder_add_double_value(b, _status_kb("VmHWM") / 1024.0);
  json_builder_set_member_name(b, "peak_is_since_start");  // TRUE: the peak could not be reset, it is the process's
  json_builder_add_boolean_value(b, !reset_ok);
}

static const char *_str_arg(JsonObject *o, const char *name, const char *def)
{
  return (o && json_object_has_member(o, name)) ? json_object_get_string_member(o, name) : def;
}

#ifndef HAVE_AI

int dtb_ai_info(char **json)
{
  NEED_INIT();
  if(!json) return dtb__err(DTB_E_ARG, "json is NULL");
  *json = g_strdup("{\"built\":false}");
  return DTB_OK;
}

#define NOT_BUILT() dtb__err(DTB_E_STATE, "this engine was built without darktable's AI features (USE_AI)")
int dtb_ai_model_install(const char *path, char **json)
{ (void)path; if(json) *json = NULL; NEED_INIT(); return NOT_BUILT(); }
int dtb_ai_run(const char *task, const char *args_json, char **json)
{ (void)task; (void)args_json; if(json) *json = NULL; NEED_INIT(); return NOT_BUILT(); }
int dtb_ai_ort_bench(const char *args_json, char **json)
{ (void)args_json; if(json) *json = NULL; NEED_INIT(); return NOT_BUILT(); }

#else /* HAVE_AI */

static void _ms(JsonBuilder *b, const char *name, const double ms);

static gchar *_ort_path(void)
{
  return g_build_filename(darktable.plugindir, "libonnxruntime.so", NULL);
}

int dtb_ai_info(char **json)
{
  NEED_INIT();
  if(!json) return dtb__err(DTB_E_ARG, "json is NULL");
  *json = NULL;
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "built");
  json_builder_add_boolean_value(b, TRUE);
  json_builder_set_member_name(b, "download_built");
#ifdef HAVE_AI_DOWNLOAD
  json_builder_add_boolean_value(b, TRUE);
#else
  json_builder_add_boolean_value(b, FALSE);
#endif
  json_builder_set_member_name(b, "enabled");
  json_builder_add_boolean_value(b, dt_ai_registry_is_enabled());
  json_builder_set_member_name(b, "darktable_version");
  json_builder_add_string_value(b, darktable_package_version);

  gchar *ort = _ort_path();
  char *ver = NULL, *eps = NULL;
  const int ok = g_file_test(ort, G_FILE_TEST_EXISTS) && dt_ai_ort_probe_library_full(ort, &ver, &eps);
  json_builder_set_member_name(b, "ort_library");
  json_builder_add_string_value(b, ort);
  json_builder_set_member_name(b, "ort_version");
  if(ok && ver) json_builder_add_string_value(b, ver); else json_builder_add_null_value(b);
  json_builder_set_member_name(b, "ort_providers");
  if(ok && eps) json_builder_add_string_value(b, eps); else json_builder_add_null_value(b);
  g_free(ver);
  g_free(eps);
  g_free(ort);

  gchar *models_dir = dt_ai_resolve_models_path_override();
  json_builder_set_member_name(b, "models_dir");
  if(models_dir) json_builder_add_string_value(b, models_dir); else json_builder_add_null_value(b);
  g_free(models_dir);

  dt_ai_models_refresh_status();
  json_builder_set_member_name(b, "models");
  json_builder_begin_array(b);
  const int n = dt_ai_models_get_count();
  for(int i = 0; i < n; i++)
  {
    dt_ai_model_t *m = dt_ai_models_get_by_index(i);
    if(!m) continue;
    json_builder_begin_object(b);
    json_builder_set_member_name(b, "id");
    json_builder_add_string_value(b, m->id ? m->id : "");
    json_builder_set_member_name(b, "task");
    json_builder_add_string_value(b, m->task ? m->task : "");
    json_builder_set_member_name(b, "default");
    json_builder_add_boolean_value(b, m->is_default);
    json_builder_set_member_name(b, "installed");
    json_builder_add_boolean_value(b, m->status == DT_AI_MODEL_DOWNLOADED || m->status == DT_AI_MODEL_UPDATE_AVAILABLE);
    // brief ai-tab-parity: what desktop's model list shows (gui/preferences_ai.c _refresh_model_list)
    const gboolean on_disk = m->status == DT_AI_MODEL_DOWNLOADED || m->status == DT_AI_MODEL_UPDATE_AVAILABLE
                             || m->status == DT_AI_MODEL_UPDATE_REQUIRED;
    json_builder_set_member_name(b, "name");
    json_builder_add_string_value(b, m->name ? m->name : (m->id ? m->id : ""));
    json_builder_set_member_name(b, "version");
    if(on_disk) json_builder_add_string_value(b, m->version && m->version[0] ? m->version : "0.0");
    else json_builder_add_null_value(b);
    json_builder_set_member_name(b, "min_version");
    if(m->min_version) json_builder_add_string_value(b, m->min_version); else json_builder_add_null_value(b);
    json_builder_set_member_name(b, "status");
    json_builder_add_string_value(b, m->status == DT_AI_MODEL_UPDATE_REQUIRED ? "update_required"
                                     : m->status == DT_AI_MODEL_UPDATE_AVAILABLE ? "update_available"
                                     : on_disk ? "downloaded" : "not_downloaded");
    json_builder_set_member_name(b, "from_catalog");
    json_builder_add_boolean_value(b, m->from_catalog);
    json_builder_set_member_name(b, "origin");
    if(m->from_file) json_builder_add_string_value(b, "file");
    else if(m->repository) json_builder_add_string_value(b, m->repository);
    else json_builder_add_null_value(b);
    json_builder_set_member_name(b, "active");
    gboolean active = FALSE;
    if(m->task && m->task[0])
    {
      char *a = dt_ai_models_get_active_for_task(m->task);
      active = a && m->id && !strcmp(a, m->id);
      g_free(a);
    }
    json_builder_add_boolean_value(b, active);
    json_builder_end_object(b);
    dt_ai_model_free(m);
  }
  json_builder_end_array(b);
  // brief ai-tab-parity: desktop's per-model "enabled" is one model per task (plugins/ai/models/active/<task>)
  json_builder_set_member_name(b, "active");
  json_builder_begin_object(b);
  static const char *const tasks[] = { "mask", "denoise", "rawdenoise", "upscale" };
  for(size_t t = 0; t < G_N_ELEMENTS(tasks); t++)
  {
    char *a = dt_ai_models_get_active_for_task(tasks[t]);
    json_builder_set_member_name(b, tasks[t]);
    json_builder_add_string_value(b, a ? a : "");
    g_free(a);
  }
  json_builder_end_object(b);
  json_builder_set_member_name(b, "repository");
  const char *official = dt_ai_models_official_repository();
  if(official) json_builder_add_string_value(b, official); else json_builder_add_null_value(b);
  json_builder_set_member_name(b, "provider");
  json_builder_add_string_value(b, dt_conf_get_string_const("plugins/ai/provider"));
  json_builder_end_object(b);
  *json = dtb__json_finish(b);
  return DTB_OK;
}

int dtb_ai_model_install(const char *path, char **json)
{
  if(json) *json = NULL;
  NEED_INIT();
  if(!path || !json) return dtb__err(DTB_E_ARG, "path and json are required");
  if(!dt_ai_registry_is_enabled()) return dtb__err(DTB_E_STATE, "darktable's AI features are disabled");
  const double t0 = dtb__t();
  char *err = dt_ai_models_install_local(path);
  if(err)
  {
    const int r = dtb__err(DTB_E_IO, "model not installed: %s", err);
    g_free(err);
    return r;
  }
  dt_ai_models_refresh_status();
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  _ms(b, "install_ms", dtb__t() - t0);
  json_builder_end_object(b);
  *json = dtb__json_finish(b);
  return DTB_OK;
}

/* ---- inputs ------------------------------------------------------------ */

/* a reproducible test pattern: smooth gradients, a few discs and noise, so
 * that the models see structure (timing does not depend on content) */
static uint8_t *_synthetic_rgb(const int w, const int h)
{
  uint8_t *rgb = g_malloc((size_t)w * h * 3);
  guint32 s = 12345u;
  for(int y = 0; y < h; y++)
    for(int x = 0; x < w; x++)
    {
      const float fx = (float)x / w, fy = (float)y / h;
      const float dx = fx - 0.5f, dy = fy - 0.5f;
      const gboolean disc = dx * dx + dy * dy < 0.04f;
      s = s * 1664525u + 1013904223u;
      const float n = ((s >> 24) / 255.0f - 0.5f) * 0.12f;
      float c[3] = { disc ? 0.85f : 0.2f + 0.5f * fx, disc ? 0.3f : 0.3f + 0.4f * fy, disc ? 0.2f : 0.6f - 0.3f * fx };
      for(int k = 0; k < 3; k++)
        rgb[((size_t)y * w + x) * 3 + k] = (uint8_t)CLAMP((c[k] + n) * 255.0f + 0.5f, 0.0f, 255.0f);
    }
  return rgb;
}

/* the open image, rendered as object.c renders it for the encoder: the
 * processed image scaled so its long edge is `size` (never up) */
static uint8_t *_session_rgb(const int size, int *w, int *h)
{
  int fw = 0, fh = 0;
  dt_masks_pixel_render_t *r = dt_masks_pixel_render_init(dtb_S.imgid, dtb_S.dev.history_end, &fw, &fh);
  if(!r) return NULL;
  const double scale = fmin(1.0, fmin((double)size / fw, (double)size / fh));
  *w = (int)(scale * fw);
  *h = (int)(scale * fh);
  uint8_t *rgb = dt_masks_pixel_render(r, *w, *h, (float)scale);
  dt_masks_pixel_render_cleanup(r);
  return rgb;
}

static inline float _srgb_to_linear(const float v)
{
  return v <= 0.04045f ? v / 12.92f : powf((v + 0.055f) / 1.055f, 2.4f);
}

static inline float _linear_to_srgb(const float v)
{
  const float c = CLAMP(v, 0.0f, 1.0f);
  return c <= 0.0031308f ? c * 12.92f : 1.055f * powf(c, 1.0f / 2.4f) - 0.055f;
}

static gboolean _write_ppm(const char *path, const uint8_t *rgb, const int w, const int h, const int channels)
{
  FILE *f = g_fopen(path, "wb");
  if(!f) return FALSE;
  fprintf(f, "P%d\n%d %d\n255\n", channels == 1 ? 5 : 6, w, h);
  const size_t n = (size_t)w * h * channels;
  const gboolean ok = fwrite(rgb, 1, n, f) == n;
  return (fclose(f) == 0) && ok;
}


static double _num_arg(JsonObject *o, const char *name, const double def)
{
  return (o && json_object_has_member(o, name)) ? json_object_get_double_member(o, name) : def;
}

/* a duration from two dtb__t() readings (milliseconds), to 0.1 ms */
static void _ms(JsonBuilder *b, const char *name, const double ms)
{
  json_builder_set_member_name(b, name);
  json_builder_add_double_value(b, round(ms * 10.0) / 10.0);
}

/* the input image for a task: the open image (source "session") or the test
 * pattern (source "synthetic", w x h) */
static uint8_t *_input_rgb(JsonObject *o, const int def_size, int *w, int *h, const char **source)
{
  *source = _str_arg(o, "source", "synthetic");
  if(!g_strcmp0(*source, "session"))
  {
    if(!dtb_S.open) { dtb__err(DTB_E_STATE, "no image open"); return NULL; }
    uint8_t *rgb = _session_rgb((int)_num_arg(o, "size", def_size), w, h);
    if(!rgb) dtb__err(DTB_E_ENGINE, "the image could not be rendered");
    return rgb;
  }
  if(g_strcmp0(*source, "synthetic")) { dtb__err(DTB_E_ARG, "source is \"session\" or \"synthetic\""); return NULL; }
  *w = (int)_num_arg(o, "width", def_size);
  *h = (int)_num_arg(o, "height", def_size * 2 / 3);
  if(*w < 16 || *h < 16 || *w > 16384 || *h > 16384) { dtb__err(DTB_E_ARG, "width and height 16..16384"); return NULL; }
  return _synthetic_rgb(*w, *h);
}

/* ---- tasks ------------------------------------------------------------- */

static int _task_mask(JsonObject *o, JsonBuilder *b)
{
  int w = 0, h = 0;
  const char *source = NULL;
  // object.c's default render size (SEG_RENDER_DEFAULT, develop/masks/object.c)
  uint8_t *rgb = _input_rgb(o, 1536, &w, &h, &source);
  if(!rgb) return DTB_E_ENGINE;
  const double t0 = dtb__t();
  dt_ai_environment_t *env = dt_ai_env_init(NULL);
  char *model_id = dt_ai_models_get_active_for_task("mask");
  dt_seg_context_t *seg = (env && model_id) ? dt_seg_load(env, model_id) : NULL;
  const double t1 = dtb__t();
  if(!seg)
  {
    g_free(rgb);
    if(env) dt_ai_env_destroy(env);
    const int r = dtb__err(DTB_E_NOT_FOUND, "no object mask model could be loaded (%s)", model_id ? model_id : "none installed");
    g_free(model_id);
    return r;
  }
  const gboolean enc = dt_seg_encode_image(seg, rgb, w, h);
  const double t2 = dtb__t();
  float *mask = NULL;
  int mw = 0, mh = 0;
  double t3 = t2, t4 = t2;
  const dt_seg_point_t pt = { (float)(_num_arg(o, "x", 0.5) * w), (float)(_num_arg(o, "y", 0.5) * h), 1 };
  if(enc)
  {
    mask = dt_seg_compute_mask(seg, &pt, 1, &mw, &mh);
    t3 = dtb__t();
    // a second decode of the same point, as a second click costs (warm decoder)
    dt_seg_reset_prev_mask(seg);
    float *again = dt_seg_compute_mask(seg, &pt, 1, &mw, &mh);
    t4 = dtb__t();
    g_free(again);
  }
  int r = DTB_OK;
  if(!enc) r = dtb__err(DTB_E_ENGINE, "the encoder failed");
  else if(!mask) r = dtb__err(DTB_E_ENGINE, "the decoder failed");
  else
  {
    size_t on = 0;
    const size_t n = (size_t)mw * mh;
    uint8_t *g = g_malloc(n);
    for(size_t i = 0; i < n; i++) { g[i] = (uint8_t)CLAMP(mask[i] * 255.0f + 0.5f, 0.0f, 255.0f); on += mask[i] > 0.5f; }
    json_builder_set_member_name(b, "model");
    json_builder_add_string_value(b, model_id);
    json_builder_set_member_name(b, "source");
    json_builder_add_string_value(b, source);
    json_builder_set_member_name(b, "width");
    json_builder_add_int_value(b, mw);
    json_builder_set_member_name(b, "height");
    json_builder_add_int_value(b, mh);
    json_builder_set_member_name(b, "coverage");
    json_builder_add_double_value(b, (double)on / n);
    _ms(b, "load_ms", t1 - t0);
    _ms(b, "encode_ms", t2 - t1);
    _ms(b, "decode_first_ms", t3 - t2);
    _ms(b, "decode_again_ms", t4 - t3);
    const char *out = _str_arg(o, "out", NULL);
    if(out && !_write_ppm(out, g, mw, mh, 1)) r = dtb__err(DTB_E_IO, "cannot write %s", out);
    const char *in_out = _str_arg(o, "input_out", NULL);
    if(r == DTB_OK && in_out && !_write_ppm(in_out, rgb, w, h, 3)) r = dtb__err(DTB_E_IO, "cannot write %s", in_out);
    g_free(g);
  }
  g_free(mask);
  dt_seg_free(seg);
  dt_ai_env_destroy(env);
  g_free(model_id);
  g_free(rgb);
  return r;
}

typedef struct _rows_t
{
  float *out;  // 3 channels
  int w;
} _rows_t;

static int _row_writer(const float *scanline, int out_w, int y, void *user)
{
  _rows_t *r = user;
  memcpy(r->out + (size_t)y * r->w * 3, scanline, sizeof(float) * 3 * MIN(out_w, r->w));
  return 0;
}

static double _psnr8(const uint8_t *a, const uint8_t *b, const size_t n)
{
  double se = 0.0;
  for(size_t i = 0; i < n; i++) { const double d = (double)a[i] - b[i]; se += d * d; }
  if(se == 0.0) return 999.0;
  return 10.0 * log10(255.0 * 255.0 / (se / n));
}

static int _task_restore(JsonObject *o, JsonBuilder *b, const int scale)
{
  int w = 0, h = 0;
  const char *source = NULL;
  // denoise: about 1 megapixel; upscale: about a quarter, giving 1 megapixel out
  uint8_t *rgb = _input_rgb(o, scale == 1 ? 1224 : 612, &w, &h, &source);
  if(!rgb) return DTB_E_ENGINE;
  const double t0 = dtb__t();
  dt_restore_env_t *env = dt_restore_env_init();
  dt_restore_context_t *ctx = env ? (scale == 1 ? dt_restore_load_denoise(env) : dt_restore_load_upscale_x2(env)) : NULL;
  const double t1 = dtb__t();
  if(!ctx)
  {
    g_free(rgb);
    dt_restore_env_destroy(env);
    return dtb__err(DTB_E_NOT_FOUND, "no %s model could be loaded", scale == 1 ? "denoise" : "upscale");
  }
  // input: linear Rec.709 RGBA (dt_restore_set_profile NULL: the model's own sRGB conversion)
  const size_t n = (size_t)w * h;
  float *in = dt_alloc_align_float(n * 4);
  for(size_t i = 0; i < n; i++)
  {
    for(int k = 0; k < 3; k++) in[i * 4 + k] = _srgb_to_linear(rgb[i * 3 + k] / 255.0f);
    in[i * 4 + 3] = 1.0f;
  }
  const int ow = w * scale, oh = h * scale;
  _rows_t rows = { g_malloc0(sizeof(float) * 3 * (size_t)ow * oh), ow };
  const int res = dt_restore_process_tiled(ctx, in, w, h, scale, _row_writer, &rows, NULL);
  const double t2 = dtb__t();
  int r = DTB_OK;
  if(res != 0) r = dtb__err(DTB_E_ENGINE, "inference failed (%d)", res);
  else
  {
    const size_t on = (size_t)ow * oh;
    uint8_t *o8 = g_malloc(on * 3);
    for(size_t i = 0; i < on * 3; i++) o8[i] = (uint8_t)(_linear_to_srgb(rows.out[i]) * 255.0f + 0.5f);
    json_builder_set_member_name(b, "source");
    json_builder_add_string_value(b, source);
    json_builder_set_member_name(b, "in_width");
    json_builder_add_int_value(b, w);
    json_builder_set_member_name(b, "in_height");
    json_builder_add_int_value(b, h);
    json_builder_set_member_name(b, "out_width");
    json_builder_add_int_value(b, ow);
    json_builder_set_member_name(b, "out_height");
    json_builder_add_int_value(b, oh);
    json_builder_set_member_name(b, "tile");
    json_builder_add_int_value(b, dt_restore_get_tile_size(ctx));
    _ms(b, "load_ms", t1 - t0);
    _ms(b, "run_ms", t2 - t1);
    json_builder_set_member_name(b, "run_ms_per_input_mpix");
    json_builder_add_double_value(b, round((t2 - t1) / (n / 1e6)));
    if(scale == 1)
    {
      json_builder_set_member_name(b, "psnr_vs_input_db");
      json_builder_add_double_value(b, round(_psnr8(rgb, o8, n * 3) * 100.0) / 100.0);
    }
    double mean = 0.0;
    for(size_t i = 0; i < on * 3; i++) mean += o8[i];
    json_builder_set_member_name(b, "out_mean");
    json_builder_add_double_value(b, round(mean / (on * 3) * 100.0) / 100.0);
    const char *out = _str_arg(o, "out", NULL);
    if(out && !_write_ppm(out, o8, ow, oh, 3)) r = dtb__err(DTB_E_IO, "cannot write %s", out);
    const char *in_out = _str_arg(o, "input_out", NULL);
    if(r == DTB_OK && in_out && !_write_ppm(in_out, rgb, w, h, 3)) r = dtb__err(DTB_E_IO, "cannot write %s", in_out);
    g_free(o8);
  }
  g_free(rows.out);
  dt_free_align(in);
  dt_restore_unref(ctx);
  dt_restore_env_destroy(env);
  g_free(rgb);
  return r;
}

/* raw denoise: dt_restore_raw_bayer on a centred, even-aligned crop of the
 * open image's sensor data (the whole sensor is what desktop runs; a crop
 * keeps the test short). Bayer sensors only. */
static int _task_rawdenoise(JsonObject *o, JsonBuilder *b)
{
  NEED_SESSION();
  const dt_image_t *cimg = dt_image_cache_get(dtb_S.imgid, 'r');
  if(!cimg) return dtb__err(DTB_E_ENGINE, "image not in cache");
  dt_image_t img = *cimg;
  dt_image_cache_read_release(cimg);
  if(dt_restore_classify_sensor(&img) != DT_RESTORE_SENSOR_CLASS_BAYER)
    return dtb__err(DTB_E_ARG, "raw denoise here needs a Bayer raw");
  const int crop = ((int)_num_arg(o, "crop", 1024)) & ~1;
  const int cw = MIN(crop, img.width) & ~1, ch = MIN(crop, img.height) & ~1;
  const int ox = ((img.width - cw) / 2) & ~1, oy = ((img.height - ch) / 2) & ~1;

  dt_mipmap_buffer_t mbuf;
  dt_mipmap_cache_get(&mbuf, dtb_S.imgid, DT_MIPMAP_FULL, DT_MIPMAP_BLOCKING, 'r');
  if(!mbuf.buf) { dt_mipmap_cache_release(&mbuf); return dtb__err(DTB_E_ENGINE, "no sensor data"); }
  float *cfa = g_malloc(sizeof(float) * (size_t)cw * ch);
  const gboolean u16 = img.buf_dsc.datatype == TYPE_UINT16;
  for(int y = 0; y < ch; y++)
    for(int x = 0; x < cw; x++)
    {
      const size_t si = (size_t)(oy + y) * img.width + (ox + x);
      cfa[(size_t)y * cw + x] = u16 ? (float)((const uint16_t *)mbuf.buf)[si] : ((const float *)mbuf.buf)[si];
    }
  dt_mipmap_cache_release(&mbuf);

  const double t0 = dtb__t();
  dt_restore_env_t *env = dt_restore_env_init();
  dt_restore_context_t *ctx = env ? dt_restore_load_rawdenoise_bayer(env) : NULL;
  const double t1 = dtb__t();
  if(!ctx)
  {
    g_free(cfa);
    dt_restore_env_destroy(env);
    return dtb__err(DTB_E_NOT_FOUND, "no raw denoise model could be loaded");
  }
  // the crop as an image of its own: same sensor, smaller (offsets are even,
  // so the colour filter pattern is the same)
  dt_image_t cimg2 = img;
  cimg2.width = cw;
  cimg2.height = ch;
  // the visible area (restore_raw_bayer.c reads crop_x/y and p_width/height): all of the crop
  cimg2.crop_x = cimg2.crop_y = 0;
  cimg2.p_width = cw;
  cimg2.p_height = ch;
  uint16_t *out = g_malloc(sizeof(uint16_t) * (size_t)cw * ch);
  const int res = dt_restore_raw_bayer(ctx, &cimg2, cfa, cw, ch, out, (float)_num_arg(o, "strength", 1.0), NULL);
  const double t2 = dtb__t();
  int r = DTB_OK;
  if(res != 0) r = dtb__err(DTB_E_ENGINE, "raw denoise failed (%d)", res);
  else
  {
    // how much changed, in the sensor's units above black
    const double white = img.raw_white_point > 0 ? img.raw_white_point : 65535.0;
    double se = 0.0, d_mean = 0.0;
    const size_t n = (size_t)cw * ch;
    for(size_t i = 0; i < n; i++)
    {
      const double d = ((double)out[i] - cfa[i]) / white;
      se += d * d;
      d_mean += d;
    }
    json_builder_set_member_name(b, "crop_width");
    json_builder_add_int_value(b, cw);
    json_builder_set_member_name(b, "crop_height");
    json_builder_add_int_value(b, ch);
    json_builder_set_member_name(b, "tile");
    json_builder_add_int_value(b, dt_restore_get_tile_size(ctx));
    _ms(b, "load_ms", t1 - t0);
    _ms(b, "run_ms", t2 - t1);
    json_builder_set_member_name(b, "run_ms_per_mpix");
    json_builder_add_double_value(b, round((t2 - t1) / (n / 1e6)));
    json_builder_set_member_name(b, "psnr_vs_input_db");
    json_builder_add_double_value(b, se > 0 ? round(10.0 * log10(1.0 / (se / n)) * 100.0) / 100.0 : 999.0);
    json_builder_set_member_name(b, "mean_change");
    json_builder_add_double_value(b, d_mean / n);
    const char *path = _str_arg(o, "out", NULL);
    if(path)
    {
      // 16-bit PGM (big endian), the crop's sensor values
      FILE *f = g_fopen(path, "wb");
      gboolean ok = f != NULL;
      if(f)
      {
        fprintf(f, "P5\n%d %d\n65535\n", cw, ch);
        for(size_t i = 0; i < n && ok; i++)
        {
          const uint8_t be[2] = { out[i] >> 8, out[i] & 0xff };
          ok = fwrite(be, 1, 2, f) == 2;
        }
        ok = (fclose(f) == 0) && ok;
      }
      if(!ok) r = dtb__err(DTB_E_IO, "cannot write %s", path);
    }
  }
  g_free(out);
  g_free(cfa);
  dt_restore_unref(ctx);
  dt_restore_env_destroy(env);
  return r;
}

int dtb_ai_run(const char *task, const char *args_json, char **json)
{
  if(json) *json = NULL;
  NEED_INIT();
  if(!task || !json) return dtb__err(DTB_E_ARG, "task and json are required");
  if(!dt_ai_registry_is_enabled()) return dtb__err(DTB_E_STATE, "darktable's AI features are disabled");
  JsonNode *root = NULL;
  JsonObject *o = NULL;
  if(args_json && args_json[0])
  {
    root = dtb__json_parse(args_json);
    if(!root) return DTB_E_ARG;
    if(!JSON_NODE_HOLDS_OBJECT(root)) { json_node_unref(root); return dtb__err(DTB_E_ARG, "args must be an object"); }
    o = json_node_get_object(root);
  }
  const long rss0 = _status_kb("VmRSS");
  const gboolean reset = _peak_reset();
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "task");
  json_builder_add_string_value(b, task);
  int r;
  if(!g_strcmp0(task, "mask")) r = _task_mask(o, b);
  else if(!g_strcmp0(task, "denoise")) r = _task_restore(o, b, 1);
  else if(!g_strcmp0(task, "upscale")) r = _task_restore(o, b, 2);
  else if(!g_strcmp0(task, "rawdenoise")) r = _task_rawdenoise(o, b);
  else r = dtb__err(DTB_E_ARG, "task is mask, denoise, upscale or rawdenoise");
  if(root) json_node_unref(root);
  if(r != DTB_OK) { g_object_unref(b); return r; }
  json_builder_set_member_name(b, "provider");
  // the provider darktable's own sessions use (plugins/ai/provider; auto resolves to CPU on Android and Linux without GPU libraries)
  json_builder_add_string_value(b, dt_ai_provider_to_string(dt_ai_provider_from_string(dt_conf_get_string_const(DT_AI_CONF_PROVIDER))));
  json_builder_set_member_name(b, "threads");
  json_builder_add_int_value(b, (gint64)sysconf(_SC_NPROCESSORS_ONLN));
  _mem_members(b, rss0, reset);
  json_builder_end_object(b);
  *json = dtb__json_finish(b);
  return DTB_OK;
}

/* ---- ONNX Runtime directly, per execution provider --------------------- */

#ifndef DTB_HAVE_ORT_HEADERS
int dtb_ai_ort_bench(const char *args_json, char **json)
{
  (void)args_json;
  if(json) *json = NULL;
  NEED_INIT();
  return dtb__err(DTB_E_STATE, "the bridge was built without ONNX Runtime's headers");
}
#else

#define ORT_CHECK(expr)                                                                   \
  do { OrtStatus *_st = (expr);                                                           \
       if(_st) { err = g_strdup(api->GetErrorMessage(_st)); api->ReleaseStatus(_st); goto done; } \
  } while(0)

static size_t _elem_size(const ONNXTensorElementDataType t)
{
  switch(t)
  {
    case ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT: case ONNX_TENSOR_ELEMENT_DATA_TYPE_INT32: return 4;
    case ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT16: return 2;
    case ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64: case ONNX_TENSOR_ELEMENT_DATA_TYPE_DOUBLE: return 8;
    case ONNX_TENSOR_ELEMENT_DATA_TYPE_BOOL: case ONNX_TENSOR_ELEMENT_DATA_TYPE_UINT8: case ONNX_TENSOR_ELEMENT_DATA_TYPE_INT8: return 1;
    default: return 0;
  }
}

static void _fill(void *buf, const size_t n, const ONNXTensorElementDataType t)
{
  guint32 s = 777u;
  for(size_t i = 0; i < n; i++)
  {
    s = s * 1664525u + 1013904223u;
    const float v = 0.25f + 0.5f * (s >> 8) / 16777216.0f;
    switch(t)
    {
      case ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT: ((float *)buf)[i] = v; break;
      case ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT16: ((uint16_t *)buf)[i] = 0x3800; break;  // 0.5
      case ONNX_TENSOR_ELEMENT_DATA_TYPE_DOUBLE: ((double *)buf)[i] = v; break;
      case ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64: ((int64_t *)buf)[i] = 1; break;
      case ONNX_TENSOR_ELEMENT_DATA_TYPE_INT32: ((int32_t *)buf)[i] = 1; break;
      default: ((uint8_t *)buf)[i] = 1; break;
    }
  }
}

static int _ort_bench_here(const char *args_json, char **json)
{
  JsonNode *root = dtb__json_parse(args_json);
  if(!root) return DTB_E_ARG;
  if(!JSON_NODE_HOLDS_OBJECT(root)) { json_node_unref(root); return dtb__err(DTB_E_ARG, "args must be an object"); }
  JsonObject *o = json_node_get_object(root);
  const char *model = _str_arg(o, "model", NULL);
  const char *provider = _str_arg(o, "provider", "CPU");
  const int dim = (int)_num_arg(o, "dim", 512);
  const int runs = CLAMP((int)_num_arg(o, "runs", 2), 1, 10);
  const int threads = (int)_num_arg(o, "threads", 0);
  if(!model || !g_file_test(model, G_FILE_TEST_IS_REGULAR))
  {
    json_node_unref(root);
    return dtb__err(DTB_E_ARG, "model must name an .onnx file");
  }
  gchar *model_path = g_strdup(model);
  gchar *prov = g_strdup(provider);
  json_node_unref(root);

  gchar *ort = _ort_path();
  void *lib = dlopen(ort, RTLD_NOW | RTLD_LOCAL);
  g_free(ort);
  if(!lib) { g_free(model_path); g_free(prov); return dtb__err(DTB_E_ENGINE, "cannot load ONNX Runtime: %s", dlerror()); }
  const OrtApiBase *(*get_base)(void) = (const OrtApiBase *(*)(void))dlsym(lib, "OrtGetApiBase");
  const OrtApi *api = get_base ? get_base()->GetApi(ORT_API_VERSION) : NULL;
  if(!api) { dlclose(lib); g_free(model_path); g_free(prov); return dtb__err(DTB_E_ENGINE, "ONNX Runtime API %d not available", ORT_API_VERSION); }

  char *err = NULL;
  OrtEnv *env = NULL;
  OrtSessionOptions *so = NULL;
  OrtSession *sess = NULL;
  OrtMemoryInfo *mi = NULL;
  OrtAllocator *alloc = NULL;
  size_t n_in = 0, n_out = 0;
  char **in_names = NULL, **out_names = NULL;
  OrtValue **ins = NULL, **outs = NULL;
  void **bufs = NULL;
  double load_s = 0, first_s = 0, next_s = 0;
  GString *shapes = g_string_new(NULL);
  const long rss0 = _status_kb("VmRSS");
  const gboolean reset = _peak_reset();

  ORT_CHECK(api->CreateEnv(ORT_LOGGING_LEVEL_ERROR, "dtbridge", &env));
  ORT_CHECK(api->CreateSessionOptions(&so));
  ORT_CHECK(api->SetSessionGraphOptimizationLevel(so, ORT_ENABLE_ALL));
  if(!g_strcmp0(prov, "XNNPACK"))
  {
    // ORT's advice for XNNPACK: its own thread pool, ORT's intra-op pool at 1 without spinning
    gchar *nt = g_strdup_printf("%d", threads > 0 ? threads : (int)sysconf(_SC_NPROCESSORS_ONLN));
    const char *k[] = { "intra_op_num_threads" };
    const char *v[] = { nt };
    ORT_CHECK(api->AddSessionConfigEntry(so, "session.intra_op.allow_spinning", "0"));
    ORT_CHECK(api->SetIntraOpNumThreads(so, 1));
    OrtStatus *st = api->SessionOptionsAppendExecutionProvider(so, "XNNPACK", k, v, 1);
    g_free(nt);
    if(st) { err = g_strdup(api->GetErrorMessage(st)); api->ReleaseStatus(st); goto done; }
  }
  else
  {
    if(threads > 0) ORT_CHECK(api->SetIntraOpNumThreads(so, threads));
    if(!g_strcmp0(prov, "NNAPI"))
    {
      OrtStatus *(*nnapi)(OrtSessionOptions *, uint32_t)
        = (OrtStatus * (*)(OrtSessionOptions *, uint32_t))dlsym(lib, "OrtSessionOptionsAppendExecutionProvider_Nnapi");
      if(!nnapi) { err = g_strdup("this ONNX Runtime has no NNAPI provider"); goto done; }
      ORT_CHECK(nnapi(so, 0));
    }
    else if(g_strcmp0(prov, "CPU")) { err = g_strdup("provider is CPU, XNNPACK or NNAPI"); goto done; }
  }
  {
    const double t0 = dtb__t();
    ORT_CHECK(api->CreateSession(env, model_path, so, &sess));
    load_s = dtb__t() - t0;
  }
  ORT_CHECK(api->GetAllocatorWithDefaultOptions(&alloc));
  ORT_CHECK(api->CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &mi));
  ORT_CHECK(api->SessionGetInputCount(sess, &n_in));
  ORT_CHECK(api->SessionGetOutputCount(sess, &n_out));
  in_names = g_new0(char *, n_in);
  out_names = g_new0(char *, n_out);
  ins = g_new0(OrtValue *, n_in);
  outs = g_new0(OrtValue *, n_out);
  bufs = g_new0(void *, n_in);
  for(size_t i = 0; i < n_out; i++) ORT_CHECK(api->SessionGetOutputName(sess, i, alloc, &out_names[i]));
  for(size_t i = 0; i < n_in; i++)
  {
    ORT_CHECK(api->SessionGetInputName(sess, i, alloc, &in_names[i]));
    OrtTypeInfo *ti = NULL;
    ORT_CHECK(api->SessionGetInputTypeInfo(sess, i, &ti));
    const OrtTensorTypeAndShapeInfo *tsi = NULL;
    OrtStatus *st = api->CastTypeInfoToTensorInfo(ti, &tsi);
    size_t nd = 0;
    ONNXTensorElementDataType et = ONNX_TENSOR_ELEMENT_DATA_TYPE_UNDEFINED;
    int64_t dims[8] = { 0 };
    if(!st && tsi) st = api->GetDimensionsCount(tsi, &nd);
    if(!st && nd <= 8) st = api->GetDimensions(tsi, dims, nd);
    if(!st) st = api->GetTensorElementType(tsi, &et);
    api->ReleaseTypeInfo(ti);
    if(st) { err = g_strdup(api->GetErrorMessage(st)); api->ReleaseStatus(st); goto done; }
    if(nd > 8 || !_elem_size(et)) { err = g_strdup_printf("input %s: unsupported shape or type", in_names[i]); goto done; }
    size_t count = 1;
    for(size_t d = 0; d < nd; d++)
    {
      if(dims[d] <= 0) dims[d] = d == 0 ? 1 : (d == 1 && nd == 4 ? 3 : dim);
      count *= (size_t)dims[d];
    }
    g_string_append_printf(shapes, "%s%s[", shapes->len ? " " : "", in_names[i]);
    for(size_t d = 0; d < nd; d++) g_string_append_printf(shapes, "%s%" G_GINT64_FORMAT, d ? "x" : "", (gint64)dims[d]);
    g_string_append_c(shapes, ']');
    bufs[i] = g_malloc(count * _elem_size(et));
    _fill(bufs[i], count, et);
    ORT_CHECK(api->CreateTensorWithDataAsOrtValue(mi, bufs[i], count * _elem_size(et), dims, nd, et, &ins[i]));
  }
  for(int k = 0; k < runs; k++)
  {
    for(size_t i = 0; i < n_out; i++) if(outs[i]) { api->ReleaseValue(outs[i]); outs[i] = NULL; }
    const double t0 = dtb__t();
    ORT_CHECK(api->Run(sess, NULL, (const char *const *)in_names, (const OrtValue *const *)ins, n_in,
                       (const char *const *)out_names, n_out, outs));
    const double t = dtb__t() - t0;
    if(k == 0) first_s = t; else next_s += t;
  }
  if(runs > 1) next_s /= runs - 1;

done:;
  int r = DTB_OK;
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "model");
  json_builder_add_string_value(b, model_path);
  json_builder_set_member_name(b, "provider");
  json_builder_add_string_value(b, prov);
  json_builder_set_member_name(b, "ok");
  json_builder_add_boolean_value(b, err == NULL);
  if(err)
  {
    json_builder_set_member_name(b, "error");
    json_builder_add_string_value(b, err);
  }
  else
  {
    json_builder_set_member_name(b, "inputs");
    json_builder_add_string_value(b, shapes->str);
    _ms(b, "load_ms", load_s);
    _ms(b, "first_run_ms", first_s);
    if(runs > 1) _ms(b, "run_ms", next_s);
  }
  json_builder_set_member_name(b, "threads");
  json_builder_add_int_value(b, threads > 0 ? threads : (gint64)sysconf(_SC_NPROCESSORS_ONLN));
  _mem_members(b, rss0, reset);
  json_builder_end_object(b);
  *json = dtb__json_finish(b);

  for(size_t i = 0; i < n_out; i++) { if(outs && outs[i]) api->ReleaseValue(outs[i]); if(out_names && out_names[i]) alloc->Free(alloc, out_names[i]); }
  for(size_t i = 0; i < n_in; i++)
  {
    if(ins && ins[i]) api->ReleaseValue(ins[i]);
    if(in_names && in_names[i]) alloc->Free(alloc, in_names[i]);
    if(bufs) g_free(bufs[i]);
  }
  g_free(ins); g_free(outs); g_free(in_names); g_free(out_names); g_free(bufs);
  if(mi) api->ReleaseMemoryInfo(mi);
  if(sess) api->ReleaseSession(sess);
  if(so) api->ReleaseSessionOptions(so);
  if(env) api->ReleaseEnv(env);
  dlclose(lib);
  g_string_free(shapes, TRUE);
  g_free(model_path);
  g_free(prov);
  g_free(err);
  return r;
}

/* A provider can bring the process down: XNNPACK on the x86_64 emulator
 * raised SIGFPE inside ONNX Runtime (p10a-ai run 47665506812). Each model and
 * provider therefore runs in a child process (fork), which sends its JSON back
 * through a pipe; a child that dies or runs too long is a result ("ok":
 * false), not a crash of the app. Only this thread exists in the child, which
 * calls nothing but ONNX Runtime, json-glib and _exit. DTB_AI_NO_FORK=1 runs
 * in the calling process instead. */
int dtb_ai_ort_bench(const char *args_json, char **json)
{
  if(json) *json = NULL;
  NEED_INIT();
  if(!args_json || !json) return dtb__err(DTB_E_ARG, "args_json and json are required");
  if(g_getenv("DTB_AI_NO_FORK")) return _ort_bench_here(args_json, json);
  int fd[2];
  if(pipe(fd) != 0) return dtb__err(DTB_E_ENGINE, "pipe failed");
  fflush(NULL);
  const pid_t pid = fork();
  if(pid < 0) { close(fd[0]); close(fd[1]); return dtb__err(DTB_E_ENGINE, "fork failed"); }
  if(pid == 0)
  {
    close(fd[0]);
    char *out = NULL;
    const int r = _ort_bench_here(args_json, &out);
    const char *text = (r == DTB_OK && out) ? out : "";
    size_t n = strlen(text), off = 0;
    while(off < n)
    {
      const ssize_t k = write(fd[1], text + off, n - off);
      if(k <= 0) break;
      off += (size_t)k;
    }
    close(fd[1]);
    _exit(r == DTB_OK ? 0 : 3);
  }
  close(fd[1]);
  GString *buf = g_string_new(NULL);
  char chunk[4096];
  ssize_t k;
  while((k = read(fd[0], chunk, sizeof(chunk))) > 0) g_string_append_len(buf, chunk, k);
  close(fd[0]);
  int status = 0;
  waitpid(pid, &status, 0);
  if(WIFEXITED(status) && WEXITSTATUS(status) == 0 && buf->len)
  {
    *json = g_string_free(buf, FALSE);
    return DTB_OK;
  }
  g_string_free(buf, TRUE);
  // the child died: say how, in the result's own shape
  JsonNode *root = dtb__json_parse(args_json);
  JsonObject *o = root && JSON_NODE_HOLDS_OBJECT(root) ? json_node_get_object(root) : NULL;
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "model");
  json_builder_add_string_value(b, _str_arg(o, "model", ""));
  json_builder_set_member_name(b, "provider");
  json_builder_add_string_value(b, _str_arg(o, "provider", "CPU"));
  json_builder_set_member_name(b, "ok");
  json_builder_add_boolean_value(b, FALSE);
  json_builder_set_member_name(b, "error");
  gchar *e = WIFSIGNALED(status) ? g_strdup_printf("the process running it died with signal %d (%s)", WTERMSIG(status), g_strsignal(WTERMSIG(status)))
                                 : g_strdup_printf("the process running it ended with status %d", WEXITSTATUS(status));
  json_builder_add_string_value(b, e);
  g_free(e);
  json_builder_end_object(b);
  *json = dtb__json_finish(b);
  if(root) json_node_unref(root);
  return DTB_OK;
}
#endif /* DTB_HAVE_ORT_HEADERS */

#endif /* HAVE_AI */

/* ---- the benchmark: every task and every provider, one report ---------- */

static void _line_num(GString *t, JsonObject *o, const char *k, const char *label, const char *unit)
{
  if(o && json_object_has_member(o, k))
    g_string_append_printf(t, " %s %.0f%s,", label, json_object_get_double_member(o, k), unit);
}

int dtb_ai_benchmark(const char *args_json, char **json)
{
  if(json) *json = NULL;
  NEED_INIT();
  if(!json) return dtb__err(DTB_E_ARG, "json is NULL");
  char *info = NULL;
  int r = dtb_ai_info(&info);
  if(r != DTB_OK) return r;
  JsonNode *in = dtb__json_parse(info);
  JsonObject *io = in ? json_node_get_object(in) : NULL;
  if(!io || !json_object_get_boolean_member(io, "built"))
  {
    if(in) json_node_unref(in);
    g_free(info);
    return dtb__err(DTB_E_STATE, "this engine was built without darktable's AI features (USE_AI)");
  }
  JsonNode *an = (args_json && args_json[0]) ? dtb__json_parse(args_json) : NULL;
  JsonObject *ao = an && JSON_NODE_HOLDS_OBJECT(an) ? json_node_get_object(an) : NULL;
  const char *source = _str_arg(ao, "source", "synthetic");
  const char *out_dir = _str_arg(ao, "out_dir", NULL);
  JsonArray *provs = ao && json_object_has_member(ao, "providers") ? json_object_get_array_member(ao, "providers") : NULL;
  JsonArray *skips = ao && json_object_has_member(ao, "skip") ? json_object_get_array_member(ao, "skip") : NULL;
  const char *models_dir = json_object_get_string_member(io, "models_dir");

  GString *t = g_string_new(NULL);
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "info");
  json_builder_add_value(b, json_node_copy(in));
  g_string_append_printf(t, "darktable AI benchmark (dt-android, brief P10a)\nengine: darktable %s, ONNX Runtime %s\n",
                         json_object_get_string_member(io, "darktable_version"),
                         json_object_get_null_member(io, "ort_version") ? "not found" : json_object_get_string_member(io, "ort_version"));
  {
    struct utsname u;
    gchar *meminfo = NULL;
    long total = -1;
    if(g_file_get_contents("/proc/meminfo", &meminfo, NULL, NULL)) sscanf(meminfo, "MemTotal: %ld", &total);
    g_free(meminfo);
    g_string_append_printf(t, "cpu: %s, %ld cores; memory %.1f GB\n", uname(&u) == 0 ? u.machine : "?",
                           sysconf(_SC_NPROCESSORS_ONLN), total / 1048576.0);
  }
  json_builder_set_member_name(b, "results");
  json_builder_begin_array(b);

  // 1. darktable's own code, as the features would call it
  static const char *const tasks[] = { "mask", "denoise", "upscale", "rawdenoise" };
  for(int k = 0; k < 4; k++)
  {
    if(k == 3 && g_strcmp0(source, "session")) continue;  // raw denoise needs a raw: the model alone below
    gchar *outp = out_dir ? g_strdup_printf("%s/bench_%s_%s.%s", out_dir, tasks[k], source, k == 0 ? "pgm" : k == 3 ? "pgm" : "ppm") : NULL;
    gchar *args = k == 3 ? g_strdup_printf("{\"crop\":1024%s%s%s}", outp ? ",\"out\":\"" : "", outp ? outp : "", outp ? "\"" : "")
                         : g_strdup_printf("{\"source\":\"%s\"%s%s%s}", source, outp ? ",\"out\":\"" : "", outp ? outp : "", outp ? "\"" : "");
    char *res = NULL;
    fprintf(stderr, "P10A benchmark: %s\n", tasks[k]);
    const int rr = dtb_ai_run(tasks[k], args, &res);
    g_string_append_printf(t, "%s (%s): ", tasks[k], k == 3 ? "1024 px sensor crop" : source);
    if(rr == DTB_OK)
    {
      fprintf(stderr, "P10A result %s\n", res);  // as it comes: a later step can take the process down
      JsonNode *rn = dtb__json_parse(res);
      JsonObject *ro = json_node_get_object(rn);
      json_builder_add_value(b, json_node_copy(rn));
      if(k == 0)
        g_string_append_printf(t, "%dx%d,", (int)json_object_get_int_member(ro, "width"), (int)json_object_get_int_member(ro, "height"));
      else if(k < 3)
        g_string_append_printf(t, "%dx%d -> %dx%d,", (int)json_object_get_int_member(ro, "in_width"), (int)json_object_get_int_member(ro, "in_height"),
                               (int)json_object_get_int_member(ro, "out_width"), (int)json_object_get_int_member(ro, "out_height"));
      _line_num(t, ro, "load_ms", "load", " ms");
      _line_num(t, ro, "encode_ms", "encode", " ms");
      _line_num(t, ro, "decode_first_ms", "decode", " ms");
      _line_num(t, ro, "decode_again_ms", "decode again", " ms");
      _line_num(t, ro, "run_ms", "run", " ms");
      _line_num(t, ro, "run_ms_per_input_mpix", "=", " ms per input MP");
      _line_num(t, ro, "run_ms_per_mpix", "=", " ms per MP");
      _line_num(t, ro, "peak_rss_mb", "peak", " MB");
      g_string_append_printf(t, " provider %s\n", json_object_get_string_member(ro, "provider"));
      json_node_unref(rn);
    }
    else
    {
      g_string_append_printf(t, "FAILED: %s\n", dtb_last_error());
      json_builder_begin_object(b);
      json_builder_set_member_name(b, "task");
      json_builder_add_string_value(b, tasks[k]);
      json_builder_set_member_name(b, "error");
      json_builder_add_string_value(b, dtb_last_error());
      json_builder_end_object(b);
    }
    g_free(res);
    g_free(args);
    g_free(outp);
  }

  // 2. each model file straight on ONNX Runtime, per execution provider
  static const char *const files[] = { "mask-object-sam21-small/encoder.onnx", "denoise-nind/model.onnx",
                                       "rawdenoise-nind/model_bayer.onnx", "upscale-realplksr/model_x2.onnx" };
  static const char *const def_provs[] = { "CPU", "XNNPACK", "NNAPI" };
  const int np = provs ? (int)json_array_get_length(provs) : 3;
  g_string_append(t, "ONNX Runtime alone, one model input (load / first run / next run, peak):\n");
  for(int f = 0; f < 4; f++)
    for(int p = 0; p < np; p++)
    {
      const char *prov = provs ? json_array_get_string_element(provs, p) : def_provs[p];
      // skipped pairs ("file:provider"); by default upscale on XNNPACK, which ran the 6 GB x86_64 emulator out of
      // memory until the kernel panicked (p10a-ai run 47668611791): a phone would kill the app instead
      gboolean skip = FALSE;
      gchar *pair = g_strdup_printf("%s:%s", files[f], prov);
      if(skips)
      {
        for(guint i = 0; i < json_array_get_length(skips); i++)
          skip |= !g_strcmp0(json_array_get_string_element(skips, i), pair);
      }
      else
        skip = !g_strcmp0(pair, "upscale-realplksr/model_x2.onnx:XNNPACK");
      g_free(pair);
      if(skip)
      {
        g_string_append_printf(t, "  %s %s: skipped (it ran a 6 GB emulator out of memory)\n", files[f], prov);
        continue;
      }
      gchar *path = g_build_filename(models_dir ? models_dir : ".", files[f], NULL);
      gchar *args = g_strdup_printf("{\"model\":\"%s\",\"provider\":\"%s\",\"dim\":512,\"runs\":2}", path, prov);
      char *res = NULL;
      fprintf(stderr, "P10A benchmark: %s %s\n", files[f], prov);
      const int rr = dtb_ai_ort_bench(args, &res);
      g_string_append_printf(t, "  %s %s: ", files[f], prov);
      if(rr == DTB_OK)
      {
        fprintf(stderr, "P10A result %s\n", res);
        JsonNode *rn = dtb__json_parse(res);
        JsonObject *ro = json_node_get_object(rn);
        json_builder_add_value(b, json_node_copy(rn));
        if(json_object_get_boolean_member(ro, "ok"))
        {
          g_string_append_printf(t, "%s,", json_object_get_string_member(ro, "inputs"));
          _line_num(t, ro, "load_ms", "load", " ms");
          _line_num(t, ro, "first_run_ms", "first", " ms");
          _line_num(t, ro, "run_ms", "next", " ms");
          _line_num(t, ro, "peak_rss_mb", "peak", " MB");
          g_string_truncate(t, t->len - 1);
          g_string_append_c(t, '\n');
        }
        else
          g_string_append_printf(t, "does not work: %s\n", json_object_get_string_member(ro, "error"));
        json_node_unref(rn);
      }
      else
        g_string_append_printf(t, "FAILED: %s\n", dtb_last_error());
      g_free(res);
      g_free(args);
      g_free(path);
    }
  json_builder_end_array(b);
  json_builder_set_member_name(b, "text");
  json_builder_add_string_value(b, t->str);
  json_builder_end_object(b);
  *json = dtb__json_finish(b);
  g_string_free(t, TRUE);
  if(an) json_node_unref(an);
  json_node_unref(in);
  g_free(info);
  return DTB_OK;
}
