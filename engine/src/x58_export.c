// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Engine bridge: darktable 5.8 parity, export leftovers of X1.
 *
 * - dtb_variables_expand: darktable's own variable expansion
 *   (common/variables.c dt_variables_expand) for the open image, set up as
 *   storage "file on disk" sets it up for a file name (imageio/storage/disk.c
 *   store: the image's full path, jobcode "export", the sequence number, the
 *   export's size limits and the metadata flags that decide which tags
 *   $(TAGS) lists). The app uses it for the variables only the library knows:
 *   $(TITLE), $(DESCRIPTION), $(CREATOR), $(PUBLISHER), $(RIGHTS), $(TAGS),
 *   the GPS ones.
 * - dtb_export_metadata_tags: the tag names desktop's "calculated metadata"
 *   list offers (libs/export_metadata.c add tag: common/exif.cc
 *   dt_exif_get_exiv2_taglist, "name,type" entries).
 *
 * The formulas themselves go to dtb_export as "metadata_list" (output.c), as
 * libs/export.c hands dt_export_metadata_t.list to dt_imageio_export.
 */
#include "dtb_internal.h"

#include "common/exif.h"
#include "common/image.h"
#include "common/variables.h"
#include "imageio/imageio_common.h"
#include <string.h>

int dtb_variables_expand(const char *pattern, const char *options_json, char **json)
{
  NEED_SESSION();
  if(!pattern || !json) return dtb__err(DTB_E_ARG, "no pattern");
  *json = NULL;
  int sequence = 1, max_w = 0, max_h = 0;
  gint64 flags = -1;
  gchar *jobcode = g_strdup("export");
  gchar *ext = NULL;  // the export format's extension ($(EXPORT.EXTENSION), 5.8)
  gboolean multi = FALSE;
  if(options_json && *options_json)
  {
    JsonNode *root = dtb__json_parse(options_json);
    if(!root) { g_free(jobcode); return DTB_E_ARG; }
    if(JSON_NODE_TYPE(root) != JSON_NODE_OBJECT)
    {
      json_node_unref(root);
      g_free(jobcode);
      return dtb__err(DTB_E_ARG, "options must be a JSON object");
    }
    JsonObject *o = json_node_get_object(root);
    static const char *known[] = { "sequence", "max_width", "max_height", "metadata_flags", "jobcode",
                                   "export_extension", "multi", NULL };
    GList *members = json_object_get_members(o);
    int err = DTB_OK;
    for(GList *k = members; k && !err; k = g_list_next(k))
    {
      gboolean ok = FALSE;
      for(int i = 0; known[i] && !ok; i++) ok = !strcmp(known[i], k->data);
      if(!ok) err = dtb__err(DTB_E_ARG, "unknown option '%s'", (char *)k->data);
      else
      {
        JsonNode *n = json_object_get_member(o, k->data);
        const gboolean is_str = !strcmp(k->data, "jobcode") || !strcmp(k->data, "export_extension");
        const gboolean is_bool = !strcmp(k->data, "multi");
        const GType want = is_str ? G_TYPE_STRING : is_bool ? G_TYPE_BOOLEAN : G_TYPE_INT64;
        if(JSON_NODE_TYPE(n) != JSON_NODE_VALUE || json_node_get_value_type(n) != want)
          err = dtb__err(DTB_E_TYPE, "option %s must be %s", (char *)k->data,
                         is_str ? "a string" : is_bool ? "a boolean" : "an integer");
        else if(is_bool) multi = json_node_get_boolean(n);
        else if(!strcmp(k->data, "export_extension")) { g_free(ext); ext = g_strdup(json_node_get_string(n)); }
        else if(is_str) { g_free(jobcode); jobcode = g_strdup(json_node_get_string(n)); }
        else
        {
          const gint64 v = json_node_get_int(n);
          if(v < 0 || v > G_MAXINT) err = dtb__err(DTB_E_RANGE, "option %s out of range", (char *)k->data);
          else if(!strcmp(k->data, "sequence")) sequence = (int)v;
          else if(!strcmp(k->data, "max_width")) max_w = (int)v;
          else if(!strcmp(k->data, "max_height")) max_h = (int)v;
          else flags = v;
        }
      }
    }
    g_list_free(members);
    json_node_unref(root);
    if(err) { g_free(jobcode); g_free(ext); return err; }
  }

  char filename[PATH_MAX] = { 0 };
  gboolean from_cache = FALSE;
  dt_image_full_path(dtb_S.imgid, filename, sizeof(filename), &from_cache);

  dt_variables_params_t *params;
  dt_variables_params_init(&params);
  params->filename = filename;
  params->jobcode = jobcode;
  params->imgid = dtb_S.imgid;
  params->sequence = sequence;
  params->export_extension = ext;
  dt_variables_set_max_width_height(params, max_w, max_h);
  dt_variables_set_tags_flags(params, flags >= 0 ? (uint32_t)flags : dt_lib_export_metadata_default_flags());
  gchar *src = g_strdup(pattern);
  // "multi": a file name pattern as disk.c expands it (dt_variables_expand_path_multi): a list variable such as
  // $(CATEGORY_EACH[n,category]) gives one name per value (5.8)
  GList *all = multi ? dt_variables_expand_path_multi(params, src, TRUE) : NULL;
  gchar *out = multi ? NULL : dt_variables_expand(params, src, TRUE);
  g_free(src);
  dt_variables_params_destroy(params);
  g_free(jobcode);
  g_free(ext);

  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "text");
  gchar *v = g_utf8_make_valid(multi ? (all ? (const char *)all->data : "") : (out ? out : ""), -1);
  json_builder_add_string_value(b, v);
  g_free(v);
  if(multi)
  {
    json_builder_set_member_name(b, "texts");
    json_builder_begin_array(b);
    for(GList *l = all; l; l = g_list_next(l))
    {
      gchar *t = g_utf8_make_valid((const char *)l->data, -1);
      json_builder_add_string_value(b, t);
      g_free(t);
    }
    json_builder_end_array(b);
  }
  json_builder_end_object(b);
  g_list_free_full(all, g_free);
  g_free(out);
  *json = dtb__json_finish(b);
  return DTB_OK;
}

int dtb_export_metadata_tags(char **json)
{
  NEED_INIT();
  if(!json) return dtb__err(DTB_E_ARG, "no output");
  JsonBuilder *b = json_builder_new();
  json_builder_begin_array(b);
  // the list is built newest first (g_list_prepend); desktop's dialog sorts it by name, so does this
  GList *sorted = g_list_copy((GList *)dt_exif_get_exiv2_taglist());
  sorted = g_list_sort(sorted, (GCompareFunc)g_strcmp0);
  for(GList *l = sorted; l; l = g_list_next(l))
  {
    const char *entry = l->data;
    const char *comma = strchr(entry, ',');
    json_builder_begin_object(b);
    json_builder_set_member_name(b, "tag");
    gchar *tag = comma ? g_strndup(entry, comma - entry) : g_strdup(entry);
    json_builder_add_string_value(b, tag);
    g_free(tag);
    json_builder_set_member_name(b, "type");
    json_builder_add_string_value(b, comma ? comma + 1 : "");
    json_builder_end_object(b);
  }
  g_list_free(sorted);
  json_builder_end_array(b);
  *json = dtb__json_finish(b);
  return DTB_OK;
}
