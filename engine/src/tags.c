// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Engine bridge: the tag dictionary's properties (brief X4). The app keeps
 * its dictionary (tags, category, private, synonyms) in its library index
 * and gives the whole set here; it goes into darktable's own data.tags
 * (data.db in configdir, kept across starts) through common/tags.c, so that
 * darktable's export (common/exif.cc dt_exif_xmp_attach_export ->
 * dt_tag_get_list_export) leaves out categories and private tags and adds
 * synonyms as desktop does, with the export's metadata flags.
 */
#include "dtb_internal.h"

#include "common/database.h"
#include "common/debug.h"
#include "common/tags.h"

#include <string.h>

#define DTB_TAG_PROPS (DT_TF_CATEGORY | DT_TF_PRIVATE)

static gboolean _is_darktable_tag(const char *name)
{
  return !strcmp(name, "darktable") || g_str_has_prefix(name, "darktable|");
}

/* one entry of the set: checked before anything changes */
typedef struct _tag_props_t
{
  const char *name;
  int flags;
  const char *synonyms;
} _tag_props_t;

static int _read_entry(JsonNode *e, _tag_props_t *t)
{
  if(!JSON_NODE_HOLDS_OBJECT(e)) return dtb__err(DTB_E_ARG, "each entry must be { name, category, private, synonyms }");
  JsonObject *o = json_node_get_object(e);
  JsonNode *n = json_object_get_member(o, "name");
  if(!n || !JSON_NODE_HOLDS_VALUE(n) || json_node_get_value_type(n) != G_TYPE_STRING)
    return dtb__err(DTB_E_ARG, "an entry has no name");
  t->name = json_node_get_string(n);
  if(!t->name[0] || t->name[0] == '|' || t->name[strlen(t->name) - 1] == '|' || strstr(t->name, "||"))
    return dtb__err(DTB_E_ARG, "\"%s\" is not a tag name", t->name);
  if(_is_darktable_tag(t->name)) return dtb__err(DTB_E_ARG, "\"%s\" is darktable's own tag", t->name);
  t->flags = 0;
  static const struct { const char *key; int flag; } bits[] = { { "category", DT_TF_CATEGORY }, { "private", DT_TF_PRIVATE } };
  for(int i = 0; i < 2; i++)
  {
    JsonNode *b = json_object_get_member(o, bits[i].key);
    if(!b || JSON_NODE_HOLDS_NULL(b)) continue;
    if(!JSON_NODE_HOLDS_VALUE(b) || json_node_get_value_type(b) != G_TYPE_BOOLEAN)
      return dtb__err(DTB_E_TYPE, "%s of \"%s\" must be true or false", bits[i].key, t->name);
    if(json_node_get_boolean(b)) t->flags |= bits[i].flag;
  }
  t->synonyms = "";
  JsonNode *s = json_object_get_member(o, "synonyms");
  if(s && !JSON_NODE_HOLDS_NULL(s))
  {
    if(!JSON_NODE_HOLDS_VALUE(s) || json_node_get_value_type(s) != G_TYPE_STRING)
      return dtb__err(DTB_E_TYPE, "synonyms of \"%s\" must be a text", t->name);
    t->synonyms = json_node_get_string(s);
  }
  return DTB_OK;
}

