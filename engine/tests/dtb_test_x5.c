// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Tests of brief X5 (styles and presets as desktop's dialogs change them),
 * part of the test driver: dtb_test.c includes this file after
 * dtb_test_x2.c (it uses the driver's helpers: find_named, presets_of,
 * param_num, copy_file).
 *
 *   x5styles <raw> <xmp> <outdir>   C74: dtb_styles_export (one file per
 *        style as desktop's writer names it, darktable_style 1.0 with every
 *        item; refused names and an existing file; overwrite), the file
 *        imported again gives the same items; dtb_style_update: rename,
 *        description, items kept (the others gone), the module order kept
 *        across a rename (upstream's dt_styles_update loses it) and
 *        switched off; "duplicate" makes a new style and leaves the first
 *        one as it was; refusals change nothing; an edited style applies
 *   x5presets <raw> <xmp> <outdir>  C75: dtb_preset_update: description,
 *        auto-apply, filter, model / maker / lens, the four ranges and the
 *        format written and read back by dtb_presets_list; "fits" follows
 *        the filter (a model that does not match hides the preset, the
 *        filter off shows it again; non-raw only hides it on a raw); a
 *        built-in preset refused; auto-apply honoured by darktable itself:
 *        a copy of the RAW opened without an edit starts with the preset's
 *        exposure, not when auto-apply is off or the filter does not match
 */

static JsonNode *x5_styles(void)
{
  char *s = NULL;
  MUST(dtb_styles_list(&s));
  return jparse_owned(s);
}

/* the items of a style as "op:priority" joined; NULL if there is no such style */
static gchar *x5_items(const char *name, int *count, gboolean *order, const char **desc_out, gchar **desc)
{
  JsonNode *n = x5_styles();
  JsonObject *o = find_named(json_node_get_array(n), name);
  gchar *r = NULL;
  if(o)
  {
    GString *g = g_string_new(NULL);
    JsonArray *it = json_object_get_array_member(o, "items");
    for(guint i = 0; i < json_array_get_length(it); i++)
    {
      JsonObject *e = json_array_get_object_element(it, i);
      g_string_append_printf(g, "%s%s:%d", i ? "," : "", json_object_get_string_member(e, "op"),
                             (int)json_object_get_int_member(e, "priority"));
    }
    if(count) *count = json_array_get_length(it);
    if(order) *order = json_object_get_boolean_member(o, "has_module_order");
    if(desc) *desc = g_strdup(json_object_get_string_member(o, "description"));
    r = g_string_free(g, FALSE);
  }
  (void)desc_out;
  json_node_unref(n);
  return r;
}

static int x5_first_num(const char *name)
{
  JsonNode *n = x5_styles();
  JsonObject *o = find_named(json_node_get_array(n), name);
  int num = -1;
  if(o)
  {
    JsonArray *it = json_object_get_array_member(o, "items");
    if(json_array_get_length(it)) num = (int)json_object_get_int_member(json_array_get_object_element(it, 0), "num");
  }
  json_node_unref(n);
  return num;
}

/* the <iop_list> of an exported style file ("" when there is none) */
static gchar *x5_iop_list(const char *file)
{
  gchar *text = NULL;
  if(!g_file_get_contents(file, &text, NULL, NULL)) return g_strdup("(unreadable)");
  gchar *a = strstr(text, "<iop_list>");
  gchar *r = NULL;
  if(a)
  {
    a += strlen("<iop_list>");
    gchar *b = strstr(a, "</iop_list>");
    r = b ? g_strndup(a, b - a) : g_strdup("(cut)");
  }
  else
    r = g_strdup("");
  g_free(text);
  return r;
}

static int x5_count(const char *text, const char *needle)
{
  int n = 0;
  for(const char *p = strstr(text, needle); p; p = strstr(p + 1, needle)) n++;
  return n;
}

static int cmd_x5styles(const char *raw, const char *xmp, const char *outdir)
{
  char *dir = path_join(outdir, "x5_export");
  g_mkdir_with_parents(dir, 0755);
  MUST(dtb_open(raw, xmp));
  dtb_style_delete("x5 base");
  dtb_style_delete("x5 edited");
  dtb_style_delete("x5 copy");
  MUST(dtb_style_create("x5 base", "made by C74", NULL, 1, 1));
  int n0 = 0;
  gboolean order0 = FALSE;
  gchar *items0 = x5_items("x5 base", &n0, &order0, NULL, NULL);
  CHECK(items0 && n0 >= 2, "the test style has %d items, the test needs 2 or more", n0);
  CHECK(order0, "the test style has no module order");

  // 1. export: one file per style, desktop's file name and format
  {
    char *s = NULL;
    MUST(dtb_styles_export("[\"x5 base\", \"x5 no such style\"]", dir, 1, &s));
    JsonNode *r = jparse_owned(s);
    JsonObject *o = json_node_get_object(r);
    JsonArray *w = json_object_get_array_member(o, "written");
    JsonArray *f = json_object_get_array_member(o, "refused");
    CHECK(json_array_get_length(w) == 1 && json_array_get_length(f) == 1, "written %u, refused %u", json_array_get_length(w),
          json_array_get_length(f));
    const char *path = json_array_get_length(w) ? json_object_get_string_member(json_array_get_object_element(w, 0), "path") : "";
    char *expect = path_join(dir, "x5 base.dtstyle");
    CHECK(!strcmp(path, expect), "written to %s, expected %s", path, expect);
    CHECK(json_array_get_length(f) && !strcmp(json_object_get_string_member(json_array_get_object_element(f, 0), "reason"), "not_found"),
          "the missing style is not refused as not_found");
    gchar *text = NULL;
    CHECK(g_file_get_contents(expect, &text, NULL, NULL), "no file %s", expect);
    if(text)
    {
      CHECK(strstr(text, "<darktable_style version=\"1.0\">") != NULL, "not a darktable_style 1.0 file");
      CHECK(strstr(text, "<name>x5 base</name>") && strstr(text, "<description>made by C74</description>"), "name or description missing");
      CHECK(strstr(text, "<iop_list>") != NULL, "the module order is missing");
      CHECK(x5_count(text, "<plugin>") == n0, "%d plugins in the file, the style has %d items", x5_count(text, "<plugin>"), n0);
      fprintf(stdout, "RESULT export: %s, %d plugins, %zu bytes\n", expect, x5_count(text, "<plugin>"), strlen(text));
    }
    g_free(text);
    json_node_unref(r);
    // an existing file is kept unless overwrite
    s = NULL;
    MUST(dtb_styles_export("[\"x5 base\"]", dir, 0, &s));
    r = jparse_owned(s);
    o = json_node_get_object(r);
    f = json_object_get_array_member(o, "refused");
    CHECK(json_array_get_length(f) == 1 && !strcmp(json_object_get_string_member(json_array_get_object_element(f, 0), "reason"), "exists"),
          "an existing file is not refused as exists");
    json_node_unref(r);
    s = NULL;
    MUST(dtb_styles_export("[\"x5 base\"]", dir, 1, &s));
    r = jparse_owned(s);
    CHECK(json_array_get_length(json_object_get_array_member(json_node_get_object(r), "written")) == 1, "overwrite did not write");
    json_node_unref(r);
    EXPECT(dtb_styles_export("{\"x\": 1}", dir, 1, &s), DTB_E_ARG);
    char *nodir = path_join(outdir, "x5_no_such_folder");
    EXPECT(dtb_styles_export("[\"x5 base\"]", nodir, 1, &s), DTB_E_IO);
    // the file imported again: the same items
    MUST(dtb_style_delete("x5 base"));
    gchar *paths = g_strdup_printf("[\"%s\"]", expect);
    s = NULL;
    MUST(dtb_styles_import(paths, 0, &s));
    dtb_free(s);
    gchar *items1 = x5_items("x5 base", NULL, NULL, NULL, NULL);
    CHECK(items1 && !strcmp(items0, items1), "imported again: items %s, before %s", items1 ? items1 : "(none)", items0 ? items0 : "(none)");
    fprintf(stdout, "RESULT export/import round trip: %s\n", items1 && !strcmp(items0, items1) ? "same items" : "differs");
    g_free(items1); g_free(paths); free(expect); free(nodir);
  }

  // 2. edit: rename, description, the module order kept across the rename
  char *base_file = path_join(dir, "x5 base.dtstyle");
  gchar *order_before = x5_iop_list(base_file);
  {
    MUST(dtb_style_update("x5 base", "{\"name\": \"x5 edited\", \"description\": \"changed by C74\"}"));
    gchar *desc = NULL;
    int n1 = 0;
    gboolean order1 = FALSE;
    gchar *items1 = x5_items("x5 edited", &n1, &order1, NULL, &desc);
    CHECK(items1 && !strcmp(items1, items0), "renamed: items %s, before %s", items1, items0);
    CHECK(desc && !strcmp(desc, "changed by C74"), "description %s", desc);
    gchar *gone = x5_items("x5 base", NULL, NULL, NULL, NULL);
    CHECK(gone == NULL, "the old name is still listed");
    char *s = NULL;
    MUST(dtb_styles_export("[\"x5 edited\"]", dir, 1, &s));
    dtb_free(s);
    char *ef = path_join(dir, "x5 edited.dtstyle");
    gchar *order_after = x5_iop_list(ef);
    CHECK(order1 && !strcmp(order_before, order_after), "the module order changed with the rename (%zu -> %zu chars)",
          strlen(order_before), strlen(order_after));
    fprintf(stdout, "RESULT rename: items kept, description set, module order kept (%zu chars)\n", strlen(order_after));
    g_free(desc); g_free(items1); g_free(gone); g_free(order_after); free(ef);
  }

  // 3. refusals change nothing
  {
    gchar *before = x5_items("x5 edited", NULL, NULL, NULL, NULL);
    EXPECT(dtb_style_update("x5 no such style", "{}"), DTB_E_NOT_FOUND);
    EXPECT(dtb_style_update("x5 edited", "{\"items\": []}"), DTB_E_ARG);
    EXPECT(dtb_style_update("x5 edited", "{\"items\": [9999]}"), DTB_E_ARG);
    EXPECT(dtb_style_update("x5 edited", "{\"name\": \"\"}"), DTB_E_ARG);
    EXPECT(dtb_style_update("x5 edited", "{\"duplicate\": true}"), DTB_E_ARG);
    EXPECT(dtb_style_update("x5 edited", "[1]"), DTB_E_ARG);
    MUST(dtb_style_create("x5 other", "", NULL, 1, 1));
    EXPECT(dtb_style_update("x5 edited", "{\"name\": \"x5 other\"}"), DTB_E_ARG);
    MUST(dtb_style_delete("x5 other"));
    gchar *after = x5_items("x5 edited", NULL, NULL, NULL, NULL);
    CHECK(before && after && !strcmp(before, after), "a refused edit changed the style");
    g_free(before); g_free(after);
  }

  // 4. duplicate: a new style of the ticked items, the first one unchanged
  const int first = x5_first_num("x5 edited");
  {
    gchar *q = g_strdup_printf("{\"name\": \"x5 copy\", \"description\": \"one item\", \"items\": [%d], \"duplicate\": true}", first);
    MUST(dtb_style_update("x5 edited", q));
    g_free(q);
    int nc = 0, ne = 0;
    gchar *dc = NULL;
    gchar *ic = x5_items("x5 copy", &nc, NULL, NULL, &dc);
    gchar *ie = x5_items("x5 edited", &ne, NULL, NULL, NULL);
    CHECK(ic && nc == 1, "the duplicate has %d items, expected 1", nc);
    CHECK(dc && !strcmp(dc, "one item"), "the duplicate's description is %s", dc);
    CHECK(ie && ne == n0, "the original has %d items after the duplicate, expected %d", ne, n0);
    EXPECT(dtb_style_update("x5 edited", "{\"name\": \"x5 copy\", \"duplicate\": true}"), DTB_E_ARG);
    fprintf(stdout, "RESULT duplicate: new style with %d item, original keeps %d\n", nc, ne);
    g_free(ic); g_free(ie); g_free(dc);
  }

  // 5. items untucked in place, module order off
  {
    gchar *q = g_strdup_printf("{\"items\": [%d], \"module_order\": false}", first);
    MUST(dtb_style_update("x5 edited", q));
    g_free(q);
    int ne = 0;
    gboolean order = TRUE;
    gchar *ie = x5_items("x5 edited", &ne, &order, NULL, NULL);
    CHECK(ne == 1 && !order, "after the edit: %d items, module order %d (expected 1, 0)", ne, order);
    MUST(dtb_style_update("x5 edited", "{\"module_order\": true}"));
    x5_items("x5 edited", NULL, &order, NULL, NULL);
    CHECK(order, "module order not set again");
    fprintf(stdout, "RESULT edit items: %d item kept (%s), module order off then on\n", ne, ie ? ie : "?");
    g_free(ie);
  }

  // 6. the edited style applies (one undo step)
  {
    MUST(dtb_style_apply("x5 edited", "append"));
    MUST(dtb_style_apply("x5 copy", "overwrite"));
  }
  MUST(dtb_close());
  dtb_style_delete("x5 edited");
  dtb_style_delete("x5 copy");
  g_free(items0); g_free(order_before); free(base_file); free(dir);
  return g_fail;
}

/* -------------------------------------------------------------------- */

static JsonObject *x5_preset(JsonNode **keep, const char *name)
{
  *keep = presets_of("exposure", 0);
  return find_named(json_node_get_array(*keep), name);
}

static gboolean x5_fits(const char *name)
{
  JsonNode *k = NULL;
  JsonObject *o = x5_preset(&k, name);
  const gboolean f = o && json_object_get_boolean_member(o, "fits");
  json_node_unref(k);
  return f;
}

/* the "exposure" of the first exposure instance after opening a copy of the RAW without an edit */
static double x5_fresh_exposure(const char *raw, const char *outdir, const char *copy)
{
  const char *dot = strrchr(raw, '.');
  gchar *name = g_strdup_printf("%s%s", copy, dot ? dot : "");
  char *path = path_join(outdir, name);
  gchar *side = g_strdup_printf("%s.xmp", path);
  g_unlink(side);
  double v = -100.0;
  if(!copy_file(raw, path) && dtb_open(path, NULL) == DTB_OK)
  {
    v = param_num("exposure", 0, "exposure");
    dtb_close();
  }
  g_free(name); g_free(side); free(path);
  return v;
}

static int cmd_x5presets(const char *raw, const char *xmp, const char *outdir)
{
  MUST(dtb_open(raw, xmp));
  dtb_preset_delete("exposure", "x5 auto");
  MUST(dtb_param_set("exposure", 0, "exposure", "1.234"));
  MUST(dtb_history_seal());
  MUST(dtb_preset_store("exposure", 0, "x5 auto", "stored by C75", 1));

  // 1. every field written and read back
  MUST(dtb_preset_update("exposure", "x5 auto",
                         "{\"description\": \"edited by C75\", \"autoapply\": true, \"filter\": true,"
                         " \"match\": {\"model\": \"%\", \"maker\": \"%\", \"lens\": \"\", \"iso\": [50, null],"
                         " \"exposure\": [0, null], \"aperture\": [0, null], \"focal_length\": [0, 1000],"
                         " \"format\": [\"raw\", \"ldr\", \"hdr\", \"monochrome\", \"color\"]}}"));
  {
    JsonNode *k = NULL;
    JsonObject *o = x5_preset(&k, "x5 auto");
    CHECK(o != NULL, "preset x5 auto not listed");
    if(o)
    {
      JsonObject *m = json_object_get_object_member(o, "match");
      JsonArray *iso = json_object_get_array_member(m, "iso");
      JsonArray *fmt = json_object_get_array_member(m, "format");
      CHECK(!strcmp(json_object_get_string_member(o, "description"), "edited by C75"), "description %s",
            json_object_get_string_member(o, "description"));
      CHECK(json_object_get_boolean_member(o, "autoapply") && json_object_get_boolean_member(o, "filter"), "autoapply or filter not set");
      CHECK(!strcmp(json_object_get_string_member(m, "lens"), "%"), "an empty lens is not stored as %%");
      CHECK(fabs(json_array_get_double_element(iso, 0) - 50) < 1e-6 && JSON_NODE_HOLDS_NULL(json_array_get_element(iso, 1)),
            "iso range not [50, null]");
      CHECK(json_array_get_length(fmt) >= 5, "format has %u entries, expected the five", json_array_get_length(fmt));
      CHECK(json_object_get_boolean_member(o, "fits") && json_object_get_boolean_member(o, "matches"), "a preset for every image does not fit");
    }
    json_node_unref(k);
    fprintf(stdout, "RESULT fields: description, autoapply, filter, lens %%, iso [50, null], five formats read back\n");
  }

  // 2. "only show for matching images": the list's "fits"
  MUST(dtb_preset_update("exposure", "x5 auto", "{\"match\": {\"model\": \"x5 no such camera%\"}}"));
  const gboolean hidden = !x5_fits("x5 auto");
  MUST(dtb_preset_update("exposure", "x5 auto", "{\"filter\": false}"));
  const gboolean shown = x5_fits("x5 auto");
  MUST(dtb_preset_update("exposure", "x5 auto", "{\"filter\": true, \"match\": {\"model\": \"%\", \"format\": [\"ldr\", \"monochrome\", \"color\"]}}"));
  const gboolean ldr_hidden = !x5_fits("x5 auto");
  MUST(dtb_preset_update("exposure", "x5 auto", "{\"match\": {\"format\": [\"raw\", \"monochrome\", \"color\"]}}"));
  const gboolean raw_shown = x5_fits("x5 auto");
  CHECK(hidden && shown && ldr_hidden && raw_shown, "fits: other camera hidden %d, filter off shown %d, non-raw only hidden %d, raw shown %d",
        hidden, shown, ldr_hidden, raw_shown);
  fprintf(stdout, "RESULT filter: other camera hidden %d, filter off shown %d, non-raw only hidden %d, raw shown %d\n",
          hidden, shown, ldr_hidden, raw_shown);

  // 3. refusals
  {
    JsonNode *k = presets_of("exposure", 0);
    JsonArray *a = json_node_get_array(k);
    const char *builtin = NULL;
    for(guint i = 0; i < json_array_get_length(a) && !builtin; i++)
    {
      JsonObject *o = json_array_get_object_element(a, i);
      if(json_object_get_boolean_member(o, "builtin")) builtin = json_object_get_string_member(o, "name");
    }
    if(builtin) EXPECT(dtb_preset_update("exposure", builtin, "{\"autoapply\": true}"), DTB_E_ARG);
    json_node_unref(k);
    EXPECT(dtb_preset_update("exposure", "x5 no such preset", "{}"), DTB_E_NOT_FOUND);
    EXPECT(dtb_preset_update("exposure", "x5 auto", "{\"match\": {\"iso\": [800, 100]}}"), DTB_E_ARG);
    EXPECT(dtb_preset_update("exposure", "x5 auto", "{\"match\": {\"format\": [\"film\"]}}"), DTB_E_ARG);
    EXPECT(dtb_preset_update("exposure", "x5 auto", "{\"match\": {\"model\": 3}}"), DTB_E_ARG);
    CHECK(x5_fits("x5 auto"), "a refused change changed the preset");
  }
  MUST(dtb_close());

  // 4. auto-apply, done by darktable when a photo without an edit is opened
  const double on = x5_fresh_exposure(raw, outdir, "x5_auto_on");
  MUST(dtb_preset_update("exposure", "x5 auto", "{\"autoapply\": false}"));
  const double off = x5_fresh_exposure(raw, outdir, "x5_auto_off");
  MUST(dtb_preset_update("exposure", "x5 auto", "{\"autoapply\": true, \"match\": {\"model\": \"x5 no such camera%\"}}"));
  const double other = x5_fresh_exposure(raw, outdir, "x5_auto_other");
  fprintf(stdout, "RESULT auto-apply: exposure %.4f with it on, %.4f off, %.4f for another camera\n", on, off, other);
  CHECK(fabs(on - 1.234) < 1e-4, "auto-apply on: exposure %f, expected the preset's 1.234", on);
  CHECK(fabs(off - 1.234) > 1e-3 && off > -99, "auto-apply off: exposure %f is still the preset's", off);
  CHECK(fabs(other - 1.234) > 1e-3 && other > -99, "another camera: exposure %f is the preset's", other);
  MUST(dtb_preset_delete("exposure", "x5 auto"));
  return g_fail;
}
