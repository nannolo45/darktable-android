// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * darktable's AI in the app (brief P10b): AI work on a thread of its own.
 *
 * Every model run of the app goes through one bridge worker thread, the "AI
 * thread", so that the engine thread (the bridge's one thread for sessions,
 * renders and edits) is never blocked by a model. A run is a job:
 *
 *   dtb_ai_job_start   (engine thread)  checks, reads what only the engine
 *                                       thread may read (the session, the
 *                                       library), queues the job, returns its id
 *   dtb_ai_job_status  (any thread)     state, progress, phase; may wait
 *   dtb_ai_job_cancel  (any thread)     stops a queued job at once and a
 *                                       running one at its next tile
 *   dtb_ai_job_end     (engine thread)  the steps that need the library
 *                                       (import, grouping, the new sidecar),
 *                                       the result, and frees the job
 *
 * Tasks: "rawdenoise" and "denoise" (desktop's neural restore,
 * libs/neural_restore.c: a DNG / TIFF next to the source, imported and
 * grouped with it), "mask_encode" and "mask_decode" (desktop's object mask,
 * develop/masks/object.c); dtb_ai_object_commit (engine thread) turns the
 * last decoded mask into darktable path forms in an instance's mask.
 *
 * Locking
 * - g_lock (one GMutex) guards the job table, the two queues, every job's
 *   state fields and the object-mask state's mask buffer; g_cond is
 *   broadcast on every state change (status waits on it).
 * - The AI thread takes g_lock only to pick a job and to publish state; it
 *   never holds it while a model runs.
 * - A job owns a darktable control job (dt_job_t), because darktable's
 *   restore code reads cancellation and reports progress through one
 *   (dt_control_job_get_state / dt_control_job_set_progress). darktable's job
 *   system does not run without its GUI (control/control.c dt_control_init
 *   returns before dt_control_jobs_init), and dt_control_job_create refuses
 *   to make a job then; the bridge makes it on the engine thread at
 *   dtb_ai_job_start, marking the control system running for that one call
 *   and setting it back (no other thread of the bridge's darktable adds jobs:
 *   there are no job threads). It is never queued in darktable: the AI thread
 *   runs it with DT_JOB_QUEUE_SYNCHRONOUS (state RUNNING while it executes,
 *   then disposed by darktable). The job's pointer to it is set and cleared
 *   under g_lock inside its execute function, so dtb_ai_job_cancel (g_lock,
 *   then darktable's own job mutex) only ever touches a dt_job_t that runs.
 *   Nothing takes g_lock while holding a darktable mutex, so the order
 *   g_lock -> darktable is the only one.
 * - The AI thread has a 64 MB stack, as the app's engine thread (darktable's
 *   pipes run there too).
 * - What the AI thread may touch of darktable: ONNX Runtime through
 *   darktable's AI code, the mipmap and image caches (read), the
 *   configuration (read), files, and pipes of its own (desktop runs the same
 *   on its job threads). It never touches the session (dtb_S), the develop
 *   object or the bridge's caches; whatever a task needs from them is copied
 *   on the engine thread at dtb_ai_job_start, and library writes wait for
 *   dtb_ai_job_end. The bridge's module hooks (times.c) leave pipes of other
 *   threads alone.
 * - Interactive jobs (the object mask) go before queued background jobs, but
 *   never interrupt a running one.
 */
#include "dtb_internal.h"

#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <unistd.h>
#include <glib/gstdio.h>

#ifdef HAVE_AI
#include "ai/backend.h"
#include "common/ai_models.h"
#include "common/ai/segmentation.h"
#include "common/ai/restore.h"
#include "common/ai/restore_rgb.h"
#include "common/ai/restore_raw_bayer.h"
#include "common/ai/restore_raw_linear.h"
#include "common/colorlabels.h"
#include "common/colorspaces.h"
#include "common/densecrf.h"
#include "common/distance_transform.h"
#include "common/exif.h"
#include "common/film.h"
#include "common/grouping.h"
#include "common/image_cache.h"
#include "common/metadata.h"
#include "common/ras2vect.h"
#include "common/tags.h"
#include "control/conf.h"
#include "control/control.h"
#include "control/jobs.h"
#include <pthread.h>
#include "develop/masks.h"
#include "imageio/imageio_common.h"
#include "imageio/imageio_dng.h"
#include "imageio/imageio_jpeg.h"
#include "imageio/imageio_module.h"
#endif

/* ---- memory ------------------------------------------------------------- */

/* MemAvailable of /proc/meminfo in MB (the kernel's estimate of what can be
 * had without swapping), -1 if unknown */
static long _mem_available_mb(void)
{
  gchar *text = NULL;
  if(!g_file_get_contents("/proc/meminfo", &text, NULL, NULL)) return -1;
  long kb = -1;
  const char *p = strstr(text, "MemAvailable:");
  if(p) sscanf(p + strlen("MemAvailable:"), "%ld", &kb);
  g_free(text);
  return kb < 0 ? -1 : kb / 1024;
}

int dtb_ai_memory(char **json)
{
  if(!json) return dtb__err(DTB_E_ARG, "json is NULL");
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "available_mb");
  json_builder_add_int_value(b, _mem_available_mb());
  json_builder_end_object(b);
  *json = dtb__json_finish(b);
  return DTB_OK;
}

#ifndef HAVE_AI

#define NOT_BUILT() dtb__err(DTB_E_STATE, "this engine was built without darktable's AI features (USE_AI)")
int dtb_ai_enable(int on) { (void)on; NEED_INIT(); return NOT_BUILT(); }
int dtb_ai_model_delete(const char *id) { (void)id; NEED_INIT(); return NOT_BUILT(); }
int dtb_ai_job_start(const char *task, const char *args_json, char **json)
{ (void)task; (void)args_json; if(json) *json = NULL; NEED_INIT(); return NOT_BUILT(); }
int dtb_ai_job_status(int job, int wait_ms, char **json)
{ (void)job; (void)wait_ms; if(json) *json = NULL; return NOT_BUILT(); }
int dtb_ai_job_cancel(int job) { (void)job; return NOT_BUILT(); }
int dtb_ai_job_end(int job, char **json) { (void)job; if(json) *json = NULL; NEED_INIT(); return NOT_BUILT(); }
int dtb_ai_jobs(char **json) { if(json) *json = NULL; return NOT_BUILT(); }
int dtb_ai_object_commit(const char *op, int priority, const char *options_json, char **json)
{ (void)op; (void)priority; (void)options_json; if(json) *json = NULL; NEED_INIT(); return NOT_BUILT(); }
int dtb_ai_object_release(void) { return DTB_OK; }
void dtb__ai_jobs_shutdown(void) {}

#else /* HAVE_AI */

/* ---- jobs --------------------------------------------------------------- */

typedef enum _state_t
{
  ST_QUEUED = 0,
  ST_RUNNING,
  ST_DONE,
  ST_FAILED,
  ST_CANCELLED,
} _state_t;

static const char *const _state_names[] = { "queued", "running", "done", "failed", "cancelled" };

typedef enum _task_t
{
  T_RAWDENOISE = 0,
  T_DENOISE,
  T_MASK_ENCODE,
  T_MASK_DECODE,
  T_MASK_RELEASE,
  T_INSTALL,
} _task_t;

static const char *const _task_names[] = { "rawdenoise", "denoise", "mask_encode", "mask_decode", "mask_release", "install" };

typedef struct _job_t
{
  int id;
  _task_t task;
  gboolean interactive;
  // state, under g_lock
  _state_t state;
  gboolean cancel;      // asked; the running code also reads it (g_atomic)
  dt_job_t *dj;         // darktable's control job while the task runs, else NULL
  dt_job_t *dj_made;    // the control job made at start, until the AI thread runs (or a cancel frees) it
  double progress;      // 0..1, the last known
  char phase[64];
  char *error;          // g_malloc, on ST_FAILED
  double t_queued, t_started, t_ended;
  long need_mb;
  // the task's inputs, set on the engine thread before queueing
  dt_imgid_t imgid;
  char *src;            // the source file
  char *out_dir;        // where the output goes (restore)
  char *out_xmp_dir;    // where the output's sidecar goes (restore); NULL = next to it
  float strength;       // raw denoise 0..1, denoise 0..1
  int bpp;              // denoise: TIFF bits per sample (8, 16, 32)
  int32_t history_end;  // mask_encode: the session's history end
  int render_size;      // mask_encode: long edge of the render to encode
  int n_points;         // mask_decode
  dt_seg_point_t *points;  // mask_decode, in fractions of the processed image (x, y) and label
  char *mask_out;       // mask_decode: an 8-bit PGM of the mask is written here (optional)
  // results, set by the AI thread
  char *out;            // the file written (restore)
  char *sensor;         // raw denoise: "bayer", "x-trans", "linear"
  int out_w, out_h;
  double coverage;      // mask_decode
  double ms_load, ms_run, ms_write;
} _job_t;

static GMutex g_lock;
static GCond g_cond;
static GHashTable *g_jobs = NULL;          // id -> _job_t *
static GQueue g_q_inter = G_QUEUE_INIT;    // interactive jobs, before
static GQueue g_q_bg = G_QUEUE_INIT;       // background jobs
static pthread_t g_thread;
/* p10b_thread.c (darktable's headers poison pthread_create) */
int dtb__thread_start(pthread_t *t, void *(*f)(void *), void *arg, size_t stack);
static gboolean g_thread_up = FALSE;
static gboolean g_quit = FALSE;
static int g_next_id = 1;
static _job_t *g_running = NULL;

/* the object mask: one encoding at a time; seg, env and grid belong to the
 * AI thread; mask (and its size) is swapped under g_lock */
static struct
{
  dt_ai_environment_t *env;
  dt_seg_context_t *seg;
  dt_masks_pixel_grid_t grid;
  dt_imgid_t imgid;
  gboolean ready;
  float *mask;
  int mw, mh;
  int n_prompts;            // the user's points of the last decode
  dt_seg_point_t *prompts;  // in encoded pixels (for commit's naming only)
  double encode_ms, load_ms;
} g_obj;

static void _job_free(_job_t *j)
{
  if(!j) return;
  if(j->dj_made) dt_control_job_dispose(j->dj_made);
  g_free(j->error);
  g_free(j->src);
  g_free(j->out_dir);
  g_free(j->out_xmp_dir);
  g_free(j->points);
  g_free(j->mask_out);
  g_free(j->out);
  g_free(j->sensor);
  g_free(j);
}

