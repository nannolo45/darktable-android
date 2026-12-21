// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Tests of the darktable 5.8 parity export leftovers, part of the test driver:
 * dtb_test.c includes this file (dtb_test_x58export.c) after dtb_test_x4.c (it uses p8a's and x4's
 * helpers).
 *
 *   x58export <raw> <xmp> <outdir>   C94: dtb_export_metadata_tags (darktable's
 *        tag list, sorted, Xmp.dc.title in it); dtb_variables_expand without a
 *        session refused; with the photo's title, tags and geo location set:
 *        $(TITLE), $(TAGS), $(GPS.LATITUDE), $(GPS.LONGITUDE), $(GPS.ELEVATION),
 *        $(SEQUENCE), $(EXPORT.EXTENSION^^) as darktable expands them,
 *        $(CATEGORY_EACH[0,x58]) one name per tag ("multi"), bad options refused; dtb_export
 *        "metadata_list" (calculated metadata) writes the expanded formulas
 *        into the exported file, bad entries refused and write nothing; RAW
 *        unchanged
 */

static gchar *x58_expand(const char *pattern, const char *opts)
{
  char *s = NULL;
  if(dtb_variables_expand(pattern, opts, &s) != DTB_OK) return g_strdup("<error>");
  JsonNode *n = jparse_owned(s);
  gchar *r = g_strdup(json_object_get_string_member(json_node_get_object(n), "text"));
  json_node_unref(n);
  return r;
}

