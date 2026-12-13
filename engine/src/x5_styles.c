// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Engine bridge: brief X5 (styles and presets as desktop's dialogs change
 * them): export of styles to .dtstyle files, desktop's style edit dialog,
 * and desktop's preset edit dialog (name and description stay with
 * dtb_preset_rename and dtb_preset_store; this file sets description,
 * auto-apply, "only show for matching images" and the filter).
 *
 * Export and the duplicate of a style use upstream's functions
 * (common/styles.c dt_styles_save_to_file, dt_styles_create_from_style).
 * The in-place edit follows dt_styles_update() step for step on the
 * database, with one difference: upstream renames the style before it
 * reads the style's module order by the old name
 * (_dt_style_update_iop_order(name, ...) after "UPDATE data.styles SET
 * name=newname"), so a renamed style with "module order" ticked gets the
 * image's order instead of its own; here the order is read first.
 * Shortcut actions of a renamed style (desktop's accelerators) do not exist
 * without the interface and are not renamed.
 */
#include "dtb_internal.h"

#include "common/database.h"
#include "common/debug.h"
#include "common/iop_order.h"
#include "common/styles.h"
#include "gui/presets.h"

#include <float.h>
#include <string.h>

static int _style_id(const char *name)
{
  sqlite3_stmt *stmt;
  DT_DEBUG_SQLITE3_PREPARE_V2(dt_database_get(darktable.db), "SELECT id FROM data.styles WHERE name=?1", -1,
                              &stmt, NULL);
  DT_DEBUG_SQLITE3_BIND_TEXT(stmt, 1, name, -1, SQLITE_TRANSIENT);
  const int id = sqlite3_step(stmt) == SQLITE_ROW ? sqlite3_column_int(stmt, 0) : 0;
  sqlite3_finalize(stmt);
  return id;
}

/* a member's string, NULL when absent or not a string */
static const char *_jstr(JsonObject *o, const char *key)
{
  JsonNode *v = json_object_get_member(o, key);
  if(!v || JSON_NODE_TYPE(v) != JSON_NODE_VALUE || json_node_get_value_type(v) != G_TYPE_STRING) return NULL;
  return json_node_get_string(v);
}

static void _str(JsonBuilder *b, const char *name, const char *v)
{
  json_builder_set_member_name(b, name);
  gchar *valid = g_utf8_make_valid(v ? v : "", -1);
  json_builder_add_string_value(b, valid);
  g_free(valid);
}

/* the file dt_styles_save_to_file() writes for a style */
static gchar *_dtstyle_path(const char *dir, const char *name)
{
  gchar *safe = g_strdup(name);
  g_strdelimit(safe, "/<>:\"\\|*?[]", '_');
  gchar *file = g_strdup_printf("%s/%s.dtstyle", dir, safe);
  g_free(safe);
  return file;
}

/* ------------------------------------------------------------------ */
/* export                                                             */

static void _named(JsonBuilder *b, const char *name, const char *key, const char *value)
{
  json_builder_begin_object(b);
  _str(b, "name", name);
  _str(b, key, value);
  json_builder_end_object(b);
}

int dtb_styles_export(const char *names_json, const char *dir, int overwrite, char **json)
{
  if(json) *json = NULL;
  NEED_INIT();
  if(!names_json || !dir || !json) return dtb__err(DTB_E_ARG, "names, dir and result pointer are required");
  if(!g_file_test(dir, G_FILE_TEST_IS_DIR)) return dtb__err(DTB_E_IO, "%s is not a folder", dir);
  JsonNode *n = dtb__json_parse(names_json);
  if(!n) return DTB_E_ARG;
  if(JSON_NODE_TYPE(n) != JSON_NODE_ARRAY)
  {
    json_node_unref(n);
    return dtb__err(DTB_E_ARG, "names must be a JSON array of strings");
  }
  JsonArray *a = json_node_get_array(n);
  for(guint i = 0; i < json_array_get_length(a); i++)
  {
    JsonNode *e = json_array_get_element(a, i);
    if(JSON_NODE_TYPE(e) != JSON_NODE_VALUE || json_node_get_value_type(e) != G_TYPE_STRING)
    {
      json_node_unref(n);
      return dtb__err(DTB_E_ARG, "names must be a JSON array of strings");
    }
  }
  JsonBuilder *ok = json_builder_new();
  JsonBuilder *no = json_builder_new();
  json_builder_begin_array(ok);
  json_builder_begin_array(no);
  for(guint i = 0; i < json_array_get_length(a); i++)
  {
    const char *name = json_array_get_string_element(a, i);
    if(!_style_id(name))
    {
      _named(no, name, "reason", "not_found");
      continue;
    }
    gchar *file = _dtstyle_path(dir, name);
    if(g_file_test(file, G_FILE_TEST_EXISTS) && !overwrite)
    {
      _named(no, name, "reason", "exists");
      g_free(file);
      continue;
    }
    // desktop's exporter (libs/styles.c _export_clicked -> dt_styles_save_to_file)
    dt_styles_save_to_file(name, dir, overwrite != 0);
    if(g_file_test(file, G_FILE_TEST_IS_REGULAR))
      _named(ok, name, "path", file);
    else
      _named(no, name, "reason", "io");
    g_free(file);
  }
  json_node_unref(n);
  json_builder_end_array(ok);
  json_builder_end_array(no);
  JsonBuilder *b = json_builder_new();
  json_builder_begin_object(b);
  json_builder_set_member_name(b, "written");
  json_builder_add_value(b, json_node_copy(json_builder_get_root(ok)));
  json_builder_set_member_name(b, "refused");
  json_builder_add_value(b, json_node_copy(json_builder_get_root(no)));
  json_builder_end_object(b);
  g_object_unref(ok);
  g_object_unref(no);
  *json = dtb__json_finish(b);
  return DTB_OK;
}

/* ------------------------------------------------------------------ */
/* edit                                                               */

/* _dt_style_cleanup_multi_instance() (common/styles.c, static): each
 * module's instances numbered 0, 1, ... in their order */
static void _cleanup_multi_instance(const int id)
{
  sqlite3_stmt *stmt;
  DT_DEBUG_SQLITE3_PREPARE_V2(dt_database_get(darktable.db),
                              "SELECT rowid, operation FROM data.style_items WHERE styleid=?1"
                              " ORDER BY operation, multi_priority ASC",
                              -1, &stmt, NULL);
  DT_DEBUG_SQLITE3_BIND_INT(stmt, 1, id);
  GArray *rows = g_array_new(FALSE, FALSE, sizeof(int) * 2);
  gchar *last = NULL;
  int mi = 0;
  while(sqlite3_step(stmt) == SQLITE_ROW)
  {
    const char *op = (const char *)sqlite3_column_text(stmt, 1);
    if(g_strcmp0(last, op))
    {
      mi = 0;
      g_free(last);
      last = g_strdup(op);
    }
    else
      mi++;
    const int r[2] = { sqlite3_column_int(stmt, 0), mi };
    g_array_append_vals(rows, r, 1);
  }
  sqlite3_finalize(stmt);
  g_free(last);
  for(guint k = 0; k < rows->len; k++)
  {
    const int *r = &g_array_index(rows, int, 2 * k);
    DT_DEBUG_SQLITE3_PREPARE_V2(dt_database_get(darktable.db),
                                "UPDATE data.style_items SET multi_priority=?1 WHERE rowid=?2", -1, &stmt, NULL);
    DT_DEBUG_SQLITE3_BIND_INT(stmt, 1, r[1]);
    DT_DEBUG_SQLITE3_BIND_INT(stmt, 2, r[0]);
    sqlite3_step(stmt);
    sqlite3_finalize(stmt);
  }
  g_array_free(rows, TRUE);
}

static gboolean _item_exists(const int id, const int num)
{
  sqlite3_stmt *stmt;
  DT_DEBUG_SQLITE3_PREPARE_V2(dt_database_get(darktable.db),
                              "SELECT 1 FROM data.style_items WHERE styleid=?1 AND num=?2", -1, &stmt, NULL);
  DT_DEBUG_SQLITE3_BIND_INT(stmt, 1, id);
  DT_DEBUG_SQLITE3_BIND_INT(stmt, 2, num);
  const gboolean r = sqlite3_step(stmt) == SQLITE_ROW;
  sqlite3_finalize(stmt);
  return r;
}

static int _item_count(const int id)
{
  sqlite3_stmt *stmt;
  DT_DEBUG_SQLITE3_PREPARE_V2(dt_database_get(darktable.db),
                              "SELECT COUNT(*) FROM data.style_items WHERE styleid=?1", -1, &stmt, NULL);
  DT_DEBUG_SQLITE3_BIND_INT(stmt, 1, id);
  const int n = sqlite3_step(stmt) == SQLITE_ROW ? sqlite3_column_int(stmt, 0) : 0;
  sqlite3_finalize(stmt);
  return n;
}

int dtb_style_update(const char *name, const char *changes_json)
{
  NEED_INIT();
  if(!name || !changes_json) return dtb__err(DTB_E_ARG, "style name and changes are required");
  const int id = _style_id(name);
  if(!id) return dtb__err(DTB_E_NOT_FOUND, "no style '%s'", name);
  JsonNode *n = dtb__json_parse(changes_json);
  if(!n) return DTB_E_ARG;
  if(JSON_NODE_TYPE(n) != JSON_NODE_OBJECT)
  {
    json_node_unref(n);
    return dtb__err(DTB_E_ARG, "changes must be a JSON object");
  }
  JsonObject *o = json_node_get_object(n);
  int rc = DTB_OK;
  gchar *newname = NULL, *desc = NULL;
  GList *keep = NULL;
  gboolean all = TRUE, duplicate = FALSE;
  int order = -1;  // -1 unchanged, 0 none, 1 carried

  // the values, checked before anything changes
  if(json_object_has_member(o, "name"))
  {
    const char *v = _jstr(o, "name");
    if(!v || !*v || !g_utf8_validate(v, -1, NULL))
    {
      rc = dtb__err(DTB_E_ARG, "a style name must be non-empty UTF-8");
      goto done;
    }
    newname = g_strdup(v);
  }
  else
    newname = g_strdup(name);
  if(json_object_has_member(o, "description"))
  {
    const char *v = _jstr(o, "description");
    if(!v || !g_utf8_validate(v, -1, NULL))
    {
      rc = dtb__err(DTB_E_ARG, "the description must be a UTF-8 string");
      goto done;
    }
    desc = g_strdup(v);
  }
  else
    desc = dt_styles_get_description(name);
  if(!desc) desc = g_strdup("");
  if(json_object_has_member(o, "duplicate")) duplicate = json_object_get_boolean_member(o, "duplicate");
  if(json_object_has_member(o, "module_order")) order = json_object_get_boolean_member(o, "module_order") ? 1 : 0;
  if(json_object_has_member(o, "items"))
  {
    JsonNode *in = json_object_get_member(o, "items");
    if(JSON_NODE_TYPE(in) != JSON_NODE_ARRAY)
    {
      rc = dtb__err(DTB_E_ARG, "items must be a JSON array of style item nums");
      goto done;
    }
    JsonArray *a = json_node_get_array(in);
    for(guint i = 0; i < json_array_get_length(a); i++)
    {
      JsonNode *e = json_array_get_element(a, i);
      const gint64 v = JSON_NODE_TYPE(e) == JSON_NODE_VALUE && json_node_get_value_type(e) == G_TYPE_INT64
                           ? json_node_get_int(e)
                           : -1;
      if(v < 0 || !_item_exists(id, (int)v))
      {
        rc = dtb__err(DTB_E_ARG, "style '%s' has no item %lld", name, (long long)v);
        goto done;
      }
      if(!g_list_find(keep, GINT_TO_POINTER((int)v))) keep = g_list_append(keep, GINT_TO_POINTER((int)v));
    }
    if(!keep)
    {
      rc = dtb__err(DTB_E_ARG, "a style needs at least one item");
      goto done;
    }
    all = (int)g_list_length(keep) == _item_count(id);
  }
  const gboolean renamed = strcmp(name, newname) != 0;
  if(duplicate && !renamed)
  {
    rc = dtb__err(DTB_E_ARG, "a duplicate needs a new name (exists)");
    goto done;
  }
  if(renamed && _style_id(newname))
  {
    rc = dtb__err(DTB_E_ARG, "a style '%s' exists (exists)", newname);
    goto done;
  }
  const gboolean had_order = dt_styles_has_module_order(name);
  const gboolean carry = order < 0 ? had_order : order == 1;
  // the open image's order when the style has none (the edit dialog's image)
  const dt_imgid_t imgid = dtb_S.open ? dtb_S.imgid : NO_IMGID;
  if(dtb_S.open && carry && !had_order) dt_dev_write_history(&dtb_S.dev);

  if(duplicate)
  {
    // desktop's "duplicate" box: the dialog saves a new style from the ticked items
    dt_styles_create_from_style(name, newname, desc, all ? NULL : keep, imgid, NULL, carry, FALSE);
    if(!_style_id(newname)) rc = dtb__err(DTB_E_ENGINE, "style '%s' was not created", newname);
    goto done;
  }

  // dt_styles_update() on the database, module order read before the rename
  GList *iop_list = NULL;
  if(carry)
  {
    iop_list = dt_styles_module_order_list(name);
    if(!iop_list) iop_list = dt_ioppr_get_iop_order_list(imgid, FALSE);
  }
  gchar *iop_txt = iop_list ? dt_ioppr_serialize_text_iop_order_list(iop_list) : NULL;
  g_list_free_full(iop_list, free);

  dt_database_start_transaction(darktable.db);
  sqlite3_stmt *stmt;
  DT_DEBUG_SQLITE3_PREPARE_V2(dt_database_get(darktable.db),
                              "UPDATE data.styles SET name=?1, description=?2, iop_list=?3 WHERE id=?4", -1, &stmt,
                              NULL);
  DT_DEBUG_SQLITE3_BIND_TEXT(stmt, 1, newname, -1, SQLITE_TRANSIENT);
  DT_DEBUG_SQLITE3_BIND_TEXT(stmt, 2, desc, -1, SQLITE_TRANSIENT);
  if(iop_txt)
  {
    DT_DEBUG_SQLITE3_BIND_TEXT(stmt, 3, iop_txt, -1, SQLITE_TRANSIENT);
  }
  else
    sqlite3_bind_null(stmt, 3);
  DT_DEBUG_SQLITE3_BIND_INT(stmt, 4, id);
  sqlite3_step(stmt);
  sqlite3_finalize(stmt);
  g_free(iop_txt);
  if(!all)
  {
    GString *q = g_string_new("DELETE FROM data.style_items WHERE styleid=?1 AND num NOT IN (");
    for(GList *l = keep; l; l = g_list_next(l))
      g_string_append_printf(q, "%s%d", l == keep ? "" : ",", GPOINTER_TO_INT(l->data));
    g_string_append(q, ")");
    DT_DEBUG_SQLITE3_PREPARE_V2(dt_database_get(darktable.db), q->str, -1, &stmt, NULL);
    DT_DEBUG_SQLITE3_BIND_INT(stmt, 1, id);
    sqlite3_step(stmt);
    sqlite3_finalize(stmt);
    g_string_free(q, TRUE);
    _cleanup_multi_instance(id);
  }
  dt_database_release_transaction(darktable.db);
  // desktop's backup of the style in configdir/styles
  dt_styles_save_to_file(newname, NULL, TRUE);

done:
  g_list_free(keep);
  g_free(newname);
  g_free(desc);
  json_node_unref(n);
  return rc;
}

/* ------------------------------------------------------------------ */
/* preset edit                                                        */

/* a [min, max|null] range: max null = no upper limit (FLT_MAX, as the
 * dialog stores an empty field); FALSE if the member is not such a pair */
static gboolean _range(JsonObject *m, const char *key, double *lo, double *hi)
{
  JsonNode *r = json_object_get_member(m, key);
  if(!r || JSON_NODE_TYPE(r) != JSON_NODE_ARRAY) return FALSE;
  JsonArray *a = json_node_get_array(r);
  if(json_array_get_length(a) != 2) return FALSE;
  JsonNode *l = json_array_get_element(a, 0), *h = json_array_get_element(a, 1);
  if(JSON_NODE_TYPE(l) != JSON_NODE_VALUE) return FALSE;
  *lo = json_node_get_double(l);
  if(JSON_NODE_HOLDS_NULL(h)) *hi = FLT_MAX;
  else if(JSON_NODE_TYPE(h) == JSON_NODE_VALUE) *hi = json_node_get_double(h);
  else return FALSE;
  return isfinite(*lo) && *lo >= 0.0 && *hi >= *lo;
}

int dtb_preset_update(const char *op, const char *name, const char *changes_json)
{
  NEED_INIT();
  if(!op || !name || !changes_json) return dtb__err(DTB_E_ARG, "op, name and changes are required");
  sqlite3_stmt *stmt;
  DT_DEBUG_SQLITE3_PREPARE_V2(dt_database_get(darktable.db),
                              "SELECT MAX(writeprotect), COUNT(*), MAX(format) FROM data.presets"
                              " WHERE operation=?1 AND name=?2",
                              -1, &stmt, NULL);
  DT_DEBUG_SQLITE3_BIND_TEXT(stmt, 1, op, -1, SQLITE_TRANSIENT);
  DT_DEBUG_SQLITE3_BIND_TEXT(stmt, 2, name, -1, SQLITE_TRANSIENT);
  int builtin = 0, rows = 0, format_before = 0;
  if(sqlite3_step(stmt) == SQLITE_ROW)
  {
    builtin = sqlite3_column_int(stmt, 0);
    rows = sqlite3_column_int(stmt, 1);
    format_before = sqlite3_column_int(stmt, 2);
  }
  sqlite3_finalize(stmt);
  if(rows == 0) return dtb__err(DTB_E_NOT_FOUND, "%s has no preset '%s'", op, name);
  if(builtin) return dtb__err(DTB_E_ARG, "'%s' is a built-in preset and cannot be changed", name);

  JsonNode *n = dtb__json_parse(changes_json);
  if(!n) return DTB_E_ARG;
  if(JSON_NODE_TYPE(n) != JSON_NODE_OBJECT)
  {
    json_node_unref(n);
    return dtb__err(DTB_E_ARG, "changes must be a JSON object");
  }
  JsonObject *o = json_node_get_object(n);
  // SET clauses and their values, all checked before the update runs
  GString *set = g_string_new(NULL);
  GPtrArray *texts = g_ptr_array_new_with_free_func(g_free);  // bound in order, as ?1, ?2 ...
  GArray *nums = g_array_new(FALSE, FALSE, sizeof(double));
  GArray *kinds = g_array_new(FALSE, FALSE, sizeof(int));     // 0 text, 1 number
  int rc = DTB_OK;
#define ADD_TEXT(col, v)                                                     \
  do { g_string_append_printf(set, "%s%s=?%u", set->len ? ", " : "", col, kinds->len + 1); \
       const int k = 0; g_array_append_val(kinds, k);                        \
       g_ptr_array_add(texts, g_strdup(v)); const double z = 0; g_array_append_val(nums, z); } while(0)
#define ADD_NUM(col, v)                                                      \
  do { g_string_append_printf(set, "%s%s=?%u", set->len ? ", " : "", col, kinds->len + 1); \
       const int k = 1; g_array_append_val(kinds, k);                        \
       g_ptr_array_add(texts, NULL); const double z = (v); g_array_append_val(nums, z); } while(0)

  if(json_object_has_member(o, "description"))
  {
    const char *v = _jstr(o, "description");
    if(!v || !g_utf8_validate(v, -1, NULL)) { rc = dtb__err(DTB_E_ARG, "description must be a UTF-8 string"); goto done; }
    ADD_TEXT("description", v);
  }
  if(json_object_has_member(o, "autoapply")) ADD_NUM("autoapply", json_object_get_boolean_member(o, "autoapply") ? 1 : 0);
  if(json_object_has_member(o, "filter")) ADD_NUM("filter", json_object_get_boolean_member(o, "filter") ? 1 : 0);
  JsonNode *mn = json_object_get_member(o, "match");
  if(mn)
  {
    if(JSON_NODE_TYPE(mn) != JSON_NODE_OBJECT) { rc = dtb__err(DTB_E_ARG, "match must be a JSON object"); goto done; }
    JsonObject *m = json_node_get_object(mn);
    static const char *const texts_of[] = { "model", "maker", "lens" };
    for(int i = 0; i < 3; i++)
      if(json_object_has_member(m, texts_of[i]))
      {
        const char *v = _jstr(m, texts_of[i]);
        if(!v || !g_utf8_validate(v, -1, NULL)) { rc = dtb__err(DTB_E_ARG, "match.%s must be a string", texts_of[i]); goto done; }
        // the dialog's empty field matches every image, as "%"
        ADD_TEXT(texts_of[i], *v ? v : "%");
      }
    static const char *const ranges[] = { "iso", "exposure", "aperture", "focal_length" };
    for(int i = 0; i < 4; i++)
      if(json_object_has_member(m, ranges[i]))
      {
        double lo, hi;
        if(!_range(m, ranges[i], &lo, &hi))
        {
          rc = dtb__err(DTB_E_ARG, "match.%s must be [min, max | null] with 0 <= min <= max", ranges[i]);
          goto done;
        }
        gchar *cmin = g_strdup_printf("%s_min", ranges[i]), *cmax = g_strdup_printf("%s_max", ranges[i]);
        ADD_NUM(cmin, lo);
        ADD_NUM(cmax, hi);
        g_free(cmin);
        g_free(cmax);
      }
    if(json_object_has_member(m, "format"))
    {
      JsonNode *fn = json_object_get_member(m, "format");
      if(JSON_NODE_TYPE(fn) != JSON_NODE_ARRAY) { rc = dtb__err(DTB_E_ARG, "match.format must be an array"); goto done; }
      // the dialog's five buttons (gui/presets.c _gui_presets_format_flag), the
      // two "not" bits stored inverted; "matrix" (no button) kept as stored
      int f = 0;
      JsonArray *a = json_node_get_array(fn);
      for(guint i = 0; i < json_array_get_length(a); i++)
      {
        JsonNode *e = json_array_get_element(a, i);
        const char *v = JSON_NODE_TYPE(e) == JSON_NODE_VALUE && json_node_get_value_type(e) == G_TYPE_STRING
                            ? json_node_get_string(e) : NULL;
        if(!v) { rc = dtb__err(DTB_E_ARG, "match.format holds strings"); goto done; }
        if(!strcmp(v, "ldr")) f |= FOR_LDR;
        else if(!strcmp(v, "raw")) f |= FOR_RAW;
        else if(!strcmp(v, "hdr")) f |= FOR_HDR;
        else if(!strcmp(v, "monochrome")) f |= FOR_NOT_MONO;
        else if(!strcmp(v, "color")) f |= FOR_NOT_COLOR;
        else if(!strcmp(v, "matrix")) continue;
        else { rc = dtb__err(DTB_E_ARG, "unknown format '%s'", v); goto done; }
      }
      f ^= FOR_NOT_MONO | FOR_NOT_COLOR;
      f |= format_before & FOR_MATRIX;
      ADD_NUM("format", f);
    }
  }
  if(set->len == 0) goto done;  // nothing to change
  {
    gchar *q = g_strdup_printf("UPDATE data.presets SET %s WHERE operation=?%u AND name=?%u AND writeprotect=0",
                               set->str, kinds->len + 1, kinds->len + 2);
    DT_DEBUG_SQLITE3_PREPARE_V2(dt_database_get(darktable.db), q, -1, &stmt, NULL);
    g_free(q);
    for(guint i = 0; i < kinds->len; i++)
    {
      if(g_array_index(kinds, int, i) == 0)
      {
        DT_DEBUG_SQLITE3_BIND_TEXT(stmt, i + 1, g_ptr_array_index(texts, i), -1, SQLITE_TRANSIENT);
      }
      else
      {
        DT_DEBUG_SQLITE3_BIND_DOUBLE(stmt, i + 1, g_array_index(nums, double, i));
      }
    }
    DT_DEBUG_SQLITE3_BIND_TEXT(stmt, kinds->len + 1, op, -1, SQLITE_TRANSIENT);
    DT_DEBUG_SQLITE3_BIND_TEXT(stmt, kinds->len + 2, name, -1, SQLITE_TRANSIENT);
    if(sqlite3_step(stmt) != SQLITE_DONE)
      rc = dtb__err(DTB_E_ENGINE, "the preset could not be changed: %s", sqlite3_errmsg(dt_database_get(darktable.db)));
    sqlite3_finalize(stmt);
  }
#undef ADD_TEXT
#undef ADD_NUM
done:
  g_string_free(set, TRUE);
  g_ptr_array_free(texts, TRUE);
  g_array_free(nums, TRUE);
  g_array_free(kinds, TRUE);
  json_node_unref(n);
  return rc;
}
