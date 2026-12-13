// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Engine bridge: the lighttable's actions on photos that are not open
 * (brief X2): rotation as desktop's "rotate" buttons write it (a flip item in
 * the history, common/image.c dt_image_flip), desktop's "load sidecar file"
 * (common/history.c dt_history_load_and_apply), the monochrome flag
 * (common/image.c dt_image_set_monochrome_flag), the image information
 * fields darktable reads on import, and the metadata editor's preferences
 * (visible, private: data.meta_data). Every write goes through darktable's
 * own XMP writer, atomically (dtb__xmp_write_image); the RAW is only read.
 */
#include "dtb_internal.h"

#include "common/datetime.h"
#include "common/exif.h"
#include "common/history.h"
#include "common/image.h"
#include "common/image_cache.h"
#include "common/metadata.h"
#include "common/mipmap_cache.h"
#include "common/tags.h"
#include "imageio/imageio_common.h"

#include <math.h>
#include <string.h>

#define MONO_TAG "darktable|mode|monochrome"

/* ---------------------------------------------------------------- monochrome */

gboolean dtb__monochrome_get(const dt_imgid_t imgid)
{
  const dt_image_t *img = dt_image_cache_get(imgid, 'r');
  if(!img) return FALSE;
  const gboolean bw = dt_image_monochrome_flags(img) != 0;
  dt_image_cache_read_release(img);
  return bw;
}

/* as common/image.c _image_set_monochrome_flag, without the interface's undo:
 * only the user's flags (preview + workflow) change; a monochrome sensor stays */
void dtb__monochrome_set(const dt_imgid_t imgid, const gboolean monochrome)
{
  dt_image_t *img = dt_image_cache_get(imgid, 'w');
  if(!img) return;
  const int mask_bw = dt_image_monochrome_flags(img);
  gboolean changed = FALSE;
  if(!monochrome && (mask_bw & DT_IMAGE_MONOCHROME_PREVIEW))
  {
    img->flags &= ~(DT_IMAGE_MONOCHROME_PREVIEW | DT_IMAGE_MONOCHROME_WORKFLOW);
    changed = TRUE;
  }
  if(monochrome && (mask_bw == 0 || mask_bw == DT_IMAGE_MONOCHROME_PREVIEW))
  {
    img->flags |= DT_IMAGE_MONOCHROME_PREVIEW | DT_IMAGE_MONOCHROME_WORKFLOW;
    changed = TRUE;
  }
  const int mask = dt_image_monochrome_flags(img);
  dt_image_cache_write_release(img, DT_IMAGE_CACHE_RELAXED);
  if(changed)
  {
    dt_imageio_update_monochrome_workflow_tag(imgid, mask);
    dt_mipmap_cache_remove(imgid);
  }
}

/* Desktop keeps the user's monochrome flag in its library (images.flags) and
 * writes the darktable|mode|monochrome tag into the XMP; it does not read
 * the flag back from an XMP. The bridge's library lives only as long as the
 * process (the app opens it in memory), so after an XMP is read the flag
 * follows the tag: set when the tag is there and the image has no
 * monochrome flag, the user's flags cleared when the tag is gone. */
void dtb__monochrome_from_tag(const dt_imgid_t imgid)
{
  guint tagid = 0;
  const gboolean tagged = dt_tag_exists(MONO_TAG, &tagid) && dt_is_tag_attached(tagid, imgid);
  dt_image_t *img = dt_image_cache_get(imgid, 'w');
  if(!img) return;
  const int mask_bw = dt_image_monochrome_flags(img);
  gboolean changed = FALSE;
  if(tagged && mask_bw == 0)
  {
    img->flags |= DT_IMAGE_MONOCHROME_PREVIEW | DT_IMAGE_MONOCHROME_WORKFLOW;
    changed = TRUE;
  }
  else if(!tagged && (img->flags & DT_IMAGE_MONOCHROME_WORKFLOW) && (mask_bw & DT_IMAGE_MONOCHROME_PREVIEW))
  {
    img->flags &= ~(DT_IMAGE_MONOCHROME_PREVIEW | DT_IMAGE_MONOCHROME_WORKFLOW);
    changed = TRUE;
  }
  dt_image_cache_write_release(img, DT_IMAGE_CACHE_RELAXED);
  if(changed) dt_mipmap_cache_remove(imgid);
}

/* ---------------------------------------------------------------- shared steps */

/* refuse a target sidecar the version guard fails (PLAN.md 2.1, rule 4) */
static int _guard_target(const char *xmp_path)
{
  if(!xmp_path || !*xmp_path) return dtb__err(DTB_E_ARG, "no XMP path");
  if(g_file_test(xmp_path, G_FILE_TEST_EXISTS))
  {
    int n = 0;
    g_free(dtb__xmp_check(xmp_path, &n));
    if(n != 0) return dtb__err(DTB_E_READ_ONLY, "refusing to rewrite %s: it failed the version guard (%d)", xmp_path, n);
  }
  return DTB_OK;
}

