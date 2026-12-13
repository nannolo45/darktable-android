// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Engine bridge: image metadata without a session (brief P8a, Engine API
 * section 12): rating, colour labels, tags and the metadata editor's fields
 * set and read through darktable's own library and XMP writer, without the
 * pixelpipe. The lighttable uses it; the RAW is only ever read.
 */
#include "dtb_internal.h"

#include "common/colorlabels.h"
#include "common/datetime.h"
#include "common/exif.h"
#include "common/film.h"
#include "common/image.h"
#include "common/image_cache.h"
#include "common/metadata.h"
#include "common/ratings.h"
#include "common/tags.h"
#include "views/view.h"

#include <math.h>
#include <string.h>

/* the metadata editor's fields (data.meta_data, common/database.c); brief X2
 * added version name and preserved filename (desktop's editor shows them;
 * image id is internal and not editable) */
static const struct { const char *json, *key; } _fields[] = {
  { "title", "Xmp.dc.title" },         { "description", "Xmp.dc.description" },
  { "creator", "Xmp.dc.creator" },     { "publisher", "Xmp.dc.publisher" },
  { "rights", "Xmp.dc.rights" },       { "notes", "Xmp.acdsee.notes" },
  { "version_name", "Xmp.darktable.version_name" },
  { "preserved_filename", "Xmp.xmpMM.PreservedFileName" },
};

/* the library's image for raw_path, imported when new (as dtb_open does) */
static dt_imgid_t _image_of(const char *raw_path)
{
  gchar *dir = g_path_get_dirname(raw_path);
  dt_film_t film;
  dt_film_init(&film);
  const dt_filmid_t filmid = dt_film_new(&film, dir);
  dt_film_cleanup(&film);
  g_free(dir);
  if(!dt_is_valid_filmid(filmid)) return NO_IMGID;
  gchar *base = g_path_get_basename(raw_path);
  dt_imgid_t imgid = dtb__image_id(filmid, base);
  g_free(base);
  if(!dt_is_valid_imgid(imgid)) imgid = dt_image_import(filmid, raw_path, TRUE, FALSE);
  return imgid;
}

/* the open session's image when it is this one: its history is the truth, not the file's */
static gboolean _is_session_image(const dt_imgid_t imgid)
{
  return dtb_S.open && dtb_S.imgid == imgid;
}

/* raw_path's image in the library, holding xmp_path's edit and metadata (or the default edit without a file) */
static int _load(const char *raw_path, const char *xmp_path, dt_imgid_t *out)
{
  if(!raw_path || !g_file_test(raw_path, G_FILE_TEST_IS_REGULAR))
    return dtb__err(DTB_E_IO, "cannot read %s", raw_path ? raw_path : "(null)");
  if(!xmp_path || !*xmp_path) return dtb__err(DTB_E_ARG, "no XMP path");
  const dt_imgid_t imgid = _image_of(raw_path);
  if(!dt_is_valid_imgid(imgid))
    return dtb__err(DTB_E_IO, "cannot import %s: darktable does not recognise it as a picture", raw_path);
  if(_is_session_image(imgid))
  {
    if(dtb_S.read_only) return dtb__err(DTB_E_READ_ONLY, "the open session is read-only");
    dt_dev_write_history(&dtb_S.dev);
  }
  else if(g_file_test(xmp_path, G_FILE_TEST_IS_REGULAR))
  {
    dt_image_t *img = dt_image_cache_get(imgid, 'w');
    const gboolean failed = dt_exif_xmp_read(img, xmp_path, FALSE);
    dt_image_cache_write_release(img, DT_IMAGE_CACHE_RELAXED);
    if(failed) return dtb__err(DTB_E_IO, "cannot load XMP %s", xmp_path);
    dtb__monochrome_from_tag(imgid);
  }
  else
    dtb__reset_to_default_edit(imgid);
  *out = imgid;
  return DTB_OK;
}

