// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Brief P10f: darktable's neural restore on a whole photo, writing the file
 * desktop's lighttable module writes (src/libs/neural_restore.c at the pinned
 * commit, "batch processing"), for the server worker (dtb_worker) and, later,
 * the phone:
 *
 * - "rawdenoise": the sensor data of the open image through the raw denoise
 *   model of its sensor class, written as a DNG that darktable imports again:
 *   Bayer -> dt_restore_raw_bayer + dt_imageio_dng_write_cfa_bayer (CFA DNG),
 *   X-Trans and linear raws -> dt_restore_raw_linear +
 *   dt_imageio_dng_write_linear (LinearRaw DNG); the camera's embedded JPEG
 *   as the DNG's preview, the source's Exif, and the "already denoised" mark
 *   (dt_exif_xmp_write_neural_restore) as desktop's default "mark output";
 * - "denoise" / "upscale": the open image exported by darktable's export
 *   pipe in linear Rec.2020 (dt_imageio_export_with_flags with a format
 *   module that takes the pixels), through dt_restore_process_tiled, written
 *   as a TIFF (8/16/32 bit, deflate, ICC profile of the chosen output profile
 *   embedded, the source's Exif), with desktop's detail recovery when the
 *   denoise strength is below 100.
 *
 * The code follows neural_restore.c's _process_raw_denoise_* and
 * _ai_write_image closely (same calls, same order, same defaults); that file
 * is GUI code and is not part of an engine build, so the bridge carries this
 * copy of its batch path. Nothing in upstream/ is changed.
 *
 * Progress and cancel: the work runs as a darktable job on the synchronous
 * queue (so on the engine thread, in state RUNNING, as desktop's job runs on
 * a worker), with a progress object: darktable's restore code reports tiles
 * done and checks for a cancel between tiles through that job. A ticker
 * thread reads the job's progress and calls the caller's callback.
 * Without the desktop interface darktable's control system is never started
 * (control/control.c dt_control_init returns early: running stays DISABLED,
 * the progress mutex is not initialised), and dt_control_job_create refuses
 * to make a job then. The bridge initialises that mutex once and marks the
 * control system running only around dt_control_job_create; the synchronous
 * queue runs the job whatever that state is (control/jobs.c
 * dt_control_add_job), and no job is ever queued for worker threads.
 */
#include "dtb_internal.h"

#include <glib/gstdio.h>
#include <stdio.h>
#include <string.h>
#include <limits.h>
#include <unistd.h>

#ifdef HAVE_AI
#include "common/ai/restore.h"
#include "common/ai/restore_rgb.h"
#include "common/ai/restore_raw_bayer.h"
#include "common/ai/restore_raw_linear.h"
#include "common/colorspaces.h"
#include "common/exif.h"
#include "common/image_cache.h"
#include "common/mipmap_cache.h"
#include "common/atomic.h"
#include "control/conf.h"
#include "control/control.h"
#include "control/jobs.h"
#include "imageio/imageio_common.h"
#include "imageio/imageio_dng.h"
#include "imageio/imageio_jpeg.h"
#include "imageio/imageio_module.h"
#ifdef DTB_HAVE_TIFF
#include <tiffio.h>
#endif
#endif

static gint g_rs_cancel = 0;

#ifndef HAVE_AI

int dtb_ai_restore(const char *task, const char *out_path, const char *options_json,
                   dtb_ai_progress_f progress, void *user, char **json)
{
  (void)task; (void)out_path; (void)options_json; (void)progress; (void)user;
  if(json) *json = NULL;
  return dtb__err(DTB_E_STATE, "this engine was built without darktable's AI (USE_AI)");
}

void dtb_ai_restore_cancel(void)
{
  g_atomic_int_set(&g_rs_cancel, 1);
}

#else

/* ---- the state of the one restore that can run (on the engine thread) -- */

static GMutex g_rs_lock;

typedef struct _rs_t
{
  // request
  const char *task;      // "rawdenoise", "denoise", "upscale"
  const char *out;       // the temporary file written
  int scale;             // 1, 2, 4
  float strength;        // denoise: 0..100 (desktop's slider); rawdenoise: 0..1
  int bpp;               // 8, 16, 32
  int compression;       // 0 none, 1 deflate, 2 deflate + predictor (desktop's default)
  dt_colorspaces_color_profile_type_t icc_type;  // DT_COLORSPACE_NONE: the image's working profile
  gboolean preserve_wide_gamut;
  int input_max;         // denoise / upscale: long edge of the export (0: full size, as desktop)
  // run
  dt_restore_env_t *env;
  dt_restore_context_t *ctx;
  dt_job_t *job;
  int res;
  char *error;           // why it failed (g_malloc)
  const char *sensor;    // rawdenoise: "bayer", "x-trans", "linear"
  int in_w, in_h, out_w, out_h;
  double t_load, t_run, t_write;  // ms (dtb__t)
  // progress
  dtb_ai_progress_f cb;
  void *user;
  const char *phase;
  double last_fraction;
} _rs_t;

static _rs_t *g_rs = NULL;  // under g_rs_lock: the restore running now, for the ticker and the cancel

static void _phase(_rs_t *r, const char *phase, const double fraction)
{
  g_mutex_lock(&g_rs_lock);
  r->phase = phase;
  r->last_fraction = fraction;
  g_mutex_unlock(&g_rs_lock);
  // outside the lock: the callback may call dtb_ai_restore_cancel()
  if(r->cb) r->cb(phase, fraction, r->user);
}

static gpointer _ticker(gpointer data)
{
  gint *stop = data;
  while(!g_atomic_int_get(stop))
  {
    g_usleep(250000);
    dtb_ai_progress_f cb = NULL;
    void *user = NULL;
    double f = -1.0;
    g_mutex_lock(&g_rs_lock);
    if(g_rs && g_rs->job && g_rs->cb && g_rs->phase && !strcmp(g_rs->phase, "model"))
    {
      f = dt_control_job_get_progress(g_rs->job);
      if(f >= 0.0 && f > g_rs->last_fraction + 0.001)
      {
        g_rs->last_fraction = f;
        cb = g_rs->cb;
        user = g_rs->user;
      }
    }
    g_mutex_unlock(&g_rs_lock);
    if(cb) cb("model", f, user);
  }
  return NULL;
}

void dtb_ai_restore_cancel(void)
{
  g_atomic_int_set(&g_rs_cancel, 1);
  g_mutex_lock(&g_rs_lock);
  // the job is in state RUNNING while g_rs->job is set: a cancel then keeps its progress object
  if(g_rs && g_rs->job) dt_control_job_cancel(g_rs->job);
  g_mutex_unlock(&g_rs_lock);
}

static gboolean _cancelled(void)
{
  return g_atomic_int_get(&g_rs_cancel) != 0;
}

static void _fail(_rs_t *r, const char *fmt, ...) G_GNUC_PRINTF(2, 3);
static void _fail(_rs_t *r, const char *fmt, ...)
{
  if(r->error) return;  // the first reason counts
  va_list ap;
  va_start(ap, fmt);
  r->error = g_strdup_vprintf(fmt, ap);
  va_end(ap);
}

/* neural_restore.c _extract_source_jpeg_preview: the camera's embedded JPEG,
 * for the DNG's preview; g_malloc'd */
static int _source_jpeg(const char *src_path, uint8_t **out, int *len, int *w, int *h)
{
  *out = NULL; *len = 0; *w = 0; *h = 0;
  uint8_t *buf = NULL;
  size_t size = 0;
  char *mime = NULL;
  if(dt_exif_get_thumbnail(src_path, &buf, &size, &mime) || !buf)
  {
    free(buf);
    free(mime);
    return 1;
  }
  const gboolean is_jpeg = mime && !strcmp(mime, "image/jpeg");
  free(mime);
  dt_imageio_jpeg_t jpg;
  if(!is_jpeg || size == 0 || size > (size_t)INT_MAX || dt_imageio_jpeg_decompress_header(buf, size, &jpg) != 0
     || jpg.width <= 0 || jpg.height <= 0)
  {
    free(buf);
    return 1;
  }
  *out = g_malloc(size);
  memcpy(*out, buf, size);
  free(buf);
  *len = (int)size;
  *w = jpg.width;
  *h = jpg.height;
  return 0;
}

/* ---- raw denoise (neural_restore.c _process_raw_denoise_*) ------------- */

static int _raw_write_dng(_rs_t *r, const dt_imgid_t imgid, const char *src_path, const dt_image_t *img,
                          const uint16_t *cfa, const float *rgb, const int w, const int h)
{
  uint8_t *exif = NULL;
  const int exif_len = dt_exif_read_blob(&exif, src_path, imgid, FALSE, w, h, TRUE);
  uint8_t *jpeg = NULL;
  int jlen = 0, jw = 0, jh = 0;
  dt_imageio_dng_preview_t preview = { 0 };
  if(_source_jpeg(src_path, &jpeg, &jlen, &jw, &jh) == 0)
  {
    preview.data = jpeg;
    preview.len = jlen;
    preview.width = jw;
    preview.height = jh;
  }
  const int res = cfa ? dt_imageio_dng_write_cfa_bayer(r->out, cfa, w, h, img, exif, exif_len, jpeg ? &preview : NULL)
                      : dt_imageio_dng_write_linear(r->out, rgb, w, h, img, exif, exif_len, jpeg ? &preview : NULL);
  g_free(jpeg);
  g_free(exif);
  if(res != 0)
  {
    g_unlink(r->out);
    _fail(r, "the DNG could not be written");
    return res;
  }
  // desktop's "mark output" (default on): an auto-applied denoise preset then leaves it alone
  if(!dt_exif_xmp_write_neural_restore(r->out, "raw-denoise"))
    dt_print(DT_DEBUG_AI, "[dtb restore] could not mark %s as denoised", r->out);
  return 0;
}

static int _raw_denoise(_rs_t *r)
{
  const dt_imgid_t imgid = dtb_S.imgid;
  char src_path[PATH_MAX] = { 0 };
  dt_image_full_path(imgid, src_path, sizeof(src_path), NULL);

  // load the sensor data first, so that buf_dsc is filled (as desktop's warm-up)
  dt_mipmap_buffer_t warm;
  dt_mipmap_cache_get(&warm, imgid, DT_MIPMAP_FULL, DT_MIPMAP_BLOCKING, 'r');
  const gboolean loaded = warm.buf != NULL;
  dt_mipmap_cache_release(&warm);
  if(!loaded)
  {
    _fail(r, "raw denoise: cannot load the source image");
    return 1;
  }
  const dt_image_t *cached = dt_image_cache_get(imgid, 'r');
  if(!cached)
  {
    _fail(r, "raw denoise: image not in cache");
    return 1;
  }
  dt_image_t img = *cached;
  dt_image_cache_read_release(cached);

  const dt_restore_sensor_class_t cls = dt_restore_classify_sensor(&img);
  switch(cls)
  {
    case DT_RESTORE_SENSOR_CLASS_BAYER:
      r->sensor = "bayer";
      break;
    case DT_RESTORE_SENSOR_CLASS_XTRANS:
      r->sensor = "x-trans";
      break;
    case DT_RESTORE_SENSOR_CLASS_LINEAR:
      r->sensor = "linear";
      break;
    default:
      _fail(r, "raw denoise: the image is not in a supported raw sensor format");
      return 1;
  }

  const double t0 = dtb__t();
  _phase(r, "load", 0.0);
  r->ctx = cls == DT_RESTORE_SENSOR_CLASS_BAYER    ? dt_restore_load_rawdenoise_bayer(r->env)
         : cls == DT_RESTORE_SENSOR_CLASS_XTRANS ? dt_restore_load_rawdenoise_xtrans(r->env)
                                                 : dt_restore_load_rawdenoise_linear(r->env);
  r->t_load = dtb__t() - t0;
  if(!r->ctx)
  {
    _fail(r, "the raw denoise model for %s sensors is not installed or could not be loaded", r->sensor);
    return 1;
  }
  if(_cancelled()) return 1;

  const double t1 = dtb__t();
  _phase(r, "model", 0.0);
  int res = 1;
  if(cls == DT_RESTORE_SENSOR_CLASS_BAYER)
  {
    dt_mipmap_buffer_t mbuf;
    dt_mipmap_cache_get(&mbuf, imgid, DT_MIPMAP_FULL, DT_MIPMAP_BLOCKING, 'r');
    if(!mbuf.buf)
    {
      dt_mipmap_cache_release(&mbuf);
      _fail(r, "raw denoise: cannot load the raw mosaic");
      return 1;
    }
    const int width = img.width, height = img.height;
    const size_t npix = (size_t)width * height;
    float *cfa_in = g_try_malloc(npix * sizeof(float));
    if(!cfa_in)
    {
      dt_mipmap_cache_release(&mbuf);
      _fail(r, "out of memory for the sensor data");
      return 1;
    }
    if(img.buf_dsc.datatype == TYPE_UINT16)
    {
      const uint16_t *const src = (const uint16_t *)mbuf.buf;
      for(size_t i = 0; i < npix; i++) cfa_in[i] = (float)src[i];
    }
    else if(img.buf_dsc.datatype == TYPE_FLOAT)
      memcpy(cfa_in, mbuf.buf, npix * sizeof(float));
    else
    {
      g_free(cfa_in);
      dt_mipmap_cache_release(&mbuf);
      _fail(r, "raw denoise: unsupported raw data type");
      return 1;
    }
    dt_mipmap_cache_release(&mbuf);
    uint16_t *cfa_out = g_try_malloc(npix * sizeof(uint16_t));
    if(!cfa_out)
    {
      g_free(cfa_in);
      _fail(r, "out of memory for the result");
      return 1;
    }
    res = dt_restore_raw_bayer(r->ctx, &img, cfa_in, width, height, cfa_out, r->strength, r->job);
    g_free(cfa_in);
    r->t_run = dtb__t() - t1;
    r->in_w = r->out_w = width;
    r->in_h = r->out_h = height;
    if(res == 0 && !_cancelled())
    {
      const double t2 = dtb__t();
      _phase(r, "write", 1.0);
      res = _raw_write_dng(r, imgid, src_path, &img, cfa_out, NULL, width, height);
      r->t_write = dtb__t() - t2;
    }
    else if(res != 0 && !_cancelled())
      _fail(r, "raw denoise failed (%d)", res);
    g_free(cfa_out);
  }
  else
  {
    if(cls == DT_RESTORE_SENSOR_CLASS_LINEAR && !(img.flags & DT_IMAGE_4BAYER))
      dt_print(DT_DEBUG_AI, "[dtb restore] already demosaiced (sRaw / computational raw); results may be limited");
    float *rgb = NULL;
    int w = 0, h = 0;
    res = dt_restore_raw_linear(r->ctx, imgid, &rgb, &w, &h, r->strength, r->job);
    r->t_run = dtb__t() - t1;
    r->in_w = r->out_w = w;
    r->in_h = r->out_h = h;
    if(res == 0 && rgb && !_cancelled())
    {
      const double t2 = dtb__t();
      _phase(r, "write", 1.0);
      res = _raw_write_dng(r, imgid, src_path, &img, NULL, rgb, w, h);
      r->t_write = dtb__t() - t2;
    }
    else if(!_cancelled())
    {
      _fail(r, "raw denoise failed (%d)", res);
      res = res ? res : 1;
    }
    if(rgb) dt_free_align(rgb);
  }
  return res;
}

/* ---- denoise and upscale (neural_restore.c _ai_write_image) ------------ */

typedef struct _fmt_params_t
{
  dt_imageio_module_data_t parent;
  _rs_t *rs;
} _fmt_params_t;

static int _fmt_bpp(dt_imageio_module_data_t *data) { return 32; }
static int _fmt_levels(dt_imageio_module_data_t *data) { return IMAGEIO_RGB | IMAGEIO_FLOAT; }
static const char *_fmt_mime(dt_imageio_module_data_t *data) { return "memory"; }

#ifdef DTB_HAVE_TIFF
static int _tiff_line(TIFF *tif, const float *src, const int width, const int bpp, const int row, void *scratch)
{
  if(bpp == 32) return TIFFWriteScanline(tif, (void *)src, row, 0);
  if(bpp == 16)
  {
    uint16_t *dst = scratch;
    for(int i = 0; i < width * 3; i++) dst[i] = (uint16_t)(CLAMPF(src[i], 0.0f, 1.0f) * 65535.0f + 0.5f);
    return TIFFWriteScanline(tif, dst, row, 0);
  }
  uint8_t *dst = scratch;
  for(int i = 0; i < width * 3; i++) dst[i] = (uint8_t)(CLAMPF(src[i], 0.0f, 1.0f) * 255.0f + 0.5f);
  return TIFFWriteScanline(tif, dst, row, 0);
}

typedef struct _tw_t
{
  TIFF *tif;
  int bpp;
  void *scratch;
  cmsHTRANSFORM xform;
  float *xscratch;
} _tw_t;

static int _tiff_rows(const float *scanline, const int out_w, const int y, void *user)
{
  _tw_t *t = user;
  if(_cancelled()) return 1;
  const float *src = scanline;
  if(t->xform)
  {
    cmsDoTransform(t->xform, scanline, t->xscratch, out_w);
    src = t->xscratch;
  }
  return _tiff_line(t->tif, src, out_w, t->bpp, y, t->scratch) < 0 ? 1 : 0;
}

typedef struct _bw_t
{
  float *out;
  int out_w;
} _bw_t;

static int _buf_rows(const float *scanline, const int out_w, const int y, void *user)
{
  _bw_t *b = user;
  if(_cancelled()) return 1;
  float *dst = b->out + (size_t)y * b->out_w * 4;
  for(int x = 0; x < out_w; x++)
  {
    dst[x * 4 + 0] = scanline[x * 3 + 0];
    dst[x * 4 + 1] = scanline[x * 3 + 1];
    dst[x * 4 + 2] = scanline[x * 3 + 2];
    dst[x * 4 + 3] = 0.0f;
  }
  return 0;
}
#endif

static int _fmt_write(dt_imageio_module_data_t *data, const char *filename, const void *in_void,
                      dt_colorspaces_color_profile_type_t over_type, const char *over_filename, void *exif,
                      const int exif_len, const dt_imgid_t imgid, const int num, const int total,
                      dt_dev_pixelpipe_t *pipe, const gboolean export_masks)
{
  _fmt_params_t *params = (_fmt_params_t *)data;
  _rs_t *r = params->rs;
#ifndef DTB_HAVE_TIFF
  _fail(r, "this engine was built without libtiff headers: no TIFF output");
  return 1;
#else
  if(_cancelled()) return 1;
  // the export pipe gave linear Rec.2020 (forced below), as desktop's
  const dt_colorspaces_color_profile_t *lin_cp
      = dt_colorspaces_get_profile(DT_COLORSPACE_LIN_REC2020, "", DT_PROFILE_DIRECTION_OUT);
  dt_restore_set_profile(r->ctx, lin_cp ? lin_cp->profile : NULL);
  dt_restore_set_preserve_wide_gamut(r->ctx, r->preserve_wide_gamut);

  // the destination profile: the image's working profile, or the one asked for
  const dt_colorspaces_color_profile_t *work_cp = dt_colorspaces_get_work_profile(imgid);
  const dt_colorspaces_color_profile_type_t dst_type
      = r->icc_type == DT_COLORSPACE_NONE ? (work_cp ? work_cp->type : DT_COLORSPACE_LIN_REC2020) : r->icc_type;
  const char *dst_filename = r->icc_type == DT_COLORSPACE_NONE ? (work_cp ? work_cp->filename : "") : "";
  const dt_colorspaces_color_profile_t *dst_cp
      = dt_colorspaces_get_profile(dst_type, dst_filename, DT_PROFILE_DIRECTION_OUT);
  cmsHTRANSFORM xform = NULL;
  if(lin_cp && dst_cp && lin_cp->profile != dst_cp->profile)
    xform = cmsCreateTransform(lin_cp->profile, TYPE_RGB_FLT, dst_cp->profile, TYPE_RGB_FLT, INTENT_PERCEPTUAL, 0);

  const int width = params->parent.width, height = params->parent.height;
  const int S = r->scale;
  const int out_w = width * S, out_h = height * S;
  r->in_w = width;
  r->in_h = height;
  r->out_w = out_w;
  r->out_h = out_h;
  const float *in_data = in_void;

  TIFF *tif = TIFFOpen(filename, "w");
  if(!tif)
  {
    if(xform) cmsDeleteTransform(xform);
    _fail(r, "cannot open the TIFF for writing");
    return 1;
  }
  const int bpp = r->bpp;
  const int sample_fmt = bpp == 32 ? SAMPLEFORMAT_IEEEFP : SAMPLEFORMAT_UINT;
  TIFFSetField(tif, TIFFTAG_IMAGEWIDTH, out_w);
  TIFFSetField(tif, TIFFTAG_IMAGELENGTH, out_h);
  TIFFSetField(tif, TIFFTAG_SAMPLESPERPIXEL, 3);
  TIFFSetField(tif, TIFFTAG_BITSPERSAMPLE, bpp);
  TIFFSetField(tif, TIFFTAG_PLANARCONFIG, PLANARCONFIG_CONTIG);
  TIFFSetField(tif, TIFFTAG_PHOTOMETRIC, PHOTOMETRIC_RGB);
  TIFFSetField(tif, TIFFTAG_SAMPLEFORMAT, sample_fmt);
  TIFFSetField(tif, TIFFTAG_ROWSPERSTRIP, TIFFDefaultStripSize(tif, 0));
  const int zlevel = dt_conf_key_exists("plugins/imageio/format/tiff/compresslevel")
                         ? dt_conf_get_int("plugins/imageio/format/tiff/compresslevel")
                         : 6;
  if(r->compression == 1)
  {
    TIFFSetField(tif, TIFFTAG_COMPRESSION, COMPRESSION_ADOBE_DEFLATE);
    TIFFSetField(tif, TIFFTAG_PREDICTOR, PREDICTOR_NONE);
    TIFFSetField(tif, TIFFTAG_ZIPQUALITY, (uint16_t)zlevel);
  }
  else if(r->compression == 2)
  {
    TIFFSetField(tif, TIFFTAG_COMPRESSION, COMPRESSION_ADOBE_DEFLATE);
    TIFFSetField(tif, TIFFTAG_PREDICTOR, sample_fmt == SAMPLEFORMAT_IEEEFP ? PREDICTOR_FLOATINGPOINT : PREDICTOR_HORIZONTAL);
    TIFFSetField(tif, TIFFTAG_ZIPQUALITY, (uint16_t)zlevel);
  }
  if(dst_cp && dst_cp->profile)
  {
    uint32_t icc_len = 0;
    cmsSaveProfileToMem(dst_cp->profile, NULL, &icc_len);
    if(icc_len > 0)
    {
      uint8_t *icc = g_malloc(icc_len);
      cmsSaveProfileToMem(dst_cp->profile, icc, &icc_len);
      TIFFSetField(tif, TIFFTAG_ICCPROFILE, icc_len, icc);
      g_free(icc);
    }
  }

  const double t1 = dtb__t();
  _phase(r, "model", 0.0);
  // strength 100 = full denoise; below, desktop's DWT detail recovery on a buffered result
  const float recovery = 1.0f - r->strength / 100.0f;
  int res;
  if(recovery > 0.0f && S == 1)
  {
    float *out4 = g_try_malloc((size_t)out_w * out_h * 4 * sizeof(float));
    if(!out4)
    {
      TIFFClose(tif);
      if(xform) cmsDeleteTransform(xform);
      _fail(r, "out of memory for the detail recovery buffer");
      return 1;
    }
    _bw_t bw = { out4, out_w };
    res = dt_restore_process_tiled(r->ctx, in_data, width, height, S, _buf_rows, &bw, r->job);
    r->t_run = dtb__t() - t1;
    const double t2 = dtb__t();
    if(res == 0 && !_cancelled())
    {
      _phase(r, "write", 1.0);
      dt_restore_apply_detail_recovery(in_data, out4, width, height, recovery);
      float *scan = g_malloc((size_t)out_w * 3 * sizeof(float));
      void *cvt = g_malloc((size_t)out_w * 3 * sizeof(uint16_t));
      for(int y = 0; y < out_h && res == 0; y++)
      {
        const float *row = out4 + (size_t)y * out_w * 4;
        for(int x = 0; x < out_w; x++)
          for(int c = 0; c < 3; c++) scan[x * 3 + c] = row[x * 4 + c];
        if(xform) cmsDoTransform(xform, scan, scan, out_w);
        if(_tiff_line(tif, scan, out_w, bpp, y, cvt) < 0) res = 1;
      }
      g_free(cvt);
      g_free(scan);
    }
    r->t_write = dtb__t() - t2;
    g_free(out4);
  }
  else
  {
    _tw_t tw = { tif, bpp, g_malloc((size_t)out_w * 3 * sizeof(uint16_t)), xform,
                 xform ? g_malloc((size_t)out_w * 3 * sizeof(float)) : NULL };
    res = dt_restore_process_tiled(r->ctx, in_data, width, height, S, _tiff_rows, &tw, r->job);
    r->t_run = dtb__t() - t1;  // written while it runs
    g_free(tw.scratch);
    g_free(tw.xscratch);
  }
  TIFFClose(tif);
  if(xform) cmsDeleteTransform(xform);
  if(res == 0 && _cancelled()) res = 1;
  if(res == 0 && exif && exif_len > 0) dt_exif_write_blob(exif, exif_len, filename, 0);
  if(res != 0)
  {
    g_unlink(filename);
    if(!_cancelled()) _fail(r, "%s failed while running the model or writing the TIFF (%d)", r->task, res);
  }
  else
    _phase(r, "write", 1.0);
  return res;
#endif
}

static int _rgb_restore(_rs_t *r)
{
  const double t0 = dtb__t();
  _phase(r, "load", 0.0);
  r->ctx = r->scale == 1 ? dt_restore_load_denoise(r->env)
         : r->scale == 2 ? dt_restore_load_upscale_x2(r->env)
                         : dt_restore_load_upscale_x4(r->env);
  r->t_load = dtb__t() - t0;
  if(!r->ctx)
  {
    _fail(r, "the %s model is not installed or could not be loaded", r->scale == 1 ? "denoise" : "upscale");
    return 1;
  }
  if(_cancelled()) return 1;
  _phase(r, "render", 0.0);
  dt_imageio_module_format_t fmt = { 0 };
  fmt.mime = _fmt_mime;
  fmt.levels = _fmt_levels;
  fmt.bpp = _fmt_bpp;
  fmt.write_image = (void *)_fmt_write;
  _fmt_params_t params = { 0 };
  params.rs = r;
  params.parent.max_width = r->input_max;
  params.parent.max_height = r->input_max;
  // the export reads the history from the library, as darktable-cli's does
  dt_dev_write_history(&dtb_S.dev);
  // desktop: linear Rec.2020 for the model, high quality, upscale allowed, full size, with Exif
  const gboolean failed = dt_imageio_export_with_flags(
      dtb_S.imgid, r->out, &fmt, (dt_imageio_module_data_t *)&params, FALSE, FALSE, TRUE, TRUE, FALSE, 1.0,
      FALSE, NULL, FALSE, FALSE, DT_COLORSPACE_LIN_REC2020, NULL, DT_INTENT_PERCEPTUAL, NULL, NULL, 0, 1, NULL, -1);
  if(failed && !_cancelled()) _fail(r, "the export for %s failed", r->task);
  return failed ? 1 : 0;
}

static int32_t _job_run(dt_job_t *job)
{
  _rs_t *r = dt_control_job_get_params(job);
  g_mutex_lock(&g_rs_lock);
  r->job = job;
  g_mutex_unlock(&g_rs_lock);
  // a cancel that came before the job existed
  if(_cancelled()) dt_control_job_cancel(job);
  else r->res = !strcmp(r->task, "rawdenoise") ? _raw_denoise(r) : _rgb_restore(r);
  g_mutex_lock(&g_rs_lock);
  r->job = NULL;  // the queue disposes of it after this returns
  g_mutex_unlock(&g_rs_lock);
  return 0;
}

/* a darktable job without darktable's control threads (see the top of this file) */
static dt_job_t *_make_job(void)
{
  dt_control_t *ctl = darktable.control;
  if(!ctl) return NULL;
  const gboolean running = dt_control_running();
  if(!running)
  {
    static gboolean mutex_ready = FALSE;
    if(!mutex_ready)
    {
      dt_pthread_mutex_init(&ctl->progress_system.mutex);
      mutex_ready = TRUE;
    }
    dt_atomic_set_int(&ctl->running, DT_CONTROL_STATE_RUNNING);
  }
  dt_job_t *job = dt_control_job_create(_job_run, "%s", "dtb neural restore");
  if(!running) dt_atomic_set_int(&ctl->running, DT_CONTROL_STATE_DISABLED);
  return job;
}

static int _opt_num(JsonObject *o, const char *k, double *v, const double lo, const double hi)
{
  if(!o || !json_object_has_member(o, k)) return DTB_OK;
  JsonNode *n = json_object_get_member(o, k);
  if(JSON_NODE_TYPE(n) != JSON_NODE_VALUE || json_node_get_value_type(n) == G_TYPE_STRING
     || json_node_get_value_type(n) == G_TYPE_BOOLEAN)
    return dtb__err(DTB_E_ARG, "option '%s' must be a number", k);
  *v = json_node_get_double(n);
  if(*v < lo || *v > hi) return dtb__err(DTB_E_RANGE, "option '%s' outside %g..%g", k, lo, hi);
  return DTB_OK;
}

int dtb_ai_restore(const char *task, const char *out_path, const char *options_json,
                   dtb_ai_progress_f progress, void *user, char **json)
{
  if(json) *json = NULL;
  NEED_SESSION();
  if(!task || (strcmp(task, "rawdenoise") && strcmp(task, "denoise") && strcmp(task, "upscale")))
    return dtb__err(DTB_E_ARG, "task must be rawdenoise, denoise or upscale");
  if(!out_path || !*out_path) return dtb__err(DTB_E_ARG, "no output path");
  const gboolean raw = !strcmp(task, "rawdenoise");

  JsonNode *root = NULL;
  JsonObject *o = NULL;
  if(options_json && *options_json)
  {
    root = dtb__json_parse(options_json);
    if(!root) return DTB_E_ARG;
    if(JSON_NODE_TYPE(root) != JSON_NODE_OBJECT)
    {
      json_node_unref(root);
      return dtb__err(DTB_E_ARG, "options must be a JSON object");
    }
    o = json_node_get_object(root);
    static const char *known[] = { "strength", "scale", "bit_depth", "compression", "profile",
                                   "preserve_wide_gamut", "input_max", NULL };
    GList *members = json_object_get_members(o);
    int err = DTB_OK;
    for(GList *k = members; k && !err; k = g_list_next(k))
    {
      gboolean ok = FALSE;
      for(int i = 0; known[i] && !ok; i++) ok = !strcmp(known[i], k->data);
      if(!ok) err = dtb__err(DTB_E_ARG, "unknown option '%s'", (char *)k->data);
    }
    g_list_free(members);
    if(err)
    {
      json_node_unref(root);
      return err;
    }
  }

  _rs_t r = { 0 };
  r.task = task;
  r.cb = progress;
  r.user = user;
  r.preserve_wide_gamut = TRUE;
  r.compression = 2;
  r.icc_type = DT_COLORSPACE_NONE;
  double strength = 100.0, scale = !strcmp(task, "upscale") ? 2 : 1, bpp = 16, input_max = 0;
  int err = _opt_num(o, "strength", &strength, 0, 100);
  if(!err) err = _opt_num(o, "scale", &scale, 1, 4);
  if(!err) err = _opt_num(o, "bit_depth", &bpp, 8, 32);
  if(!err) err = _opt_num(o, "input_max", &input_max, 0, 100000);
  if(!err && !strcmp(task, "upscale") && scale != 2 && scale != 4) err = dtb__err(DTB_E_ARG, "scale must be 2 or 4");
  if(!err && strcmp(task, "upscale") && o && json_object_has_member(o, "scale"))
    err = dtb__err(DTB_E_ARG, "scale is for upscale only");
  if(!err && bpp != 8 && bpp != 16 && bpp != 32) err = dtb__err(DTB_E_ARG, "bit_depth must be 8, 16 or 32");
  if(!err && o && json_object_has_member(o, "compression"))
  {
    const char *c = json_object_get_string_member(o, "compression");
    if(!g_strcmp0(c, "none")) r.compression = 0;
    else if(!g_strcmp0(c, "deflate")) r.compression = 1;
    else if(!g_strcmp0(c, "deflate_predictor")) r.compression = 2;
    else err = dtb__err(DTB_E_ARG, "compression must be none, deflate or deflate_predictor");
  }
  if(!err && o && json_object_has_member(o, "profile"))
  {
    const char *p = json_object_get_string_member(o, "profile");
    if(!g_strcmp0(p, "image")) r.icc_type = DT_COLORSPACE_NONE;
    else if(!g_strcmp0(p, "srgb")) r.icc_type = DT_COLORSPACE_SRGB;
    else if(!g_strcmp0(p, "adobergb")) r.icc_type = DT_COLORSPACE_ADOBERGB;
    else if(!g_strcmp0(p, "displayp3")) r.icc_type = DT_COLORSPACE_DISPLAY_P3;
    else if(!g_strcmp0(p, "linear_rec2020")) r.icc_type = DT_COLORSPACE_LIN_REC2020;
    else err = dtb__err(DTB_E_ARG, "profile must be image, srgb, adobergb, displayp3 or linear_rec2020");
  }
  if(!err && o && json_object_has_member(o, "preserve_wide_gamut"))
    r.preserve_wide_gamut = json_object_get_boolean_member(o, "preserve_wide_gamut");
  if(root) json_node_unref(root);
  if(err) return err;
  r.scale = (int)scale;
  r.bpp = (int)bpp;
  r.input_max = (int)input_max;
  // rawdenoise: desktop's slider is 0..100 and the pipeline takes 0..1
  r.strength = raw ? (float)(strength / 100.0) : (float)strength;

  // a temporary name next to out_path, keeping its extension last (as dtb_export_ex)
  gchar *dir = g_path_get_dirname(out_path), *base = g_path_get_basename(out_path);
  const char *dot = strrchr(base, '.');
  gchar *stem = g_strndup(base, dot ? (gsize)(dot - base) : strlen(base));
  gchar *tmpname = g_strdup_printf(".%s.dtb-part-%d%s", stem, (int)getpid(), dot ? dot : "");
  gchar *tmp = g_build_filename(dir, tmpname, NULL);
  g_free(dir); g_free(base); g_free(stem); g_free(tmpname);
  g_unlink(tmp);
  r.out = tmp;

  g_atomic_int_set(&g_rs_cancel, 0);
  r.env = dt_restore_env_init();
  if(!r.env)
  {
    g_free(tmp);
    return dtb__err(DTB_E_ENGINE, "darktable's AI environment could not start");
  }
  g_mutex_lock(&g_rs_lock);
  g_rs = &r;
  g_mutex_unlock(&g_rs_lock);
  gint stop = 0;
  GThread *ticker = progress ? g_thread_new("dtb-ai-progress", _ticker, &stop) : NULL;

  const double t0 = dtb__t();
  dt_job_t *job = _make_job();
  if(job)
  {
    dt_control_job_set_params(job, &r, NULL);
    dt_control_job_add_progress(job, "neural restore", FALSE);
    dt_control_add_job(DT_JOB_QUEUE_SYNCHRONOUS, job);  // runs here, then disposed
  }
  else
  {
    // darktable's control is not running: no progress or cancel inside the model
    r.res = raw ? _raw_denoise(&r) : _rgb_restore(&r);
  }
  const double t_all = dtb__t() - t0;

  g_atomic_int_set(&stop, 1);
  if(ticker) g_thread_join(ticker);
  g_mutex_lock(&g_rs_lock);
  g_rs = NULL;
  g_mutex_unlock(&g_rs_lock);
  if(r.ctx) dt_restore_unref(r.ctx);
  dt_restore_env_destroy(r.env);

  int ret = DTB_OK;
  if(_cancelled())
    ret = dtb__err(DTB_E_CANCELLED, "%s cancelled", task);
  else if(r.res != 0 || !g_file_test(tmp, G_FILE_TEST_IS_REGULAR))
    ret = dtb__err(r.error && strstr(r.error, "not installed") ? DTB_E_NOT_FOUND : DTB_E_ENGINE, "%s",
                   r.error ? r.error : "the restore failed");
  else if(g_rename(tmp, out_path) != 0)
    ret = dtb__err(DTB_E_IO, "cannot move the result to %s", out_path);
  if(ret != DTB_OK) g_unlink(tmp);
  g_atomic_int_set(&g_rs_cancel, 0);
  g_free(r.error);
  g_free(tmp);
  if(ret != DTB_OK) return ret;

  if(json)
  {
    JsonBuilder *b = json_builder_new();
    json_builder_begin_object(b);
    json_builder_set_member_name(b, "task");
    json_builder_add_string_value(b, task);
    json_builder_set_member_name(b, "out");
    json_builder_add_string_value(b, out_path);
    json_builder_set_member_name(b, "format");
    json_builder_add_string_value(b, raw ? "dng" : "tiff");
    if(r.sensor)
    {
      json_builder_set_member_name(b, "sensor");
      json_builder_add_string_value(b, r.sensor);
    }
    json_builder_set_member_name(b, "input_width");
    json_builder_add_int_value(b, r.in_w);
    json_builder_set_member_name(b, "input_height");
    json_builder_add_int_value(b, r.in_h);
    json_builder_set_member_name(b, "width");
    json_builder_add_int_value(b, r.out_w);
    json_builder_set_member_name(b, "height");
    json_builder_add_int_value(b, r.out_h);
    json_builder_set_member_name(b, "load_ms");
    json_builder_add_int_value(b, (gint64)r.t_load);
    json_builder_set_member_name(b, "run_ms");
    json_builder_add_int_value(b, (gint64)r.t_run);
    json_builder_set_member_name(b, "write_ms");
    json_builder_add_int_value(b, (gint64)r.t_write);
    json_builder_set_member_name(b, "total_ms");
    json_builder_add_int_value(b, (gint64)t_all);
    json_builder_set_member_name(b, "input_mpix");
    json_builder_add_double_value(b, (double)r.in_w * r.in_h / 1e6);
    json_builder_end_object(b);
    *json = dtb__json_finish(b);
  }
  return DTB_OK;
}

#endif
