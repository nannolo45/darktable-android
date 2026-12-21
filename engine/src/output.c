// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Engine bridge: output (Engine API v1, section 2.8): XMP sidecar and export.
 */
#include "dtb_internal.h"

#include "common/colorspaces.h"
#include "common/exif.h"
#include "common/styles.h"
#include "control/conf.h"
#include "imageio/imageio_common.h"
#include "imageio/imageio_module.h"

#include <glib/gstdio.h>
#include <string.h>
#include <unistd.h>

int dtb_xmp_write(const char *xmp_path)
{
  NEED_SESSION();
  if(!xmp_path || !*xmp_path) return dtb__err(DTB_E_ARG, "no path");
  if(dtb_S.read_only)
    return dtb__err(DTB_E_READ_ONLY, "session is read-only: its XMP failed the version guard");
  if(g_file_test(xmp_path, G_FILE_TEST_EXISTS))
  {
    int n = 0;
    g_free(dtb__xmp_check(xmp_path, &n));
    if(n != 0)
      return dtb__err(DTB_E_READ_ONLY, "refusing to overwrite %s: it failed the version guard (%d)",
                      xmp_path, n);
  }
  dt_dev_write_history(&dtb_S.dev);
  return dtb__xmp_write_image(dtb_S.imgid, xmp_path);
}

int dtb__xmp_write_image(const dt_imgid_t imgid, const char *xmp_path)
{
  // atomically: a temporary file in the same folder (same file system),
  // then a rename over the target
  gchar *dir = g_path_get_dirname(xmp_path);
  gchar *base = g_path_get_basename(xmp_path);
  gchar *tmpl = g_strdup_printf("%s/.%s.XXXXXX", dir, base);
  g_free(dir);
  g_free(base);
  const int fd = g_mkstemp(tmpl);
  if(fd < 0)
  {
    const int r = dtb__err(DTB_E_IO, "cannot create a temporary file next to %s", xmp_path);
    g_free(tmpl);
    return r;
  }
  close(fd);
  // force_write: no merge with whatever the file holds
  if(dt_exif_xmp_write(imgid, tmpl, TRUE))
  {
    g_unlink(tmpl);
    g_free(tmpl);
    return dtb__err(DTB_E_IO, "cannot write %s", xmp_path);
  }
  if(g_rename(tmpl, xmp_path) != 0)
  {
    g_unlink(tmpl);
    g_free(tmpl);
    return dtb__err(DTB_E_IO, "cannot rename the written XMP to %s", xmp_path);
  }
  g_free(tmpl);
  return DTB_OK;
}

/* ------------------------------------------------------------------ */
/* export                                                             */

/* darktable's format modules read their options from the configuration
 * (get_params() in imageio/format/<name>.c); the bridge sets the keys for one
 * export and puts the user's values back afterwards */
typedef struct _conf_saved_t
{
  gchar *key;
  gchar *value;  // NULL: the key did not exist
} _conf_saved_t;

static void _conf_set_int(GList **saved, const char *key, const int v)
{
  _conf_saved_t *s = g_new0(_conf_saved_t, 1);
  s->key = g_strdup(key);
  s->value = dt_conf_key_exists(key) ? dt_conf_get_string(key) : NULL;
  *saved = g_list_prepend(*saved, s);
  dt_conf_set_int(key, v);
}

/* a bool key: darktable reads "TRUE"/"FALSE" (dt_conf_get_bool), not numbers */
static void _conf_set_bool(GList **saved, const char *key, const gboolean v)
{
  _conf_saved_t *s = g_new0(_conf_saved_t, 1);
  s->key = g_strdup(key);
  s->value = dt_conf_key_exists(key) ? dt_conf_get_string(key) : NULL;
  *saved = g_list_prepend(*saved, s);
  dt_conf_set_bool(key, v);
}

static void _conf_restore(GList *saved)
{
  for(GList *l = saved; l; l = g_list_next(l))
  {
    _conf_saved_t *s = l->data;
    if(s->value)
      dt_conf_set_string(s->key, s->value);
    // a key that did not exist keeps the value just used: darktable's
    // configuration has no way to remove a key again
    g_free(s->key);
    g_free(s->value);
    g_free(s);
  }
  g_list_free(saved);
}