/* the photo in the library with its sidecar's edit; refused while the open session holds it (desktop's
 * lighttable actions skip the image open in the darkroom, dt_image_flip) */
static int _load_closed(const char *raw_path, const char *xmp_path, dt_imgid_t *imgid)
{
  int r = _guard_target(xmp_path);
  if(r) return r;
  r = dtb__library_load(raw_path, xmp_path, imgid);
  if(r) return r;
  if(dtb_S.open && dtb_S.imgid == *imgid)
    return dtb__err(DTB_E_STATE, "%s is open in the darkroom: close it first", raw_path);
  return DTB_OK;
}

/* ---------------------------------------------------------------- rotation */

int dtb_image_flip(const char *raw_path, const char *xmp_path, int cw)
{
  NEED_INIT();
  if(cw < 0 || cw > 2) return dtb__err(DTB_E_ARG, "cw: 0 = 90 degrees counter-clockwise, 1 = clockwise, 2 = reset");
  dt_imgid_t imgid = NO_IMGID;
  const int r = _load_closed(raw_path, xmp_path, &imgid);
  if(r) return r;
  // the orientation arithmetic of common/image.c dt_image_flip (its undo record and darkroom check left out)
  dt_image_orientation_t orientation = dt_image_get_orientation(imgid);
  if(cw == 1)
  {
    if(orientation & ORIENTATION_SWAP_XY) orientation ^= ORIENTATION_FLIP_Y;
    else orientation ^= ORIENTATION_FLIP_X;
  }
  else
  {
    if(orientation & ORIENTATION_SWAP_XY) orientation ^= ORIENTATION_FLIP_X;
    else orientation ^= ORIENTATION_FLIP_Y;
  }
  orientation ^= ORIENTATION_SWAP_XY;
  if(cw == 2) orientation = ORIENTATION_NULL;
  // a flip history item, the history end after it, the change timestamp, as desktop
  dt_image_set_flip(imgid, orientation);
  return dtb__xmp_write_image(imgid, xmp_path);
}

/* ---------------------------------------------------------------- load sidecar file */

int dtb_sidecar_load(const char *raw_path, const char *xmp_path, const char *source_xmp)
{
  NEED_INIT();
  if(!source_xmp || !g_file_test(source_xmp, G_FILE_TEST_IS_REGULAR))
    return dtb__err(DTB_E_IO, "cannot read %s", source_xmp ? source_xmp : "(null)");
  {
    // a file with modules this engine does not know would lose them: refused, as such files are never rewritten
    int n = 0;
    g_free(dtb__xmp_check(source_xmp, &n));
    if(n < 0) return dtb__err(DTB_E_IO, "%s is not a darktable sidecar", source_xmp);
    if(n > 0) return dtb__err(DTB_E_READ_ONLY, "%s has %d modules or versions this darktable does not know", source_xmp, n);
  }
  dt_imgid_t imgid = NO_IMGID;
  const int r = _load_closed(raw_path, xmp_path, &imgid);
  if(r) return r;
  // common/history.c dt_history_load_and_apply(imgid, file, history_only = TRUE): the file's history replaces the
  // photo's; rating, labels, tags and metadata stay
  dt_image_t *img = dt_image_cache_get(imgid, 'w');
  if(!img) return dtb__err(DTB_E_ENGINE, "no image %d in the cache", imgid);
  const gboolean failed = dt_exif_xmp_read(img, source_xmp, TRUE);
  dt_image_cache_write_release(img, DT_IMAGE_CACHE_RELAXED);
  if(failed) return dtb__err(DTB_E_IO, "cannot load %s", source_xmp);
  dt_mipmap_cache_remove(imgid);
  dt_image_update_final_size(imgid);
  dt_image_cache_set_change_timestamp(imgid);
  return dtb__xmp_write_image(imgid, xmp_path);
}

/* ---------------------------------------------------------------- image information */

static void _add_text(JsonBuilder *b, const char *k, const char *v)
{
  json_builder_set_member_name(b, k);
  if(v && *v) json_builder_add_string_value(b, v);
  else json_builder_add_null_value(b);
}

static void _add_num(JsonBuilder *b, const char *k, const double v)
{
  json_builder_set_member_name(b, k);
  if(isfinite(v)) json_builder_add_double_value(b, v);
  else json_builder_add_null_value(b);
}

/* darktable's timestamps are microseconds after 0001-01-01 00:00 UTC (common/datetime.h); 0: never */
static void _add_time(JsonBuilder *b, const char *k, const GTimeSpan ts)
{
  json_builder_set_member_name(b, k);
  if(ts <= 0) { json_builder_add_null_value(b); return; }
  GDateTime *origin = g_date_time_new_utc(1, 1, 1, 0, 0, 0);
  GDateTime *t = g_date_time_add(origin, ts);
  gchar *s = t ? g_date_time_format(t, "%Y-%m-%dT%H:%M:%SZ") : NULL;
  if(s) json_builder_add_string_value(b, s);
  else json_builder_add_null_value(b);
  g_free(s);
  if(t) g_date_time_unref(t);
  g_date_time_unref(origin);
}