/* brief P10b: _load for the AI jobs (p10b_ai.c) */
int dtb__library_load(const char *raw_path, const char *xmp_path, dt_imgid_t *out)
{
  return _load(raw_path, xmp_path, out);
}

static void _set_rating(const dt_imgid_t imgid, const int rating)
{
  // as common/ratings.c _ratings_apply_to_image, without the interface's signal and undo
  dt_image_t *image = dt_image_cache_get(imgid, 'w');
  if(!image) return;
  if(rating < 0)
    image->flags |= DT_IMAGE_REJECTED;
  else
    image->flags = (image->flags & ~(DT_IMAGE_REJECTED | DT_VIEW_RATINGS_MASK)) | (DT_VIEW_RATINGS_MASK & rating);
  dt_image_cache_write_release(image, DT_IMAGE_CACHE_RELAXED);
}

/* the user's tags of imgid (darktable's own "darktable|…" left out), as names */
static GList *_user_tags(const dt_imgid_t imgid)
{
  GList *tags = NULL, *out = NULL;
  dt_tag_get_attached(imgid, &tags, TRUE);
  for(GList *t = tags; t; t = g_list_next(t))
  {
    const dt_tag_t *tag = (dt_tag_t *)t->data;
    if(tag->tag && !g_str_has_prefix(tag->tag, "darktable|")) out = g_list_append(out, g_strdup(tag->tag));
  }
  dt_tag_free_result(&tags);
  return out;
}

static int _set_tags(const dt_imgid_t imgid, JsonArray *a)
{
  // replace the user's tags with the given ones (hierarchical names a|b|c)
  GList *now = _user_tags(imgid);
  dtb__tlog("metadata_set.tags_listed", dtb__t());
  for(GList *t = now; t; t = g_list_next(t))
  {
    guint tagid = 0;
    if(dt_tag_exists((const char *)t->data, &tagid)) dt_tag_detach(tagid, imgid, FALSE, FALSE);
    dtb__tlog("metadata_set.tag_detached", dtb__t());
  }
  g_list_free_full(now, g_free);
  const guint n = json_array_get_length(a);
  for(guint i = 0; i < n; i++)
  {
    JsonNode *e = json_array_get_element(a, i);
    if(!JSON_NODE_HOLDS_VALUE(e) || json_node_get_value_type(e) != G_TYPE_STRING)
      return dtb__err(DTB_E_ARG, "tags: every entry must be a string");
    const char *name = json_node_get_string(e);
    if(!name || !*name || g_str_has_prefix(name, "darktable|") || !strcmp(name, "darktable"))
      return dtb__err(DTB_E_ARG, "tags: \"%s\" cannot be attached", name ? name : "");
    guint tagid = 0;
    if(!dt_tag_new(name, &tagid)) return dtb__err(DTB_E_ENGINE, "cannot create the tag %s", name);
    dt_tag_attach(tagid, imgid, FALSE, FALSE);
  }
  return DTB_OK;
}