static gboolean _opt_bool(JsonObject *o, const char *k, const gboolean def, int *err)
{
  if(!o || !json_object_has_member(o, k)) return def;
  JsonNode *n = json_object_get_member(o, k);
  if(JSON_NODE_TYPE(n) != JSON_NODE_VALUE || json_node_get_value_type(n) != G_TYPE_BOOLEAN)
  {
    *err = dtb__err(DTB_E_TYPE, "export option %s must be true or false", k);
    return def;
  }
  return json_node_get_boolean(n);
}

static int _opt_int(JsonObject *o, const char *k, const int def, int *err)
{
  if(!o || !json_object_has_member(o, k)) return def;
  JsonNode *n = json_object_get_member(o, k);
  if(JSON_NODE_TYPE(n) != JSON_NODE_VALUE || json_node_get_value_type(n) != G_TYPE_INT64)
  {
    *err = dtb__err(DTB_E_TYPE, "export option %s must be an integer", k);
    return def;
  }
  return (int)json_node_get_int(n);
}

/* X1: a number (integer or not), e.g. the scale factor */
static double _opt_double(JsonObject *o, const char *k, const double def, int *err)
{
  if(!o || !json_object_has_member(o, k)) return def;
  JsonNode *n = json_object_get_member(o, k);
  if(JSON_NODE_TYPE(n) == JSON_NODE_VALUE && json_node_get_value_type(n) == G_TYPE_INT64)
    return (double)json_node_get_int(n);
  if(JSON_NODE_TYPE(n) != JSON_NODE_VALUE || json_node_get_value_type(n) != G_TYPE_DOUBLE)
  {
    *err = dtb__err(DTB_E_TYPE, "export option %s must be a number", k);
    return def;
  }
  return json_node_get_double(n);
}

static const char *_opt_str(JsonObject *o, const char *k, const char *def, int *err)
{
  if(!o || !json_object_has_member(o, k)) return def;
  JsonNode *n = json_object_get_member(o, k);
  if(JSON_NODE_TYPE(n) != JSON_NODE_VALUE || json_node_get_value_type(n) != G_TYPE_STRING)
  {
    *err = dtb__err(DTB_E_TYPE, "export option %s must be a string", k);
    return def;
  }
  return json_node_get_string(n);
}

/* ---------------------------------------------------------------------- */
/* P3g: export progress and cancel (engine-api.md section 6.10)           */
/*                                                                        */
/* darktable has no progress callback for one export: desktop's export    */
/* job only reports "image n of N" (control/jobs/control_jobs.c), and     */
/* dt_imageio_export_with_flags (imageio/imageio.c) keeps its pipe on its  */
/* own stack. Two places reach into it without changing upstream:          */
/* - every module's pixel code runs through process_plain, which times.c  */
/*   already wraps (see there); before each module it calls               */
/*   dtb__export_hook, which counts the modules of the export pipe and,   */
/*   after a cancel, asks that pipe to stop (dt_dev_pixelpipe_set_shutdown */
/*   with DT_DEV_PIXELPIPE_STOP_PIECE, the stopper a module uses itself,  */
/*   which _module_pipe_stop never ignores);                              */
/* - the format module's write_image, called by a copy of the format whose */
/*   write_image the bridge replaces: "writing" starts there, and a       */
/*   cancel that came after the last module writes nothing.               */
/* The file is written under a temporary name in the same folder and       */
/* renamed over path only on success, so a cancel or a failure never       */
/* leaves a partial file.                                                  */
/* ---------------------------------------------------------------------- */

typedef int (*_write_f)(dt_imageio_module_data_t *data, const char *filename, const void *in,
                        dt_colorspaces_color_profile_type_t over_type, const char *over_filename,
                        void *exif, int exif_len, dt_imgid_t imgid, int num, int total,
                        struct dt_dev_pixelpipe_t *pipe, const gboolean export_masks);