int dtb_image_details(const char *raw_path, const char *xmp_path, char **json)
{
  if(json) *json = NULL;
  NEED_INIT();
  if(!json) return dtb__err(DTB_E_ARG, "no result pointer");
  dt_imgid_t imgid = NO_IMGID;
  const int r = dtb__library_load(raw_path, xmp_path, &imgid);
  if(r) return r;
  const dt_image_t *img = dt_image_cache_get(imgid, 'r');
  if(!img) return dtb__err(DTB_E_ENGINE, "no image %d in the cache", imgid);
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  _add_num(b, "exposure_bias", img->exif_exposure_bias);
  _add_text(b, "exposure_program", img->exif_exposure_program);
  _add_text(b, "white_balance", img->exif_whitebalance);
  _add_text(b, "flash", img->exif_flash);
  _add_text(b, "metering_mode", img->exif_metering_mode);
  _add_num(b, "focus_distance", img->exif_focus_distance > 0.0f ? img->exif_focus_distance : NAN);
  _add_num(b, "crop_factor", img->exif_crop > 0.0f ? img->exif_crop : NAN);
  _add_num(b, "latitude", img->geoloc.latitude);
  _add_num(b, "longitude", img->geoloc.longitude);
  _add_num(b, "elevation", img->geoloc.elevation);
  _add_time(b, "import_timestamp", img->import_timestamp);
  _add_time(b, "change_timestamp", img->change_timestamp);
  _add_time(b, "export_timestamp", img->export_timestamp);
  _add_time(b, "print_timestamp", img->print_timestamp);
  json_builder_set_member_name(b, "monochrome");
  json_builder_add_boolean_value(b, dt_image_monochrome_flags(img) != 0);
  json_builder_set_member_name(b, "orientation");
  json_builder_add_int_value(b, (int)dt_image_orientation(img));
  dt_image_cache_read_release(img);
  json_builder_set_member_name(b, "flip");
  json_builder_add_int_value(b, (int)dt_image_get_orientation(imgid));
  json_builder_end_object(b);
  *json = dtb__json_finish(b);
  return DTB_OK;
}

/* ---------------------------------------------------------------- metadata editor preferences */

int dtb_metadata_fields(char **json)
{
  if(json) *json = NULL;
  NEED_INIT();
  if(!json) return dtb__err(DTB_E_ARG, "no result pointer");
  JsonBuilder *b = json_builder_new();
  json_builder_begin_array(b);
  dt_pthread_mutex_lock(&darktable.metadata_threadsafe);
  for(GList *iter = dt_metadata_get_list(); iter; iter = g_list_next(iter))
  {
    const dt_metadata_t *md = (dt_metadata_t *)iter->data;
    json_builder_begin_object(b);
    json_builder_set_member_name(b, "tagname");
    json_builder_add_string_value(b, md->tagname ? md->tagname : "");
    json_builder_set_member_name(b, "name");
    json_builder_add_string_value(b, md->name ? md->name : "");
    json_builder_set_member_name(b, "internal");
    json_builder_add_boolean_value(b, md->internal != 0);
    json_builder_set_member_name(b, "visible");
    json_builder_add_boolean_value(b, md->visible);
    json_builder_set_member_name(b, "private");
    json_builder_add_boolean_value(b, md->priv);
    json_builder_set_member_name(b, "display_order");
    json_builder_add_int_value(b, md->display_order);
    json_builder_end_object(b);
  }
  dt_pthread_mutex_unlock(&darktable.metadata_threadsafe);
  json_builder_end_array(b);
  *json = dtb__json_finish(b);
  return DTB_OK;
}

int dtb_metadata_field_set(const char *tagname, int visible, int priv)
{
  NEED_INIT();
  if(!tagname) return dtb__err(DTB_E_ARG, "no tag name");
  dt_pthread_mutex_lock(&darktable.metadata_threadsafe);
  dt_metadata_t *md = dt_metadata_get_metadata_by_tagname(tagname);
  int r = DTB_OK;
  if(!md) r = dtb__err(DTB_E_NOT_FOUND, "no metadata field %s", tagname);
  else if(md->internal) r = dtb__err(DTB_E_ARG, "%s is internal to darktable", tagname);
  else
  {
    // as the preferences dialog of libs/metadata.c: the database row, then the cached entry
    dt_metadata_update_metadata(&(dt_metadata_t){ .key = md->key, .name = md->name, .visible = visible != 0,
                                                  .priv = priv != 0, .display_order = md->display_order });
    md->visible = visible != 0;
    md->priv = priv != 0;
  }
  dt_pthread_mutex_unlock(&darktable.metadata_threadsafe);
  return r;
}