int dtb_tag_properties_set(const char *json)
{
  NEED_INIT();
  if(!json) return dtb__err(DTB_E_ARG, "no tag properties");
  JsonNode *root = dtb__json_parse(json);
  if(!root) return DTB_E_ARG;
  int r = DTB_OK;
  if(!JSON_NODE_HOLDS_ARRAY(root)) { r = dtb__err(DTB_E_ARG, "tag properties must be an array"); goto done; }
  JsonArray *a = json_node_get_array(root);
  const guint n = json_array_get_length(a);
  _tag_props_t *t = g_new0(_tag_props_t, MAX(n, 1));
  GHashTable *listed = g_hash_table_new(g_str_hash, g_str_equal);
  for(guint i = 0; i < n && r == DTB_OK; i++)
  {
    r = _read_entry(json_array_get_element(a, i), &t[i]);
    if(r == DTB_OK) g_hash_table_add(listed, (gpointer)t[i].name);
  }
  if(r == DTB_OK)
  {
    // the user's tags that are not listed lose their category, private flag and synonyms (other flags stay)
    sqlite3_stmt *stmt;
    DT_DEBUG_SQLITE3_PREPARE_V2(dt_database_get(darktable.db),
                                "SELECT id, name, flags, synonyms FROM data.tags", -1, &stmt, NULL);
    GArray *clear = g_array_new(FALSE, FALSE, sizeof(gint));
    GArray *clear_flags = g_array_new(FALSE, FALSE, sizeof(gint));
    while(sqlite3_step(stmt) == SQLITE_ROW)
    {
      const char *name = (const char *)sqlite3_column_text(stmt, 1);
      if(!name || _is_darktable_tag(name) || g_hash_table_contains(listed, name)) continue;
      const gint flags = sqlite3_column_int(stmt, 2);
      const char *syn = (const char *)sqlite3_column_text(stmt, 3);
      if((flags & DTB_TAG_PROPS) || (syn && syn[0]))
      {
        const gint id = sqlite3_column_int(stmt, 0);
        const gint f = flags & ~DTB_TAG_PROPS;
        g_array_append_val(clear, id);
        g_array_append_val(clear_flags, f);
      }
    }
    sqlite3_finalize(stmt);
    for(guint i = 0; i < clear->len; i++)
    {
      dt_tag_set_flags(g_array_index(clear, gint, i), g_array_index(clear_flags, gint, i));
      gchar none[] = "";
      dt_tag_set_synonyms(g_array_index(clear, gint, i), none);
    }
    g_array_free(clear, TRUE);
    g_array_free(clear_flags, TRUE);
    // the listed ones: made when missing (as desktop's dictionary keeps tags without photos), then set
    for(guint i = 0; i < n; i++)
    {
      guint id = 0;
      if(!dt_tag_new(t[i].name, &id) || !id) { r = dtb__err(DTB_E_IO, "tag \"%s\" could not be made", t[i].name); break; }
      dt_tag_set_flags(id, (dt_tag_get_flags(id) & ~DTB_TAG_PROPS) | t[i].flags);
      gchar *syn = g_strdup(t[i].synonyms); // dt_tag_set_synonyms cleans its argument in place
      dt_tag_set_synonyms(id, syn);
      g_free(syn);
    }
  }
  g_hash_table_destroy(listed);
  g_free(t);
done:
  json_node_unref(root);
  return r;
}

int dtb_tag_properties(char **json)
{
  if(json) *json = NULL;
  NEED_INIT();
  if(!json) return dtb__err(DTB_E_ARG, "no result pointer");
  JsonBuilder *b = json_builder_new();
  json_builder_begin_array(b);
  sqlite3_stmt *stmt;
  DT_DEBUG_SQLITE3_PREPARE_V2(dt_database_get(darktable.db),
                              "SELECT name, flags, synonyms FROM data.tags ORDER BY name", -1, &stmt, NULL);
  while(sqlite3_step(stmt) == SQLITE_ROW)
  {
    const char *name = (const char *)sqlite3_column_text(stmt, 0);
    if(!name || _is_darktable_tag(name)) continue;
    const gint flags = sqlite3_column_int(stmt, 1);
    const char *syn = (const char *)sqlite3_column_text(stmt, 2);
    json_builder_begin_object(b);
    json_builder_set_member_name(b, "name");
    json_builder_add_string_value(b, name);
    json_builder_set_member_name(b, "category");
    json_builder_add_boolean_value(b, (flags & DT_TF_CATEGORY) != 0);
    json_builder_set_member_name(b, "private");
    json_builder_add_boolean_value(b, (flags & DT_TF_PRIVATE) != 0);
    json_builder_set_member_name(b, "synonyms");
    json_builder_add_string_value(b, syn ? syn : "");
    json_builder_end_object(b);
  }
  sqlite3_finalize(stmt);
  json_builder_end_array(b);
  *json = dtb__json_finish(b);
  return DTB_OK;
}