static gint g_ex_cancel = 0;
static struct
{
  gboolean active;
  dtb_export_progress_f cb;
  void *user;
  int step, module, modules;
  double fraction;
  const void *last;  // the module processing now (its tiles call process_plain again)
  _write_f write;    // the format's own write_image
} g_ex;

/* Share of the bar: preparing 0..PREP, the modules PREP..WRITE, writing WRITE..1. */
#define DTB_EX_PREP 0.05
#define DTB_EX_WRITE 0.90

static void _ex_emit(const int step, double fraction)
{
  if(fraction < g_ex.fraction) fraction = g_ex.fraction;  // never backwards
  if(fraction > 1.0) fraction = 1.0;
  g_ex.step = step;
  g_ex.fraction = fraction;
  if(g_ex.cb) g_ex.cb(step, g_ex.module, g_ex.modules, fraction, g_ex.user);
}

void dtb__export_hook(dt_iop_module_t *self, dt_dev_pixelpipe_iop_t *piece)
{
  if(!g_ex.active || !piece || !piece->pipe || !dt_pipe_is_export(piece->pipe)) return;
  if(self != g_ex.last && !g_atomic_int_get(&g_ex_cancel))  // not another tile of the same module
  {
    g_ex.last = self;
    if(!g_ex.modules)
    {
      int n = 0;
      for(GList *l = piece->pipe->nodes; l; l = g_list_next(l))
        if(((dt_dev_pixelpipe_iop_t *)l->data)->enabled) n++;
      g_ex.modules = MAX(n, 1);
    }
    if(g_ex.module < g_ex.modules) g_ex.module++;
    _ex_emit(DTB_EXPORT_PROCESSING,
             DTB_EX_PREP + (DTB_EX_WRITE - DTB_EX_PREP) * (g_ex.module - 1) / (double)g_ex.modules);
  }
  // a cancel (also one from the callback just now): CAS inside, effective only
  // while the pipe processes; the pipe stops after the module that runs now
  if(g_atomic_int_get(&g_ex_cancel)) dt_dev_pixelpipe_set_shutdown(piece->pipe, DT_DEV_PIXELPIPE_STOP_PIECE);
}

static int _ex_write(dt_imageio_module_data_t *data, const char *filename, const void *in,
                     dt_colorspaces_color_profile_type_t over_type, const char *over_filename, void *exif,
                     int exif_len, dt_imgid_t imgid, int num, int total, struct dt_dev_pixelpipe_t *pipe,
                     const gboolean export_masks)
{
  if(g_atomic_int_get(&g_ex_cancel)) return 1;  // nothing written
  if(g_ex.modules) g_ex.module = g_ex.modules;
  _ex_emit(DTB_EXPORT_WRITING, DTB_EX_WRITE);
  return g_ex.write(data, filename, in, over_type, over_filename, exif, exif_len, imgid, num, total, pipe,
                    export_masks);
}

void dtb_export_cancel(void)
{
  g_atomic_int_set(&g_ex_cancel, 1);
}

int dtb_export(const char *path, const char *options_json)
{
  return dtb_export_ex(path, options_json, NULL, NULL);
}