static gboolean _cancelled(_job_t *j)
{
  return g_atomic_int_get(&j->cancel) != 0;
}

/* phase text and progress, published under g_lock */
static void _phase(_job_t *j, const char *phase, const double progress)
{
  g_mutex_lock(&g_lock);
  g_strlcpy(j->phase, phase, sizeof(j->phase));
  if(progress >= 0.0) j->progress = progress;
  g_cond_broadcast(&g_cond);
  g_mutex_unlock(&g_lock);
}

/* a failure of the running task: its message (the bridge's last error on this thread) */
static int _fail(_job_t *j, const int code, const char *fmt, ...) G_GNUC_PRINTF(3, 4);
static int _fail(_job_t *j, const int code, const char *fmt, ...)
{
  va_list ap;
  va_start(ap, fmt);
  gchar *m = g_strdup_vprintf(fmt, ap);
  va_end(ap);
  g_mutex_lock(&g_lock);
  g_free(j->error);
  j->error = m;
  g_mutex_unlock(&g_lock);
  return code;
}

static gboolean _enough_memory(const long need_mb, gchar **msg)
{
  const long have = _mem_available_mb();
  if(have < 0 || have >= need_mb) return TRUE;
  *msg = g_strdup_printf("not enough free memory: %ld MB free, about %ld MB needed. "
                         "Close other apps or the photo in the darkroom, then try again.", have, need_mb);
  return FALSE;
}

/* ---- the tasks (AI thread) ---------------------------------------------- */

/* "<dir>/<name>_<suffix>.<ext>", or with _1, _2, ... as desktop finds a free name */
static gchar *_unique_name(const char *dir, const char *src, const char *suffix, const char *ext)
{
  gchar *base = g_path_get_basename(src);
  char *dot = strrchr(base, '.');
  if(dot && dot != base) *dot = '\0';
  gchar *stem = g_strdup_printf("%s/%s_%s", dir, base, suffix);
  g_free(base);
  gchar *name = g_strdup_printf("%s.%s", stem, ext);
  for(int s = 1; s < 10000 && g_file_test(name, G_FILE_TEST_EXISTS); s++)
  {
    g_free(name);
    name = g_strdup_printf("%s_%d.%s", stem, s, ext);
  }
  g_free(stem);
  if(g_file_test(name, G_FILE_TEST_EXISTS)) { g_free(name); return NULL; }
  return name;
}

/* the hidden file a task writes before it is renamed to its name */
static gchar *_part_name(const char *final)
{
  gchar *dir = g_path_get_dirname(final), *base = g_path_get_basename(final);
  gchar *p = g_strdup_printf("%s/.%s.part", dir, base);
  g_free(dir);
  g_free(base);
  return p;
}

/* the camera's embedded JPEG preview of src, for the DNG's thumbnail
 * (libs/neural_restore.c _extract_source_jpeg_preview) */
static int _source_jpeg_preview(const char *src_path, uint8_t **out_jpeg, int *out_len, int *out_w, int *out_h)
{
  *out_jpeg = NULL;
  *out_len = *out_w = *out_h = 0;
  uint8_t *raw_buf = NULL;
  size_t raw_size = 0;
  char *mime = NULL;
  if(dt_exif_get_thumbnail(src_path, &raw_buf, &raw_size, &mime) || !raw_buf)
  {
    free(raw_buf);
    free(mime);
    return 1;
  }
  const gboolean is_jpeg = mime && !strcmp(mime, "image/jpeg");
  free(mime);
  dt_imageio_jpeg_t jpg;
  if(!is_jpeg || raw_size == 0 || raw_size > (size_t)INT_MAX
     || dt_imageio_jpeg_decompress_header(raw_buf, raw_size, &jpg) != 0 || jpg.width <= 0 || jpg.height <= 0)
  {
    free(raw_buf);
    return 1;
  }
  uint8_t *jpeg = g_try_malloc(raw_size);
  if(!jpeg) { free(raw_buf); return 1; }
  memcpy(jpeg, raw_buf, raw_size);
  free(raw_buf);
  *out_jpeg = jpeg;
  *out_len = (int)raw_size;
  *out_w = jpg.width;
  *out_h = jpg.height;
  return 0;
}

/* desktop's mark (plugins/lighttable/neural_restore/mark_output, on by default) */
static void _mark_output(const char *path, const char *task)
{
  if(dt_conf_key_exists("plugins/lighttable/neural_restore/mark_output")
     && !dt_conf_get_bool("plugins/lighttable/neural_restore/mark_output"))
    return;
  if(!dt_exif_xmp_write_neural_restore(path, task))
    dt_print(DT_DEBUG_AI, "[dtbridge] could not mark %s as denoised", path);
}

/* raw denoise of one image, as libs/neural_restore.c _process_raw_denoise_one:
 * Bayer sensors on the CFA (dt_restore_raw_bayer, a CFA DNG), X-Trans and
 * other sensors after darktable's demosaic (dt_restore_raw_linear, a linear DNG) */
static int _run_rawdenoise(_job_t *j)
{
  _phase(j, "reading the raw", 0.0);
  const double t0 = dtb__t();
  dt_mipmap_buffer_t warm;
  dt_mipmap_cache_get(&warm, j->imgid, DT_MIPMAP_FULL, DT_MIPMAP_BLOCKING, 'r');
  const gboolean loaded = warm.buf != NULL;
  dt_mipmap_cache_release(&warm);
  if(!loaded) return _fail(j, DTB_E_IO, "raw denoise: cannot load the source image");
  const dt_image_t *cached = dt_image_cache_get(j->imgid, 'r');
  if(!cached) return _fail(j, DTB_E_ENGINE, "raw denoise: the image is not in darktable's cache");
  dt_image_t img = *cached;
  dt_image_cache_read_release(cached);
  const dt_restore_sensor_class_t cls = dt_restore_classify_sensor(&img);
  if(cls == DT_RESTORE_SENSOR_CLASS_UNSUPPORTED)
    return _fail(j, DTB_E_ARG, "raw denoise: the image is not in a supported raw sensor format");
  j->sensor = g_strdup(cls == DT_RESTORE_SENSOR_CLASS_BAYER ? "bayer" : cls == DT_RESTORE_SENSOR_CLASS_XTRANS ? "x-trans" : "linear");
  if(_cancelled(j)) return DTB_E_CANCELLED;

  _phase(j, "loading the model", 0.0);
  dt_restore_env_t *env = dt_restore_env_init();
  dt_restore_context_t *ctx = !env ? NULL
    : cls == DT_RESTORE_SENSOR_CLASS_BAYER ? dt_restore_load_rawdenoise_bayer(env)
    : cls == DT_RESTORE_SENSOR_CLASS_XTRANS ? dt_restore_load_rawdenoise_xtrans(env)
    : dt_restore_load_rawdenoise_linear(env);
  const double t1 = dtb__t();
  j->ms_load = t1 - t0;
  if(!ctx)
  {
    dt_restore_env_destroy(env);
    return _fail(j, DTB_E_NOT_FOUND, "raw denoise: the model could not be loaded (is \"rawdenoise-nind\" installed?)");
  }

  gchar *final = _unique_name(j->out_dir, j->src, "raw-denoise", "dng");
  if(!final)
  {
    dt_restore_unref(ctx);
    dt_restore_env_destroy(env);
    return _fail(j, DTB_E_IO, "raw denoise: too many output files next to %s", j->src);
  }
  gchar *part = _part_name(final);
  int res = 0;
  int w = img.width, h = img.height;
  void *pixels = NULL;  // uint16 CFA or float RGB
  _phase(j, "denoising", 0.0);
  if(cls == DT_RESTORE_SENSOR_CLASS_BAYER)
  {
    dt_mipmap_buffer_t mbuf;
    dt_mipmap_cache_get(&mbuf, j->imgid, DT_MIPMAP_FULL, DT_MIPMAP_BLOCKING, 'r');
    const size_t npix = (size_t)w * h;
    float *cfa_in = mbuf.buf ? g_try_malloc(npix * sizeof(float)) : NULL;
    if(cfa_in && img.buf_dsc.datatype == TYPE_UINT16)
      for(size_t i = 0; i < npix; i++) cfa_in[i] = (float)((const uint16_t *)mbuf.buf)[i];
    else if(cfa_in && img.buf_dsc.datatype == TYPE_FLOAT)
      memcpy(cfa_in, mbuf.buf, npix * sizeof(float));
    else if(cfa_in) { g_free(cfa_in); cfa_in = NULL; res = 2; }
    dt_mipmap_cache_release(&mbuf);
    uint16_t *cfa_out = cfa_in ? g_try_malloc(npix * sizeof(uint16_t)) : NULL;
    if(!cfa_out) res = res ? res : 3;
    else res = dt_restore_raw_bayer(ctx, &img, cfa_in, w, h, cfa_out, j->strength, j->dj);
    g_free(cfa_in);
    pixels = cfa_out;
  }
  else
  {
    float *rgb = NULL;
    res = dt_restore_raw_linear(ctx, j->imgid, &rgb, &w, &h, j->strength, j->dj);
    pixels = rgb;
  }
  const double t2 = dtb__t();
  j->ms_run = t2 - t1;
  dt_restore_unref(ctx);
  dt_restore_env_destroy(env);
  if(res != 0 || !pixels || _cancelled(j))
  {
    if(cls == DT_RESTORE_SENSOR_CLASS_BAYER) g_free(pixels); else if(pixels) dt_free_align(pixels);
    g_free(part);
    g_free(final);
    if(_cancelled(j)) return DTB_E_CANCELLED;
    return _fail(j, DTB_E_ENGINE, res == 2 ? "raw denoise: unsupported raw data type"
                                  : res == 3 ? "raw denoise: out of memory"
                                             : "raw denoise failed (%d)", res);
  }

  _phase(j, "writing the DNG", 1.0);
  uint8_t *exif_blob = NULL;
  const int exif_len = dt_exif_read_blob(&exif_blob, j->src, j->imgid, FALSE, w, h, TRUE);
  uint8_t *jpeg = NULL;
  int jlen = 0, jw = 0, jh = 0;
  dt_imageio_dng_preview_t preview = { 0 };
  if(_source_jpeg_preview(j->src, &jpeg, &jlen, &jw, &jh) == 0)
  {
    preview.data = jpeg;
    preview.len = jlen;
    preview.width = jw;
    preview.height = jh;
  }
  if(cls == DT_RESTORE_SENSOR_CLASS_BAYER)
  {
    res = dt_imageio_dng_write_cfa_bayer(part, pixels, w, h, &img, exif_blob, exif_len, jpeg ? &preview : NULL);
    g_free(pixels);
  }
  else
  {
    res = dt_imageio_dng_write_linear(part, pixels, w, h, &img, exif_blob, exif_len, jpeg ? &preview : NULL);
    dt_free_align(pixels);
  }
  g_free(jpeg);
  g_free(exif_blob);
  if(res == 0) _mark_output(part, "raw-denoise");
  if(res == 0 && g_rename(part, final) != 0) res = 1;
  j->ms_write = dtb__t() - t2;
  if(res != 0)
  {
    g_unlink(part);
    g_free(part);
    const int r = _fail(j, DTB_E_IO, "raw denoise: the DNG %s could not be written", final);
    g_free(final);
    return r;
  }
  g_free(part);
  j->out = final;
  j->out_w = w;
  j->out_h = h;
  return DTB_OK;
}

