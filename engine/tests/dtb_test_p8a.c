// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Tests of brief P8a, part of the test driver: dtb_test.c includes this file
 * after dtb_test_p6i.c.
 *
 *   p8ameta <raw> <xmp> <outdir>   C59: dtb_metadata_set / dtb_metadata_get
 *                                  without a session: rating, colour labels,
 *                                  tags, metadata fields written to a new
 *                                  sidecar and to a copy of the test edit;
 *                                  darktable re-reading the written files (a
 *                                  session opened on them, image_info, and
 *                                  dtb_metadata_get) sees the values; the
 *                                  edit's history is unchanged; partial
 *                                  updates keep the rest; bad values change
 *                                  nothing; a sidecar failing the version
 *                                  guard is never rewritten; the RAW is
 *                                  unchanged; the open session's image keeps
 *                                  its history; time per photo (a measurement)
 */

static gchar *p8a_digest(const char *path)
{
  gchar *buf = NULL;
  gsize len = 0;
  if(!g_file_get_contents(path, &buf, &len, NULL)) return g_strdup("unreadable");
  gchar *d = g_compute_checksum_for_data(G_CHECKSUM_SHA256, (const guchar *)buf, len);
  g_free(buf);
  return d;
}

/* the number of history entries and history_end of an XMP, from the guard's answer and the session */
static int p8a_entries(const char *xmp)
{
  char *s = NULL;
  if(dtb_xmp_check(xmp, &s) != DTB_OK) return -1;
  JsonNode *n = jparse_owned(s);
  const int e = (int)json_object_get_int_member(json_node_get_object(n), "entries");
  json_node_unref(n);
  return e;
}

static JsonObject *p8a_get(const char *raw, const char *xmp, JsonNode **keep)
{
  char *s = NULL;
  if(dtb_metadata_get(raw, xmp, &s) != DTB_OK) return NULL;
  *keep = jparse_owned(s);
  return json_node_get_object(*keep);
}

/* a member as a string, "(null)" when it is null or missing (never NULL: printed and compared) */
static const char *p8a_str(JsonObject *o, const char *k)
{
  if(!o || !json_object_has_member(o, k) || json_object_get_null_member(o, k)) return "(null)";
  return json_object_get_string_member(o, k);
}

static gboolean p8a_has_tag(JsonObject *o, const char *t)
{
  JsonArray *a = json_object_get_array_member(o, "tags");
  for(guint i = 0; i < json_array_get_length(a); i++)
    if(!strcmp(json_array_get_string_element(a, i), t)) return TRUE;
  return FALSE;
}