int dtb_export_ex(const char *path, const char *options_json, dtb_export_progress_f progress, void *user)
{
  NEED_SESSION();
  if(!path || !*path) return dtb__err(DTB_E_ARG, "no path");
  JsonNode *root = NULL;
  JsonObject *o = NULL;
  if(options_json && *options_json)
  {
    root = dtb__json_parse(options_json);
    if(!root) return DTB_E_ARG;
    if(JSON_NODE_TYPE(root) != JSON_NODE_OBJECT)
    {
      json_node_unref(root);
      return dtb__err(DTB_E_ARG, "export options must be a JSON object");
    }
    o = json_node_get_object(root);
    static const char *known[] = { "format", "quality", "bit_depth", "max_width", "max_height",
                                   "upscale", "high_quality", "profile",
                                   // X1 (export parity)
                                   "scale", "dpi", "intent", "style", "style_append", "metadata_flags",
                                   "jpeg_subsample", "png_compression", "tiff_compression",
                                   "tiff_compression_level", "tiff_grayscale", "webp_lossless", "webp_hint",
                                   // formats built in since darktable 5.8.0 (PR 149)
                                   "tiff_float", "avif_lossless", "jxl_effort", "jxl_float", "exr_compression",
                                   // 5.8 parity: desktop's calculated metadata formulas
                                   "metadata_list",
                                   NULL };
    GList *members = json_object_get_members(o);
    for(GList *k = members; k; k = g_list_next(k))
    {
      gboolean ok = FALSE;
      for(int i = 0; known[i] && !ok; i++) ok = !strcmp(known[i], k->data);
      if(!ok)
      {
        const int r = dtb__err(DTB_E_ARG, "unknown export option '%s'", (char *)k->data);
        g_list_free(members);
        json_node_unref(root);
        return r;
      }
    }
    g_list_free(members);
  }

  int err = DTB_OK;
  const char *fmt = _opt_str(o, "format", "jpeg", &err);
  const int quality = _opt_int(o, "quality", 95, &err);
  const int bpp = _opt_int(o, "bit_depth", 8, &err);
  const int max_w = _opt_int(o, "max_width", 0, &err);
  const int max_h = _opt_int(o, "max_height", 0, &err);
  const gboolean upscale = _opt_bool(o, "upscale", FALSE, &err);
  const gboolean hq = _opt_bool(o, "high_quality", TRUE, &err);
  const char *profile = _opt_str(o, "profile", "image", &err);
  // X1: the rest of desktop's export module (libs/export.c, imageio/format/<name>.c); -1 = not given
  const gboolean is_scaling = o && json_object_has_member(o, "scale");
  const double scale = _opt_double(o, "scale", 1.0, &err);
  const int dpi = _opt_int(o, "dpi", -1, &err);
  const char *intent_s = _opt_str(o, "intent", "image", &err);
  const char *style = _opt_str(o, "style", "", &err);
  const gboolean style_append = _opt_bool(o, "style_append", FALSE, &err);
  const int meta_flags = _opt_int(o, "metadata_flags", -1, &err);
  const int jpeg_sub = _opt_int(o, "jpeg_subsample", -1, &err);
  const int png_comp = _opt_int(o, "png_compression", -1, &err);
  const int tiff_comp = _opt_int(o, "tiff_compression", -1, &err);
  const int tiff_level = _opt_int(o, "tiff_compression_level", -1, &err);
  const int tiff_gray = o && json_object_has_member(o, "tiff_grayscale") ? _opt_bool(o, "tiff_grayscale", FALSE, &err) : -1;
  const int webp_lossless = o && json_object_has_member(o, "webp_lossless") ? _opt_bool(o, "webp_lossless", FALSE, &err) : -1;
  const int webp_hint = _opt_int(o, "webp_hint", -1, &err);
  const int tiff_float = o && json_object_has_member(o, "tiff_float") ? _opt_bool(o, "tiff_float", FALSE, &err) : -1;
  const int avif_lossless = o && json_object_has_member(o, "avif_lossless") ? _opt_bool(o, "avif_lossless", FALSE, &err) : -1;
  const int jxl_effort = _opt_int(o, "jxl_effort", -1, &err);
  const int jxl_float = o && json_object_has_member(o, "jxl_float") ? _opt_bool(o, "jxl_float", FALSE, &err) : -1;
  const int exr_comp = _opt_int(o, "exr_compression", -1, &err);
  if(!err && (max_w < 0 || max_h < 0)) err = dtb__err(DTB_E_RANGE, "max_width and max_height must be >= 0");
  if(!err && is_scaling && !(scale > 0.0 && scale <= 100.0)) err = dtb__err(DTB_E_RANGE, "scale %g outside (0, 100]", scale);
  if(!err && dpi != -1 && (dpi < 1 || dpi > 9600)) err = dtb__err(DTB_E_RANGE, "dpi %d outside 1..9600", dpi);
  if(!err && jpeg_sub != -1 && (jpeg_sub < 0 || jpeg_sub > 4)) err = dtb__err(DTB_E_RANGE, "jpeg_subsample %d outside 0..4", jpeg_sub);
  if(!err && png_comp != -1 && (png_comp < 0 || png_comp > 9)) err = dtb__err(DTB_E_RANGE, "png_compression %d outside 0..9", png_comp);
  if(!err && tiff_comp != -1 && (tiff_comp < 0 || tiff_comp > 2)) err = dtb__err(DTB_E_RANGE, "tiff_compression %d outside 0..2", tiff_comp);
  if(!err && tiff_level != -1 && (tiff_level < 1 || tiff_level > 9)) err = dtb__err(DTB_E_RANGE, "tiff_compression_level %d outside 1..9", tiff_level);
  if(!err && webp_hint != -1 && (webp_hint < 0 || webp_hint > 3)) err = dtb__err(DTB_E_RANGE, "webp_hint %d outside 0..3", webp_hint);
  if(!err && jxl_effort != -1 && (jxl_effort < 1 || jxl_effort > 9)) err = dtb__err(DTB_E_RANGE, "jxl_effort %d outside 1..9", jxl_effort);
  if(!err && exr_comp != -1 && (exr_comp < 0 || exr_comp > 9)) err = dtb__err(DTB_E_RANGE, "exr_compression %d outside 0..9", exr_comp);
  if(!err && meta_flags != -1 && meta_flags < 0) err = dtb__err(DTB_E_RANGE, "metadata_flags must be >= 0");
  if(!err && style[0] && strlen(style) >= sizeof(((dt_imageio_module_data_t *)0)->style))
    err = dtb__err(DTB_E_RANGE, "style name too long");
  if(!err && style[0] && !dt_styles_exists(style)) err = dtb__err(DTB_E_ARG, "no style named '%s'", style);
  // 5.8 parity: desktop's "calculated metadata" list (libs/export_metadata.c): [[tag, formula], ...], handed
  // to dt_imageio_export as dt_export_metadata_t.list (tag, formula, tag, formula, ...); common/exif.cc
  // dt_exif_xmp_attach_export expands each formula, "" removes the tag, "=" keeps an EXIF tag without EXIF data
  GList *meta_list = NULL;
  if(!err && o && json_object_has_member(o, "metadata_list"))
  {
    JsonNode *n = json_object_get_member(o, "metadata_list");
    if(JSON_NODE_TYPE(n) != JSON_NODE_ARRAY) err = dtb__err(DTB_E_TYPE, "metadata_list must be an array");
    else
    {
      JsonArray *a = json_node_get_array(n);
      for(guint i = 0; !err && i < json_array_get_length(a); i++)
      {
        JsonNode *e = json_array_get_element(a, i);
        JsonArray *pair = JSON_NODE_TYPE(e) == JSON_NODE_ARRAY ? json_node_get_array(e) : NULL;
        JsonNode *t = pair && json_array_get_length(pair) == 2 ? json_array_get_element(pair, 0) : NULL;
        JsonNode *f = t ? json_array_get_element(pair, 1) : NULL;
        if(!t || JSON_NODE_TYPE(t) != JSON_NODE_VALUE || json_node_get_value_type(t) != G_TYPE_STRING
           || JSON_NODE_TYPE(f) != JSON_NODE_VALUE || json_node_get_value_type(f) != G_TYPE_STRING)
          err = dtb__err(DTB_E_TYPE, "metadata_list entry %u must be [tag, formula] strings", i);
        else
        {
          const char *tag = json_node_get_string(t);
          if(!g_str_has_prefix(tag, "Xmp.") && !g_str_has_prefix(tag, "Iptc.") && !g_str_has_prefix(tag, "Exif."))
            err = dtb__err(DTB_E_ARG, "metadata_list: '%s' is not an Xmp., Iptc. or Exif. tag", tag);
          else
          {
            meta_list = g_list_append(meta_list, g_strdup(tag));
            meta_list = g_list_append(meta_list, g_strdup(json_node_get_string(f)));
          }
        }
      }
    }
  }
  dt_iop_color_intent_t intent = DT_INTENT_LAST;  // the history's own intent (desktop's "image settings")
  if(!err)
  {
    if(!strcmp(intent_s, "image")) intent = DT_INTENT_LAST;
    else if(!strcmp(intent_s, "perceptual")) intent = DT_INTENT_PERCEPTUAL;
    else if(!strcmp(intent_s, "relative")) intent = DT_INTENT_RELATIVE_COLORIMETRIC;
    else if(!strcmp(intent_s, "saturation")) intent = DT_INTENT_SATURATION;
    else if(!strcmp(intent_s, "absolute")) intent = DT_INTENT_ABSOLUTE_COLORIMETRIC;
    else err = dtb__err(DTB_E_ARG, "unknown intent '%s'", intent_s);
  }

  // the format module and what it accepts (imageio/format/<name>.c)
  const char *fmt_name = NULL;
  int bpp_ok = 0;
  gboolean has_quality = FALSE;
  if(!err)
  {
    if(!strcmp(fmt, "jpeg")) { fmt_name = "jpeg"; bpp_ok = bpp == 8; has_quality = TRUE; }
    else if(!strcmp(fmt, "png")) { fmt_name = "png"; bpp_ok = bpp == 8 || bpp == 16; }
    else if(!strcmp(fmt, "tiff")) { fmt_name = "tiff"; bpp_ok = bpp == 8 || bpp == 16 || bpp == 32; }
    else if(!strcmp(fmt, "webp")) { fmt_name = "webp"; bpp_ok = bpp == 8; has_quality = TRUE; }
    // imageio/format/avif.c, jxl.c, exr.cc, j2k.c (j2k always writes 12 bits: bit_depth 8 stands for "fixed")
    else if(!strcmp(fmt, "avif")) { fmt_name = "avif"; bpp_ok = bpp == 8 || bpp == 10 || bpp == 12; has_quality = TRUE; }
    else if(!strcmp(fmt, "jxl")) { fmt_name = "jxl"; bpp_ok = bpp == 8 || bpp == 10 || bpp == 12 || bpp == 16 || bpp == 32; has_quality = TRUE; }
    else if(!strcmp(fmt, "exr")) { fmt_name = "exr"; bpp_ok = bpp == 16 || bpp == 32; }
    else if(!strcmp(fmt, "j2k")) { fmt_name = "j2k"; bpp_ok = bpp == 8; has_quality = TRUE; }
    else err = dtb__err(DTB_E_ARG, "unknown export format '%s'", fmt);
  }
  if(!err && !bpp_ok) err = dtb__err(DTB_E_ARG, "%s cannot be written with %d bits", fmt, bpp);
  if(!err && has_quality && (quality < 1 || quality > 100))
    err = dtb__err(DTB_E_RANGE, "quality %d outside 1..100", quality);

  dt_colorspaces_color_profile_type_t icc = DT_COLORSPACE_NONE;
  if(!err)
  {
    if(!strcmp(profile, "image")) icc = DT_COLORSPACE_NONE;  // the history's output profile
    else if(!strcmp(profile, "srgb")) icc = DT_COLORSPACE_SRGB;
    else if(!strcmp(profile, "adobergb")) icc = DT_COLORSPACE_ADOBERGB;
    else if(!strcmp(profile, "displayp3")) icc = DT_COLORSPACE_DISPLAY_P3;
    // X1: the rest of desktop's built-in export profiles (common/colorspaces.c, out_pos > -1); BRG is for testing only
    else if(!strcmp(profile, "linrec709")) icc = DT_COLORSPACE_LIN_REC709;
    else if(!strcmp(profile, "rec709")) icc = DT_COLORSPACE_REC709;
    else if(!strcmp(profile, "linrec2020")) icc = DT_COLORSPACE_LIN_REC2020;
    else if(!strcmp(profile, "pqrec2020")) icc = DT_COLORSPACE_PQ_REC2020;
    else if(!strcmp(profile, "hlgrec2020")) icc = DT_COLORSPACE_HLG_REC2020;
    else if(!strcmp(profile, "pqp3")) icc = DT_COLORSPACE_PQ_P3;
    else if(!strcmp(profile, "hlgp3")) icc = DT_COLORSPACE_HLG_P3;
    else if(!strcmp(profile, "linprophoto")) icc = DT_COLORSPACE_PROPHOTO_RGB;
    else err = dtb__err(DTB_E_ARG, "unknown profile '%s'", profile);
  }
  dt_imageio_module_format_t *format = err ? NULL : dt_imageio_get_format_by_name(fmt_name);
  if(!err && !format)
    err = dtb__err(DTB_E_ARG, "the %s format is not built into this engine", fmt_name);
  if(err)
  {
    g_list_free_full(meta_list, g_free);
    if(root) json_node_unref(root);
    return err;
  }

  // the strings of the options belong to root, which goes before the export
  gchar *style_copy = g_strdup(style);
  GList *saved = NULL;
  if(!strcmp(fmt_name, "jpeg"))
  {
    _conf_set_int(&saved, "plugins/imageio/format/jpeg/quality", quality);
    // read by write_image itself (jpeg.c), so it stays set until the export is done; 0 = auto
    _conf_set_int(&saved, "plugins/imageio/format/jpeg/subsample", jpeg_sub != -1 ? jpeg_sub : 0);
  }
  else if(!strcmp(fmt_name, "webp"))
  {
    _conf_set_int(&saved, "plugins/imageio/format/webp/quality", quality);
    _conf_set_int(&saved, "plugins/imageio/format/webp/comp_type", webp_lossless == 1 ? 1 : 0);
    _conf_set_int(&saved, "plugins/imageio/format/webp/hint", webp_hint != -1 ? webp_hint : 0);
  }
  else if(!strcmp(fmt_name, "png"))
  {
    _conf_set_int(&saved, "plugins/imageio/format/png/bpp", bpp);
    _conf_set_int(&saved, "plugins/imageio/format/png/compression", png_comp != -1 ? png_comp : 5);
  }
  else if(!strcmp(fmt_name, "tiff"))
  {
    _conf_set_int(&saved, "plugins/imageio/format/tiff/bpp", bpp);
    // darktableconfig.xml.in defaults: deflate with predictor, level 6, B&W as grayscale off
    _conf_set_int(&saved, "plugins/imageio/format/tiff/compress", tiff_comp != -1 ? tiff_comp : 2);
    _conf_set_int(&saved, "plugins/imageio/format/tiff/compresslevel", tiff_level != -1 ? tiff_level : 6);
    _conf_set_bool(&saved, "plugins/imageio/format/tiff/shortfile", tiff_gray == 1);
  }
  else if(!strcmp(fmt_name, "avif"))
  {
    _conf_set_int(&saved, "plugins/imageio/format/avif/bpp", bpp);
    // darktableconfig.xml.in: lossy (compression_type 1); get_params forces quality 100 when lossless
    _conf_set_int(&saved, "plugins/imageio/format/avif/compression_type", avif_lossless == 1 ? 0 : 1);
    _conf_set_int(&saved, "plugins/imageio/format/avif/quality", quality);
  }
  else if(!strcmp(fmt_name, "jxl"))
  {
    _conf_set_int(&saved, "plugins/imageio/format/jxl/bpp", bpp);
    _conf_set_int(&saved, "plugins/imageio/format/jxl/quality", quality);
    _conf_set_int(&saved, "plugins/imageio/format/jxl/effort", jxl_effort != -1 ? jxl_effort : 7);
    // 16-bit samples as half floats (desktop shows the choice for 16 bit only; 32 bit is always float)
    _conf_set_bool(&saved, "plugins/imageio/format/jxl/pixel_type", bpp == 16 && jxl_float == 1);
  }
  else if(!strcmp(fmt_name, "exr"))
  {
    _conf_set_int(&saved, "plugins/imageio/format/exr/bpp", bpp);
    _conf_set_int(&saved, "plugins/imageio/format/exr/compression", exr_comp != -1 ? exr_comp : 4);  // PIZ
  }
  else if(!strcmp(fmt_name, "j2k"))
    _conf_set_int(&saved, "plugins/imageio/format/j2k/quality", quality);
  if(!strcmp(fmt_name, "tiff"))
    _conf_set_bool(&saved, "plugins/imageio/format/tiff/pixelformat", bpp == 16 && tiff_float == 1);  // half float
  // desktop's "set size: in cm / in inch" sets the file's resolution to its dpi (libs/export.c); the
  // jpeg and tiff writers read it while writing
  if(dpi != -1) _conf_set_int(&saved, "metadata/resolution", dpi);
  dt_imageio_module_data_t *fdata = format->get_params(format);
  if(root) json_node_unref(root);
  if(!fdata)
  {
    _conf_restore(saved);
    g_free(style_copy);
    g_list_free_full(meta_list, g_free);
    return dtb__err(DTB_E_ENGINE, "%s get_params failed", fmt_name);
  }
  fdata->max_width = max_w;
  fdata->max_height = max_h;
  g_strlcpy(fdata->style, style_copy, sizeof(fdata->style));
  fdata->style_append = style_append;

  // the export reads the history from the library, as darktable-cli's does
  dt_dev_write_history(&dtb_S.dev);
  g_free(style_copy);
  dt_export_metadata_t metadata = { .flags = meta_flags != -1 ? (uint32_t)meta_flags
                                                              : dt_lib_export_metadata_default_flags(),
                                    .list = meta_list };
  // a temporary name next to path, keeping its extension last
  gchar *dir = g_path_get_dirname(path), *base = g_path_get_basename(path);
  const char *dot = strrchr(base, '.');
  gchar *stem = g_strndup(base, dot ? (gsize)(dot - base) : strlen(base));
  gchar *tmpname = g_strdup_printf(".%s.dtb-part-%d%s", stem, (int)getpid(), dot ? dot : "");
  gchar *tmp = g_build_filename(dir, tmpname, NULL);
  g_free(dir); g_free(base); g_free(stem); g_free(tmpname);
  g_unlink(tmp);

  dt_imageio_module_format_t wrapped = *format;  // the same format; only write_image passes the bridge
  memset(&g_ex, 0, sizeof(g_ex));
  g_ex.active = TRUE;
  g_ex.cb = progress;
  g_ex.user = user;
  g_ex.write = (_write_f)format->write_image;
  wrapped.write_image = (void *)_ex_write;
  g_atomic_int_set(&g_ex_cancel, 0);  // a cancel concerns an export in flight only
  _ex_emit(DTB_EXPORT_PREPARING, 0.0);
  dtb__speed_render_begin();  // brief P4b: exports count as renders (GPU, fallback)
  const gboolean failed = dt_imageio_export(dtb_S.imgid, tmp, &wrapped, fdata,
                                            hq, upscale, is_scaling, is_scaling ? scale : 1.0, TRUE, FALSE,
                                            icc, NULL, intent,
                                            NULL, NULL, 1, 1, &metadata);
  dtb__speed_render_end();
  format->free_params(format, fdata);
  g_list_free_full(meta_list, g_free);
  _conf_restore(saved);  // after the export: some writers read their keys while writing
  const gboolean cancelled = g_atomic_int_get(&g_ex_cancel) != 0;
  g_ex.active = FALSE;
  g_atomic_int_set(&g_ex_cancel, 0);
  int r = DTB_OK;
  if(cancelled)
    r = dtb__err(DTB_E_CANCELLED, "export cancelled");
  else if(failed)
    r = dtb__err(DTB_E_IO, "export to %s failed", path);
  else if(g_rename(tmp, path) != 0)
    r = dtb__err(DTB_E_IO, "export: cannot move the file to %s", path);
  if(r != DTB_OK) g_unlink(tmp);
  else
  {
    if(g_ex.modules) g_ex.module = g_ex.modules;
    _ex_emit(DTB_EXPORT_DONE, 1.0);
  }
  g_ex.cb = NULL;
  g_ex.user = NULL;
  g_free(tmp);
  return r;
}