/* ---- RGB denoise (brief P10e): darktable's export pipe into a TIFF ------ */

/* the export's float pixels (linear Rec.2020, as desktop forces) are
 * denoised and written as a TIFF with darktable's own TIFF format, as
 * libs/neural_restore.c does through its format module */
typedef struct _denoise_fmt_t
{
  dt_imageio_module_data_t head;  // the export fills width and height
  _job_t *job;
  int res;
} _denoise_fmt_t;

static int _dn_bpp(dt_imageio_module_data_t *data) { return 32; }
static int _dn_levels(dt_imageio_module_data_t *data) { return IMAGEIO_RGB | IMAGEIO_FLOAT; }
static const char *_dn_mime(dt_imageio_module_data_t *data) { return "image/tiff"; }
/* dt_imageio_export_with_flags calls flags() after writing (imageio/imageio.c); desktop's neural restore format has
 * none, which is a NULL call there: no temporary file to announce (the bridge renames its own) */
static int _dn_flags(dt_imageio_module_data_t *data) { return FORMAT_FLAGS_NO_TMPFILE; }

typedef struct _rows4_t
{
  float *out;  // 4 channels
  int w;
} _rows4_t;

static int _rows4_writer(const float *scanline, int out_w, int y, void *user)
{
  _rows4_t *r = user;
  float *row = r->out + (size_t)y * r->w * 4;
  for(int x = 0; x < MIN(out_w, r->w); x++)
  {
    row[4 * x] = scanline[3 * x];
    row[4 * x + 1] = scanline[3 * x + 1];
    row[4 * x + 2] = scanline[3 * x + 2];
    row[4 * x + 3] = 1.0f;
  }
  return 0;
}

static int _dn_write(dt_imageio_module_data_t *data, const char *filename, const void *in,
                     dt_colorspaces_color_profile_type_t over_type, const char *over_filename, void *exif,
                     int exif_len, dt_imgid_t imgid, int num, int total, struct dt_dev_pixelpipe_t *pipe,
                     const gboolean export_masks)
{
  _denoise_fmt_t *f = (_denoise_fmt_t *)data;
  _job_t *j = f->job;
  const int w = data->width, h = data->height;
  if(_cancelled(j)) return (f->res = 1);
  _phase(j, "loading the model", 0.0);
  const double t0 = dtb__t();
  dt_restore_env_t *env = dt_restore_env_init();
  dt_restore_context_t *ctx = env ? dt_restore_load_denoise(env) : NULL;
  const double t1 = dtb__t();
  j->ms_load = t1 - t0;
  if(!ctx)
  {
    dt_restore_env_destroy(env);
    _fail(j, DTB_E_NOT_FOUND, "denoise: the model could not be loaded (is \"denoise-nind\" installed?)");
    return (f->res = 1);
  }
  // the export's buffer is linear Rec.2020 (forced below, as desktop): the model's own conversion to its space
  // (libs/neural_restore.c _setup_restore_for_linear_input; wide gamut kept, desktop's default)
  const dt_colorspaces_color_profile_t *lin_cp = dt_colorspaces_get_profile(DT_COLORSPACE_LIN_REC2020, "", DT_PROFILE_DIRECTION_OUT);
  dt_restore_set_profile(ctx, lin_cp ? lin_cp->profile : NULL);
  _rows4_t rows = { dt_alloc_align_float((size_t)w * h * 4), w };
  if(!rows.out)
  {
    dt_restore_unref(ctx);
    dt_restore_env_destroy(env);
    _fail(j, DTB_E_ENGINE, "denoise: out of memory for a %d x %d picture", w, h);
    return (f->res = 1);
  }
  _phase(j, "denoising", 0.0);
  const int res = dt_restore_process_tiled(ctx, (const float *)in, w, h, 1, _rows4_writer, &rows, j->dj);
  const double t2 = dtb__t();
  j->ms_run = t2 - t1;
  dt_restore_unref(ctx);
  dt_restore_env_destroy(env);
  if(res != 0 || _cancelled(j))
  {
    dt_free_align(rows.out);
    if(!_cancelled(j)) _fail(j, DTB_E_ENGINE, "denoise failed (%d)", res);
    return (f->res = 1);
  }
  // strength below 1: desktop's detail recovery brings texture back
  if(j->strength < 0.999f)
    dt_restore_apply_detail_recovery((const float *)in, rows.out, w, h, 1.0f - j->strength);
  _phase(j, "writing the TIFF", 1.0);
  int r = 1;
  dt_imageio_module_format_t *tiff = dt_imageio_get_format_by_name("tiff");
  dt_imageio_module_data_t *tp = tiff ? tiff->get_params(tiff) : NULL;
  if(tp)
  {
    tp->width = w;
    tp->height = h;
    // the TIFF format's own parameters (format/tiff.c dt_imageio_tiff_t: bpp, pixelformat after the common head;
    // its set_params is for its GUI and is not called): bits per sample as desktop's neural restore (default 16),
    // integer samples for 8 and 16
    int *tiff_ints = (int *)((char *)tp + sizeof(dt_imageio_module_data_t));
    tiff_ints[0] = j->bpp;
    tiff_ints[1] = 0;
    void *buf = rows.out;
    uint8_t *conv = NULL;
    if(j->bpp != 32)
    {
      // the TIFF format takes 8- or 16-bit RGBA for those depths
      const size_t n = (size_t)w * h * 4;
      conv = g_try_malloc(n * (j->bpp == 8 ? 1 : 2));
      if(conv)
        for(size_t i = 0; i < n; i++)
        {
          const float v = CLAMP(rows.out[i], 0.0f, 1.0f);
          if(j->bpp == 8) conv[i] = (uint8_t)(v * 255.0f + 0.5f);
          else ((uint16_t *)conv)[i] = (uint16_t)(v * 65535.0f + 0.5f);
        }
      buf = conv;
    }
    if(buf)
      r = tiff->write_image(tp, filename, buf, DT_COLORSPACE_LIN_REC2020, "", exif, exif_len, imgid, num, total, NULL, FALSE);
    g_free(conv);
    tiff->free_params(tiff, tp);
  }
  dt_free_align(rows.out);
  j->ms_write = dtb__t() - t2;
  if(r != 0) _fail(j, DTB_E_IO, "denoise: the TIFF could not be written");
  return (f->res = r);
}

static int _run_denoise(_job_t *j)
{
  gchar *final = _unique_name(j->out_dir, j->src, "denoise", "tif");
  if(!final) return _fail(j, DTB_E_IO, "denoise: too many output files next to %s", j->src);
  gchar *part = _part_name(final);
  _phase(j, "processing the edit", 0.0);
  dt_imageio_module_format_t fmt = { 0 };
  fmt.mime = _dn_mime;
  fmt.levels = _dn_levels;
  fmt.bpp = _dn_bpp;
  fmt.write_image = _dn_write;
  fmt.flags = _dn_flags;
  _denoise_fmt_t params = { { 0 }, j, 0 };
  // as desktop (libs/neural_restore.c _process_job_run): full size, high quality, linear Rec.2020
  const int err = dt_imageio_export_with_flags(j->imgid, part, &fmt, (dt_imageio_module_data_t *)&params,
                                               FALSE, FALSE, TRUE, TRUE, FALSE, 1.0, FALSE, NULL, FALSE, FALSE,
                                               DT_COLORSPACE_LIN_REC2020, NULL, DT_INTENT_PERCEPTUAL, NULL, NULL,
                                               1, 1, NULL, -1);
  if(err || params.res || _cancelled(j))
  {
    g_unlink(part);
    g_free(part);
    g_free(final);
    if(_cancelled(j)) return DTB_E_CANCELLED;
    g_mutex_lock(&g_lock);
    const gboolean has = j->error != NULL;
    g_mutex_unlock(&g_lock);
    return has ? DTB_E_ENGINE : _fail(j, DTB_E_ENGINE, "denoise: darktable's export failed");
  }
  if(g_rename(part, final) != 0)
  {
    g_unlink(part);
    g_free(part);
    const int r = _fail(j, DTB_E_IO, "denoise: cannot name the TIFF %s", final);
    g_free(final);
    return r;
  }
  g_free(part);
  j->out = final;
  return DTB_OK;
}

/* ---- object mask (as develop/masks/object.c) ---------------------------- */

#define OBJ_CONF "plugins/darkroom/masks/object/"
#define MASK_COMPONENT_FLOOR 0.05f
#define MASK_AREA_KEPT -2

static void _obj_free_locked(void)
{
  g_free(g_obj.mask);
  g_obj.mask = NULL;
  g_obj.mw = g_obj.mh = 0;
  g_free(g_obj.prompts);
  g_obj.prompts = NULL;
  g_obj.n_prompts = 0;
}

/* AI thread: the model and the encoding go (a new encode, or the tool closed) */
static void _obj_release(void)
{
  if(g_obj.seg) dt_seg_free(g_obj.seg);
  g_obj.seg = NULL;
  if(g_obj.env) dt_ai_env_destroy(g_obj.env);
  g_obj.env = NULL;
  g_mutex_lock(&g_lock);
  g_obj.ready = FALSE;
  g_obj.imgid = NO_IMGID;
  memset(&g_obj.grid, 0, sizeof(g_obj.grid));
  _obj_free_locked();
  g_mutex_unlock(&g_lock);
}