int dtb_metadata_set(const char *raw_path, const char *xmp_path, const char *values_json)
{
  NEED_INIT();
  JsonNode *root = dtb__json_parse(values_json);
  if(!root) return DTB_E_ARG;
  JsonObject *o = JSON_NODE_HOLDS_OBJECT(root) ? json_node_get_object(root) : NULL;
  int r = DTB_OK;
  if(!o) { r = dtb__err(DTB_E_ARG, "values must be a JSON object"); goto done; }

  // check every value before anything changes
  int rating = 0, labels = 0;
  const gboolean has_rating = json_object_has_member(o, "rating");
  if(has_rating)
  {
    JsonNode *n = json_object_get_member(o, "rating");
    if(!JSON_NODE_HOLDS_VALUE(n) || json_node_get_value_type(n) != G_TYPE_INT64
       || json_node_get_int(n) < -1 || json_node_get_int(n) > 5)
    { r = dtb__err(DTB_E_ARG, "rating must be -1 (rejected) .. 5"); goto done; }
    rating = (int)json_node_get_int(n);
  }
  const gboolean has_labels = json_object_has_member(o, "color_labels");
  if(has_labels)
  {
    JsonNode *n = json_object_get_member(o, "color_labels");
    if(!JSON_NODE_HOLDS_ARRAY(n)) { r = dtb__err(DTB_E_ARG, "color_labels must be an array"); goto done; }
    JsonArray *a = json_node_get_array(n);
    for(guint i = 0; i < json_array_get_length(a); i++)
    {
      JsonNode *e = json_array_get_element(a, i);
      if(!JSON_NODE_HOLDS_VALUE(e) || json_node_get_value_type(e) != G_TYPE_INT64
         || json_node_get_int(e) < 0 || json_node_get_int(e) > 4)
      { r = dtb__err(DTB_E_ARG, "color_labels: 0 red, 1 yellow, 2 green, 3 blue, 4 purple"); goto done; }
      labels |= 1 << json_node_get_int(e);
    }
  }
  const gboolean has_tags = json_object_has_member(o, "tags");
  if(has_tags && !JSON_NODE_HOLDS_ARRAY(json_object_get_member(o, "tags")))
  { r = dtb__err(DTB_E_ARG, "tags must be an array of names"); goto done; }
  for(size_t i = 0; i < G_N_ELEMENTS(_fields); i++)
  {
    if(!json_object_has_member(o, _fields[i].json)) continue;
    JsonNode *n = json_object_get_member(o, _fields[i].json);
    if(!JSON_NODE_HOLDS_NULL(n) && !(JSON_NODE_HOLDS_VALUE(n) && json_node_get_value_type(n) == G_TYPE_STRING))
    { r = dtb__err(DTB_E_ARG, "%s must be a string or null", _fields[i].json); goto done; }
  }
  // brief X2: geo tags (desktop's geotagging: latitude, longitude, elevation; null clears) and the monochrome flag
  dt_image_geoloc_t geo = { NAN, NAN, NAN };
  const gboolean has_geo = json_object_has_member(o, "geo");
  if(has_geo)
  {
    JsonNode *n = json_object_get_member(o, "geo");
    if(!JSON_NODE_HOLDS_NULL(n))
    {
      if(!JSON_NODE_HOLDS_OBJECT(n)) { r = dtb__err(DTB_E_ARG, "geo must be null or { latitude, longitude, elevation }"); goto done; }
      JsonObject *g = json_node_get_object(n);
      static const char *const gk[] = { "latitude", "longitude", "elevation" };
      double *gv[] = { &geo.latitude, &geo.longitude, &geo.elevation };
      for(int i = 0; i < 3; i++)
      {
        if(!json_object_has_member(g, gk[i]) || json_object_get_null_member(g, gk[i])) continue;
        JsonNode *e = json_object_get_member(g, gk[i]);
        const GType t = JSON_NODE_HOLDS_VALUE(e) ? json_node_get_value_type(e) : G_TYPE_INVALID;
        if(t != G_TYPE_DOUBLE && t != G_TYPE_INT64) { r = dtb__err(DTB_E_ARG, "geo.%s must be a number or null", gk[i]); goto done; }
        *gv[i] = json_node_get_double(e);
      }
      if(isnan(geo.latitude) != isnan(geo.longitude)
         || (!isnan(geo.latitude) && (fabs(geo.latitude) > 90.0 || fabs(geo.longitude) > 180.0)))
      { r = dtb__err(DTB_E_ARG, "geo: latitude -90..90 and longitude -180..180, both or neither"); goto done; }
    }
  }
  // brief X9: desktop's geotagging "apply offset" / "apply date/time": the capture date/time (the XMP's
  // exif:DateTimeOriginal), in darktable's EXIF form "YYYY:MM:DD hh:mm:ss[.sss]", without a time zone
  char datetime[DT_DATETIME_LENGTH] = { 0 };
  const gboolean has_datetime = json_object_has_member(o, "datetime");
  if(has_datetime)
  {
    JsonNode *n = json_object_get_member(o, "datetime");
    const char *v = (JSON_NODE_HOLDS_VALUE(n) && json_node_get_value_type(n) == G_TYPE_STRING) ? json_node_get_string(n) : NULL;
    dt_datetime_t dt = { 0 };
    if(!v || strlen(v) >= sizeof(datetime) || strlen(v) < 19 || v[4] != ':' || v[7] != ':' || v[10] != ' '
       || v[13] != ':' || v[16] != ':' || (v[19] && v[19] != '.') || !dt_datetime_exif_to_numbers(&dt, v)
       || dt.year < 1 || dt.month < 1 || dt.month > 12 || dt.day < 1 || dt.day > 31 || dt.hour > 23 || dt.minute > 59
       || dt.second > 59)
    { r = dtb__err(DTB_E_ARG, "datetime must be \"YYYY:MM:DD hh:mm:ss[.sss]\""); goto done; }
    g_strlcpy(datetime, v, sizeof(datetime));
  }
  const gboolean has_mono = json_object_has_member(o, "monochrome");
  gboolean mono = FALSE;
  if(has_mono)
  {
    JsonNode *n = json_object_get_member(o, "monochrome");
    if(!JSON_NODE_HOLDS_VALUE(n) || json_node_get_value_type(n) != G_TYPE_BOOLEAN)
    { r = dtb__err(DTB_E_ARG, "monochrome must be true or false"); goto done; }
    mono = json_node_get_boolean(n);
  }
  {
    GList *ms = json_object_get_members(o);
    for(GList *m = ms; m; m = g_list_next(m))
    {
      const char *k = (const char *)m->data;
      gboolean known = !strcmp(k, "rating") || !strcmp(k, "color_labels") || !strcmp(k, "tags")
                       || !strcmp(k, "geo") || !strcmp(k, "monochrome") || !strcmp(k, "datetime");
      for(size_t i = 0; i < G_N_ELEMENTS(_fields) && !known; i++) known = !strcmp(k, _fields[i].json);
      if(!known) { r = dtb__err(DTB_E_ARG, "unknown member \"%s\"", k); g_list_free(ms); goto done; }
    }
    g_list_free(ms);
  }

  // rule 4 (PLAN.md 2.1): never rewrite a sidecar the version guard refuses
  if(g_file_test(xmp_path ? xmp_path : "", G_FILE_TEST_EXISTS))
  {
    int n = 0;
    g_free(dtb__xmp_check(xmp_path, &n));
    if(n != 0) { r = dtb__err(DTB_E_READ_ONLY, "refusing to rewrite %s: it failed the version guard (%d)", xmp_path, n); goto done; }
  }

  // step times (DTB_TIMING in the environment): where the time per photo goes
  const double t0 = dtb__t();
  dt_imgid_t imgid = NO_IMGID;
  r = _load(raw_path, xmp_path, &imgid);
  dtb__tlog("metadata_set.load", t0);
  if(r) goto done;

  if(has_rating) _set_rating(imgid, rating);
  if(has_labels)
  {
    dt_colorlabels_remove_all_labels(imgid);
    for(int c = 0; c < 5; c++)
      if(labels & (1 << c)) dt_colorlabels_set_label(imgid, c);
  }
  dtb__tlog("metadata_set.rating_labels", t0);
  if(has_tags)
  {
    r = _set_tags(imgid, json_node_get_array(json_object_get_member(o, "tags")));
    dtb__tlog("metadata_set.tags", t0);
    if(r) goto done;
  }
  for(size_t i = 0; i < G_N_ELEMENTS(_fields); i++)
  {
    if(!json_object_has_member(o, _fields[i].json)) continue;
    JsonNode *n = json_object_get_member(o, _fields[i].json);
    const char *v = JSON_NODE_HOLDS_NULL(n) ? NULL : json_node_get_string(n);
    dt_metadata_set(imgid, _fields[i].key, (v && *v) ? v : NULL, FALSE);
  }
  dtb__tlog("metadata_set.fields", t0);
  if(has_geo)
  {
    // as dt_image_set_locations without undo (common/image.c)
    GList *one = g_list_prepend(NULL, GINT_TO_POINTER(imgid));
    dt_image_set_locations(one, &geo, FALSE);
    g_list_free(one);
  }
  if(has_mono) dtb__monochrome_set(imgid, mono);
  if(has_datetime)
  {
    // as dt_image_set_datetime without undo (common/image.c)
    GList *one = g_list_prepend(NULL, GINT_TO_POINTER(imgid));
    dt_image_set_datetime(one, datetime, FALSE);
    g_list_free(one);
  }
  r = dtb__xmp_write_image(imgid, xmp_path);
  dtb__tlog("metadata_set.write", t0);
done:
  json_node_unref(root);
  return r;
}