static int cmd_x58export(const char *raw, const char *xmp, const char *outdir)
{
  gchar *raw_before = p8a_digest(raw);
  char *side = path_join(outdir, "x58_export.xmp");
  char *jpg = path_join(outdir, "x58_export.jpg");
  CHECK(!copy_file(xmp, side), "cannot copy the test edit");

  // 1. the tag list of the calculated metadata
  {
    char *s = NULL;
    MUST(dtb_export_metadata_tags(&s));
    JsonNode *n = jparse_owned(s);
    JsonArray *a = json_node_get_array(n);
    const guint len = json_array_get_length(a);
    gboolean title = FALSE, sorted = TRUE;
    const char *prev = "";
    for(guint i = 0; i < len; i++)
    {
      JsonObject *o = json_array_get_object_element(a, i);
      const char *t = json_object_get_string_member(o, "tag");
      if(!strcmp(t, "Xmp.dc.title")) title = TRUE;
      if(strcmp(prev, t) > 0) sorted = FALSE;
      prev = t;
    }
    CHECK(len > 100, "only %u tags listed", len);
    CHECK(title, "Xmp.dc.title is not listed");
    CHECK(sorted, "the tag list is not sorted");
    fprintf(stdout, "RESULT metadata tags: %u listed, sorted, Xmp.dc.title among them\n", len);
    json_node_unref(n);
  }

  // 2. variables: no session refused; the library's values once the photo is open
  {
    char *s = NULL;
    EXPECT(dtb_variables_expand("$(TITLE)", NULL, &s), DTB_E_STATE);
  }
  MUST(dtb_metadata_set(raw, side, "{\"title\": \"x58 title words\", \"tags\": [\"x58|keyword\", \"x58|second\"],"
                                   " \"geo\": {\"latitude\": 43.5, \"longitude\": 11.25, \"elevation\": 120}}"));
  MUST(dtb_open(raw, side));
  {
    gchar *v = x58_expand("$(TITLE)", NULL);
    CHECK(!strcmp(v, "x58 title words"), "$(TITLE) is \"%s\"", v);
    g_free(v);
    v = x58_expand("$(TAGS)", NULL);
    CHECK(strstr(v, "keyword") != NULL, "$(TAGS) is \"%s\"", v);
    fprintf(stdout, "RESULT $(TAGS) = %s\n", v);
    g_free(v);
    v = x58_expand("$(GPS.LATITUDE)|$(GPS.LONGITUDE)|$(GPS.ELEVATION)", NULL);
    CHECK(strstr(v, "43") != NULL && strstr(v, "11") != NULL && strstr(v, "120.00") != NULL, "GPS variables give \"%s\"", v);
    fprintf(stdout, "RESULT GPS = %s\n", v);
    g_free(v);
    v = x58_expand("$(SEQUENCE)_$(JOBCODE)", "{\"sequence\": 7}");
    CHECK(!strcmp(v, "0007_export"), "$(SEQUENCE)_$(JOBCODE) is \"%s\"", v);
    g_free(v);
    v = x58_expand("$(EXPORT.EXTENSION^^)", "{\"export_extension\": \"jpg\"}");
    CHECK(!strcmp(v, "JPG"), "$(EXPORT.EXTENSION^^) is \"%s\"", v);
    g_free(v);
    {
      // 5.8 list variable: one file name per matching tag (dt_variables_expand_path_multi)
      char *m = NULL;
      MUST(dtb_variables_expand("$(CATEGORY_EACH[0,x58])/$(FILE.BASE_NAME)", "{\"multi\": true}", &m));
      JsonNode *n = jparse_owned(m);
      JsonArray *a = json_object_get_array_member(json_node_get_object(n), "texts");
      const guint len = a ? json_array_get_length(a) : 0;
      gboolean k1 = FALSE, k2 = FALSE;
      for(guint i = 0; i < len; i++)
      {
        const char *t = json_array_get_string_element(a, i);
        fprintf(stdout, "RESULT CATEGORY_EACH name %u: %s\n", i, t);
        k1 |= g_str_has_prefix(t, "keyword/");
        k2 |= g_str_has_prefix(t, "second/");
      }
      CHECK(len == 2 && k1 && k2, "CATEGORY_EACH gave %u names (keyword %d, second %d)", len, k1, k2);
      json_node_unref(n);
    }
    char *s = NULL;
    EXPECT(dtb_variables_expand("$(TITLE)", "{\"multi\": 1}", &s), DTB_E_TYPE);
    EXPECT(dtb_variables_expand("$(TITLE)", "{\"nope\": 1}", &s), DTB_E_ARG);
    EXPECT(dtb_variables_expand("$(TITLE)", "{\"sequence\": \"1\"}", &s), DTB_E_TYPE);
    EXPECT(dtb_variables_expand("$(TITLE)", "{\"sequence\": -1}", &s), DTB_E_RANGE);
    EXPECT(dtb_variables_expand("$(TITLE)", "[1]", &s), DTB_E_ARG);
    fprintf(stdout, "RESULT variables: TITLE, TAGS, GPS, SEQUENCE as darktable expands them; no session and bad options refused\n");
  }

  // 3. calculated metadata through the export
  unlink(jpg);
  EXPECT(dtb_export(jpg, "{\"metadata_list\": {\"Xmp.dc.rights\": \"x\"}}"), DTB_E_TYPE);
  EXPECT(dtb_export(jpg, "{\"metadata_list\": [[\"Xmp.dc.rights\"]]}"), DTB_E_TYPE);
  EXPECT(dtb_export(jpg, "{\"metadata_list\": [[\"dc.rights\", \"x\"]]}"), DTB_E_ARG);
  CHECK(!g_file_test(jpg, G_FILE_TEST_EXISTS), "a refused export wrote a file");
  MUST(dtb_export(jpg, "{\"max_width\": 300, \"max_height\": 300,"
                       " \"metadata_list\": [[\"Xmp.dc.rights\", \"rights of $(TITLE)\"], [\"Xmp.xmp.Label\", \"x58label$(SEQUENCE)\"]]}"));
  CHECK(x4_bytes_have(jpg, "rights of x58 title words"), "the formula of Xmp.dc.rights is not in the exported file");
  CHECK(x4_bytes_have(jpg, "x58label"), "the formula of Xmp.xmp.Label is not in the exported file");
  unlink(jpg);
  MUST(dtb_export(jpg, "{\"max_width\": 300, \"max_height\": 300}"));
  CHECK(!x4_bytes_have(jpg, "rights of x58"), "without metadata_list the formula is still exported");
  fprintf(stdout, "RESULT calculated metadata: formulas expanded into the exported file; refusals write nothing\n");
  dtb_close();

  gchar *raw_after = p8a_digest(raw);
  CHECK(!strcmp(raw_before, raw_after), "the RAW changed");
  g_free(raw_before); g_free(raw_after);
  free(side); free(jpg);
  return g_fail;
}