static int _run_mask_encode(_job_t *j)
{
  _obj_release();
  _phase(j, "loading the model", 0.0);
  const double t0 = dtb__t();
  g_obj.env = dt_ai_env_init(NULL);
  char *model_id = dt_ai_models_get_active_for_task("mask");
  g_obj.seg = (g_obj.env && model_id) ? dt_seg_load(g_obj.env, model_id) : NULL;
  g_free(model_id);
  g_obj.load_ms = dtb__t() - t0;
  if(!g_obj.seg)
  {
    _obj_release();
    return _fail(j, DTB_E_NOT_FOUND, "object mask: the model could not be loaded (is \"mask-object-sam21-small\" installed?)");
  }
  if(_cancelled(j)) { _obj_release(); return DTB_E_CANCELLED; }
  // the processed image, as object.c renders it for the encoder (a private pipe, fit for a worker thread)
  _phase(j, "rendering the photo", 0.1);
  int width = 0, height = 0;
  dt_masks_pixel_render_t *render = dt_masks_pixel_render_init(j->imgid, j->history_end, &width, &height);
  if(!render) { _obj_release(); return _fail(j, DTB_E_ENGINE, "object mask: the photo could not be rendered"); }
  const double scale = fmin(1.0, fmin((double)j->render_size / width, (double)j->render_size / height));
  const int out_w = (int)(scale * width), out_h = (int)(scale * height);
  uint8_t *rgb = dt_masks_pixel_render(render, out_w, out_h, (float)scale);
  dt_masks_pixel_render_cleanup(render);
  if(!rgb) { _obj_release(); return _fail(j, DTB_E_ENGINE, "object mask: the photo could not be rendered"); }
  if(_cancelled(j)) { g_free(rgb); _obj_release(); return DTB_E_CANCELLED; }
  _phase(j, "analysing the photo", 0.3);
  const double t1 = dtb__t();
  const gboolean ok = dt_seg_encode_image(g_obj.seg, rgb, out_w, out_h);
  g_obj.encode_ms = dtb__t() - t1;
  g_free(rgb);
  if(!ok) { _obj_release(); return _fail(j, DTB_E_ENGINE, "object mask: the encoder failed"); }
  // as object.c: the first tap should not pay the decoder's start-up
  dt_seg_warmup_decoder(g_obj.seg);
  if(_cancelled(j)) { _obj_release(); return DTB_E_CANCELLED; }
  g_mutex_lock(&g_lock);
  g_obj.grid = (dt_masks_pixel_grid_t){ width, height, out_w, out_h, (float)scale, j->history_end };
  g_obj.imgid = j->imgid;
  g_obj.ready = TRUE;
  g_mutex_unlock(&g_lock);
  j->out_w = out_w;
  j->out_h = out_h;
  j->ms_load = g_obj.load_ms;
  j->ms_run = g_obj.encode_ms;
  return DTB_OK;
}

static void _mark_area_kept(int16_t *const labels, int *const stack, const int w, const int h, const int start)
{
  const int16_t label = labels[start];
  int sp = 0;
  stack[sp++] = start;
  labels[start] = MASK_AREA_KEPT;
  while(sp > 0)
  {
    const int p = stack[--sp];
    const int px = p % w, py = p / w;
    if(py > 0 && labels[p - w] == label) { labels[p - w] = MASK_AREA_KEPT; stack[sp++] = p - w; }
    if(py < h - 1 && labels[p + w] == label) { labels[p + w] = MASK_AREA_KEPT; stack[sp++] = p + w; }
    if(px > 0 && labels[p - 1] == label) { labels[p - 1] = MASK_AREA_KEPT; stack[sp++] = p - 1; }
    if(px < w - 1 && labels[p + 1] == label) { labels[p + 1] = MASK_AREA_KEPT; stack[sp++] = p + 1; }
  }
}

/* object.c _keep_seed_components: keep the areas the foreground taps are in */
static void _keep_seed_components(float *mask, const int w, const int h, const float threshold,
                                  const dt_seg_point_t *const prompts, const int n_prompts)
{
  const int npix = w * h;
  int16_t *labels = g_try_malloc0((size_t)npix * sizeof(int16_t));
  int *stack = labels ? g_try_malloc((size_t)npix * sizeof(int)) : NULL;
  if(!stack) { g_free(labels); return; }
  int16_t n_labels = 0;
  int best_area = 0, best_start = -1;
  for(int i = 0; i < npix; i++)
  {
    if(mask[i] <= threshold || labels[i] != 0) continue;
    if(n_labels >= INT16_MAX)
    {
      for(int k = i; k < npix; k++)
        if(mask[k] > threshold && labels[k] == 0) labels[k] = -1;
      break;
    }
    n_labels++;
    const int16_t label = n_labels;
    int area = 0, sp = 0;
    stack[sp++] = i;
    labels[i] = label;
    while(sp > 0)
    {
      const int p = stack[--sp];
      area++;
      const int px = p % w, py = p / w;
      if(py > 0 && labels[p - w] == 0 && mask[p - w] > threshold) { labels[p - w] = label; stack[sp++] = p - w; }
      if(py < h - 1 && labels[p + w] == 0 && mask[p + w] > threshold) { labels[p + w] = label; stack[sp++] = p + w; }
      if(px > 0 && labels[p - 1] == 0 && mask[p - 1] > threshold) { labels[p - 1] = label; stack[sp++] = p - 1; }
      if(px < w - 1 && labels[p + 1] == 0 && mask[p + 1] > threshold) { labels[p + 1] = label; stack[sp++] = p + 1; }
    }
    if(area > best_area) { best_area = area; best_start = i; }
  }
  if(best_start >= 0)
  {
    int head = 0, tail = 0;
    for(int i = 0; i < npix; i++)
      if(labels[i] > 0) stack[tail++] = i;
    while(head < tail)
    {
      const int p = stack[head++];
      const int16_t label = labels[p];
      const int px = p % w, py = p / w;
      if(py > 0 && labels[p - w] == 0 && mask[p - w] > MASK_COMPONENT_FLOOR) { labels[p - w] = label; stack[tail++] = p - w; }
      if(py < h - 1 && labels[p + w] == 0 && mask[p + w] > MASK_COMPONENT_FLOOR) { labels[p + w] = label; stack[tail++] = p + w; }
      if(px > 0 && labels[p - 1] == 0 && mask[p - 1] > MASK_COMPONENT_FLOOR) { labels[p - 1] = label; stack[tail++] = p - 1; }
      if(px < w - 1 && labels[p + 1] == 0 && mask[p + 1] > MASK_COMPONENT_FLOOR) { labels[p + 1] = label; stack[tail++] = p + 1; }
    }
    gboolean any = FALSE;
    for(int k = 0; k < n_prompts; k++)
    {
      if(prompts[k].label != 1) continue;
      const int sx = CLAMP((int)lrintf(prompts[k].x), 0, w - 1);
      const int sy = CLAMP((int)lrintf(prompts[k].y), 0, h - 1);
      const int s = sy * w + sx;
      if(labels[s] > 0) _mark_area_kept(labels, stack, w, h, s);
      any |= labels[s] == MASK_AREA_KEPT;
    }
    if(!any) _mark_area_kept(labels, stack, w, h, best_start);
    for(int i = 0; i < npix; i++)
      if(labels[i] != MASK_AREA_KEPT) mask[i] = 0.0f;
  }
  g_free(stack);
  g_free(labels);
}

static float _mask_iou(const float *a, const float *b, const size_t n, const float threshold)
{
  size_t inter = 0, uni = 0;
  for(size_t i = 0; i < n; i++)
  {
    const int A = a[i] > threshold, B = b[i] > threshold;
    inter += A & B;
    uni += A | B;
  }
  return uni > 0 ? (float)inter / (float)uni : 0.0f;
}

/* object.c _find_peak_point */
static gboolean _find_peak_point(const float *mask, const size_t w, const size_t h, const float threshold,
                                 const dt_seg_point_t *exclude, const int n_exclude, const float min_separation,
                                 dt_seg_point_t *out)
{
  float *dist = dt_alloc_align_float(w * h);
  if(!dist) return FALSE;
  const float min_depth = 4.0f;
  const float max_dist = dt_image_distance_transform(mask, dist, w, h, threshold, DT_DISTANCE_TRANSFORM_MASK);
  if(max_dist <= min_depth) { dt_free_align(dist); return FALSE; }
  const float min_sep_sq = min_separation * min_separation;
  for(int k = 0; k < n_exclude; k++)
  {
    if(exclude[k].label != 1) continue;
    const float px = exclude[k].x, py = exclude[k].y;
    const int x0 = MAX(0, (int)(px - min_separation)), x1 = MIN((int)w - 1, (int)(px + min_separation));
    const int y0 = MAX(0, (int)(py - min_separation)), y1 = MIN((int)h - 1, (int)(py + min_separation));
    for(int y = y0; y <= y1; y++)
      for(int x = x0; x <= x1; x++)
      {
        const float dx = (float)x - px, dy = (float)y - py;
        if(dx * dx + dy * dy < min_sep_sq) dist[(size_t)y * w + x] = 0.0f;
      }
  }
  size_t best_idx = (size_t)-1;
  float best = min_depth;
  for(size_t i = 0; i < w * h; i++)
    if(dist[i] > best) { best = dist[i]; best_idx = i; }
  dt_free_align(dist);
  if(best_idx == (size_t)-1) return FALSE;
  out->x = (float)(best_idx % w);
  out->y = (float)(best_idx / w);
  out->label = 1;
  return TRUE;
}

/* object.c _compute_bbox */
static gboolean _compute_bbox(const float *mask, const int w, const int h, const float threshold, const float padding,
                              dt_seg_point_t *tl, dt_seg_point_t *br)
{
  int min_x = INT_MAX, min_y = INT_MAX, max_x = INT_MIN, max_y = INT_MIN;
  for(int y = 0; y < h; y++)
    for(int x = 0; x < w; x++)
      if(mask[(size_t)y * w + x] > threshold)
      {
        if(x < min_x) min_x = x;
        if(y < min_y) min_y = y;
        if(x > max_x) max_x = x;
        if(y > max_y) max_y = y;
      }
  if(max_x == INT_MIN) return FALSE;
  const int pad_x = (int)((max_x - min_x) * padding) + 1, pad_y = (int)((max_y - min_y) * padding) + 1;
  tl->x = (float)CLAMP(min_x - pad_x, 0, w - 1);
  tl->y = (float)CLAMP(min_y - pad_y, 0, h - 1);
  tl->label = 2;
  br->x = (float)CLAMP(max_x + pad_x, 0, w - 1);
  br->y = (float)CLAMP(max_y + pad_y, 0, h - 1);
  br->label = 3;
  return TRUE;
}