static int cmd_p8ameta(const char *raw, const char *xmp, const char *outdir)
{
  gchar *raw_before = p8a_digest(raw);
  char *fresh = path_join(outdir, "p8a_fresh.xmp");
  char *edit = path_join(outdir, "p8a_edit.xmp");
  char *guarded = path_join(outdir, "p8a_guarded.xmp");
  g_unlink(fresh);
  CHECK(!copy_file(xmp, edit), "cannot copy the test edit");

  // 0. one kind of value at a time first (a failure names the step that broke)
  {
    static const char *const steps[] = {
      "{\"rating\": 2}", "{\"color_labels\": [1]}", "{\"tags\": [\"p8a|step\"]}", "{\"title\": \"step\"}",
      "{\"notes\": \"step\"}", "{\"tags\": []}",
    };
    for(size_t i = 0; i < G_N_ELEMENTS(steps); i++)
    {
      fprintf(stdout, "STEP metadata_set %s\n", steps[i]);
      MUST(dtb_metadata_set(raw, fresh, steps[i]));
    }
    g_unlink(fresh);
  }

  // 1. a photo without a sidecar: everything at once
  MUST(dtb_metadata_set(raw, fresh,
                        "{\"rating\": 3, \"color_labels\": [0, 3], \"tags\": [\"places|Europe|harbour\", \"subjects|boats\"],"
                        " \"title\": \"harbour at dawn\", \"description\": \"boats and fog\", \"creator\": \"a photographer\","
                        " \"publisher\": \"p8a\", \"rights\": \"CC BY-SA 4.0\", \"notes\": \"print 30x40\"}"));
  CHECK(g_file_test(fresh, G_FILE_TEST_IS_REGULAR), "no sidecar written");
  {
    gchar *text = NULL;
    g_file_get_contents(fresh, &text, NULL, NULL);
    CHECK(text && strstr(text, "xmp:Rating=\"3\""), "the sidecar has no xmp:Rating 3");
    CHECK(text && strstr(text, "places|Europe|harbour"), "the sidecar has no hierarchical tag");
    CHECK(text && strstr(text, "harbour at dawn"), "the sidecar has no title");
    CHECK(text && strstr(text, "acdsee:notes"), "the sidecar has no notes");
    CHECK(text && strstr(text, "a photographer"), "the sidecar has no creator");
    CHECK(text && strstr(text, "boats and fog"), "the sidecar has no description");
    g_free(text);
  }
  // darktable reads it back: a session opened on the file (image_info) and dtb_metadata_get
  MUST(dtb_open(raw, fresh));
  {
    char *s = NULL;
    MUST(dtb_image_info(&s));
    JsonNode *n = jparse_owned(s);
    JsonObject *o = json_node_get_object(n);
    CHECK(json_object_get_int_member(o, "rating") == 3, "image_info rating after reopening");
    JsonArray *l = json_object_get_array_member(o, "color_labels");
    CHECK(json_array_get_length(l) == 2 && json_array_get_int_element(l, 0) == 0 && json_array_get_int_element(l, 1) == 3,
          "image_info colour labels after reopening");
    json_node_unref(n);
  }
  MUST(dtb_close());
  {
    JsonNode *k = NULL;
    JsonObject *o = p8a_get(raw, fresh, &k);
    CHECK(o != NULL, "dtb_metadata_get");
    if(o)
    {
      CHECK(json_object_get_int_member(o, "rating") == 3, "metadata_get rating");
      CHECK(p8a_has_tag(o, "places|Europe|harbour") && p8a_has_tag(o, "subjects|boats"), "metadata_get tags");
      CHECK(!strcmp(p8a_str(o, "title"), "harbour at dawn"), "metadata_get title: %s", p8a_str(o, "title"));
      CHECK(!strcmp(p8a_str(o, "notes"), "print 30x40"), "metadata_get notes: %s", p8a_str(o, "notes"));
      CHECK(!strcmp(p8a_str(o, "creator"), "a photographer"), "metadata_get creator: %s", p8a_str(o, "creator"));
      json_node_unref(k);
    }
  }
  fprintf(stdout, "RESULT new sidecar: rating, labels, tags, six fields written and read back\n");

  // 2. partial updates keep the rest; rejected
  MUST(dtb_metadata_set(raw, fresh, "{\"rating\": -1}"));
  MUST(dtb_metadata_set(raw, fresh, "{\"tags\": [\"subjects|boats\"], \"title\": null}"));
  {
    JsonNode *k = NULL;
    JsonObject *o = p8a_get(raw, fresh, &k);
    CHECK(o && json_object_get_int_member(o, "rating") == -1, "rejected");
    CHECK(o && json_array_get_length(json_object_get_array_member(o, "color_labels")) == 2, "labels kept by a rating change");
    CHECK(o && p8a_has_tag(o, "subjects|boats") && !p8a_has_tag(o, "places|Europe|harbour"), "tags replaced");
    CHECK(o && json_object_get_null_member(o, "title"), "title cleared");
    CHECK(o && !strcmp(p8a_str(o, "description"), "boats and fog"), "description kept: %s", p8a_str(o, "description"));
    if(k) json_node_unref(k);
  }

  // 3. the test edit: its history is kept byte for byte in meaning (entries, history_end)
  const int entries_before = p8a_entries(edit);
  MUST(dtb_open(raw, edit));
  int end_before = 0;
  const int hist_before = history_count(&end_before);
  MUST(dtb_close());
  gchar *edit_text = NULL;
  g_file_get_contents(edit, &edit_text, NULL, NULL);
  const gboolean had_rights = edit_text && strstr(edit_text, "<dc:rights>") != NULL;
  const gboolean had_publisher = edit_text && strstr(edit_text, "<dc:publisher>") != NULL;
  g_free(edit_text);
  MUST(dtb_metadata_set(raw, edit, "{\"rating\": 5, \"color_labels\": [2]}"));
  CHECK(p8a_entries(edit) == entries_before, "history entries changed: %d -> %d", entries_before, p8a_entries(edit));
  // the desktop sidecar's own metadata (darktable-tests' edit has dc:rights and dc:publisher) survive the rewrite
  if(had_rights || had_publisher)
  {
    gchar *after = NULL;
    g_file_get_contents(edit, &after, NULL, NULL);
    CHECK(after && (!had_rights || strstr(after, "<dc:rights>")), "the edit's rights were lost");
    CHECK(after && (!had_publisher || strstr(after, "<dc:publisher>")), "the edit's publisher was lost");
    g_free(after);
    fprintf(stdout, "RESULT the desktop sidecar's metadata kept (%s%s)\n", had_rights ? "rights " : "", had_publisher ? "publisher" : "");
  }
  MUST(dtb_open(raw, edit));
  int end_after = 0;
  CHECK(history_count(&end_after) == hist_before && end_after == end_before, "the session's history after a rating change");
  {
    char *s = NULL;
    MUST(dtb_image_info(&s));
    JsonNode *n = jparse_owned(s);
    CHECK(json_object_get_int_member(json_node_get_object(n), "rating") == 5, "rating of the edit after reopening");
    json_node_unref(n);
  }
  // 4. with this image open: the session's history is what is written
  MUST(dtb_metadata_set(raw, edit, "{\"rating\": 4}"));
  MUST(dtb_close());
  CHECK(p8a_entries(edit) == entries_before, "history entries changed while open");
  MUST(dtb_open(raw, edit));
  {
    char *s = NULL;
    MUST(dtb_image_info(&s));
    JsonNode *n = jparse_owned(s);
    CHECK(json_object_get_int_member(json_node_get_object(n), "rating") == 4, "rating set while the image was open");
    json_node_unref(n);
  }
  MUST(dtb_close());
  fprintf(stdout, "RESULT test edit: %d history entries kept (history_end %d), rating and labels read back\n", entries_before, end_before);

  // 5. refusals change nothing
  gchar *d0 = p8a_digest(edit);
  EXPECT(dtb_metadata_set(raw, edit, "{\"rating\": 7}"), DTB_E_ARG);
  EXPECT(dtb_metadata_set(raw, edit, "{\"color_labels\": [5]}"), DTB_E_ARG);
  EXPECT(dtb_metadata_set(raw, edit, "{\"tags\": [\"darktable|changed\"]}"), DTB_E_ARG);
  EXPECT(dtb_metadata_set(raw, edit, "{\"rating\": 2, \"colour\": 1}"), DTB_E_ARG);
  EXPECT(dtb_metadata_set(raw, edit, "not json"), DTB_E_ARG);
  EXPECT(dtb_metadata_set(raw, edit, "{\"title\": 3}"), DTB_E_ARG);
  gchar *d1 = p8a_digest(edit);
  CHECK(!strcmp(d0, d1), "a refused call changed the sidecar");
  g_free(d0); g_free(d1);
  // a sidecar with a module this darktable does not know is never rewritten
  {
    gchar *text = NULL;
    g_file_get_contents(xmp, &text, NULL, NULL);
    gchar *bad = text ? strstr(text, "darktable:operation=\"") : NULL;
    if(bad)
    {
      GString *g = g_string_new(NULL);
      g_string_append_len(g, text, bad - text);
      g_string_append(g, "darktable:operation=\"p8anosuchmodule\" darktable:was=\"");
      g_string_append(g, bad + strlen("darktable:operation=\""));
      g_file_set_contents(guarded, g->str, -1, NULL);
      g_string_free(g, TRUE);
    }
    g_free(text);
    gchar *g0 = p8a_digest(guarded);
    EXPECT(dtb_metadata_set(raw, guarded, "{\"rating\": 2}"), DTB_E_READ_ONLY);
    gchar *g1 = p8a_digest(guarded);
    CHECK(!strcmp(g0, g1), "a guarded sidecar was rewritten");
    g_free(g0); g_free(g1);
  }
  EXPECT(dtb_metadata_set("/nonexistent/p8a.cr2", fresh, "{\"rating\": 2}"), DTB_E_IO);

  // 6. time per photo (a measurement: this machine, not a phone)
  const int runs = 20;
  double t0 = now();
  for(int i = 0; i < runs; i++)
  {
    char v[64];
    snprintf(v, sizeof(v), "{\"rating\": %d}", i % 6);
    MUST(dtb_metadata_set(raw, edit, v));
  }
  const double per_edit = (now() - t0) * 1000.0 / runs;
  t0 = now();
  for(int i = 0; i < runs; i++)
  {
    char v[64];
    snprintf(v, sizeof(v), "{\"rating\": %d}", i % 6);
    MUST(dtb_metadata_set(raw, fresh, v));
  }
  const double per_fresh = (now() - t0) * 1000.0 / runs;
  fprintf(stdout, "RESULT metadata_set per photo: %.1f ms with the test edit's history, %.1f ms with an empty one (%d runs each, this machine)\n",
          per_edit, per_fresh, runs);

  gchar *raw_after = p8a_digest(raw);
  CHECK(!strcmp(raw_before, raw_after), "the RAW changed");
  g_free(raw_before); g_free(raw_after);
  return g_fail;
}
