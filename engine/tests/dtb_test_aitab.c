// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Tests of brief ai-tab-parity (desktop's preferences › AI on the phone),
 * part of the test driver: dtb_test.c includes this file after
 * dtb_test_x8b.c.
 *
 *   aitab <raw> <xmp> <outdir>  C88 (USE_AI engines; only when named):
 *              DTB_TEST_AITAB_DIR holds two small .dtmodel archives made by
 *              run_tests.sh (a config.json each, no weights):
 *              aitab-test-mask.dtmodel (a mask model unknown to darktable's
 *              catalog, version 2.0) and denoise-nind.dtmodel (the catalog's
 *              id at version 0.5, below its min_version 1.0).
 *              In a fresh models folder: no model for "mask"; the imported
 *              model is listed by dtb_ai_info with its name, version 2.0,
 *              status downloaded, origin "file", not from the catalog, and
 *              darktable makes it the task's model (desktop's
 *              _activate_if_unset); plugins/ai/models/active/mask through
 *              dtb_conf_set: "" switches it off (dtb_ai_info "active" false,
 *              task's model ""), the id switches it on again; bad ids
 *              ("a/b", "..", "x,y") and an unknown task are refused and
 *              change nothing; plugins/ai/provider CPU / auto read back,
 *              CUDA refused; the old denoise-nind is "update_required" and
 *              not "installed"; deleting the imported model removes it from
 *              the list and leaves "mask" without a model (desktop's
 *              fallback finds none); deleting denoise-nind gives
 *              "not_downloaded". aitab.txt
 */

static JsonObject *aitab_info(JsonNode **keep)
{
  char *s = NULL;
  MUST(dtb_ai_info(&s));
  *keep = jparse_owned(s);
  return json_node_get_object(*keep);
}

static JsonObject *aitab_model(JsonObject *info, const char *id)
{
  JsonArray *a = json_object_get_array_member(info, "models");
  for(guint i = 0; a && i < json_array_get_length(a); i++)
  {
    JsonObject *m = json_array_get_object_element(a, i);
    if(!g_strcmp0(json_object_get_string_member(m, "id"), id)) return m;
  }
  return NULL;
}

static const char *aitab_str(JsonObject *o, const char *k)
{
  if(!o || !json_object_has_member(o, k)) return NULL;
  JsonNode *n = json_object_get_member(o, k);
  return JSON_NODE_HOLDS_VALUE(n) ? json_node_get_string(n) : NULL;
}

static const char *aitab_active(JsonObject *info, const char *task)
{
  return aitab_str(json_object_get_object_member(info, "active"), task);
}

static int cmd_aitab(const char *raw, const char *xmp, const char *outdir)
{
  (void)raw; (void)xmp;
  const char *dir = g_getenv("DTB_TEST_AITAB_DIR");
  CHECK(dir && dir[0], "DTB_TEST_AITAB_DIR names the folder with the test archives");
  if(!dir || !dir[0]) return 1;
  GString *out = g_string_new("brief ai-tab-parity, C88: desktop's preferences > AI through the bridge (x86_64 Linux CI runner)\n");
  const char *mid = "aitab-test-mask";
  const char *key = "plugins/ai/models/active/mask";
  JsonNode *keep = NULL;
  JsonObject *info = aitab_info(&keep);
  CHECK(json_object_get_boolean_member(info, "built"), "this engine has no AI features (USE_AI)");
  if(!json_object_get_boolean_member(info, "built")) { json_node_unref(keep); return 1; }
  json_node_unref(keep);
  MUST(dtb_ai_enable(1));

  // 1. a fresh models folder: no model for the task, the catalog listed with its fields. A darktablerc of an
  // earlier test in this work folder may name a mask model: "" (none) first, as desktop's unticked box
  {
    gchar *v = x8_get(key);
    if(v[0]) { g_string_append_printf(out, "darktablerc named \"%s\" for mask; set to none first\n", v); MUST(dtb_conf_set(key, "")); }
    g_free(v);
  }
  info = aitab_info(&keep);
  CHECK(!g_strcmp0(aitab_active(info, "mask"), ""), "a fresh folder already has a mask model: %s", aitab_active(info, "mask"));
  CHECK(!g_strcmp0(aitab_str(info, "repository"), "darktable-org/darktable-ai"), "official repository %s", aitab_str(info, "repository"));
  JsonObject *cat = aitab_model(info, "mask-object-sam21-small");
  CHECK(cat && !g_strcmp0(aitab_str(cat, "status"), "not_downloaded") && json_object_get_boolean_member(cat, "from_catalog")
        && json_object_get_null_member(cat, "version") && !g_strcmp0(aitab_str(cat, "min_version"), "1.0"),
        "the catalog's SAM 2.1 small is not listed as not downloaded with min_version 1.0");
  g_string_append_printf(out, "fresh folder: mask model \"%s\", %u models listed\n", aitab_active(info, "mask"),
                         json_array_get_length(json_object_get_array_member(info, "models")));
  json_node_unref(keep);

  // 2. a model imported from a file
  gchar *f1 = g_build_filename(dir, "aitab-test-mask.dtmodel", NULL);
  char *s = NULL;
  MUST(dtb_ai_model_install(f1, &s));
  dtb_free(s);
  g_free(f1);
  info = aitab_info(&keep);
  JsonObject *m = aitab_model(info, mid);
  CHECK(m != NULL, "the imported model is not listed");
  if(m)
  {
    CHECK(!g_strcmp0(aitab_str(m, "name"), "aitab test mask"), "name %s", aitab_str(m, "name"));
    CHECK(!g_strcmp0(aitab_str(m, "version"), "2.0"), "version %s", aitab_str(m, "version"));
    CHECK(!g_strcmp0(aitab_str(m, "status"), "downloaded"), "status %s", aitab_str(m, "status"));
    CHECK(!g_strcmp0(aitab_str(m, "origin"), "file"), "origin %s", aitab_str(m, "origin"));
    CHECK(!json_object_get_boolean_member(m, "from_catalog"), "an imported model counts as from the catalog");
    CHECK(json_object_get_boolean_member(m, "installed"), "not installed");
    CHECK(json_object_get_boolean_member(m, "active"), "darktable did not make it the task's model");
    g_string_append_printf(out, "imported: name \"%s\" version %s status %s origin %s active %d\n", aitab_str(m, "name"),
                           aitab_str(m, "version"), aitab_str(m, "status"), aitab_str(m, "origin"),
                           (int)json_object_get_boolean_member(m, "active"));
  }
  CHECK(!g_strcmp0(aitab_active(info, "mask"), mid), "task mask has %s", aitab_active(info, "mask"));
  json_node_unref(keep);

  // 3. desktop's "enabled": off, then on again
  MUST(dtb_conf_set(key, ""));
  info = aitab_info(&keep);
  m = aitab_model(info, mid);
  CHECK(m && !json_object_get_boolean_member(m, "active"), "still active after \"\"");
  CHECK(!g_strcmp0(aitab_active(info, "mask"), ""), "task mask has %s after \"\"", aitab_active(info, "mask"));
  json_node_unref(keep);
  {
    gchar *v = x8_get(key);
    CHECK(!strcmp(v, ""), "%s reads \"%s\"", key, v);
    g_free(v);
  }
  MUST(dtb_conf_set(key, mid));
  info = aitab_info(&keep);
  m = aitab_model(info, mid);
  CHECK(m && json_object_get_boolean_member(m, "active"), "not active after setting its id");
  json_node_unref(keep);
  g_string_append(out, "enabled: off and on again through plugins/ai/models/active/mask\n");

  // 4. refusals change nothing
  CHECK(dtb_conf_set(key, "a/b") == DTB_E_ARG, "\"a/b\" taken");
  CHECK(dtb_conf_set(key, "..") == DTB_E_ARG, "\"..\" taken");
  CHECK(dtb_conf_set(key, "x,y") == DTB_E_ARG, "\"x,y\" taken");
  CHECK(dtb_conf_set("plugins/ai/models/active/colorize", mid) == DTB_E_ARG, "an unknown task taken");
  CHECK(dtb_conf_set(key, NULL) == DTB_E_ARG, "NULL taken");
  {
    gchar *v = x8_get(key);
    CHECK(!strcmp(v, mid), "a refusal changed %s: %s", key, v);
    g_free(v);
  }
  // 5. desktop's "AI acceleration" as its combo shows it here
  MUST(dtb_conf_set("plugins/ai/provider", "CPU"));
  info = aitab_info(&keep);
  CHECK(!g_strcmp0(aitab_str(info, "provider"), "CPU"), "provider reads %s", aitab_str(info, "provider"));
  json_node_unref(keep);
  CHECK(dtb_conf_set("plugins/ai/provider", "CUDA") == DTB_E_ARG, "CUDA taken");
  CHECK(dtb_conf_set("plugins/ai/provider", "cpu") == DTB_E_ARG, "a misspelt provider taken");
  MUST(dtb_conf_set("plugins/ai/provider", "auto"));
  {
    gchar *v = x8_get("plugins/ai/provider");
    CHECK(!strcmp(v, "auto"), "provider reads %s", v);
    g_free(v);
  }
  g_string_append(out, "provider: CPU and auto read back, CUDA and cpu refused\n");

  // 6. a catalog model older than its min_version
  gchar *f2 = g_build_filename(dir, "denoise-nind.dtmodel", NULL);
  MUST(dtb_ai_model_install(f2, &s));
  dtb_free(s);
  g_free(f2);
  info = aitab_info(&keep);
  m = aitab_model(info, "denoise-nind");
  CHECK(m && !g_strcmp0(aitab_str(m, "status"), "update_required"), "denoise-nind 0.5 status %s", m ? aitab_str(m, "status") : "(missing)");
  CHECK(m && !g_strcmp0(aitab_str(m, "version"), "0.5"), "denoise-nind version %s", m ? aitab_str(m, "version") : "(missing)");
  CHECK(m && !json_object_get_boolean_member(m, "installed"), "a model that must be updated counts as installed");
  CHECK(m && json_object_get_boolean_member(m, "from_catalog"), "denoise-nind not from the catalog");
  g_string_append_printf(out, "denoise-nind 0.5: status %s\n", m ? aitab_str(m, "status") : "(missing)");
  json_node_unref(keep);

  // 7. delete: the task is left without a model, the catalog entry not downloaded
  MUST(dtb_ai_model_delete(mid));
  info = aitab_info(&keep);
  CHECK(aitab_model(info, mid) == NULL, "the deleted imported model is still listed");
  CHECK(!g_strcmp0(aitab_active(info, "mask"), ""), "task mask has %s after the delete", aitab_active(info, "mask"));
  json_node_unref(keep);
  MUST(dtb_ai_model_delete("denoise-nind"));
  info = aitab_info(&keep);
  m = aitab_model(info, "denoise-nind");
  CHECK(m && !g_strcmp0(aitab_str(m, "status"), "not_downloaded"), "denoise-nind after delete: %s", m ? aitab_str(m, "status") : "(missing)");
  json_node_unref(keep);
  g_string_append(out, "delete: imported model gone, mask without a model; denoise-nind not downloaded\n");

  gchar **lines = g_strsplit(out->str, "\n", -1);
  for(int i = 0; lines[i]; i++)
    if(lines[i][0]) fprintf(stdout, "RESULT %s\n", lines[i]);
  g_strfreev(lines);
  gchar *path = g_build_filename(outdir, "aitab.txt", NULL);
  g_file_set_contents(path, out->str, -1, NULL);
  g_free(path);
  g_string_free(out, TRUE);
  return g_fail;
}