static float _obj_threshold(void)
{
  return CLAMP(dt_conf_get_float(OBJ_CONF "threshold"), 0.3f, 0.9f);
}

/* object.c _run_decoder: every tap at once, refinement passes, the areas tapped kept */
static int _run_mask_decode(_job_t *j)
{
  g_mutex_lock(&g_lock);
  const gboolean ready = g_obj.ready && g_obj.seg;
  const dt_masks_pixel_grid_t grid = g_obj.grid;
  g_mutex_unlock(&g_lock);
  if(!ready) return _fail(j, DTB_E_STATE, "object mask: the photo has not been analysed (mask_encode first)");
  _phase(j, "computing the mask", 0.0);
  const int n_passes = CLAMP(dt_conf_get_int(OBJ_CONF "refine_passes"), 1, 3);
  dt_seg_point_t *points = g_new(dt_seg_point_t, j->n_points + n_passes + 2);
  // processed-image fractions to encoded pixels (object.c _encoded_prompts: pixel j at j)
  for(int k = 0; k < j->n_points; k++)
  {
    points[k].x = CLAMP(j->points[k].x, 0.0f, 1.0f) * grid.width * grid.scale;
    points[k].y = CLAMP(j->points[k].y, 0.0f, 1.0f) * grid.height * grid.scale;
    points[k].x = CLAMP(points[k].x, 0.0f, (float)grid.rw - 1.0f);
    points[k].y = CLAMP(points[k].y, 0.0f, (float)grid.rh - 1.0f);
    points[k].label = j->points[k].label;
  }
  const int n_prompts = j->n_points;
  int n_points = n_prompts;
  const double t0 = dtb__t();
  const float threshold = _obj_threshold();
  const gboolean supports_box = dt_seg_supports_box(g_obj.seg);
  int mw = 0, mh = 0;
  float *mask = NULL;
  gboolean box_added = FALSE;
  // a new set of taps: the decoder's previous mask is no hint for it
  dt_seg_reset_prev_mask(g_obj.seg);
  for(int pass = 0; pass < n_passes && n_points > 0; pass++)
  {
    float *new_mask = dt_seg_compute_mask(g_obj.seg, points, n_points, &mw, &mh);
    if(!new_mask) break;
    if(mask && _mask_iou(mask, new_mask, (size_t)mw * mh, threshold) > 0.99f)
    {
      g_free(mask);
      mask = new_mask;
      break;
    }
    g_free(mask);
    mask = new_mask;
    if(pass + 1 >= n_passes) break;
    gboolean any_added = FALSE;
    dt_seg_point_t peak;
    if(_find_peak_point(mask, mw, mh, threshold, points, n_points, 8.0f, &peak)) { points[n_points++] = peak; any_added = TRUE; }
    if(supports_box && !box_added)
    {
      dt_seg_point_t tl, br;
      if(_compute_bbox(mask, mw, mh, threshold, 0.05f, &tl, &br))
      {
        points[n_points++] = tl;
        points[n_points++] = br;
        box_added = TRUE;
        any_added = TRUE;
      }
    }
    if(!any_added) break;
  }
  if(!mask)
  {
    g_free(points);
    return _fail(j, DTB_E_ENGINE, "object mask: the decoder failed");
  }
  _keep_seed_components(mask, mw, mh, threshold, points, n_prompts);
  if(dt_conf_get_bool(OBJ_CONF "refine_boundary"))
  {
    int rgb_w = 0, rgb_h = 0;
    const uint8_t *rgb = dt_seg_get_encoded_rgb(g_obj.seg, &rgb_w, &rgb_h);
    if(rgb && rgb_w == mw && rgb_h == mh)
      dt_dense_crf_binary(mask, rgb, mw, mh, 5.0f,
                          CLAMP(dt_conf_get_float(OBJ_CONF "refine_boundary_sigma_color"), 1.0f, 50.0f), 3.0f,
                          CLAMP(dt_conf_get_float(OBJ_CONF "refine_boundary_weight_bilateral"), 0.5f, 30.0f),
                          CLAMP(dt_conf_get_int(OBJ_CONF "refine_boundary_iterations"), 1, 10));
  }
  j->ms_run = dtb__t() - t0;
  size_t on = 0;
  const size_t n = (size_t)mw * mh;
  for(size_t i = 0; i < n; i++) on += mask[i] > threshold;
  j->coverage = n ? (double)on / n : 0.0;
  j->out_w = mw;
  j->out_h = mh;
  if(j->mask_out)
  {
    // the preview the app draws over the photo: 255 inside the object
    uint8_t *g = g_malloc(n);
    for(size_t i = 0; i < n; i++) g[i] = mask[i] > threshold ? 255 : 0;
    gchar *part = _part_name(j->mask_out);
    FILE *f = g_fopen(part, "wb");
    gboolean ok = f != NULL;
    if(f)
    {
      fprintf(f, "P5\n%d %d\n255\n", mw, mh);
      ok = fwrite(g, 1, n, f) == n;
      ok = (fclose(f) == 0) && ok;
    }
    ok = ok && g_rename(part, j->mask_out) == 0;
    if(!ok) g_unlink(part);
    g_free(part);
    g_free(g);
    if(!ok) { g_free(mask); g_free(points); return _fail(j, DTB_E_IO, "object mask: cannot write %s", j->mask_out); }
  }
  g_mutex_lock(&g_lock);
  _obj_free_locked();
  g_obj.mask = mask;
  g_obj.mw = mw;
  g_obj.mh = mh;
  g_obj.prompts = dtb__memdup(points, sizeof(dt_seg_point_t) * n_prompts);
  g_obj.n_prompts = n_prompts;
  g_mutex_unlock(&g_lock);
  g_free(points);
  return DTB_OK;
}

/* ---- the AI thread ------------------------------------------------------ */

static int _run(_job_t *j)
{
  switch(j->task)
  {
    case T_RAWDENOISE: return _run_rawdenoise(j);
    case T_DENOISE: return _run_denoise(j);
    case T_MASK_ENCODE: return _run_mask_encode(j);
    case T_MASK_DECODE: return _run_mask_decode(j);
    case T_MASK_RELEASE: _obj_release(); return DTB_OK;
    case T_INSTALL:
    {
      // darktable's installer (unpacks the .dtmodel into the models folder)
      _phase(j, "installing", 0.0);
      const double t0 = dtb__t();
      char *err = dt_ai_models_install_local(j->src);
      j->ms_run = dtb__t() - t0;
      if(err)
      {
        const int r = _fail(j, DTB_E_IO, "model not installed: %s", err);
        g_free(err);
        return r;
      }
      dt_ai_models_refresh_status();
      return DTB_OK;
    }
  }
  return DTB_E_ARG;
}

/* darktable's control job's execute function: runs on the AI thread
 * (DT_JOB_QUEUE_SYNCHRONOUS), state RUNNING, so a cancel from any thread is
 * darktable's own (the restore code stops at its next tile) */
static int32_t _execute(dt_job_t *dj)
{
  _job_t *j = dt_control_job_get_params(dj);
  g_mutex_lock(&g_lock);
  j->dj = dj;
  if(j->cancel) dt_control_job_cancel(dj);
  g_mutex_unlock(&g_lock);
  const int r = _run(j);
  g_mutex_lock(&g_lock);
  // the progress darktable kept, before the control job goes
  const double p = dt_control_job_get_progress(dj);
  if(p >= 0.0) j->progress = MAX(j->progress, p);
  j->dj = NULL;
  g_mutex_unlock(&g_lock);
  return r;
}

static void *_worker(void *data)
{
  (void)data;
  for(;;)
  {
    g_mutex_lock(&g_lock);
    while(!g_quit && g_queue_is_empty(&g_q_inter) && g_queue_is_empty(&g_q_bg)) g_cond_wait(&g_cond, &g_lock);
    if(g_quit) { g_mutex_unlock(&g_lock); break; }
    _job_t *j = g_queue_pop_head(g_queue_is_empty(&g_q_inter) ? &g_q_bg : &g_q_inter);
    j->state = ST_RUNNING;
    j->t_started = dtb__t();
    g_strlcpy(j->phase, "starting", sizeof(j->phase));
    g_running = j;
    g_cond_broadcast(&g_cond);
    g_mutex_unlock(&g_lock);

    int r;
    gchar *mem = NULL;
    // memory again: time passed in the queue
    if(j->need_mb > 0 && !_enough_memory(j->need_mb, &mem))
    {
      r = _fail(j, DTB_E_STATE, "%s", mem);
      g_free(mem);
    }
    else
    {
      // darktable's control job for cancellation and progress (made at start); never queued in darktable
      g_mutex_lock(&g_lock);
      dt_job_t *dj = j->dj_made;
      j->dj_made = NULL;
      g_mutex_unlock(&g_lock);
      if(dj)
      {
        dt_control_add_job(DT_JOB_QUEUE_SYNCHRONOUS, dj);  // runs _execute here, then disposes dj
        r = DTB_OK;
        g_mutex_lock(&g_lock);
        const gboolean failed = j->error != NULL;
        g_mutex_unlock(&g_lock);
        if(failed) r = DTB_E_ENGINE;
      }
      else
        r = _run(j);  // darktable's control system is not running: no progress from darktable, cancel between steps
    }

    g_mutex_lock(&g_lock);
    j->t_ended = dtb__t();
    if(j->cancel) j->state = ST_CANCELLED;
    else if(r != DTB_OK || j->error) j->state = ST_FAILED;
    else { j->state = ST_DONE; j->progress = 1.0; }
    if(j->state == ST_FAILED && !j->error) j->error = g_strdup("failed");
    g_running = NULL;
    g_cond_broadcast(&g_cond);
    // a release is in no table: nobody ends it
    if(j->task == T_MASK_RELEASE) _job_free(j);
    g_mutex_unlock(&g_lock);
  }
  return NULL;
}

static int _ensure_worker(void)
{
  if(g_thread_up) return DTB_OK;
  if(!g_jobs) g_jobs = g_hash_table_new_full(g_direct_hash, g_direct_equal, NULL, (GDestroyNotify)_job_free);
  g_quit = FALSE;
  const int e = dtb__thread_start(&g_thread, _worker, NULL, (size_t)64 << 20);
  if(e) return dtb__err(DTB_E_ENGINE, "the AI thread could not be started (%d)", e);
  g_thread_up = TRUE;
  return DTB_OK;
}

