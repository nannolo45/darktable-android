// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Tests of brief X4 (the tag dictionary), part of the test driver:
 * dtb_test.c includes this file after dtb_test_x2.c (it uses p8a's helpers).
 *
 *   x4tags <raw> <xmp> <outdir>   C72: dtb_tag_properties_set /
 *        dtb_tag_properties: refusals change nothing; category, private and
 *        synonyms set and read back (a tag without photos is made); darktable's
 *        export of a photo carrying the tags honours them with the export's
 *        metadata flags (category not a keyword, private only with "private
 *        tags", synonyms only with "synonyms"); an empty set clears them; the
 *        RAW unchanged
 */

#define X4_META_TAG (1 << 3)
#define X4_META_PRIVATE_TAG (1 << 16)
#define X4_META_SYNONYMS_TAG (1 << 17)

/* the bytes of [path] hold [needle] (an exported JPEG: binary, the XMP packet inside is text) */
static gboolean x4_bytes_have(const char *path, const char *needle)
{
  gchar *data = NULL;
  gsize len = 0;
  if(!g_file_get_contents(path, &data, &len, NULL)) return FALSE;
  const gboolean has = memmem(data, len, needle, strlen(needle)) != NULL;
  g_free(data);
  return has;
}

/* the entry of [name] in dtb_tag_properties, as "category private synonyms" ("-" when not listed) */
static gchar *x4_props_of(const char *name)
{
  char *s = NULL;
  if(dtb_tag_properties(&s) != DTB_OK) return g_strdup("error");
  JsonNode *n = jparse_owned(s);
  JsonArray *a = json_node_get_array(n);
  gchar *r = g_strdup("-");
  for(guint i = 0; i < json_array_get_length(a); i++)
  {
    JsonObject *o = json_array_get_object_element(a, i);
    if(strcmp(json_object_get_string_member(o, "name"), name)) continue;
    g_free(r);
    r = g_strdup_printf("%d %d %s", json_object_get_boolean_member(o, "category"), json_object_get_boolean_member(o, "private"),
                        json_object_get_string_member(o, "synonyms"));
  }
  json_node_unref(n);
  return r;
}

static int x4_export(const char *raw, const char *xmp, const char *out, int flags)
{
  MUST(dtb_open(raw, xmp));
  gchar *opts = g_strdup_printf("{\"metadata_flags\": %d, \"max_width\": 300, \"max_height\": 300}", flags);
  unlink(out);
  const int r = dtb_export(out, opts);
  g_free(opts);
  dtb_close();
  return r;
}

static int cmd_x4tags(const char *raw, const char *xmp, const char *outdir)
{
  gchar *raw_before = p8a_digest(raw);
  char *side = path_join(outdir, "x4_tags.xmp");
  char *jpg = path_join(outdir, "x4_tags.jpg");
  CHECK(!copy_file(xmp, side), "cannot copy the test edit");

  // 1. refusals change nothing
  MUST(dtb_tag_properties_set("[{\"name\": \"x4|before\", \"private\": true}]"));
  EXPECT(dtb_tag_properties_set("{\"name\": \"x4|a\"}"), DTB_E_ARG);
  EXPECT(dtb_tag_properties_set("[{\"name\": \"x4|a\"}, {\"name\": \"darktable|format|x4\"}]"), DTB_E_ARG);
  EXPECT(dtb_tag_properties_set("[{\"name\": \"x4||a\"}]"), DTB_E_ARG);
  EXPECT(dtb_tag_properties_set("[{\"private\": true}]"), DTB_E_ARG);
  EXPECT(dtb_tag_properties_set("[{\"name\": \"x4|a\", \"private\": 1}]"), DTB_E_TYPE);
  EXPECT(dtb_tag_properties_set("[{\"name\": \"x4|a\", \"synonyms\": [\"b\"]}]"), DTB_E_TYPE);
  EXPECT(dtb_tag_properties_set("not json"), DTB_E_ARG);
  {
    gchar *p = x4_props_of("x4|before");
    CHECK(!strcmp(p, "0 1 "), "after the refusals x4|before is \"%s\", expected private", p);
    g_free(p);
    p = x4_props_of("x4|a");
    CHECK(!strcmp(p, "-"), "a refused set made x4|a (%s)", p);
    g_free(p);
  }
  fprintf(stdout, "RESULT refusals: not an array, darktable's tag, empty step, no name, wrong types; nothing changed\n");

  // 2. the photo carries three tags; the set gives them properties (and keeps a tag without photos)
  MUST(dtb_metadata_set(raw, side, "{\"tags\": [\"x4|public\", \"x4|secret\", \"x4cat|inner\"]}"));
  MUST(dtb_tag_properties_set("[{\"name\": \"x4|secret\", \"private\": true},"
                              " {\"name\": \"x4|public\", \"synonyms\": \"aliasone, aliastwo\"},"
                              " {\"name\": \"x4cat\", \"category\": true},"
                              " {\"name\": \"x4|kept without photos\", \"category\": false}]"));
  {
    const char *want[][2] = { { "x4|secret", "0 1 " }, { "x4|public", "0 0 aliasone, aliastwo" }, { "x4cat", "1 0 " },
                              { "x4|kept without photos", "0 0 " }, { "x4|before", "0 0 " } };
    for(size_t i = 0; i < G_N_ELEMENTS(want); i++)
    {
      gchar *p = x4_props_of(want[i][0]);
      CHECK(!strcmp(p, want[i][1]), "%s is \"%s\", expected \"%s\"", want[i][0], p, want[i][1]);
      g_free(p);
    }
  }
  fprintf(stdout, "RESULT properties set and read back; a tag without photos made; x4|before (not listed) cleared\n");

  // 3. darktable's export honours them
  MUST(x4_export(raw, side, jpg, X4_META_TAG | X4_META_SYNONYMS_TAG));
  CHECK(x4_bytes_have(jpg, "public"), "tags+synonyms: the exported file has no \"public\"");
  CHECK(x4_bytes_have(jpg, "aliasone") && x4_bytes_have(jpg, "aliastwo"), "tags+synonyms: the synonyms are not exported");
  CHECK(!x4_bytes_have(jpg, "secret"), "tags+synonyms: the private tag was exported");
  CHECK(x4_bytes_have(jpg, "inner"), "tags+synonyms: the tag under the category was not exported");
  CHECK(!x4_bytes_have(jpg, "x4cat"), "tags+synonyms: the category was exported as a keyword");
  fprintf(stdout, "RESULT export tags+synonyms: public, aliasone, aliastwo, inner; not secret, not the category\n");
  MUST(x4_export(raw, side, jpg, X4_META_TAG));
  CHECK(x4_bytes_have(jpg, "public") && !x4_bytes_have(jpg, "aliasone"), "tags only: synonyms exported or public missing");
  CHECK(!x4_bytes_have(jpg, "secret"), "tags only: the private tag was exported");
  MUST(x4_export(raw, side, jpg, X4_META_TAG | X4_META_PRIVATE_TAG));
  CHECK(x4_bytes_have(jpg, "secret"), "tags+private: the private tag is missing");
  fprintf(stdout, "RESULT export tags only: no synonyms, no private; tags+private: secret exported\n");

  // 4. an empty set clears every property; export then has all the tags as keywords
  MUST(dtb_tag_properties_set("[]"));
  {
    gchar *p = x4_props_of("x4cat");
    CHECK(!strcmp(p, "0 0 "), "after [] x4cat is \"%s\"", p);
    g_free(p);
    p = x4_props_of("x4|public");
    CHECK(!strcmp(p, "0 0 "), "after [] x4|public is \"%s\"", p);
    g_free(p);
  }
  MUST(x4_export(raw, side, jpg, X4_META_TAG | X4_META_SYNONYMS_TAG));
  CHECK(x4_bytes_have(jpg, "secret") && x4_bytes_have(jpg, "x4cat") && !x4_bytes_have(jpg, "aliasone"),
        "after []: secret %d, x4cat %d, aliasone %d (expected 1 1 0)", x4_bytes_have(jpg, "secret"), x4_bytes_have(jpg, "x4cat"),
        x4_bytes_have(jpg, "aliasone"));
  fprintf(stdout, "RESULT empty set: properties cleared, every tag exported again\n");

  gchar *raw_after = p8a_digest(raw);
  CHECK(!strcmp(raw_before, raw_after), "the RAW changed");
  g_free(raw_before); g_free(raw_after);
  free(side); free(jpg);
  return g_fail;
}