int dtb_metadata_get(const char *raw_path, const char *xmp_path, char **json)
{
  if(json) *json = NULL;
  NEED_INIT();
  if(!json) return dtb__err(DTB_E_ARG, "no result pointer");
  dt_imgid_t imgid = NO_IMGID;
  const int r = _load(raw_path, xmp_path, &imgid);
  if(r) return r;
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  const int rating = dt_ratings_get(imgid);
  json_builder_set_member_name(b, "rating");
  json_builder_add_int_value(b, rating == DT_VIEW_REJECT ? -1 : rating);
  json_builder_set_member_name(b, "color_labels");
  json_builder_begin_array(b);
  const int labels = dt_colorlabels_get_labels(imgid);
  for(int c = 0; c < 5; c++)
    if(labels & (1 << c)) json_builder_add_int_value(b, c);
  json_builder_end_array(b);
  json_builder_set_member_name(b, "tags");
  json_builder_begin_array(b);
  GList *tags = _user_tags(imgid);
  for(GList *t = tags; t; t = g_list_next(t)) json_builder_add_string_value(b, (const char *)t->data);
  g_list_free_full(tags, g_free);
  json_builder_end_array(b);
  for(size_t i = 0; i < G_N_ELEMENTS(_fields); i++)
  {
    json_builder_set_member_name(b, _fields[i].json);
    GList *v = dt_metadata_get(imgid, _fields[i].key, NULL);
    if(v && v->data && *(const char *)v->data)
      json_builder_add_string_value(b, (const char *)v->data);
    else
      json_builder_add_null_value(b);
    g_list_free_full(v, g_free);
  }
  // brief X2: geo tags and the monochrome flag, as dtb_metadata_set takes them
  dt_image_geoloc_t geo = { NAN, NAN, NAN };
  dt_image_get_location(imgid, &geo);
  json_builder_set_member_name(b, "geo");
  if(isnan(geo.latitude) || isnan(geo.longitude))
    json_builder_add_null_value(b);
  else
  {
    json_builder_begin_object(b);
    json_builder_set_member_name(b, "latitude");
    json_builder_add_double_value(b, geo.latitude);
    json_builder_set_member_name(b, "longitude");
    json_builder_add_double_value(b, geo.longitude);
    json_builder_set_member_name(b, "elevation");
    if(isnan(geo.elevation)) json_builder_add_null_value(b);
    else json_builder_add_double_value(b, geo.elevation);
    json_builder_end_object(b);
  }
  json_builder_set_member_name(b, "monochrome");
  json_builder_add_boolean_value(b, dtb__monochrome_get(imgid));
  // brief X9: the capture date/time as dtb_metadata_set takes it ("YYYY:MM:DD hh:mm:ss.sss"), null when unknown
  char datetime[DT_DATETIME_LENGTH] = { 0 };
  dt_image_get_datetime(imgid, datetime);
  json_builder_set_member_name(b, "datetime");
  if(*datetime) json_builder_add_string_value(b, datetime);
  else json_builder_add_null_value(b);
  json_builder_end_object(b);
  *json = dtb__json_finish(b);
  return DTB_OK;
}