/* darktable's control job for j (engine thread): see the locking notes at the top */
static dt_job_t *_make_control_job(_job_t *j)
{
  dt_control_t *ctl = darktable.control;
  if(!ctl) return NULL;
  const int was = dt_atomic_get_int(&ctl->running);
  if(was != DT_CONTROL_STATE_RUNNING) dt_atomic_set_int(&ctl->running, DT_CONTROL_STATE_RUNNING);
  dt_job_t *dj = dt_control_job_create(_execute, "dtbridge AI %s", _task_names[j->task]);
  if(was != DT_CONTROL_STATE_RUNNING) dt_atomic_set_int(&ctl->running, was);
  if(!dj) return NULL;
  dt_control_job_set_params(dj, j, NULL);
  dt_control_job_add_progress(dj, _task_names[j->task], FALSE);
  return dj;
}

void dtb__ai_jobs_shutdown(void)
{
  if(!g_thread_up) return;
  g_mutex_lock(&g_lock);
  g_quit = TRUE;
  if(g_running)
  {
    g_atomic_int_set(&g_running->cancel, 1);
    if(g_running->dj) dt_control_job_cancel(g_running->dj);
  }
  g_cond_broadcast(&g_cond);
  g_mutex_unlock(&g_lock);
  pthread_join(g_thread, NULL);
  g_thread_up = FALSE;
  _obj_release();
  g_mutex_lock(&g_lock);
  g_queue_clear(&g_q_inter);
  g_queue_clear(&g_q_bg);
  g_hash_table_remove_all(g_jobs);
  g_mutex_unlock(&g_lock);
}

/* ---- the API ------------------------------------------------------------ */

static const char *_sarg(JsonObject *o, const char *k)
{
  if(!o || !json_object_has_member(o, k)) return NULL;
  JsonNode *n = json_object_get_member(o, k);
  return JSON_NODE_HOLDS_VALUE(n) && json_node_get_value_type(n) == G_TYPE_STRING ? json_node_get_string(n) : NULL;
}

static double _narg(JsonObject *o, const char *k, const double def)
{
  if(!o || !json_object_has_member(o, k)) return def;
  JsonNode *n = json_object_get_member(o, k);
  if(!JSON_NODE_HOLDS_VALUE(n)) return def;
  const GType t = json_node_get_value_type(n);
  return t == G_TYPE_DOUBLE || t == G_TYPE_INT64 ? json_node_get_double(n) : def;
}

int dtb_ai_enable(int on)
{
  NEED_INIT();
  // desktop's preference (plugins/ai/enabled, off by default) and the registry's state
  dt_conf_set_bool("plugins/ai/enabled", on != 0);
  dt_ai_registry_set_enabled(on != 0);
  if(on) dt_ai_models_init_lazy();
  dt_ai_models_refresh_status();
  return DTB_OK;
}

int dtb_ai_model_delete(const char *id)
{
  NEED_INIT();
  if(!id || !*id) return dtb__err(DTB_E_ARG, "no model id");
  g_mutex_lock(&g_lock);
  const gboolean busy = g_running != NULL || !g_queue_is_empty(&g_q_inter) || !g_queue_is_empty(&g_q_bg) || g_obj.ready;
  g_mutex_unlock(&g_lock);
  if(busy) return dtb__err(DTB_E_STATE, "an AI job is running or a model is in use: delete the model when it is done");
  if(!dt_ai_models_delete(id)) return dtb__err(DTB_E_NOT_FOUND, "model %s is not installed or could not be deleted", id);
  dt_ai_models_refresh_status();
  return DTB_OK;
}

/* the source image in the library, its edit and metadata read from its sidecar (library.c) */
static int _source(JsonObject *o, _job_t *j)
{
  const char *src = _sarg(o, "raw");
  const char *xmp = _sarg(o, "xmp");
  if(!src) return dtb__err(DTB_E_ARG, "\"raw\" (the source file) is required");
  gchar *x = xmp ? g_strdup(xmp) : g_strconcat(src, ".xmp", NULL);
  dt_imgid_t id = NO_IMGID;
  const int r = dtb__library_load(src, x, &id);
  g_free(x);
  if(r != DTB_OK) return r;
  j->imgid = id;
  j->src = g_strdup(src);
  return DTB_OK;
}

static long _megapixels(const dt_imgid_t imgid)
{
  const dt_image_t *img = dt_image_cache_get(imgid, 'r');
  long px = img ? (long)img->width * img->height : 0;
  if(img) dt_image_cache_read_release(img);
  return px;
}

int dtb_ai_job_start(const char *task, const char *args_json, char **json)
{
  if(json) *json = NULL;
  NEED_INIT();
  if(!task || !json) return dtb__err(DTB_E_ARG, "task and json are required");
  if(!dt_ai_registry_is_enabled()) return dtb__err(DTB_E_STATE, "darktable's AI features are switched off (settings › AI)");
  int t = -1;
  for(int k = 0; k < (int)G_N_ELEMENTS(_task_names); k++)
    if(!strcmp(task, _task_names[k])) t = k;
  if(t < 0) return dtb__err(DTB_E_ARG, "task is rawdenoise, denoise, mask_encode, mask_decode, mask_release or install");
  JsonNode *root = NULL;
  JsonObject *o = NULL;
  if(args_json && *args_json)
  {
    root = dtb__json_parse(args_json);
    if(!root) return DTB_E_ARG;
    if(!JSON_NODE_HOLDS_OBJECT(root)) { json_node_unref(root); return dtb__err(DTB_E_ARG, "args must be an object"); }
    o = json_node_get_object(root);
  }
  _job_t *j = g_new0(_job_t, 1);
  j->task = (_task_t)t;
  // the object mask and installs go before background restores (never during one)
  j->interactive = t >= T_MASK_ENCODE;
  int r = DTB_OK;
  switch(j->task)
  {
    case T_RAWDENOISE:
    case T_DENOISE:
    {
      r = _source(o, j);
      if(r) break;
      const char *od = _sarg(o, "out_dir");
      gchar *dir = od ? g_strdup(od) : g_path_get_dirname(j->src);
      if(g_mkdir_with_parents(dir, 0750) != 0 || access(dir, W_OK) != 0)
        r = dtb__err(DTB_E_IO, "cannot write in %s", dir);
      j->out_dir = dir;
      const char *xd = _sarg(o, "out_xmp_dir");
      j->out_xmp_dir = xd ? g_strdup(xd) : NULL;
      // desktop's defaults: raw denoise strength 100 %, denoise 100 %, TIFF 16 bit
      j->strength = (float)CLAMP(_narg(o, "strength", 1.0), 0.0, 1.0);
      j->bpp = (int)_narg(o, "bpp", 16);
      if(j->bpp != 8 && j->bpp != 16 && j->bpp != 32) r = dtb__err(DTB_E_ARG, "bpp is 8, 16 or 32");
      const double mp = _megapixels(j->imgid) / 1e6;
      // the phone's peaks (brief P10b): raw denoise 0.45 GB for the model, the sensor data in and out (float, 16 bit);
      // denoise 1.8 GB for the model, the export's float picture and its denoised copy
      j->need_mb = j->task == T_RAWDENOISE ? (long)(500 + mp * 14) : (long)(1900 + mp * 40);
      break;
    }
    case T_MASK_ENCODE:
      if(!dtb_S.open) { r = dtb__err(DTB_E_STATE, "no image open"); break; }
      // the render reads the history from the library: write the session's there first (as library.c does)
      dt_dev_write_history(&dtb_S.dev);
      j->imgid = dtb_S.imgid;
      j->history_end = dtb_S.dev.history_end;
      j->render_size = (int)_narg(o, "size", dt_conf_key_exists(OBJ_CONF "render_size")
                                  ? MAX(dt_conf_get_int(OBJ_CONF "render_size"), 1024) : 1536);
      j->render_size = CLAMP(j->render_size, 512, 4096);
      j->need_mb = 1000;  // the phone's peak: 0.91 GB
      break;
    case T_MASK_DECODE:
    {
      JsonNode *pn = o && json_object_has_member(o, "points") ? json_object_get_member(o, "points") : NULL;
      JsonArray *pa = pn && JSON_NODE_HOLDS_ARRAY(pn) ? json_node_get_array(pn) : NULL;
      const guint n = pa ? json_array_get_length(pa) : 0;
      if(!n) { r = dtb__err(DTB_E_ARG, "points: [[x, y, label], ...] with x, y fractions of the picture, label 1 (add) or 0 (remove)"); break; }
      j->points = g_new0(dt_seg_point_t, n);
      for(guint i = 0; i < n && !r; i++)
      {
        JsonNode *e = json_array_get_element(pa, i);
        JsonArray *a = JSON_NODE_HOLDS_ARRAY(e) ? json_node_get_array(e) : NULL;
        if(!a || json_array_get_length(a) != 3) { r = dtb__err(DTB_E_ARG, "point %u is not [x, y, label]", i); break; }
        j->points[i].x = (float)json_array_get_double_element(a, 0);
        j->points[i].y = (float)json_array_get_double_element(a, 1);
        j->points[i].label = json_array_get_int_element(a, 2) ? 1 : 0;
      }
      j->n_points = (int)n;
      const char *mo = _sarg(o, "out");
      j->mask_out = mo ? g_strdup(mo) : NULL;
      if(!r && !j->points[0].label && n == 1) r = dtb__err(DTB_E_ARG, "the first point must add (label 1)");
      break;
    }
    case T_MASK_RELEASE:
      break;
    case T_INSTALL:
    {
      const char *path = _sarg(o, "path");
      if(!path || !g_file_test(path, G_FILE_TEST_IS_REGULAR)) r = dtb__err(DTB_E_ARG, "\"path\": a .dtmodel file");
      else j->src = g_strdup(path);
      break;
    }
  }
  // a test may ask for more free memory than there is, to see the refusal
  const double min_free = _narg(o, "min_free_mb", -1.0);
  if(min_free >= 0) j->need_mb = (long)min_free;
  gchar *mem = NULL;
  if(!r && j->need_mb > 0 && !_enough_memory(j->need_mb, &mem))
  {
    r = dtb__err(DTB_E_STATE, "%s", mem);
    g_free(mem);
  }
  if(root) json_node_unref(root);
  if(r) { _job_free(j); return r; }

  r = _ensure_worker();
  if(r) { _job_free(j); return r; }
  j->dj_made = _make_control_job(j);
  g_mutex_lock(&g_lock);
  j->id = g_next_id++;
  j->state = ST_QUEUED;
  j->t_queued = dtb__t();
  g_strlcpy(j->phase, "waiting", sizeof(j->phase));
  g_hash_table_insert(g_jobs, GINT_TO_POINTER(j->id), j);
  g_queue_push_tail(j->interactive ? &g_q_inter : &g_q_bg, j);
  const int ahead = g_queue_get_length(&g_q_inter) + (j->interactive ? 0 : g_queue_get_length(&g_q_bg)) - 1 + (g_running ? 1 : 0);
  g_cond_broadcast(&g_cond);
  g_mutex_unlock(&g_lock);

  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "job");
  json_builder_add_int_value(b, j->id);
  json_builder_set_member_name(b, "ahead");
  json_builder_add_int_value(b, ahead);
  json_builder_set_member_name(b, "need_mb");
  json_builder_add_int_value(b, j->need_mb);
  json_builder_end_object(b);
  *json = dtb__json_finish(b);
  return DTB_OK;
}

static void _ms(JsonBuilder *b, const char *k, const double v)
{
  json_builder_set_member_name(b, k);
  json_builder_add_double_value(b, round(v * 10.0) / 10.0);
}

/* the job as JSON; g_lock held */
static void _status_json(JsonBuilder *b, const _job_t *j)
{
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "job");
  json_builder_add_int_value(b, j->id);
  json_builder_set_member_name(b, "task");
  json_builder_add_string_value(b, _task_names[j->task]);
  json_builder_set_member_name(b, "state");
  json_builder_add_string_value(b, _state_names[j->state]);
  json_builder_set_member_name(b, "phase");
  json_builder_add_string_value(b, j->phase);
  double p = j->progress;
  if(j->dj)
  {
    const double dp = dt_control_job_get_progress(j->dj);
    if(dp > p) p = dp;
  }
  json_builder_set_member_name(b, "progress");
  json_builder_add_double_value(b, CLAMP(p, 0.0, 1.0));
  json_builder_set_member_name(b, "cancel_asked");
  json_builder_add_boolean_value(b, j->cancel);
  if(j->error)
  {
    json_builder_set_member_name(b, "error");
    json_builder_add_string_value(b, j->error);
  }
  const double now = dtb__t();
  if(j->t_started > 0) _ms(b, "running_ms", (j->t_ended > 0 ? j->t_ended : now) - j->t_started);
  _ms(b, "waited_ms", (j->t_started > 0 ? j->t_started : now) - j->t_queued);
  if(j->state == ST_DONE)
  {
    if(j->out)
    {
      json_builder_set_member_name(b, "out");
      json_builder_add_string_value(b, j->out);
    }
    if(j->sensor)
    {
      json_builder_set_member_name(b, "sensor");
      json_builder_add_string_value(b, j->sensor);
    }
    if(j->out_w)
    {
      json_builder_set_member_name(b, "width");
      json_builder_add_int_value(b, j->out_w);
      json_builder_set_member_name(b, "height");
      json_builder_add_int_value(b, j->out_h);
    }
    if(j->task == T_MASK_DECODE)
    {
      json_builder_set_member_name(b, "coverage");
      json_builder_add_double_value(b, j->coverage);
    }
    _ms(b, "load_ms", j->ms_load);
    _ms(b, "run_ms", j->ms_run);
    _ms(b, "write_ms", j->ms_write);
  }
  json_builder_end_object(b);
}

int dtb_ai_job_status(int job, int wait_ms, char **json)
{
  if(json) *json = NULL;
  if(!json) return dtb__err(DTB_E_ARG, "json is NULL");
  g_mutex_lock(&g_lock);
  _job_t *j = g_jobs ? g_hash_table_lookup(g_jobs, GINT_TO_POINTER(job)) : NULL;
  if(!j) { g_mutex_unlock(&g_lock); return dtb__err(DTB_E_NOT_FOUND, "no AI job %d", job); }
  if(wait_ms > 0)
  {
    // until it ends or the time is up (a change of phase also wakes, once)
    const gint64 until = g_get_monotonic_time() + (gint64)wait_ms * 1000;
    const _state_t s0 = j->state;
    char ph0[64];
    g_strlcpy(ph0, j->phase, sizeof(ph0));
    while(j->state <= ST_RUNNING && j->state == s0 && !strcmp(ph0, j->phase))
      if(!g_cond_wait_until(&g_cond, &g_lock, until)) break;
  }
  JsonBuilder *b = json_builder_new();
  _status_json(b, j);
  g_mutex_unlock(&g_lock);
  *json = dtb__json_finish(b);
  return DTB_OK;
}

int dtb_ai_jobs(char **json)
{
  if(json) *json = NULL;
  if(!json) return dtb__err(DTB_E_ARG, "json is NULL");
  JsonBuilder *b = json_builder_new();
  json_builder_begin_array(b);
  g_mutex_lock(&g_lock);
  if(g_jobs)
  {
    GHashTableIter it;
    gpointer k, v;
    g_hash_table_iter_init(&it, g_jobs);
    while(g_hash_table_iter_next(&it, &k, &v)) _status_json(b, v);
  }
  g_mutex_unlock(&g_lock);
  json_builder_end_array(b);
  *json = dtb__json_finish(b);
  return DTB_OK;
}

int dtb_ai_job_cancel(int job)
{
  g_mutex_lock(&g_lock);
  _job_t *j = g_jobs ? g_hash_table_lookup(g_jobs, GINT_TO_POINTER(job)) : NULL;
  if(!j) { g_mutex_unlock(&g_lock); return dtb__err(DTB_E_NOT_FOUND, "no AI job %d", job); }
  if(j->state == ST_QUEUED)
  {
    g_queue_remove(&g_q_inter, j);
    g_queue_remove(&g_q_bg, j);
    j->cancel = TRUE;
    j->state = ST_CANCELLED;
    j->t_ended = dtb__t();
  }
  else if(j->state == ST_RUNNING)
  {
    g_atomic_int_set(&j->cancel, 1);
    // darktable's restore code stops at its next tile (dt_control_job_get_state)
    if(j->dj) dt_control_job_cancel(j->dj);
  }
  g_cond_broadcast(&g_cond);
  g_mutex_unlock(&g_lock);
  return DTB_OK;
}

/* desktop's import of the output (libs/neural_restore.c _import_image): rating,
 * colour labels, location, metadata and tags of the source, grouped with it,
 * the output the group's leader when the source led it; then its sidecar */
static dt_imgid_t _import_output(const char *filename, const dt_imgid_t source_imgid, const char *xmp_path)
{
  dt_film_t film;
  dt_film_init(&film);
  gchar *dir = g_path_get_dirname(filename);
  const dt_filmid_t filmid = dt_film_new(&film, dir);
  g_free(dir);
  const dt_imgid_t newid = dt_is_valid_filmid(filmid) ? dt_image_import(filmid, filename, TRUE, FALSE) : NO_IMGID;
  dt_film_cleanup(&film);
  if(!dt_is_valid_imgid(newid)) return NO_IMGID;
  if(dt_is_valid_imgid(source_imgid))
  {
    const dt_image_t *src_rate = dt_image_cache_get(source_imgid, 'r');
    const int rating = src_rate ? dt_image_get_xmp_rating(src_rate) : 0;
    if(src_rate) dt_image_cache_read_release(src_rate);
    dt_image_t *img = dt_image_cache_get(newid, 'w');
    if(img)
    {
      dt_image_set_xmp_rating(img, rating);
      dt_image_cache_write_release(img, DT_IMAGE_CACHE_RELAXED);
    }
    const int color_labels = dt_colorlabels_get_labels(source_imgid);
    for(int color = 0; color < DT_COLORLABELS_LAST; color++)
      if(color_labels & (1 << color)) dt_colorlabels_set_label(newid, color);
    dt_image_geoloc_t geoloc = { NAN, NAN, NAN };
    dt_image_get_location(source_imgid, &geoloc);
    if(!isnan(geoloc.longitude) && !isnan(geoloc.latitude)) dt_image_set_location(newid, &geoloc, FALSE, FALSE);
    GList *meta = dt_metadata_get_list_id(source_imgid);
    if(meta)
    {
      GList *imgs = g_list_prepend(NULL, GINT_TO_POINTER(newid));
      dt_metadata_set_list_id(imgs, meta, FALSE, FALSE);
      g_list_free(imgs);
      g_list_free_full(meta, g_free);
    }
    const dt_image_t *src = dt_image_cache_get(source_imgid, 'r');
    const dt_imgid_t grpid = (src && dt_is_valid_imgid(src->group_id)) ? src->group_id : source_imgid;
    if(src) dt_image_cache_read_release(src);
    dt_grouping_add_to_group(grpid, newid);
    if(grpid == source_imgid) dt_grouping_change_representative(newid);
    GList *src_tags = NULL;
    if(dt_tag_get_attached(source_imgid, &src_tags, TRUE))
    {
      GList *targets = g_list_prepend(NULL, GINT_TO_POINTER(newid));
      for(GList *t = src_tags; t; t = t->next) dt_tag_attach_images(((dt_tag_t *)t->data)->id, targets, FALSE);
      g_list_free(targets);
    }
    dt_tag_free_result(&src_tags);
  }
  // desktop's dt_image_synch_xmp; the bridge writes sidecars itself (write_sidecar_files=never)
  if(xmp_path) dt_exif_xmp_write(newid, xmp_path, TRUE);
  return newid;
}

int dtb_ai_job_end(int job, char **json)
{
  if(json) *json = NULL;
  NEED_INIT();
  if(!json) return dtb__err(DTB_E_ARG, "json is NULL");
  g_mutex_lock(&g_lock);
  _job_t *j = g_jobs ? g_hash_table_lookup(g_jobs, GINT_TO_POINTER(job)) : NULL;
  if(!j) { g_mutex_unlock(&g_lock); return dtb__err(DTB_E_NOT_FOUND, "no AI job %d", job); }
  if(j->state <= ST_RUNNING) { g_mutex_unlock(&g_lock); return dtb__err(DTB_E_STATE, "AI job %d has not ended", job); }
  g_hash_table_steal(g_jobs, GINT_TO_POINTER(job));
  g_mutex_unlock(&g_lock);

  // the job is the engine thread's alone now
  int r = DTB_OK;
  dt_imgid_t newid = NO_IMGID;
  gchar *xmp = NULL;
  if(j->state == ST_DONE && j->out && (j->task == T_RAWDENOISE || j->task == T_DENOISE))
  {
    if(j->out_xmp_dir)
    {
      gchar *base = g_path_get_basename(j->out);
      xmp = g_strdup_printf("%s/%s.xmp", j->out_xmp_dir, base);
      g_free(base);
    }
    else
      xmp = g_strconcat(j->out, ".xmp", NULL);
    newid = _import_output(j->out, j->imgid, xmp);
    if(!dt_is_valid_imgid(newid)) r = dtb__err(DTB_E_ENGINE, "%s was written but darktable could not import it", j->out);
  }
  JsonBuilder *b = json_builder_new();
  _status_json(b, j);
  JsonNode *n = json_builder_get_root(b);
  JsonObject *o = json_node_get_object(n);
  if(xmp) json_object_set_string_member(o, "out_xmp", xmp);
  if(j->src) json_object_set_string_member(o, "source", j->src);
  if(dt_is_valid_imgid(newid)) json_object_set_boolean_member(o, "grouped", TRUE);
  g_object_unref(b);
  JsonGenerator *g = json_generator_new();
  json_generator_set_root(g, n);
  *json = json_generator_to_data(g, NULL);
  g_object_unref(g);
  json_node_unref(n);
  g_free(xmp);
  _job_free(j);
  if(r != DTB_OK) { g_free(*json); *json = NULL; }
  return r;
}

/* ---- the object mask into darktable's forms (engine thread) ------------- */

/* object.c _trace and _register_vectorized_forms: the mask traced (potrace)
 * into closed paths, each outline with its holes a difference group, several
 * areas a union group; the forms through the bridge's own mask calls, in one
 * history group, into the instance's mask */
int dtb_ai_object_commit(const char *op, int priority, const char *options_json, char **json)
{
  if(json) *json = NULL;
  NEED_WRITABLE();
  if(!op || !json) return dtb__err(DTB_E_ARG, "op and json are required");
  (void)options_json;
  g_mutex_lock(&g_lock);
  const gboolean ok = g_obj.ready && g_obj.mask && g_obj.imgid == dtb_S.imgid;
  float *mask = ok ? dtb__memdup(g_obj.mask, sizeof(float) * (size_t)g_obj.mw * g_obj.mh) : NULL;
  const int mw = g_obj.mw, mh = g_obj.mh;
  const dt_masks_pixel_grid_t grid = g_obj.grid;
  g_mutex_unlock(&g_lock);
  if(!mask) return dtb__err(DTB_E_STATE, "no object selected on this photo (tap the object first)");

  const size_t n = (size_t)mw * mh;
  float *inv = g_try_malloc(n * sizeof(float));
  if(!inv) { g_free(mask); return dtb__err(DTB_E_ENGINE, "out of memory"); }
  for(size_t i = 0; i < n; i++) inv[i] = 1.0f - mask[i];
  g_free(mask);
  GList *signs = NULL;
  GList *forms = ras2forms(inv, mw, mh, NULL, 1.0f - _obj_threshold(), dt_conf_get_int(OBJ_CONF "cleanup"),
                           (double)dt_conf_get_float(OBJ_CONF "smoothing"), &signs);
  g_free(inv);
  const float feather = dt_conf_get_float(OBJ_CONF "feather");
  if(!forms)
  {
    g_list_free(signs);
    return dtb__err(DTB_E_STATE, "no mask extracted from AI segmentation");
  }

  // mask pixels -> processed pixels at scale 1 (dt_masks_pixel_grid_to_preview at the full size), then back
  // through every distorting module to the original image (as coords.c)
  dtb_pipe_t *p = NULL;
  int r = dtb__pipe_ready(TRUE, &p);
  const float ax = grid.rw / ((float)mw * grid.scale), ay = grid.rh / ((float)mh * grid.scale);
  const float bx = -0.5f / grid.scale, by = -0.5f / grid.scale;
  // the full pipe's processed size may differ from the render's by rounding: scale to it
  const float sx = r ? 1.0f : p->pipe.processed_width / (float)grid.width;
  const float sy = r ? 1.0f : p->pipe.processed_height / (float)grid.height;
  GArray *ids = g_array_new(FALSE, FALSE, sizeof(int));  // the form ids of the paths, in potrace's order
  if(!r) r = dtb_history_group_begin();
  const gboolean group_open = (r == DTB_OK);
  for(GList *l = forms; l && !r; l = g_list_next(l))
  {
    dt_masks_form_t *f = l->data;
    const int npts = g_list_length(f->points);
    if(npts < 3) { int none = -1; g_array_append_val(ids, none); continue; }
    float *pts = g_new(float, npts * 6);
    int i = 0;
    for(GList *q = f->points; q; q = g_list_next(q))
    {
      dt_masks_point_path_t *pt = q->data;
      const float *c[3] = { pt->corner, pt->ctrl1, pt->ctrl2 };
      for(int k = 0; k < 3; k++)
      {
        pts[i++] = (c[k][0] * ax + bx) * sx;
        pts[i++] = (c[k][1] * ay + by) * sy;
      }
    }
    if(!dt_dev_distort_backtransform_plus(&dtb_S.dev, &p->pipe, 0, DT_DEV_TRANSFORM_DIR_ALL, pts, npts * 3))
      r = dtb__err(DTB_E_ENGINE, "darktable could not place the object on the original image");
    const float iw = p->pipe.iwidth, ih = p->pipe.iheight;
    GString *g = g_string_new("{\"points\":[");
    i = 0;
    for(int k = 0; k < npts && !r; k++)
    {
      g_string_append_printf(g, "%s{\"corner\":[%.7g,%.7g],\"ctrl1\":[%.7g,%.7g],\"ctrl2\":[%.7g,%.7g],\"border\":[%.7g,%.7g]}",
                             k ? "," : "", pts[i] / iw, pts[i + 1] / ih, pts[i + 2] / iw, pts[i + 3] / ih,
                             pts[i + 4] / iw, pts[i + 5] / ih, feather, feather);
      i += 6;
    }
    g_string_append(g, "]}");
    g_free(pts);
    char *res = NULL;
    if(!r) r = dtb_mask_create("path", g->str, NULL, &res);
    g_string_free(g, TRUE);
    if(!r)
    {
      JsonNode *rn = dtb__json_parse(res);
      int id = rn ? (int)json_object_get_int_member(json_node_get_object(rn), "id") : -1;
      if(rn) json_node_unref(rn);
      g_array_append_val(ids, id);
    }
    dtb_free(res);
  }
  g_list_free_full(forms, (GDestroyNotify)dt_masks_free_form);

  // potrace: each outline before its holes; an area with holes is a difference group, several areas a union
  GArray *areas = g_array_new(FALSE, FALSE, sizeof(int));
  GList *s = signs;
  for(guint k = 0; k < ids->len && !r;)
  {
    const int outline = g_array_index(ids, int, k);
    GString *members = g_string_new(NULL);
    g_string_append_printf(members, "[%d", outline);
    int holes = 0;
    k++;
    s = s ? g_list_next(s) : NULL;
    for(; k < ids->len && s && GPOINTER_TO_INT(s->data) == '-'; k++, s = g_list_next(s))
      if(g_array_index(ids, int, k) >= 0) { g_string_append_printf(members, ",%d", g_array_index(ids, int, k)); holes++; }
    g_string_append(members, "]");
    if(outline < 0) { g_string_free(members, TRUE); continue; }
    if(!holes) g_array_append_val(areas, outline);
    else
    {
      char *res = NULL;
      r = dtb_mask_group_create(members->str, "ai object group", &res);
      JsonNode *rn = r ? NULL : dtb__json_parse(res);
      int gid = rn ? (int)json_object_get_int_member(json_node_get_object(rn), "id") : -1;
      if(rn) json_node_unref(rn);
      dtb_free(res);
      if(!r) r = dtb_mask_group_set(gid, "{\"operator\":\"difference\"}");
      if(!r) g_array_append_val(areas, gid);
    }
    g_string_free(members, TRUE);
  }
  g_list_free(signs);
  int object = -1;
  if(!r && areas->len == 0) r = dtb__err(DTB_E_STATE, "no mask extracted from AI segmentation");
  else if(!r && areas->len == 1) object = g_array_index(areas, int, 0);
  else if(!r)
  {
    GString *members = g_string_new("[");
    for(guint k = 0; k < areas->len; k++) g_string_append_printf(members, "%s%d", k ? "," : "", g_array_index(areas, int, k));
    g_string_append(members, "]");
    char *res = NULL;
    r = dtb_mask_group_create(members->str, "ai object group", &res);
    JsonNode *rn = r ? NULL : dtb__json_parse(res);
    object = rn ? (int)json_object_get_int_member(json_node_get_object(rn), "id") : -1;
    if(rn) json_node_unref(rn);
    dtb_free(res);
    g_string_free(members, TRUE);
  }
  if(!r) r = dtb_mask_attach(op, priority, object, NULL);
  const guint n_paths = ids->len;
  g_array_free(ids, TRUE);
  g_array_free(areas, TRUE);
  if(group_open) dtb_history_group_end(r == DTB_OK);
  if(r) return r;
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "id");
  json_builder_add_int_value(b, object);
  json_builder_set_member_name(b, "paths");
  json_builder_add_int_value(b, n_paths);
  json_builder_end_object(b);
  *json = dtb__json_finish(b);
  return DTB_OK;
}

int dtb_ai_object_release(void)
{
  if(!g_thread_up) return DTB_OK;
  // on the AI thread, after whatever runs there (it owns the model)
  _job_t *j = g_new0(_job_t, 1);
  j->task = T_MASK_RELEASE;
  j->interactive = TRUE;
  g_mutex_lock(&g_lock);
  // a queued encode or decode is pointless now
  for(GList *l = g_q_inter.head; l;)
  {
    GList *next = l->next;
    _job_t *q = l->data;
    if(q->task == T_MASK_ENCODE || q->task == T_MASK_DECODE)
    {
      g_queue_delete_link(&g_q_inter, l);
      q->cancel = TRUE;
      q->state = ST_CANCELLED;
    }
    l = next;
  }
  if(g_running && (g_running->task == T_MASK_ENCODE || g_running->task == T_MASK_DECODE))
  {
    g_atomic_int_set(&g_running->cancel, 1);
    if(g_running->dj) dt_control_job_cancel(g_running->dj);
  }
  j->id = g_next_id++;
  j->state = ST_QUEUED;
  j->t_queued = dtb__t();
  // nobody ends a release: it is not in the table
  g_queue_push_tail(&g_q_inter, j);
  g_cond_broadcast(&g_cond);
  g_mutex_unlock(&g_lock);
  return DTB_OK;
}

#endif /* HAVE_AI */
